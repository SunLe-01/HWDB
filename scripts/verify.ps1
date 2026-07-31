Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"
. "$PSScriptRoot\lib\Process.ps1"

& "$PSScriptRoot\scan-secrets.ps1" -AllFiles
& "$PSScriptRoot\mvnw.ps1" -q verify
Assert-LastExitCode "Maven verification"
corepack pnpm contracts:check
Assert-LastExitCode "Generated contract check"
corepack pnpm typecheck:contracts
Assert-LastExitCode "Contract TypeScript check"
corepack pnpm format:check
Assert-LastExitCode "Frontend format check"
corepack pnpm lint:web
Assert-LastExitCode "Frontend lint"
corepack pnpm test:web
Assert-LastExitCode "Frontend tests"
corepack pnpm typecheck:web
Assert-LastExitCode "Frontend typecheck"
corepack pnpm build:web
Assert-LastExitCode "Frontend production build"
