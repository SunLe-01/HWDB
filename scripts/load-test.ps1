param(
    [ValidateRange(1, 200)]
    [int]$Requests = 18,
    [ValidateRange(1, 32)]
    [int]$Concurrency = 6
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

. "$PSScriptRoot\lib\DotEnv.ps1"

$repositoryRoot = Split-Path -Parent $PSScriptRoot
Import-DotEnvFile (Join-Path $repositoryRoot ".env.server.local")
$reportDirectory = Join-Path $repositoryRoot ".logs\hdb071"
New-Item -ItemType Directory -Force -Path $reportDirectory | Out-Null

function Login-LoadUser {
    param([string]$Username, [string]$Password)

    $response = Invoke-RestMethod -Method Post -Uri "http://127.0.0.1:8080/auth/dev/login" `
        -ContentType "application/json" -Body (@{
            contract_version = "1.0"; username = $Username; password = $Password
        } | ConvertTo-Json -Compress)
    return $response.access_token
}

function Start-LoadJob {
    param([int]$Index, [string]$AccessToken)

    Start-Job -ScriptBlock {
        param($RequestIndex, $Token)
        $stopwatch = [Diagnostics.Stopwatch]::StartNew()
        try {
            $body = @{
                contract_version = "1.0"
                idempotency_key = "load-$RequestIndex-$([guid]::NewGuid().ToString('N'))"
                conversation_id = $null
                semantic_model_version = "retail-sales-v1"
                question = "Show daily sales amount for January 2026."
            } | ConvertTo-Json -Compress
            $submission = Invoke-RestMethod -Method Post -Uri "http://127.0.0.1:8080/api/v1/queries" `
                -Headers @{ Authorization = "Bearer $Token" } -ContentType "application/json" -Body $body
            $deadline = (Get-Date).AddSeconds(45)
            do {
                $session = Invoke-RestMethod -Method Get `
                    -Uri "http://127.0.0.1:8080/api/v1/queries/$($submission.query_id)" `
                    -Headers @{ Authorization = "Bearer $Token" }
                if ($session.state -in @("COMPLETED", "CLARIFICATION_REQUIRED", "REJECTED", "CANCELLED", "FAILED")) {
                    break
                }
                Start-Sleep -Milliseconds 250
            } until ((Get-Date) -gt $deadline)
            [pscustomobject]@{
                success = $session.state -eq "COMPLETED"
                state = $session.state
                duration_ms = $stopwatch.ElapsedMilliseconds
            }
        } catch {
            [pscustomobject]@{ success = $false; state = "TRANSPORT_FAILURE"; duration_ms = $stopwatch.ElapsedMilliseconds }
        }
    } -ArgumentList $Index, $AccessToken
}

$tokens = @(
    Login-LoadUser "east_sales_analyst" $env:IDENTITY_EAST_ANALYST_PASSWORD
    Login-LoadUser "south_region_manager" $env:IDENTITY_SOUTH_MANAGER_PASSWORD
    Login-LoadUser "data_admin" $env:IDENTITY_DATA_ADMIN_PASSWORD
)
$jobs = @()
$results = @()
for ($index = 0; $index -lt $Requests; $index++) {
    $jobs += Start-LoadJob -Index $index -AccessToken $tokens[$index % $tokens.Count]
    if ($jobs.Count -ge $Concurrency -or $index -eq ($Requests - 1)) {
        $jobs | Wait-Job | Out-Null
        $results += $jobs | Receive-Job
        $jobs | Remove-Job
        $jobs = @()
    }
}

$durations = @($results | ForEach-Object { [long]$_.duration_ms } | Sort-Object)
$p95Index = [Math]::Max(0, [Math]::Ceiling($durations.Count * 0.95) - 1)
$p95 = $durations[$p95Index]
$failures = @($results | Where-Object { -not $_.success }).Count
$errorRate = if ($results.Count -eq 0) { 1.0 } else { $failures / $results.Count }
$targetP95 = if ($env:QUERY_P95_TARGET_MS) { [long]$env:QUERY_P95_TARGET_MS } else { 5000 }
$targetErrorRate = if ($env:QUERY_MAXIMUM_ERROR_RATE) {
    [decimal]$env:QUERY_MAXIMUM_ERROR_RATE
} else {
    [decimal]"0.01"
}
$report = [ordered]@{
    completed_at = (Get-Date).ToUniversalTime().ToString("o")
    requests = $Requests
    concurrency = $Concurrency
    completed = $results.Count
    failures = $failures
    error_rate = $errorRate
    p95_ms = $p95
    p95_target_ms = $targetP95
    maximum_error_rate = $targetErrorRate
    states = @($results | Group-Object state | ForEach-Object { @{ state = $_.Name; count = $_.Count } })
}
$report | ConvertTo-Json -Depth 8 | Set-Content -Encoding UTF8 (Join-Path $reportDirectory "load-report.json")
if ($p95 -gt $targetP95 -or $errorRate -gt $targetErrorRate) {
    throw "Load baseline exceeded the declared P95 or error-rate threshold."
}
Write-Host "HDB-071 load baseline passed: P95=$p95 ms, error_rate=$errorRate."
