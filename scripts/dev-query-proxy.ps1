Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

. "$PSScriptRoot\lib\DotEnv.ps1"
Import-DotEnvFile (Join-Path (Split-Path -Parent $PSScriptRoot) ".env.query-proxy.local")
& "$PSScriptRoot\mvnw.ps1" -q -pl apps/query-proxy spring-boot:run
