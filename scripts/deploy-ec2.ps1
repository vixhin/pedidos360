<#
.SYNOPSIS
  Pedidos360 — Idempotent EC2 Deployment Script (Windows PowerShell)
.DESCRIPTION
  Obtiene outputs de Terraform, construye el dominio sslip.io, genera el archivo
  .env.production y ejecuta Docker Compose en la EC2 mediante SSH con validación
  fail-fast de salud de contenedores y manejo de saltos de línea LF.
.EXAMPLE
  .\scripts\deploy-ec2.ps1 -Environment dev -SshKeyPath "C:\Users\user\.ssh\pedidos360-dev-key.pem"
#>

[CmdletBinding()]
param (
  [string]$Environment = "dev",
  [string]$SshKeyPath = ""
)

$ErrorActionPreference = "Stop"

$RepoUrl = "https://github.com/vixhin/pedidos360.git"
$TfDir = "terraform/environments/$Environment"

# ------------------------------------------------------------------------------
# Validación de secretos obligatorios en producción (Fail-Fast)
# ------------------------------------------------------------------------------
if ($Environment -eq "prod") {
  $MissingSecrets = @()
  if ([string]::IsNullOrWhiteSpace($env:POSTGRES_USER))     { $MissingSecrets += "POSTGRES_USER" }
  if ([string]::IsNullOrWhiteSpace($env:POSTGRES_PASSWORD))  { $MissingSecrets += "POSTGRES_PASSWORD" }
  if ([string]::IsNullOrWhiteSpace($env:RABBITMQ_USER))      { $MissingSecrets += "RABBITMQ_USER" }
  if ([string]::IsNullOrWhiteSpace($env:RABBITMQ_PASSWORD))  { $MissingSecrets += "RABBITMQ_PASSWORD" }
  if ([string]::IsNullOrWhiteSpace($env:BFF_INTERNAL_KEY))   { $MissingSecrets += "BFF_INTERNAL_KEY" }
  if ([string]::IsNullOrWhiteSpace($env:JWT_SECRET))         { $MissingSecrets += "JWT_SECRET" }

  if ($MissingSecrets.Count -gt 0) {
    Write-Host "==========================================================================" -ForegroundColor Red
    Write-Host " [ERROR FATAL] Entorno 'prod' seleccionado pero faltan secretos obligatorios." -ForegroundColor Red
    Write-Host " Por motivos de seguridad, no se admiten valores por defecto en producción." -ForegroundColor Red
    Write-Host " Defina las siguientes variables de entorno antes de ejecutar el despliegue:" -ForegroundColor Yellow
    foreach ($sec in $MissingSecrets) { Write-Host "   - $sec" -ForegroundColor Yellow }
    Write-Host "==========================================================================" -ForegroundColor Red
    exit 1
  }
}

# ------------------------------------------------------------------------------
# Obtención de outputs de Terraform
# ------------------------------------------------------------------------------
Write-Host "=== [1/7] Obteniendo outputs de Terraform desde $TfDir ===" -ForegroundColor Cyan
if (-not (Test-Path $TfDir)) { Write-Error "El directorio $TfDir no existe." }

# En Windows PowerShell 5.1, la salida de error de un programa abortaría el script
function Invoke-Quiet {
  param([scriptblock]$Command)
  $previous = $ErrorActionPreference
  $ErrorActionPreference = "Continue"
  try {
    $output = & $Command 2>$null
    if ($LASTEXITCODE -ne 0) { return "" }
    return ("$output").Trim()
  } catch {
    return ""
  } finally {
    $ErrorActionPreference = $previous
  }
}

Push-Location $TfDir
try {
  $PublicIp     = Invoke-Quiet { terraform output -raw public_ip }
  $PublicDns    = Invoke-Quiet { terraform output -raw public_dns }
  $DbHostOutput = Invoke-Quiet { terraform output -raw db_host }
  $DbPortOutput = Invoke-Quiet { terraform output -raw db_port }
} finally { Pop-Location }

if ([string]::IsNullOrWhiteSpace($PublicIp)) {
  Write-Error "No se pudo obtener public_ip desde terraform output. Verifique haber ejecutado 'terraform apply'."
}

$PublicDomain = "$($PublicIp.Replace('.', '-')).sslip.io"
$PublicUrl    = "https://$PublicDomain"

Write-Host "-> Elastic IP     : $PublicIp"  -ForegroundColor Green
Write-Host "-> AWS Public DNS : $PublicDns" -ForegroundColor Green
Write-Host "-> PUBLIC_DOMAIN  : $PublicDomain" -ForegroundColor Green
Write-Host "-> PUBLIC_URL     : $PublicUrl" -ForegroundColor Green
if ($DbHostOutput -and $DbHostOutput -ne "null") {
  $ShownPort = if ($DbPortOutput) { $DbPortOutput } else { "5432" }
  Write-Host "-> AWS RDS Host   : ${DbHostOutput}:${ShownPort}" -ForegroundColor Green
} else {
  Write-Host "-> PostgreSQL     : Contenedor Docker Local" -ForegroundColor Yellow
}

