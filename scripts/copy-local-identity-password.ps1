param(
    [Parameter(Mandatory = $true)]
    [ValidateSet("east_sales_analyst", "south_region_manager", "data_admin")]
    [string]$User
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$repositoryRoot = Split-Path -Parent $PSScriptRoot
$serverFile = Join-Path $repositoryRoot ".env.server.local"
if (-not (Test-Path -LiteralPath $serverFile)) {
    throw "Local server environment file does not exist. Run scripts/init-local-env.ps1 first."
}

$variableByUser = @{
    "east_sales_analyst" = "IDENTITY_EAST_ANALYST_PASSWORD"
    "south_region_manager" = "IDENTITY_SOUTH_MANAGER_PASSWORD"
    "data_admin" = "IDENTITY_DATA_ADMIN_PASSWORD"
}
$variableName = $variableByUser[$User]
$prefix = "$variableName="
$matches = @(Get-Content -LiteralPath $serverFile -Encoding UTF8 |
    Where-Object { $_.StartsWith($prefix, [StringComparison]::Ordinal) })
if ($matches.Count -ne 1) {
    throw "The requested local identity password is missing or duplicated."
}

$line = $matches[0]
$password = $line.Substring($prefix.Length)
if ([string]::IsNullOrWhiteSpace($password)) {
    throw "The requested local identity password is empty."
}
Set-Clipboard -Value $password
Write-Host "Password copied to the clipboard; no secret was printed."
