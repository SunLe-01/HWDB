Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"
. "$PSScriptRoot\lib\Process.ps1"

& "$PSScriptRoot\scan-secrets.ps1" -AllFiles
& "$PSScriptRoot\mvnw.ps1" -q verify
Assert-LastExitCode "Maven verification"
corepack pnpm format:check
Assert-LastExitCode "Frontend format check"
corepack pnpm lint:web
Assert-LastExitCode "Frontend lint"
corepack pnpm typecheck:web
Assert-LastExitCode "Frontend typecheck"
corepack pnpm build:web
Assert-LastExitCode "Frontend production build"
