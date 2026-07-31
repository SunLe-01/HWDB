Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

. "$PSScriptRoot\lib\ContainerRuntime.ps1"
. "$PSScriptRoot\lib\DotEnv.ps1"

$repositoryRoot = Split-Path -Parent $PSScriptRoot
$composeFile = Join-Path $repositoryRoot "infra\compose\compose.yml"
$e2eComposeFile = Join-Path $repositoryRoot "infra\compose\compose.e2e.yml"
$composeFiles = @($composeFile, $e2eComposeFile)
$environmentFile = Join-Path $repositoryRoot ".env.e2e.local"
$serverEnvironmentFile = Join-Path $repositoryRoot ".env.server.local"
$reportDirectory = Join-Path $repositoryRoot ".logs\hdb071"
$originalEnvironment = @{}

function Set-DrillEnvironmentValue {
    param([string]$Name, [AllowNull()][string]$Value)

    if (-not $script:originalEnvironment.ContainsKey($Name)) {
        $script:originalEnvironment[$Name] = [Environment]::GetEnvironmentVariable($Name, "Process")
    }
    [Environment]::SetEnvironmentVariable($Name, $Value, "Process")
}

function Restore-DrillEnvironment {
    foreach ($entry in $script:originalEnvironment.GetEnumerator()) {
        [Environment]::SetEnvironmentVariable($entry.Key, $entry.Value, "Process")
    }
}

function Set-DrillComposeEnvironmentValue {
    param([string]$Name, [string]$Value)

    $prefix = "$Name="
    $found = $false
    $lines = foreach ($line in Get-Content -LiteralPath $environmentFile -Encoding UTF8) {
        if ($line.StartsWith($prefix, [StringComparison]::Ordinal)) {
            $found = $true
            "$prefix$Value"
        } else {
            $line
        }
    }
    if (-not $found) {
        $lines += "$prefix$Value"
    }
    [IO.File]::WriteAllLines(
        $environmentFile, [string[]]$lines, (New-Object System.Text.UTF8Encoding($false)))
}

function Invoke-Compose {
    param([string[]]$Arguments)

    Invoke-HuaweiDbCompose -EnvironmentFile $environmentFile -ComposeFile $composeFiles -Arguments $Arguments
    if ($LASTEXITCODE -ne 0) {
        throw "Compose operation failed."
    }
}

function Invoke-Api {
    param([string]$Method, [string]$Path, [string]$Token, [object]$Body = $null)

    $parameters = @{
        Method = $Method
        Uri = "http://127.0.0.1:8080$Path"
        Headers = @{ Authorization = "Bearer $Token" }
        ContentType = "application/json"
        TimeoutSec = 20
    }
    if ($null -ne $Body) {
        $parameters.Body = $Body | ConvertTo-Json -Depth 12 -Compress
    }
    return Invoke-RestMethod @parameters
}

