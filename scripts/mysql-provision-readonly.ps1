param(
    [string]$AdminUser = "root",
    [string]$AdminHost = "127.0.0.1",
    [int]$Port = 3306
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

. "$PSScriptRoot\lib\DotEnv.ps1"
. "$PSScriptRoot\lib\MySql.ps1"
$repositoryRoot = Split-Path -Parent $PSScriptRoot
$queryEnvironmentFile = Join-Path $repositoryRoot ".env.query-proxy.local"
if (-not (Test-Path -LiteralPath $queryEnvironmentFile)) {
    & "$PSScriptRoot\init-local-env.ps1"
}
Import-DotEnvFile $queryEnvironmentFile

$adminPassword = $env:MYSQL_ADMIN_PASSWORD
if (-not $adminPassword) {
    $securePassword = Read-Host "MySQL administrator password" -AsSecureString
    $pointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($securePassword)
    try {
        $adminPassword = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer)
    }
    finally {
        [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer)
    }
}
if (-not $adminPassword) {
    throw "MySQL administrator password is required."
}

$mysql = Get-MySqlExecutable
$database = "dbgpt_retail_analytics"
$readonlyUser = "huaweidb_query_ro"
$readonlyHost = "127.0.0.1"
$readonlyPassword = $env:QUERY_DATASOURCE_PASSWORD
if ($readonlyPassword -notmatch '^[A-Za-z0-9_-]{32,}$') {
    throw "Generated Query Proxy password does not meet the local password policy."
}

$objectFile = Join-Path $repositoryRoot "infra\mysql\authorized-objects.txt"
$objects = @(Get-Content -LiteralPath $objectFile | Where-Object { $_ -and -not $_.StartsWith("#") })
if ($objects.Count -eq 0 -or $objects.Where({ $_ -notmatch '^[a-z][a-z0-9_]*$' }).Count -gt 0) {
    throw "The MySQL authorized object manifest is empty or invalid."
}

$existingResult = Invoke-MySqlStatement $mysql $AdminHost $Port $AdminUser $adminPassword `
    "SELECT TABLE_NAME FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = '$database';"
if ($existingResult.ExitCode -ne 0) {
    throw "Unable to inspect the analytical database: $($existingResult.Error)"
}
$existingObjects = @($existingResult.Output -split "`r?`n")
$missingObjects = @($objects | Where-Object { $_ -notin $existingObjects })
if ($missingObjects.Count -gt 0) {
    throw "Authorized MySQL objects are missing: $($missingObjects -join ', ')"
}

$statements = New-Object System.Collections.Generic.List[string]
$statements.Add("DROP USER IF EXISTS '$readonlyUser'@'$readonlyHost';")
$statements.Add("CREATE USER '$readonlyUser'@'$readonlyHost' IDENTIFIED BY '$readonlyPassword';")
foreach ($object in $objects) {
    $statements.Add("GRANT SELECT ON ``$database``.``$object`` TO '$readonlyUser'@'$readonlyHost';")
}
$statements.Add("ALTER USER '$readonlyUser'@'$readonlyHost' WITH MAX_USER_CONNECTIONS 8;")
$statements.Add("SHOW GRANTS FOR '$readonlyUser'@'$readonlyHost';")

$provisionResult = Invoke-MySqlStatement $mysql $AdminHost $Port $AdminUser $adminPassword `
    ($statements -join "`n")
if ($provisionResult.ExitCode -ne 0) {
    $safeError = $provisionResult.Error.Replace($readonlyPassword, "[REDACTED]")
    throw "Unable to provision the read-only account: $safeError"
}

Remove-Item Env:MYSQL_ADMIN_PASSWORD -ErrorAction SilentlyContinue
Write-Host "Provisioned the Query Proxy account with SELECT on $($objects.Count) declared objects."
& "$PSScriptRoot\mysql-verify-readonly.ps1"
