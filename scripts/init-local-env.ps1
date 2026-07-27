Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$repositoryRoot = Split-Path -Parent $PSScriptRoot
$serverFile = Join-Path $repositoryRoot ".env.server.local"
$queryProxyFile = Join-Path $repositoryRoot ".env.query-proxy.local"
$composeFile = Join-Path $repositoryRoot ".env.compose.local"
$files = @($serverFile, $queryProxyFile, $composeFile)
$existing = @($files | Where-Object { Test-Path -LiteralPath $_ })

if ($existing.Count -eq $files.Count) {
    Write-Host "Local environment files already exist; no secrets were changed."
    exit 0
}
if ($existing.Count -gt 0) {
    throw "Local environment files are incomplete. Restore or remove the complete set before regenerating."
}

function New-LocalSecret {
    $bytes = New-Object byte[] 32
    $generator = [Security.Cryptography.RandomNumberGenerator]::Create()
    try {
        $generator.GetBytes($bytes)
    }
    finally {
        $generator.Dispose()
    }
    return [Convert]::ToBase64String($bytes).TrimEnd("=").Replace("+", "-").Replace("/", "_")
}

$postgresAdminPassword = New-LocalSecret
$metadataPassword = New-LocalSecret
$auditPassword = New-LocalSecret
$redisPassword = New-LocalSecret
$llmApiKey = "local-not-configured-$(New-LocalSecret)"
$jwtSigningKey = New-LocalSecret
$serviceSigningKey = New-LocalSecret
$queryPassword = New-LocalSecret
$utf8NoBom = New-Object System.Text.UTF8Encoding($false)

$serverLines = @(
    "HUAWEIDB_ENV=dev",
    "SPRING_PROFILES_ACTIVE=dev",
    "DEBUG=false",
    "HUAWEIDB_SERVER_ADDRESS=127.0.0.1",
    "HUAWEIDB_SERVER_PORT=8080",
    "DATABASE_URL=jdbc:postgresql://127.0.0.1:5432/huaweidb_metadata",
    "DATABASE_USERNAME=huaweidb_metadata",
    "DATABASE_PASSWORD=$metadataPassword",
    "AUDIT_DATABASE_URL=jdbc:postgresql://127.0.0.1:5432/huaweidb_audit",
    "AUDIT_DATABASE_USERNAME=huaweidb_audit",
    "AUDIT_DATABASE_PASSWORD=$auditPassword",
    "REDIS_URL=redis://127.0.0.1:6379/0",
    "REDIS_PASSWORD=$redisPassword",
    "LLM_BASE_URL=https://model-gateway.example.invalid/v1",
    "LLM_API_KEY=$llmApiKey",
    "LLM_MODEL=not-configured",
    "JWT_SIGNING_KEY=$jwtSigningKey",
    "SERVICE_SIGNING_KEY=$serviceSigningKey",
    "QUERY_PROXY_ENDPOINT=http://127.0.0.1:8081"
)
$queryLines = @(
    "HUAWEIDB_ENV=dev",
    "SPRING_PROFILES_ACTIVE=dev",
    "DEBUG=false",
    "HUAWEIDB_QUERY_PROXY_ADDRESS=127.0.0.1",
    "HUAWEIDB_QUERY_PROXY_PORT=8081",
    "QUERY_DATASOURCE_URL=jdbc:mysql://127.0.0.1:3306/dbgpt_retail_analytics",
    "QUERY_DATASOURCE_USERNAME=huaweidb_query_ro",
    "QUERY_DATASOURCE_PASSWORD=$queryPassword",
    "SERVICE_SIGNING_KEY=$serviceSigningKey"
)
$composeLines = @(
    "POSTGRES_ADMIN_PASSWORD=$postgresAdminPassword",
    "DATABASE_PASSWORD=$metadataPassword",
    "AUDIT_DATABASE_PASSWORD=$auditPassword",
    "REDIS_PASSWORD=$redisPassword",
    "LLM_BASE_URL=https://model-gateway.example.invalid/v1",
    "LLM_API_KEY=$llmApiKey",
    "LLM_MODEL=not-configured",
    "JWT_SIGNING_KEY=$jwtSigningKey",
    "SERVICE_SIGNING_KEY=$serviceSigningKey",
    "POSTGRES_PORT=5432",
    "REDIS_PORT=6379",
    "API_PORT=8080",
    "WEB_PORT=3000"
)

[IO.File]::WriteAllLines($serverFile, $serverLines, $utf8NoBom)
[IO.File]::WriteAllLines($queryProxyFile, $queryLines, $utf8NoBom)
[IO.File]::WriteAllLines($composeFile, $composeLines, $utf8NoBom)
Write-Host "Generated isolated local environment files. Values were not printed."
