Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"
. "$PSScriptRoot\lib\Process.ps1"

& "$PSScriptRoot\scan-secrets.ps1"
& "$PSScriptRoot\mvnw.ps1" -q -pl apps/server -am spotless:check checkstyle:check
Assert-LastExitCode "Maven pre-commit checks"
corepack pnpm contracts:check
Assert-LastExitCode "Generated contract check"
corepack pnpm typecheck:contracts
Assert-LastExitCode "Contract TypeScript check"
corepack pnpm format:check
Assert-LastExitCode "Frontend format check"
corepack pnpm lint:web
Assert-LastExitCode "Frontend lint"
corepack pnpm typecheck:web
Assert-LastExitCode "Frontend typecheck"
