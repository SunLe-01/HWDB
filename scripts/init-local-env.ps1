Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$repositoryRoot = Split-Path -Parent $PSScriptRoot
$serverFile = Join-Path $repositoryRoot ".env.server.local"
$queryProxyFile = Join-Path $repositoryRoot ".env.query-proxy.local"
$composeFile = Join-Path $repositoryRoot ".env.compose.local"
$files = @($serverFile, $queryProxyFile, $composeFile)
$existing = @($files | Where-Object { Test-Path -LiteralPath $_ })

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

$utf8NoBom = New-Object System.Text.UTF8Encoding($false)
$identityVariableNames = @(
    "LOCAL_IDENTITY_ENABLED",
    "IDENTITY_EAST_ANALYST_PASSWORD",
    "IDENTITY_SOUTH_MANAGER_PASSWORD",
    "IDENTITY_DATA_ADMIN_PASSWORD"
)
$serverQueryProxyLines = @(
    "QUERY_PROXY_SERVICE_IDENTITY=huaweidb-server",
    "QUERY_PROXY_DEFAULT_ENGINE_ID=mysql-primary",
    "QUERY_PROXY_RETAIL_SALES_ENGINE_ID=mysql-primary",
    "QUERY_PROXY_CONNECT_TIMEOUT=2s",
    "QUERY_PROXY_READ_TIMEOUT=30s",
    "QUERY_PROXY_REQUEST_TTL=60s"
)
$serverOperationalLines = @(
    "REDIS_HOST=127.0.0.1",
    "REDIS_SERVER_PORT=6379",
    "REDIS_DATABASE=0",
    "REDIS_USERNAME=huaweidb",
    "IDENTITY_PROVIDER_MODE=LOCAL",
    "IAM_DUAL_MODE_DEADLINE=",
    "IAM_OIDC_ISSUER=https://disabled.invalid",
    "IAM_OIDC_JWK_SET_URI=https://disabled.invalid/jwks",
    "IAM_OIDC_AUDIENCE=disabled",
    "IAM_OIDC_SUBJECT_PREFIX=oidc-",
    "IAM_OIDC_SUBJECT_CLAIM=sub",
    "IAM_OIDC_ORGANIZATION_CLAIM=organization_id",
    "IAM_OIDC_ROLES_CLAIM=roles",
    "IAM_OIDC_AUTHORIZATION_VERSION_CLAIM=authorization_version",
    "IAM_OIDC_TOKEN_VERSION_CLAIM=token_version",
    "IAM_OIDC_REGION_CLAIM=region",
    "IAM_OIDC_CLEARANCE_CLAIM=clearance",
    "IAM_OIDC_MAXIMUM_TOKEN_LIFETIME=15m",
    "IAM_OIDC_ACCEPTED_TOKEN_TYPES=at+jwt,JWT",
    "LLM_CONNECT_TIMEOUT=5s",
    "LLM_READ_TIMEOUT=60s",
    "LLM_STRUCTURED_OUTPUT_MODE=JSON_SCHEMA",
    "OBSERVABILITY_TRACING_ENABLED=true",
    "OBSERVABILITY_TRACE_SAMPLING_PROBABILITY=0.1",
    "AUDIT_RETENTION=180d",
    "AUDIT_CLEANUP_INTERVAL=24h",
    "QUERY_P95_TARGET_MS=5000",
    "QUERY_MAXIMUM_ERROR_RATE=0.01",
    "QUERY_CONCURRENCY_TARGET=20"
)
$queryProxyRuntimeLines = @(
    "QUERY_DATASOURCE_ID=local-mysql-readonly",
    "QUERY_PROXY_TRUSTED_SERVICE_IDENTITY=huaweidb-server",
    "QUERY_PROXY_ACCEPTED_POLICY_VERSIONS=local-v3",
    "QUERY_PROXY_ALLOWED_TABLES=dbgpt_retail_analytics.customer_addresses,dbgpt_retail_analytics.customers,dbgpt_retail_analytics.inventory_balances,dbgpt_retail_analytics.order_returns,dbgpt_retail_analytics.payments,dbgpt_retail_analytics.product_categories,dbgpt_retail_analytics.product_price_history,dbgpt_retail_analytics.products,dbgpt_retail_analytics.regions,dbgpt_retail_analytics.return_items,dbgpt_retail_analytics.sales_order_items,dbgpt_retail_analytics.sales_orders,dbgpt_retail_analytics.shipment_events,dbgpt_retail_analytics.shipments,dbgpt_retail_analytics.suppliers,dbgpt_retail_analytics.warehouses",
    "QUERY_PROXY_ALLOWED_FUNCTIONS=AVG,CAST,CONCAT,COUNT,DATE_FORMAT,NULLIF,QUARTER,RIGHT,SHA2,SUM,YEAR",
    "QUERY_DATASOURCE_CONNECTION_TIMEOUT=5s",
    "QUERY_DATASOURCE_QUERY_TIMEOUT=30s",
    "QUERY_DATASOURCE_MAXIMUM_POOL_SIZE=4",
    "QUERY_PROXY_SIGNATURE_TOLERANCE=60s",
    "QUERY_PROXY_MAXIMUM_REQUEST_LIFETIME=60s",
    "QUERY_PROXY_CACHE_TTL=30s",
    "QUERY_PROXY_MAXIMUM_ROWS=10000",
    "QUERY_PROXY_MAXIMUM_COST=1000000",
    "QUERY_PROXY_QUERIES_PER_MINUTE=60",
    "QUERY_PROXY_MAX_CONCURRENT_PER_SUBJECT=2",
    "QUERY_PROXY_CACHE_MAXIMUM_SIZE=1000",
    "QUERY_PROXY_QUEUE_ACQUIRE_TIMEOUT=2s",
    "QUERY_PROXY_MAXIMUM_COST_PER_MINUTE=10000000"
)
$legacyAllowedFunctions =
    "QUERY_PROXY_ALLOWED_FUNCTIONS=AVG,CONCAT,COUNT,DATE,DATE_FORMAT,NULLIF,QUARTER,RIGHT,SHA2,SUM,YEAR"
