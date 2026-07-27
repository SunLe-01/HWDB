Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

& "$PSScriptRoot\mvnw.ps1" -q -pl apps/server spring-boot:run
