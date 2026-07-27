Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

& "$PSScriptRoot\mvnw.ps1" -q -Pdependency-audit -DskipTests verify
corepack pnpm audit --audit-level high