# ------------------------------------------------------------------------------
# Resolución opcional de API Gateway
# ------------------------------------------------------------------------------
$ApiGwEndpoint = Invoke-Quiet { aws apigatewayv2 get-apis --query "Items[?Name=='pedidos360-api-gateway-$Environment'].ApiEndpoint" --output text }
if (-not [string]::IsNullOrWhiteSpace($ApiGwEndpoint) -and $ApiGwEndpoint -ne "None") {
  $BffPublicUrl = "$ApiGwEndpoint/api/bff"
  Write-Host "-> BFF_PUBLIC_URL : $BffPublicUrl (API Gateway)" -ForegroundColor Green
} else {
  $BffPublicUrl = "$PublicUrl/api/bff"
  Write-Host "-> BFF_PUBLIC_URL : $BffPublicUrl (Caddy Direct Fallback)" -ForegroundColor Yellow
}

# ------------------------------------------------------------------------------
# SSH options con KeepAlive para evitar caídas en compilaciones largas
# ------------------------------------------------------------------------------
$SshArgs = @("-o","StrictHostKeyChecking=no","-o","UserKnownHostsFile=/dev/null","-o","ServerAliveInterval=30","-o","ServerAliveCountMax=10","-o","TCPKeepAlive=yes")
if (-not [string]::IsNullOrWhiteSpace($SshKeyPath)) { $SshArgs += @("-i",$SshKeyPath) }

# ------------------------------------------------------------------------------
# Verificar conectividad SSH
# ------------------------------------------------------------------------------
Write-Host "=== [2/7] Verificando conectividad SSH con ubuntu@$PublicIp ===" -ForegroundColor Cyan
ssh @SshArgs "ubuntu@$PublicIp" "echo 'SSH Connection successful.'"
if ($LASTEXITCODE -ne 0) { Write-Host "[ERROR] No hay conexion SSH con la instancia." -ForegroundColor Red; exit 1 }

# ------------------------------------------------------------------------------
# Preparar repositorio y memoria SWAP en EC2
# ------------------------------------------------------------------------------
Write-Host "=== [3/7] Preparando repositorio y memoria SWAP en EC2 ===" -ForegroundColor Cyan
$RemoteSetupScript = @"
if [ ! -f /swapfile ] && [ `$(swapon --show | wc -l) -le 1 ]; then
  echo 'Configurando 4GB de SWAP en disco para soportar la compilacion...'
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
  git clone $RepoUrl /opt/pedidos360/app
else
  echo 'Actualizando repositorio existente...'
  cd /opt/pedidos360/app
  git fetch --all
  git checkout main
  git reset --hard origin/main
fi
"@
$RemoteSetupScript = $RemoteSetupScript -replace "`r", ""
ssh @SshArgs "ubuntu@$PublicIp" $RemoteSetupScript
if ($LASTEXITCODE -ne 0) { Write-Host "[ERROR] No se pudo preparar el repositorio en la instancia." -ForegroundColor Red; exit 1 }

# ------------------------------------------------------------------------------
# Pasos 4 a 7: se ejecutan en la instancia (scripts/ec2-remote.sh)
# ------------------------------------------------------------------------------
$Values = @{
  PUBLIC_DOMAIN  = $PublicDomain
  PUBLIC_URL     = $PublicUrl
  BFF_PUBLIC_URL = $BffPublicUrl
}
# Con AWS RDS, el host y puerto salen de Terraform
if ($DbHostOutput -and $DbHostOutput -ne "null") {
  $Values["DB_HOST"] = $DbHostOutput
  $Values["DB_PORT"] = if ($DbPortOutput -and $DbPortOutput -ne "null") { $DbPortOutput } else { "5432" }
}

$Names = "PUBLIC_DOMAIN PUBLIC_URL BFF_PUBLIC_URL DB_HOST DB_PORT POSTGRES_USER POSTGRES_PASSWORD RABBITMQ_USER RABBITMQ_PASSWORD BFF_INTERNAL_KEY JWT_SECRET TURNSTILE_SITE_KEY TURNSTILE_SECRET_KEY TURNSTILE_ALLOWED_HOSTNAMES AZURE_TENANT_ID AZURE_API_CLIENT_ID CHAT_RETENTION_DAYS KAFKA_ENABLED ADMIN_BOOTSTRAP_TOKEN" -split " "
$Exports = @()
foreach ($name in $Names) {
  $value = if ($Values.ContainsKey($name)) { $Values[$name] } else { [Environment]::GetEnvironmentVariable($name) }
  if ([string]::IsNullOrWhiteSpace($value)) { continue }
  if ($value.Contains('"')) { Write-Error "La variable $name no puede contener comillas dobles." }
  # Comillas simples de bash: ' se escribe como '\''
  $escaped = $value.Replace("'", "'\''")
  $Exports += "export $name='$escaped'"
}
$Exports += "bash /opt/pedidos360/app/scripts/ec2-remote.sh < /dev/null"
$RemoteCommand = $Exports -join "; "

ssh @SshArgs "ubuntu@$PublicIp" $RemoteCommand
if ($LASTEXITCODE -ne 0) {
  Write-Host "[ERROR] El despliegue en la instancia fallo (codigo $LASTEXITCODE). Revise los mensajes anteriores." -ForegroundColor Red
  exit 1
}

Write-Host "==========================================================================" -ForegroundColor Green
Write-Host " Despliegue completado y verificado exitosamente!" -ForegroundColor Green
Write-Host " Acceda a la aplicación en: $PublicUrl" -ForegroundColor Green
Write-Host " Endpoint API Gateway BFF : $BffPublicUrl" -ForegroundColor Green
Write-Host "==========================================================================" -ForegroundColor Green
