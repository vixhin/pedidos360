#!/usr/bin/env bash
# ==============================================================================
# Pedidos360 — Pasos que se ejecutan DENTRO de la EC2
# ------------------------------------------------------------------------------
# Lo invocan scripts/deploy-ec2.sh y scripts/deploy-ec2.ps1 por SSH, después de
# actualizar el repositorio. Puede repetirse las veces que haga falta.
#
# Obligatorias : PUBLIC_DOMAIN, PUBLIC_URL
# Obligatoria la primera vez : TURNSTILE_SECRET_KEY (clave real de Cloudflare)
# El resto se toma, en este orden: variable recibida → .env.production guardado
# en la instancia → valor por defecto (las claves se generan al azar).
# ==============================================================================
set -euo pipefail

APP_DIR="${APP_DIR:-/opt/pedidos360/app}"
cd "${APP_DIR}/Backend"
ENV_FILE=".env.production"

fallar() {
  echo "=========================================================================="
  echo " [ERROR] $*"
  echo "=========================================================================="
  exit 1
}

previo() {
  [ -f "${ENV_FILE}" ] || return 0
  sed -n "s/^$1=//p" "${ENV_FILE}" | tail -n 1 | tr -d '\r'
}

aleatorio() {
  od -An -N24 -tx1 /dev/urandom | tr -d ' \n'
}

# Mismos criterios que los validadores de arranque de los microservicios en perfil prod
es_inseguro() {
  local valor
  valor="$(printf '%s' "$1" | tr '[:upper:]' '[:lower:]')"
  case "${valor}" in
    *changeme*|*changeit*|*default*|*example*|*test-secret*|*dev_secret*|*dummy*) return 0 ;;
    *postgres*|*password*|*123456*|*pedidos360-internal-secret-key-local-2026*) return 0 ;;
    *pedidos360_dev_secret_key*|cambiar*|guest|admin|root) return 0 ;;
  esac
  return 1
}

# resolver NOMBRE [defecto]  → deja el resultado en la variable NOMBRE
resolver() {
  local nombre="$1" defecto="${2:-}" valor
  valor="${!nombre:-}"
  [ -n "${valor}" ] || valor="$(previo "${nombre}")"
  [ -n "${valor}" ] || valor="${defecto}"
  printf -v "${nombre}" '%s' "${valor}"
}

# secreto NOMBRE LARGO_MINIMO  → respeta lo recibido; reemplaza lo guardado si el servicio lo rechazaría
secreto() {
  local nombre="$1" minimo="$2" valor
  valor="${!nombre:-}"
  if [ -n "${valor}" ]; then
    if es_inseguro "${valor}" || [ "${#valor}" -lt "${minimo}" ]; then
      fallar "${nombre} no es válida para producción (mínimo ${minimo} caracteres y sin palabras como 'postgres', 'password' o 'changeme')."
    fi
  else
    valor="$(previo "${nombre}")"
    if [ -z "${valor}" ] || es_inseguro "${valor}" || [ "${#valor}" -lt "${minimo}" ]; then
      valor="$(aleatorio)"
      echo "-> ${nombre}: se generó un valor nuevo y quedó guardado en la instancia."
    fi
  fi
  printf -v "${nombre}" '%s' "${valor}"
}

[ -n "${PUBLIC_DOMAIN:-}" ] || fallar "Falta PUBLIC_DOMAIN."
[ -n "${PUBLIC_URL:-}" ] || fallar "Falta PUBLIC_URL."
BFF_PUBLIC_URL="${BFF_PUBLIC_URL:-${PUBLIC_URL}/api/bff}"

echo "=== [4/7] Generando ${ENV_FILE} ==="
# DB_HOST/DB_PORT vienen de Terraform cuando se usa RDS
resolver DB_HOST postgres
resolver DB_PORT 5432
resolver POSTGRES_USER postgres
resolver RABBITMQ_USER pedidos360
# Cloudflare Turnstile: producción exige claves reales
resolver TURNSTILE_SITE_KEY 0x4AAAAAAFusWYDnkxqWqi64
resolver TURNSTILE_SECRET_KEY
case "${TURNSTILE_SECRET_KEY}" in
  ""|CAMBIAR*|1x0000000000000000000000000000000AA|2x0000000000000000000000000000000AA|3x0000000000000000000000000000000AA)
    fallar "Falta TURNSTILE_SECRET_KEY real. Cloudflare > Turnstile > su widget > Secret Key. Agregue ${PUBLIC_DOMAIN} a los dominios del widget y defina la variable antes de desplegar." ;;
esac
TURNSTILE_ALLOWED_HOSTNAMES="${TURNSTILE_ALLOWED_HOSTNAMES:-localhost,127.0.0.1,${PUBLIC_DOMAIN}}"

