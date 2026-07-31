param(
    [switch]$KeepRunning,
    [switch]$SkipBuild
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

. "$PSScriptRoot\lib\ContainerRuntime.ps1"
. "$PSScriptRoot\lib\DotEnv.ps1"

$repositoryRoot = Split-Path -Parent $PSScriptRoot
$composeFile = Join-Path $repositoryRoot "infra\compose\compose.yml"
$e2eComposeFile = Join-Path $repositoryRoot "infra\compose\compose.e2e.yml"
$composeFiles = @($composeFile, $e2eComposeFile)
$baseEnvironmentFile = Join-Path $repositoryRoot ".env.compose.local"
$environmentFile = Join-Path $repositoryRoot ".env.e2e.local"
$serverEnvironmentFile = Join-Path $repositoryRoot ".env.server.local"
$reportDirectory = Join-Path $repositoryRoot ".logs\hdb071"

function Set-E2eEnvironmentValue {
    param([string]$Name, [string]$Value)

    $script:originalEnvironment[$Name] = [Environment]::GetEnvironmentVariable($Name, "Process")
    [Environment]::SetEnvironmentVariable($Name, $Value, "Process")
}

function Restore-E2eEnvironment {
    foreach ($entry in $script:originalEnvironment.GetEnumerator()) {
        [Environment]::SetEnvironmentVariable($entry.Key, $entry.Value, "Process")
    }
}

function Write-E2eEnvironmentFile {
    $overrides = [ordered]@{
        LLM_BASE_URL = "http://model-stub:8082/v1"
        LLM_API_KEY = "e2e-model-stub-key"
        LLM_MODEL = "deterministic-stub"
        LLM_STRUCTURED_OUTPUT_MODE = "JSON_SCHEMA"
        LLM_READ_TIMEOUT = "2s"
        QUERY_PROXY_READ_TIMEOUT = "2s"
        QUERY_DATASOURCE_QUERY_TIMEOUT = "2s"
        QUERY_P95_TARGET_MS = "5000"
        QUERY_MAXIMUM_ERROR_RATE = "0.01"
        QUERY_CONCURRENCY_TARGET = "6"
    }
    $seen = @{}
    $lines = foreach ($line in Get-Content -LiteralPath $baseEnvironmentFile -Encoding UTF8) {
        $separator = $line.IndexOf("=", [StringComparison]::Ordinal)
        $name = if ($separator -gt 0) { $line.Substring(0, $separator) } else { "" }
        if ($overrides.Contains($name)) {
            $seen[$name] = $true
            "$name=$($overrides[$name])"
        } else {
            $line
        }
    }
    foreach ($entry in $overrides.GetEnumerator()) {
        if (-not $seen.ContainsKey($entry.Key)) {
            $lines += "$($entry.Key)=$($entry.Value)"
        }
    }
    [IO.File]::WriteAllLines(
        $environmentFile, [string[]]$lines, (New-Object System.Text.UTF8Encoding($false)))
}

function Invoke-ApiJson {
    param(
        [string]$Method,
        [string]$Path,
        [string]$AccessToken,
        [object]$Body = $null,
        [string]$Origin = "http://127.0.0.1:8080"
    )

    $headers = @{}
    if ($AccessToken) {
        $headers.Authorization = "Bearer $AccessToken"
    }
    $arguments = @{
        Method = $Method
        Uri = "$Origin$Path"
        Headers = $headers
        UseBasicParsing = $true
        TimeoutSec = 20
    }
    if ($null -ne $Body) {
        $arguments.ContentType = "application/json"
        $arguments.Body = ($Body | ConvertTo-Json -Depth 16 -Compress)
    }
    $response = Invoke-WebRequest @arguments
    return [pscustomobject]@{
        StatusCode = $response.StatusCode
        Headers = $response.Headers
        Body = $response.Content | ConvertFrom-Json
    }
}

function Login-E2eUser {
    param(
        [string]$Username,
        [string]$Password,
        [string]$Origin = "http://127.0.0.1:8080"
    )

    return (Invoke-ApiJson -Method "POST" -Path "/auth/dev/login" -Origin $Origin -Body @{
        contract_version = "1.0"
        username = $Username
        password = $Password
    }).Body
}

function Wait-QueryTerminal {
    param([string]$AccessToken, [string]$QueryId)

    $deadline = (Get-Date).AddSeconds(45)
    do {
        $session = (Invoke-ApiJson -Method "GET" -Path "/api/v1/queries/$QueryId" -AccessToken $AccessToken).Body
        if ($session.state -in @("COMPLETED", "CLARIFICATION_REQUIRED", "REJECTED", "CANCELLED", "FAILED")) {
            return $session
        }
        Start-Sleep -Milliseconds 250
    } until ((Get-Date) -gt $deadline)
    throw "Query did not reach a terminal state within 45 seconds."
}

function Submit-GoldenQuestion {
    param([string]$AccessToken, [string]$Prefix)

    $submission = Invoke-ApiJson -Method "POST" -Path "/api/v1/queries" -AccessToken $AccessToken -Body @{
        contract_version = "1.0"
        idempotency_key = "$Prefix-$([guid]::NewGuid().ToString('N'))"
        conversation_id = $null
        semantic_model_version = "retail-sales-v1"
        question = "Show daily sales amount for January 2026."
    }
    return [pscustomobject]@{
        Session = Wait-QueryTerminal -AccessToken $AccessToken -QueryId $submission.Body.query_id
        RequestId = $submission.Headers["X-Request-ID"]
    }
}

$originalEnvironment = @{}
New-Item -ItemType Directory -Force -Path $reportDirectory | Out-Null

try {
    & "$PSScriptRoot\init-local-env.ps1"
    Import-DotEnvFile $serverEnvironmentFile
    Write-E2eEnvironmentFile
    Set-E2eEnvironmentValue "LLM_BASE_URL" "http://model-stub:8082/v1"
    Set-E2eEnvironmentValue "LLM_API_KEY" "e2e-model-stub-key"
    Set-E2eEnvironmentValue "LLM_MODEL" "deterministic-stub"
    Set-E2eEnvironmentValue "LLM_STRUCTURED_OUTPUT_MODE" "JSON_SCHEMA"
    Set-E2eEnvironmentValue "LLM_READ_TIMEOUT" "2s"
    Set-E2eEnvironmentValue "QUERY_PROXY_READ_TIMEOUT" "2s"
    Set-E2eEnvironmentValue "QUERY_DATASOURCE_QUERY_TIMEOUT" "2s"
    Set-E2eEnvironmentValue "QUERY_CONCURRENCY_TARGET" "6"
    Set-E2eEnvironmentValue "HUAWEIDB_API_ORIGIN" "http://api:8080"
    Set-E2eEnvironmentValue "NEXT_PUBLIC_SEMANTIC_MODEL_VERSION" "retail-sales-v1"
    Start-HuaweiDbContainerRuntimeKeepAlive -StateDirectory (Join-Path $repositoryRoot ".tools")
    if (-not $SkipBuild) {
        & "$PSScriptRoot\mvnw.ps1" -q "-pl=apps/server,apps/query-proxy" -am -DskipTests package
        if ($LASTEXITCODE -ne 0) {
            throw "Unable to package the E2E application artifacts."
        }
        corepack pnpm build:web
        if ($LASTEXITCODE -ne 0) {
            throw "Unable to package the E2E Web artifact."
        }
        @(
            @{ Context = "apps/server"; Dockerfile = "apps/server/Dockerfile.runtime"; Image = "huaweidb-api:latest" },
            @{ Context = "apps/query-proxy"; Dockerfile = "apps/query-proxy/Dockerfile.runtime"; Image = "huaweidb-query-proxy:latest" },
            @{ Context = "."; Dockerfile = "apps/web/Dockerfile"; Image = "huaweidb-web:latest" },
            @{ Context = "infra/model-stub"; Dockerfile = "infra/model-stub/Dockerfile"; Image = "huaweidb-model-stub:latest" }
        ).ForEach({
            Invoke-HuaweiDbDockerBuild -Context (Join-Path $repositoryRoot $_.Context) -Dockerfile (Join-Path $repositoryRoot $_.Dockerfile) -Image $_.Image
            if ($LASTEXITCODE -ne 0) {
                throw "Unable to build E2E runtime image $($_.Image)."
            }
        })
    }
    Invoke-HuaweiDbCompose -EnvironmentFile $environmentFile -ComposeFile $composeFiles -Arguments @(
        "up", "--no-build", "--force-recreate", "-d",
        "postgres", "redis", "mysql", "model-stub", "query-proxy", "api", "web"
    )
    if ($LASTEXITCODE -ne 0) {
        throw "Unable to start the deterministic E2E stack."
    }
    & "$PSScriptRoot\health-check.ps1" -IncludeCompose

    $webLogin = Login-E2eUser "east_sales_analyst" `
        $env:IDENTITY_EAST_ANALYST_PASSWORD "http://127.0.0.1:3000"
    if (-not $webLogin.access_token) {
        throw "Web same-origin authentication proxy did not return an access token."
    }
    $admin = Login-E2eUser "data_admin" $env:IDENTITY_DATA_ADMIN_PASSWORD
    $analyst = Login-E2eUser "east_sales_analyst" $env:IDENTITY_EAST_ANALYST_PASSWORD
    $manager = Login-E2eUser "south_region_manager" $env:IDENTITY_SOUTH_MANAGER_PASSWORD
    Invoke-ApiJson -Method "POST" -Path "/api/v1/schema/synchronize?version=retail-sales-v1" `
        -AccessToken $admin.access_token | Out-Null

    $analystQuery = Submit-GoldenQuestion -AccessToken $analyst.access_token -Prefix "e2e-analyst"
    $managerQuery = Submit-GoldenQuestion -AccessToken $manager.access_token -Prefix "e2e-manager"
    $adminQuery = Submit-GoldenQuestion -AccessToken $admin.access_token -Prefix "e2e-admin"
    @($analystQuery, $managerQuery, $adminQuery).ForEach({
        if ($_.Session.state -ne "COMPLETED") {
            throw "Golden query did not complete with the expected controlled state."
        }
    })

    $audit = Invoke-ApiJson -Method "GET" `
        -Path "/api/v1/audit/events?request_id=$($managerQuery.RequestId)&page_size=100" `
        -AccessToken $admin.access_token
    $eventTypes = @($audit.Body.events | ForEach-Object { $_.event_type })
    @("SCHEMA_RETRIEVAL", "MODEL_INVOCATION", "QUERY_IR_VALIDATION", "SQL_POLICY", "QUERY_EXECUTION", "QUERY_ORCHESTRATION").ForEach({
        if ($_ -notin $eventTypes) {
            throw "Missing correlated audit stage $_ for the completed manager query."
        }
    })

    $denied = $false
    try {
        Invoke-ApiJson -Method "GET" -Path "/api/v1/audit/events" -AccessToken $analyst.access_token | Out-Null
    } catch {
        $denied = $_.Exception.Response -and $_.Exception.Response.StatusCode.value__ -eq 403
    }
    if (-not $denied) {
        throw "The analyst unexpectedly read audit evidence."
    }

    $report = [ordered]@{
        completed_at = (Get-Date).ToUniversalTime().ToString("o")
        users = @("SALES_ANALYST", "REGION_MANAGER", "DATA_ADMIN")
        query_states = @($analystQuery.Session.state, $managerQuery.Session.state, $adminQuery.Session.state)
        correlated_event_types = $eventTypes | Sort-Object -Unique
        audit_access_denied_for_analyst = $true
    }
    $report | ConvertTo-Json -Depth 8 | Set-Content -Encoding UTF8 `
        (Join-Path $reportDirectory "e2e-report.json")
    Write-Host "HDB-071 E2E passed for three synthetic identities."
}
finally {
    Restore-E2eEnvironment
    if (-not $KeepRunning) {
        try {
            Invoke-HuaweiDbCompose -EnvironmentFile $environmentFile -ComposeFile $composeFiles -Arguments @("down", "--remove-orphans")
        } finally {
            Stop-HuaweiDbContainerRuntimeKeepAlive -StateDirectory (Join-Path $repositoryRoot ".tools")
        }
    }
}