$currentAllowedFunctions =
    "QUERY_PROXY_ALLOWED_FUNCTIONS=AVG,CAST,CONCAT,COUNT,DATE_FORMAT,NULLIF,QUARTER,RIGHT,SHA2,SUM,YEAR"

function Get-DefinedVariableCount {
    param(
        [string]$Path,
        [string[]]$Names
    )

    $lines = Get-Content -LiteralPath $Path -Encoding UTF8
    return @($Names | Where-Object {
        $name = $_
        $lines | Where-Object { $_.StartsWith("$name=", [StringComparison]::Ordinal) }
    }).Count
}

function Add-MissingVariableLines {
    param(
        [string]$Path,
        [string[]]$Definitions
    )

    $lines = @(Get-Content -LiteralPath $Path -Encoding UTF8)
    $missing = @($Definitions | Where-Object {
        $name = $_.Substring(0, $_.IndexOf("=", [StringComparison]::Ordinal))
        -not ($lines | Where-Object { $_.StartsWith("$name=", [StringComparison]::Ordinal) })
    })
    if ($missing.Count -gt 0) {
        [IO.File]::WriteAllLines($Path, [string[]]@($lines + $missing), $utf8NoBom)
    }
    return $missing.Count
}

function Update-LegacyAllowedFunctions {
    param([string]$Path)

    $lines = @(Get-Content -LiteralPath $Path -Encoding UTF8)
    $updated = @($lines | ForEach-Object {
        if ($_ -eq $legacyAllowedFunctions) {
            $currentAllowedFunctions
        } else {
            $_
        }
    })
    if (($lines -join "`n") -ne ($updated -join "`n")) {
        [IO.File]::WriteAllLines($Path, [string[]]$updated, $utf8NoBom)
        return 1
    }
    return 0
}

function Get-VariableValue {
    param(
        [string]$Path,
        [string]$Name
    )

    $prefix = "$Name="
    $matches = @(Get-Content -LiteralPath $Path -Encoding UTF8 | Where-Object {
        $_.StartsWith($prefix, [StringComparison]::Ordinal)
    })
    if ($matches.Count -ne 1) {
        throw "Expected exactly one $Name entry in the local environment file."
    }
    return $matches[0].Substring($prefix.Length)
}

function Assert-ServerEnvironmentIsolation {
    $forbiddenEntries = @(Get-Content -LiteralPath $serverFile -Encoding UTF8 | Where-Object {
        $_ -match '^(MYSQL_|QUERY_DATASOURCE_)'
    })
    if ($forbiddenEntries.Count -gt 0) {
        throw "Server environment must not contain MySQL or query-datasource credentials."
    }
}

