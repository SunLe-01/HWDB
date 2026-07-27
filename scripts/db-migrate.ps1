Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

. "$PSScriptRoot\lib\DotEnv.ps1"
$repositoryRoot = Split-Path -Parent $PSScriptRoot
Import-DotEnvFile (Join-Path $repositoryRoot ".env.server.local")

& "$PSScriptRoot\mvnw.ps1" -q -N -DskipTests install
if ($LASTEXITCODE -ne 0) {
    throw "Unable to install the HuaweiDB parent POM for Flyway dependency resolution."
}
& "$PSScriptRoot\mvnw.ps1" -q -pl libs/config-security -DskipTests install
if ($LASTEXITCODE -ne 0) {
    throw "Unable to install the config-security module for Flyway dependency resolution."
}
& "$PSScriptRoot\mvnw.ps1" -q -pl contracts/java -DskipTests install
if ($LASTEXITCODE -ne 0) {
    throw "Unable to install the shared-contracts module for Flyway dependency resolution."
}

function Invoke-FlywayMigration {
    param(
        [string]$Url,
        [string]$Username,
        [string]$Password,
        [string]$Location,
        [string]$Schema
    )

    $env:FLYWAY_URL = $Url
    $env:FLYWAY_USER = $Username
    $env:FLYWAY_PASSWORD = $Password
    $env:FLYWAY_LOCATIONS = "filesystem:$Location"
    $env:FLYWAY_SCHEMAS = $Schema
    $env:FLYWAY_CREATE_SCHEMAS = "true"
    try {
        & "$PSScriptRoot\mvnw.ps1" -q -pl apps/server flyway:migrate
        if ($LASTEXITCODE -ne 0) {
            throw "Flyway migration failed for schema $Schema"
        }
    }
    finally {
        Remove-Item Env:FLYWAY_URL,Env:FLYWAY_USER,Env:FLYWAY_PASSWORD,Env:FLYWAY_LOCATIONS,
            Env:FLYWAY_SCHEMAS,Env:FLYWAY_CREATE_SCHEMAS -ErrorAction SilentlyContinue
    }
}

$migrationRoot = Join-Path $repositoryRoot "apps\server\src\main\resources\db\migration"
Invoke-FlywayMigration $env:DATABASE_URL $env:DATABASE_USERNAME $env:DATABASE_PASSWORD `
    (Join-Path $migrationRoot "metadata") "metadata"
Invoke-FlywayMigration $env:AUDIT_DATABASE_URL $env:AUDIT_DATABASE_USERNAME `
    $env:AUDIT_DATABASE_PASSWORD (Join-Path $migrationRoot "audit") "audit"
Write-Host "Metadata and audit migrations completed."