if [ "${DB_HOST}" != "postgres" ]; then
  resolver POSTGRES_PASSWORD
  [ -n "${POSTGRES_PASSWORD}" ] || fallar "Con AWS RDS debe definir POSTGRES_PASSWORD igual a db_password de terraform.tfvars."
else
  secreto POSTGRES_PASSWORD 8
fi
secreto RABBITMQ_PASSWORD 8
secreto BFF_INTERNAL_KEY 32
secreto JWT_SECRET 32

resolver AZURE_TENANT_ID a50f6528-499a-4d94-bcad-ed9b200f7c7b
resolver AZURE_API_CLIENT_ID 5febc8e2-ee14-4452-8914-7d237eb5a6f5
resolver CHAT_RETENTION_DAYS 30
resolver KAFKA_ENABLED false
resolver ADMIN_BOOTSTRAP_TOKEN

GESTIONADAS="PUBLIC_DOMAIN PUBLIC_URL FRONTEND_ORIGIN BFF_PUBLIC_URL DB_HOST DB_PORT POSTGRES_USER POSTGRES_PASSWORD PGSSLMODE RABBITMQ_USER RABBITMQ_PASSWORD BFF_INTERNAL_KEY JWT_SECRET TURNSTILE_ENABLED TURNSTILE_SITE_KEY TURNSTILE_SECRET_KEY TURNSTILE_ALLOWED_HOSTNAMES AZURE_TENANT_ID AZURE_API_CLIENT_ID CHAT_RETENTION_DAYS KAFKA_ENABLED ADMIN_BOOTSTRAP_TOKEN"
FRONTEND_ORIGIN="${PUBLIC_URL}"
PGSSLMODE=require
TURNSTILE_ENABLED=true

umask 077
NUEVO="$(mktemp "${ENV_FILE}.XXXXXX")"
for nombre in ${GESTIONADAS}; do
  printf '%s=%s\n' "${nombre}" "${!nombre}" >> "${NUEVO}"
done
# Se conservan las variables agregadas a mano en la instancia
if [ -f "${ENV_FILE}" ]; then
  while IFS= read -r linea || [ -n "${linea}" ]; do
    linea="${linea%$'\r'}"
    clave="${linea%%=*}"
    case "${linea}" in ""|\#*) continue ;; esac
    case " ${GESTIONADAS} " in *" ${clave} "*) continue ;; esac
    printf '%s\n' "${linea}" >> "${NUEVO}"
  done < "${ENV_FILE}"
fi
mv "${NUEVO}" "${ENV_FILE}"

USAR_KAFKA="${KAFKA_ENABLED}"
DB_HOST_VAL="${DB_HOST}"; DB_PORT_VAL="${DB_PORT}"
PG_USER_VAL="${POSTGRES_USER}"; PG_PASS_VAL="${POSTGRES_PASSWORD}"
RMQ_USER_VAL="${RABBITMQ_USER}"; RMQ_PASS_VAL="${RABBITMQ_PASSWORD}"
# docker compose debe leer solo el archivo: las variables del shell tendrían prioridad
for nombre in ${GESTIONADAS}; do unset "${nombre}"; done

compose() {
  local archivos=(-f docker-compose.yml -f docker-compose.ec2.yml)
  [ "${USAR_KAFKA}" = "true" ] && archivos+=(-f docker-compose.kafka.yml)
  [ -n "${EXTRA_COMPOSE:-}" ] && archivos+=(-f "${EXTRA_COMPOSE}")
  docker compose "${archivos[@]}" --env-file "${ENV_FILE}" "$@"
}

BASES="usuario_db pedidos_db carrito_db analitica_db productos_db notificacion_db chat_db"

rds_psql() {
  docker run --rm --net=host -e PGPASSWORD="${PG_PASS_VAL}" -e PGSSLMODE=require postgres:16-alpine \
    psql -h "${DB_HOST_VAL}" -p "${DB_PORT_VAL}" -U "${PG_USER_VAL}" -d "$1" -tAc "$2" < /dev/null
}

local_psql() {
  compose exec -T postgres psql -v ON_ERROR_STOP=1 -U "${PG_USER_VAL}" -d "$1" -tAc "$2" < /dev/null
}

echo "=== [5/7] Preparando datos y desplegando con Docker Compose ==="
if [ "${DB_HOST_VAL}" != "postgres" ]; then
  echo "-> Verificando bases de datos en AWS RDS (${DB_HOST_VAL})"
  for db in ${BASES}; do
    if [ "$(rds_psql postgres "SELECT 1 FROM pg_database WHERE datname = '${db}';")" != "1" ]; then
      rds_psql postgres "CREATE DATABASE ${db};" && echo "   creada ${db}"
    fi
  done
fi

compose up -d --wait postgres rabbitmq < /dev/null || fallar "PostgreSQL o RabbitMQ no quedaron saludables. Revise: docker compose logs postgres rabbitmq"

