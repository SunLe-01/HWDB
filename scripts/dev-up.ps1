Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

. "$PSScriptRoot\lib\ContainerRuntime.ps1"
$repositoryRoot = Split-Path -Parent $PSScriptRoot
$composeFile = Join-Path $repositoryRoot "infra\compose\compose.yml"
$environmentFile = Join-Path $repositoryRoot ".env.compose.local"

& "$PSScriptRoot\init-local-env.ps1"
Start-HuaweiDbContainerRuntimeKeepAlive -StateDirectory (Join-Path $repositoryRoot ".tools")
Invoke-HuaweiDbCompose -EnvironmentFile $environmentFile -ComposeFile $composeFile `
    -Arguments @("up", "-d", "postgres", "redis")
if ($LASTEXITCODE -ne 0) {
    throw "Unable to start PostgreSQL and Redis."
}

$deadline = (Get-Date).AddMinutes(2)
do {
    Invoke-HuaweiDbCompose -EnvironmentFile $environmentFile -ComposeFile $composeFile `
        -Arguments @("exec", "-T", "postgres", "pg_isready", "-U", "postgres", `
            "-d", "huaweidb_metadata") *> $null
    $postgresReady = $LASTEXITCODE -eq 0
    if (-not $postgresReady) {
        Start-Sleep -Seconds 2
    }
} until ($postgresReady -or (Get-Date) -gt $deadline)
if (-not $postgresReady) {
    throw "PostgreSQL did not become ready within two minutes."
}

& "$PSScriptRoot\db-migrate.ps1"
Invoke-HuaweiDbCompose -EnvironmentFile $environmentFile -ComposeFile $composeFile `
    -Arguments @("up", "--build", "-d", "api", "web")
if ($LASTEXITCODE -ne 0) {
    throw "Unable to start the API and Web containers."
}
& "$PSScriptRoot\health-check.ps1" -IncludeCompose