function Login-DrillUser {
    param([string]$Username, [string]$Password)

    return (Invoke-RestMethod -Method Post -Uri "http://127.0.0.1:8080/auth/dev/login" `
        -ContentType "application/json" -Body (@{
            contract_version = "1.0"; username = $Username; password = $Password
        } | ConvertTo-Json -Compress)).access_token
}

function Submit-AndWait {
    param([string]$Token, [string]$Prefix)

    $submitted = Invoke-Api -Method "POST" -Path "/api/v1/queries" -Token $Token -Body @{
        contract_version = "1.0"
        idempotency_key = "$Prefix-$([guid]::NewGuid().ToString('N'))"
        conversation_id = $null
        semantic_model_version = "retail-sales-v1"
        question = "Show daily sales amount for January 2026."
    }
    $deadline = (Get-Date).AddSeconds(45)
    do {
        $session = Invoke-Api -Method "GET" -Path "/api/v1/queries/$($submitted.query_id)" -Token $Token
        if ($session.state -in @("COMPLETED", "CLARIFICATION_REQUIRED", "REJECTED", "CANCELLED", "FAILED")) {
            return $session
        }
        Start-Sleep -Milliseconds 250
    } until ((Get-Date) -gt $deadline)
    throw "Fault-drill query did not reach a terminal state."
}

function Set-ModelStubMode {
    param([string]$Mode)

    Invoke-Compose -Arguments @(
        "exec", "-T", "model-stub", "node", "/app/control.mjs", $Mode
    )
}

New-Item -ItemType Directory -Force -Path $reportDirectory | Out-Null
$report = [ordered]@{}
$originalComposeAuditUrl = $null
try {
    @(
        "AUDIT_DATABASE_URL",
        "LLM_BASE_URL",
        "LLM_API_KEY",
        "LLM_MODEL",
        "LLM_READ_TIMEOUT",
        "QUERY_DATASOURCE_QUERY_TIMEOUT"
    ).ForEach({
        $script:originalEnvironment[$_] = [Environment]::GetEnvironmentVariable($_, "Process")
    })
    & "$PSScriptRoot\e2e.ps1" -KeepRunning -SkipBuild
    Import-DotEnvFile $serverEnvironmentFile
    Set-DrillEnvironmentValue "LLM_BASE_URL" "http://model-stub:8082/v1"
    Set-DrillEnvironmentValue "LLM_API_KEY" "fault-drill-model-stub-key"
    Set-DrillEnvironmentValue "LLM_MODEL" "deterministic-stub"
    Set-DrillEnvironmentValue "LLM_READ_TIMEOUT" "2s"
    Set-DrillEnvironmentValue "QUERY_DATASOURCE_QUERY_TIMEOUT" "2s"
    $auditPrefix = "AUDIT_DATABASE_URL="
    $auditEntry = @(Get-Content -LiteralPath $environmentFile -Encoding UTF8 | Where-Object {
        $_.StartsWith($auditPrefix, [StringComparison]::Ordinal)
    })
    if ($auditEntry.Count -gt 1) {
        throw "E2E environment contains duplicate audit database URLs."
    }
    $originalComposeAuditUrl = if ($auditEntry.Count -eq 1) {
        $auditEntry[0].Substring($auditPrefix.Length)
    } else {
        "jdbc:postgresql://postgres:5432/huaweidb_audit"
    }
    $manager = Login-DrillUser "south_region_manager" $env:IDENTITY_SOUTH_MANAGER_PASSWORD
    $analyst = Login-DrillUser "east_sales_analyst" $env:IDENTITY_EAST_ANALYST_PASSWORD

    Set-ModelStubMode "timeout"
    $modelTimeout = Submit-AndWait -Token $manager -Prefix "fault-model-timeout"
    if ($modelTimeout.state -ne "FAILED" -or $modelTimeout.failure.error_code -ne "MODEL_ERROR") {
        throw "Model timeout did not fail closed."
    }
    $report.model_timeout = $modelTimeout.state
    Set-ModelStubMode "normal"

    Invoke-Compose -Arguments @(
        "exec", "-d", "mysql", "sh", "/opt/huaweidb/fault-lock.sh", "5"
    )
    Start-Sleep -Seconds 1
    $slowQuery = Submit-AndWait -Token $manager -Prefix "fault-slow-query"
    if ($slowQuery.state -ne "FAILED" -or $slowQuery.failure.error_code -ne "QUERY_TIMEOUT") {
        throw "Slow query did not propagate the controlled timeout."
    }
    $report.slow_query = $slowQuery.state

    $policyDenied = $false
    try {
        Invoke-Api -Method "GET" -Path "/api/v1/audit/events" -Token $analyst | Out-Null
    } catch {
        $policyDenied = $_.Exception.Response -and $_.Exception.Response.StatusCode.value__ -eq 403
    }
    if (-not $policyDenied) {
        throw "Policy denial drill unexpectedly returned audit evidence."
    }
    $report.policy_denied = $true

    Invoke-Compose -Arguments @("stop", "redis")
    $redisPolicyDenied = $false
    try {
        Invoke-Api -Method "GET" -Path "/api/v1/audit/events" -Token $analyst | Out-Null
    } catch {
        $redisPolicyDenied =
            $_.Exception.Response -and $_.Exception.Response.StatusCode.value__ -eq 403
    }
    if (-not $redisPolicyDenied) {
        throw "Redis fault changed the authorization denial result."
    }
    Invoke-Compose -Arguments @("up", "-d", "redis")
    $report.redis_outage = "NO_AUTHORIZATION_BYPASS"

    Set-DrillEnvironmentValue "AUDIT_DATABASE_URL" "jdbc:postgresql://127.0.0.1:1/huaweidb_audit"
    Set-DrillComposeEnvironmentValue "AUDIT_DATABASE_URL" "jdbc:postgresql://127.0.0.1:1/huaweidb_audit"
    Invoke-Compose -Arguments @("up", "-d", "--force-recreate", "api")
    Start-Sleep -Seconds 5
    $auditUnavailable = $false
    try {
        Invoke-WebRequest -UseBasicParsing -Uri "http://127.0.0.1:8080/actuator/health" -TimeoutSec 5 | Out-Null
    } catch {
        $auditUnavailable = $true
    }
    if (-not $auditUnavailable) {
        throw "API unexpectedly started while its audit database was unavailable."
    }
    $report.audit_unavailable = "STARTUP_FAIL_CLOSED"
}
finally {
    try {
        Set-ModelStubMode "normal"
    } catch {
        # The API/Compose recovery below remains more important than stub cleanup diagnostics.
    }
    Set-DrillEnvironmentValue "AUDIT_DATABASE_URL" $script:originalEnvironment["AUDIT_DATABASE_URL"]
    if ($null -ne $originalComposeAuditUrl) {
        Set-DrillComposeEnvironmentValue "AUDIT_DATABASE_URL" $originalComposeAuditUrl
    }
    try {
        Invoke-Compose -Arguments @("up", "-d", "--force-recreate", "redis", "api")
        & "$PSScriptRoot\health-check.ps1" -IncludeCompose
        $recoveredManager =
            Login-DrillUser "south_region_manager" $env:IDENTITY_SOUTH_MANAGER_PASSWORD
        $recoveredQuery =
            Submit-AndWait -Token $recoveredManager -Prefix "fault-recovery"
        if ($recoveredQuery.state -ne "COMPLETED") {
            throw "Recovered API did not complete a controlled query."
        }
        $recoveredAdmin = Login-DrillUser "data_admin" $env:IDENTITY_DATA_ADMIN_PASSWORD
        $recoveryAudit =
            Invoke-Api -Method "GET" -Path "/api/v1/audit/events?page_size=100" `
                -Token $recoveredAdmin
        $recoveryEvents = @($recoveryAudit.events | Where-Object {
            $_.resource_id -eq $recoveredQuery.query_id
        })
        if ($recoveryEvents.Count -eq 0) {
            throw "Recovered query did not produce continuous audit evidence."
        }
        $report.recovery = "QUERY_AND_AUDIT_VERIFIED"
    } finally {
        $report.completed_at = (Get-Date).ToUniversalTime().ToString("o")
        $report | ConvertTo-Json -Depth 8 | Set-Content -Encoding UTF8 `
            (Join-Path $reportDirectory "fault-drill-report.json")
    }
    Restore-DrillEnvironment
}

Write-Host "HDB-071 fault drill passed with controlled recovery."