if [ "${DB_HOST_VAL}" = "postgres" ]; then
  # Un volumen creado en un despliegue anterior conserva su clave: se sincroniza con el archivo
  clave_sql="${PG_PASS_VAL//\'/\'\'}"
  local_psql postgres "ALTER USER \"${PG_USER_VAL}\" WITH PASSWORD '${clave_sql}';" > /dev/null \
    || fallar "No se pudo acceder a PostgreSQL con el usuario ${PG_USER_VAL}. El volumen existente usa otro usuario: defina POSTGRES_USER con ese nombre."
  for db in ${BASES}; do
    if [ "$(local_psql postgres "SELECT 1 FROM pg_database WHERE datname = '${db}';")" != "1" ]; then
      local_psql postgres "CREATE DATABASE ${db};" > /dev/null && echo "-> creada ${db}"
    fi
  done
fi

# Igual con RabbitMQ: el volumen persistente puede tener otro usuario o clave
# El contenedor figura como sano apenas responde el nodo; la aplicación termina de arrancar un poco después
for _ in $(seq 1 30); do
  compose exec -T rabbitmq rabbitmqctl -q await_startup --timeout 10 < /dev/null >/dev/null 2>&1 && break
  sleep 2
done
if compose exec -T rabbitmq rabbitmqctl -q list_users < /dev/null | awk '{print $1}' | grep -qx "${RMQ_USER_VAL}"; then
  compose exec -T rabbitmq rabbitmqctl -q change_password "${RMQ_USER_VAL}" "${RMQ_PASS_VAL}" < /dev/null
else
  compose exec -T rabbitmq rabbitmqctl -q add_user "${RMQ_USER_VAL}" "${RMQ_PASS_VAL}" < /dev/null
fi
compose exec -T rabbitmq rabbitmqctl -q set_user_tags "${RMQ_USER_VAL}" administrator < /dev/null
compose exec -T rabbitmq rabbitmqctl -q set_permissions -p / "${RMQ_USER_VAL}" ".*" ".*" ".*" < /dev/null

compose up -d --build --remove-orphans < /dev/null

echo "=== [6/7] Verificando salud de la pila ==="
# "docker compose ps" no filtra por salud: se consulta cada contenedor
estado_pila() {
  local id
  for id in $(compose ps -a -q < /dev/null 2>/dev/null); do
    docker inspect -f '{{index .Config.Labels "com.docker.compose.service"}} {{.State.Status}} {{if .State.Health}}{{.State.Health.Status}}{{else}}-{{end}} {{.State.ExitCode}}' "${id}"
  done
}
MAX_RETRIES="${MAX_RETRIES:-72}"
SANO=0
for i in $(seq 1 "${MAX_RETRIES}"); do
  PILA="$(estado_pila)"
  # kafka-init-topics termina a propósito (código 0) después de crear los tópicos
  CAIDOS="$(printf '%s\n' "${PILA}" | awk '($2=="exited" || $2=="dead") && !($1=="kafka-init-topics" && $4==0) {printf "%s ", $1}')"
  if [ -n "${CAIDOS}" ]; then
    compose logs --tail=50 ${CAIDOS}
    fallar "Contenedores detenidos: ${CAIDOS}"
  fi
  PENDIENTES="$(printf '%s\n' "${PILA}" | awk '$2=="restarting" || $2=="created" || $3=="starting" || $3=="unhealthy" {printf "%s ", $1}')"
  BFF_SALUD="$(printf '%s\n' "${PILA}" | awk '$1=="bff" {print $3}')"
  echo "Comprobación [${i}/${MAX_RETRIES}] bff=${BFF_SALUD:-ausente} pendientes: ${PENDIENTES:-ninguno}"
  if [ -z "${PENDIENTES}" ] && [ "${BFF_SALUD}" = "healthy" ]; then
    SANO=1
    break
  fi
  sleep 5
done
if [ "${SANO}" -ne 1 ]; then
  compose ps
  compose logs --tail=60 ${PENDIENTES}
  fallar "Los servicios no alcanzaron el estado saludable: ${PENDIENTES}"
fi
compose ps

echo "=== [7/7] Verificaciones post-deploy ==="
for svc in usuario pedidos productos carrito notificacion analitica chat; do
  consulta="SELECT COUNT(*) FROM flyway_schema_history WHERE success = false;"
  if [ "${DB_HOST_VAL}" != "postgres" ]; then
    FALLIDAS="$(rds_psql "${svc}_db" "${consulta}" || echo ERROR)"
  else
    FALLIDAS="$(local_psql "${svc}_db" "${consulta}" || echo ERROR)"
  fi
  [ "${FALLIDAS}" = "0" ] || fallar "Migraciones Flyway con problemas en ${svc} (resultado: ${FALLIDAS})."
  echo "Flyway OK en ${svc}"
done

echo "=========================================================================="
echo " Despliegue en la instancia completado. Kafka: ${USAR_KAFKA}"
echo "=========================================================================="
