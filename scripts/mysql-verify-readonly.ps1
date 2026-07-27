Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

. "$PSScriptRoot\lib\DotEnv.ps1"
. "$PSScriptRoot\lib\MySql.ps1"
$repositoryRoot = Split-Path -Parent $PSScriptRoot
Import-DotEnvFile (Join-Path $repositoryRoot ".env.query-proxy.local")

$mysql = Get-MySqlExecutable
$database = "dbgpt_retail_analytics"
$hostName = "127.0.0.1"
$port = 3306
$username = $env:QUERY_DATASOURCE_USERNAME
$password = $env:QUERY_DATASOURCE_PASSWORD

$selectResult = Invoke-MySqlStatement $mysql $hostName $port $username $password `
    "SELECT COUNT(*) FROM sales_orders;" $database
if ($selectResult.ExitCode -ne 0 -or $selectResult.Output -notmatch '^\d+$') {
    throw "The Query Proxy account cannot read its authorized analytical tables."
}

$grantsResult = Invoke-MySqlStatement $mysql $hostName $port $username $password `
    "SHOW GRANTS FOR CURRENT_USER();"
if ($grantsResult.ExitCode -ne 0) {
    throw "Unable to inspect grants for the Query Proxy account."
}
[array]$unexpectedGrant = @(
    @($grantsResult.Output -split "`r?`n") | Where-Object {
        $_ -notmatch '^GRANT USAGE ON \*\.\* TO ' -and
        $_ -notmatch '^GRANT SELECT ON `dbgpt_retail_analytics`\.`[a-z0-9_]+` TO '
    }
)
if ($unexpectedGrant.Count -gt 0 -or $grantsResult.Output -match 'GRANT OPTION') {
    throw "The Query Proxy account has privileges outside the approved SELECT manifest."
}

$deniedStatements = @(
    "INSERT INTO regions SELECT * FROM regions WHERE 1 = 0;",
    "UPDATE regions SET region_id = region_id WHERE 1 = 0;",
    "DELETE FROM regions WHERE 1 = 0;",
    "CREATE TEMPORARY TABLE huaweidb_permission_probe (id INTEGER);",
    "GRANT SELECT ON dbgpt_retail_analytics.regions TO 'huaweidb_query_ro'@'127.0.0.1';"
)
foreach ($statement in $deniedStatements) {
    $result = Invoke-MySqlStatement $mysql $hostName $port $username $password $statement $database
    if ($result.ExitCode -eq 0) {
        throw "A forbidden MySQL statement unexpectedly succeeded."
    }
}

Write-Host "Read-only verification passed: SELECT allowed; DDL, DML, and GRANT denied."
