#!/usr/bin/env bash
# ==============================================================================
# Pedidos360 — Idempotent EC2 Deployment Script (Linux / macOS / Bash)
# ==============================================================================
# Uso:
#   ./scripts/deploy-ec2.sh [dev|prod] [ssh_key_path]
# Ejemplo:
#   ./scripts/deploy-ec2.sh dev ~/.ssh/pedidos360-dev-key.pem
# ==============================================================================

set -eo pipefail

ENV="${1:-dev}"
SSH_KEY="${2:-}"
REPO_URL="https://github.com/vixhin/pedidos360.git"
TF_DIR="terraform/environments/${ENV}"

# ------------------------------------------------------------------------------
# Validación de secretos obligatorios en producción (Fail-Fast temprano)
# ------------------------------------------------------------------------------
if [ "${ENV}" = "prod" ]; then
  MISSING_SECRETS=()
  [ -z "${POSTGRES_USER}" ]     && MISSING_SECRETS+=("POSTGRES_USER")
  [ -z "${POSTGRES_PASSWORD}" ] && MISSING_SECRETS+=("POSTGRES_PASSWORD")
  [ -z "${RABBITMQ_USER}" ]     && MISSING_SECRETS+=("RABBITMQ_USER")
  [ -z "${RABBITMQ_PASSWORD}" ] && MISSING_SECRETS+=("RABBITMQ_PASSWORD")
  [ -z "${BFF_INTERNAL_KEY}" ]  && MISSING_SECRETS+=("BFF_INTERNAL_KEY")
  [ -z "${JWT_SECRET}" ]        && MISSING_SECRETS+=("JWT_SECRET")

  if [ ${#MISSING_SECRETS[@]} -gt 0 ]; then
    echo "=========================================================================="
    echo " [ERROR FATAL] Entorno 'prod' seleccionado pero faltan secretos obligatorios."
    echo " Por motivos de seguridad, no se admiten valores por defecto en producción."
    echo " Exporte las siguientes variables antes de continuar:"
    for sec in "${MISSING_SECRETS[@]}"; do
      echo "   - ${sec}"
    done
    echo "=========================================================================="
    exit 1
  fi
fi

# ------------------------------------------------------------------------------
# Obtención de outputs de Terraform
# ------------------------------------------------------------------------------
echo "=== [1/7] Obteniendo outputs de Terraform desde ${TF_DIR} ==="
if [ ! -d "${TF_DIR}" ]; then
  echo "Error: El directorio ${TF_DIR} no existe."
  exit 1
fi

PUBLIC_IP=$(cd "${TF_DIR}" && terraform output -raw public_ip 2>/dev/null || echo "")
PUBLIC_DNS=$(cd "${TF_DIR}" && terraform output -raw public_dns 2>/dev/null || echo "")
DB_HOST_OUTPUT=$(cd "${TF_DIR}" && terraform output -raw db_host 2>/dev/null || echo "")
DB_PORT_OUTPUT=$(cd "${TF_DIR}" && terraform output -raw db_port 2>/dev/null || echo "")

if [ -z "${PUBLIC_IP}" ]; then
  echo "Error: No se pudo obtener public_ip desde terraform output."
  echo "Asegúrese de haber ejecutado 'terraform apply' previamente."
  exit 1
fi

PUBLIC_DOMAIN="${PUBLIC_IP//./-}.sslip.io"
PUBLIC_URL="https://${PUBLIC_DOMAIN}"

echo "-> Elastic IP     : ${PUBLIC_IP}"
echo "-> AWS Public DNS : ${PUBLIC_DNS}"
echo "-> PUBLIC_DOMAIN  : ${PUBLIC_DOMAIN}"
echo "-> PUBLIC_URL     : ${PUBLIC_URL}"
if [ -n "${DB_HOST_OUTPUT}" ] && [ "${DB_HOST_OUTPUT}" != "null" ]; then
  echo "-> AWS RDS Host   : ${DB_HOST_OUTPUT}:${DB_PORT_OUTPUT:-5432}"
else
  echo "-> PostgreSQL     : Contenedor Docker Local"
fi

# ------------------------------------------------------------------------------
# Resolución opcional de API Gateway
# ------------------------------------------------------------------------------
API_GW_ENDPOINT=$(aws apigatewayv2 get-apis --query "Items[?Name=='pedidos360-api-gateway-${ENV}'].ApiEndpoint" --output text 2>/dev/null || echo "")
if [ -n "${API_GW_ENDPOINT}" ] && [ "${API_GW_ENDPOINT}" != "None" ]; then
  BFF_PUBLIC_URL="${API_GW_ENDPOINT}/api/bff"
  echo "-> BFF_PUBLIC_URL : ${BFF_PUBLIC_URL} (API Gateway)"
else
  BFF_PUBLIC_URL="${PUBLIC_URL}/api/bff"
  echo "-> BFF_PUBLIC_URL : ${BFF_PUBLIC_URL} (Caddy Direct Fallback)"
fi

# ------------------------------------------------------------------------------
# SSH options con KeepAlive para evitar caídas en compilaciones largas
# ------------------------------------------------------------------------------
SSH_OPTS="-o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null -o ServerAliveInterval=30 -o ServerAliveCountMax=10 -o TCPKeepAlive=yes"
if [ -n "${SSH_KEY}" ]; then
  SSH_OPTS="${SSH_OPTS} -i ${SSH_KEY}"
fi

# ------------------------------------------------------------------------------
# Verificar conectividad SSH
# ------------------------------------------------------------------------------
echo "=== [2/7] Verificando conectividad SSH con ubuntu@${PUBLIC_IP} ==="
ssh ${SSH_OPTS} ubuntu@"${PUBLIC_IP}" "echo 'SSH Connection successful.'"

# ------------------------------------------------------------------------------
# Preparar repositorio y memoria SWAP en EC2
# ------------------------------------------------------------------------------
echo "=== [3/7] Preparando repositorio y memoria SWAP en EC2 ==="
ssh ${SSH_OPTS} ubuntu@"${PUBLIC_IP}" 'bash -s' <<REMOTE_SETUP
  # 1. Configurar 4GB de SWAP si no existe para dar 8GB de memoria total a Maven
  if [ ! -f /swapfile ] && [ \$(swapon --show | wc -l) -le 1 ]; then
    echo 'Configurando 4GB de SWAP en disco para soportar la compilación...'
    sudo fallocate -l 4G /swapfile || sudo dd if=/dev/zero of=/swapfile bs=1M count=4096
    sudo chmod 600 /swapfile
    sudo mkswap /swapfile
    sudo swapon /swapfile
    echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab
    echo 'Memoria SWAP activada exitosamente.'
  fi

  sudo mkdir -p /opt/pedidos360
  sudo chown -R ubuntu:ubuntu /opt/pedidos360
  if [ ! -d /opt/pedidos360/app/.git ]; then
    echo 'Clonando repositorio...'
    git clone ${REPO_URL} /opt/pedidos360/app
  else
    echo 'Actualizando repositorio existente...'
    cd /opt/pedidos360/app
    git fetch --all
    git checkout main
    git reset --hard origin/main
  fi
REMOTE_SETUP

# ------------------------------------------------------------------------------
# Pasos 4 a 7: se ejecutan en la instancia (scripts/ec2-remote.sh)
# ------------------------------------------------------------------------------
# Con AWS RDS, el host y puerto salen de Terraform
if [ -n "${DB_HOST_OUTPUT}" ] && [ "${DB_HOST_OUTPUT}" != "null" ]; then
  DB_HOST="${DB_HOST_OUTPUT}"
  DB_PORT="${DB_PORT_OUTPUT:-5432}"
fi

# Solo se envían las variables definidas; lo demás se conserva en la instancia.
# Viajan por la entrada estándar de SSH, no como argumentos del comando.
{
  for v in PUBLIC_DOMAIN PUBLIC_URL BFF_PUBLIC_URL DB_HOST DB_PORT POSTGRES_USER POSTGRES_PASSWORD RABBITMQ_USER RABBITMQ_PASSWORD BFF_INTERNAL_KEY JWT_SECRET TURNSTILE_SITE_KEY TURNSTILE_SECRET_KEY TURNSTILE_ALLOWED_HOSTNAMES AZURE_TENANT_ID AZURE_API_CLIENT_ID CHAT_RETENTION_DAYS KAFKA_ENABLED ADMIN_BOOTSTRAP_TOKEN; do
    if [ -n "${!v:-}" ]; then printf 'export %s=%q\n' "$v" "${!v}"; fi
  done
  echo 'bash /opt/pedidos360/app/scripts/ec2-remote.sh < /dev/null'
} | ssh ${SSH_OPTS} ubuntu@"${PUBLIC_IP}" 'bash -s'

echo "=========================================================================="
echo " Despliegue completado y verificado exitosamente!"
echo " Acceda a la aplicación en: ${PUBLIC_URL}"
echo " Endpoint API Gateway BFF : ${BFF_PUBLIC_URL}"
echo "=========================================================================="
