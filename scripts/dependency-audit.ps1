Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"
. "$PSScriptRoot\lib\Process.ps1"

& "$PSScriptRoot\mvnw.ps1" -q -Pdependency-audit -DskipTests verify
Assert-LastExitCode "Maven dependency audit"
corepack pnpm audit --audit-level high
Assert-LastExitCode "pnpm dependency audit"