if ($existing.Count -eq $files.Count) {
    $serverIdentityCount = Get-DefinedVariableCount $serverFile $identityVariableNames
    $composeIdentityCount = Get-DefinedVariableCount $composeFile $identityVariableNames
    $identityComplete = $serverIdentityCount -eq $identityVariableNames.Count -and
        $composeIdentityCount -eq $identityVariableNames.Count
    $identityMissing = $serverIdentityCount -eq 0 -and $composeIdentityCount -eq 0
    if (-not $identityComplete -and -not $identityMissing) {
        throw "Local identity variables are incomplete; no environment files were changed."
    }

    if ($identityMissing) {
        $eastAnalystPassword = New-LocalSecret
        $southManagerPassword = New-LocalSecret
        $dataAdminPassword = New-LocalSecret
        $identityLines = @(
            "LOCAL_IDENTITY_ENABLED=true",
            "IDENTITY_EAST_ANALYST_PASSWORD=$eastAnalystPassword",
            "IDENTITY_SOUTH_MANAGER_PASSWORD=$southManagerPassword",
            "IDENTITY_DATA_ADMIN_PASSWORD=$dataAdminPassword"
        )
        $serverLines = @((Get-Content -LiteralPath $serverFile -Encoding UTF8) + $identityLines)
        $composeLines = @((Get-Content -LiteralPath $composeFile -Encoding UTF8) + $identityLines)
        [IO.File]::WriteAllLines($serverFile, [string[]]$serverLines, $utf8NoBom)
        [IO.File]::WriteAllLines($composeFile, [string[]]$composeLines, $utf8NoBom)
    }

    $updatedProxySettings = Update-LegacyAllowedFunctions $queryProxyFile
    $updatedComposeSettings = Update-LegacyAllowedFunctions $composeFile
    $addedServerSettings = Add-MissingVariableLines $serverFile ($serverQueryProxyLines + $serverOperationalLines)
    $addedProxySettings = Add-MissingVariableLines $queryProxyFile $queryProxyRuntimeLines
    $queryPassword = Get-VariableValue $queryProxyFile "QUERY_DATASOURCE_PASSWORD"
    $composeRuntimeLines = @(
        "MYSQL_ADMIN_PASSWORD=$(New-LocalSecret)",
        "QUERY_DATASOURCE_PASSWORD=$queryPassword",
        "MYSQL_PORT=3307",
        "QUERY_PROXY_PORT=8081",
        "MODEL_STUB_TIMEOUT_MS=5000"
    ) + $serverQueryProxyLines + $serverOperationalLines + $queryProxyRuntimeLines
    $addedComposeSettings =
        Add-MissingVariableLines -Path $composeFile -Definitions $composeRuntimeLines
    Assert-ServerEnvironmentIsolation
    $changedSettings = $updatedProxySettings + $updatedComposeSettings +
        $addedServerSettings + $addedProxySettings + $addedComposeSettings
    Write-Host "Local environment files are current; $changedSettings non-secret settings were synchronized and no existing secrets were changed."
    exit 0
}
if ($existing.Count -gt 0) {
    throw "Local environment files are incomplete. Restore or remove the complete set before regenerating."
}

$postgresAdminPassword = New-LocalSecret
$metadataPassword = New-LocalSecret
$auditPassword = New-LocalSecret
$redisPassword = New-LocalSecret
$llmApiKey = "local-not-configured-$(New-LocalSecret)"
$jwtSigningKey = New-LocalSecret
$serviceSigningKey = New-LocalSecret
$queryPassword = New-LocalSecret
$mysqlAdminPassword = New-LocalSecret
$eastAnalystPassword = New-LocalSecret
$southManagerPassword = New-LocalSecret
$dataAdminPassword = New-LocalSecret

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
    $serverOperationalLines,
    "JWT_SIGNING_KEY=$jwtSigningKey",
    "SERVICE_SIGNING_KEY=$serviceSigningKey",
    "LOCAL_IDENTITY_ENABLED=true",
    "IDENTITY_EAST_ANALYST_PASSWORD=$eastAnalystPassword",
    "IDENTITY_SOUTH_MANAGER_PASSWORD=$southManagerPassword",
    "IDENTITY_DATA_ADMIN_PASSWORD=$dataAdminPassword",
    "QUERY_PROXY_ENDPOINT=http://127.0.0.1:8081",
    $serverQueryProxyLines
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
    "SERVICE_SIGNING_KEY=$serviceSigningKey",
    $queryProxyRuntimeLines
)
$composeLines = @(
    "POSTGRES_ADMIN_PASSWORD=$postgresAdminPassword",
    "DATABASE_PASSWORD=$metadataPassword",
    "AUDIT_DATABASE_PASSWORD=$auditPassword",
    "REDIS_PASSWORD=$redisPassword",
    "MYSQL_ADMIN_PASSWORD=$mysqlAdminPassword",
    "QUERY_DATASOURCE_PASSWORD=$queryPassword",
    "LLM_BASE_URL=https://model-gateway.example.invalid/v1",
    "LLM_API_KEY=$llmApiKey",
    "LLM_MODEL=not-configured",
    "JWT_SIGNING_KEY=$jwtSigningKey",
    "SERVICE_SIGNING_KEY=$serviceSigningKey",
    "LOCAL_IDENTITY_ENABLED=true",
    "IDENTITY_EAST_ANALYST_PASSWORD=$eastAnalystPassword",
    "IDENTITY_SOUTH_MANAGER_PASSWORD=$southManagerPassword",
    "IDENTITY_DATA_ADMIN_PASSWORD=$dataAdminPassword",
    "POSTGRES_PORT=5432",
    "REDIS_PORT=6379",
    "MYSQL_PORT=3307",
    "QUERY_PROXY_PORT=8081",
    "MODEL_STUB_TIMEOUT_MS=5000",
    "API_PORT=8080",
    "WEB_PORT=3000"
) + $serverQueryProxyLines + $serverOperationalLines + $queryProxyRuntimeLines

[IO.File]::WriteAllLines($serverFile, $serverLines, $utf8NoBom)
[IO.File]::WriteAllLines($queryProxyFile, $queryLines, $utf8NoBom)
[IO.File]::WriteAllLines($composeFile, $composeLines, $utf8NoBom)
Assert-ServerEnvironmentIsolation
Write-Host "Generated isolated local environment files. Values were not printed."
