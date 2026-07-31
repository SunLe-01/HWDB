Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

. "$PSScriptRoot\lib\ContainerRuntime.ps1"

$repositoryRoot = Split-Path -Parent $PSScriptRoot
$sqlPath = Join-Path $repositoryRoot "infra\mysql\seed\large-retail-dataset.sql"
if (-not (Test-Path -LiteralPath $sqlPath)) {
    throw "Large retail seed SQL does not exist: $sqlPath"
}

$runtime = Get-ContainerRuntime
$containerFilter = "label=com.docker.compose.service=mysql"

function Invoke-RuntimeDocker {
    param(
        [Parameter(Mandatory = $true)]
        [string[]]$Arguments
    )

    if ($runtime.Mode -eq "native") {
        & docker @Arguments
    }
    else {
        & wsl -d $runtime.Distribution -u root -- docker @Arguments
    }
    if ($LASTEXITCODE -ne 0) {
        throw "Docker command failed with exit code $LASTEXITCODE."
    }
}

if ($runtime.Mode -eq "native") {
    $containerOutput = & docker ps --filter $containerFilter --format "{{.ID}}"
}
else {
    $containerOutput = & wsl -d $runtime.Distribution -u root -- docker ps --filter $containerFilter --format "{{.ID}}"
}
if ($LASTEXITCODE -ne 0) {
    throw "Unable to discover the running MySQL container."
}

$containerIds = @(
    $containerOutput |
        ForEach-Object { $_.Trim() } |
        Where-Object { $_ -match '^[0-9a-f]{12,64}$' }
)
if ($containerIds.Count -ne 1) {
    throw "Expected one running Compose MySQL container, found $($containerIds.Count)."
}
$containerId = $containerIds[0]
$containerSqlPath = "/tmp/huaweidb-large-retail-dataset.sql"
$containerCopyTarget = $containerId + ":" + $containerSqlPath

if ($runtime.Mode -eq "native") {
    Invoke-RuntimeDocker @("cp", $sqlPath, $containerCopyTarget)
}
else {
    $wslSqlPath = Convert-ToWslPath $sqlPath
    Invoke-RuntimeDocker @("cp", $wslSqlPath, $containerCopyTarget)
}

$mysqlCommand = 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql --default-character-set=utf8mb4 -uroot dbgpt_retail_analytics < ' + $containerSqlPath
$encodedCommand = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($mysqlCommand))

Write-Host "Loading the idempotent large retail dataset. This can take several minutes."
$stopwatch = [Diagnostics.Stopwatch]::StartNew()
Invoke-RuntimeDocker @("exec", $containerId, "sh", "-c", "echo $encodedCommand | base64 -d | sh")
$stopwatch.Stop()

$verificationCommand = 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -N -B -uroot dbgpt_retail_analytics -e "SELECT COUNT(*) AS orders, (SELECT COUNT(*) FROM sales_order_items) AS items, (SELECT COUNT(*) FROM customers) AS customers, (SELECT COUNT(*) FROM products) AS products, MIN(ordered_at) AS first_order_at, MAX(ordered_at) AS last_order_at FROM sales_orders;"'
$encodedVerification = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($verificationCommand))

Write-Host "Seed completed in $([Math]::Round($stopwatch.Elapsed.TotalSeconds, 1)) seconds."
Write-Host "orders items customers products first_order_at last_order_at"
Invoke-RuntimeDocker @("exec", $containerId, "sh", "-c", "echo $encodedVerification | base64 -d | sh")
