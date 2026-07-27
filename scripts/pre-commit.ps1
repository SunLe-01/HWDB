Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

& "$PSScriptRoot\scan-secrets.ps1"
& "$PSScriptRoot\mvnw.ps1" -q -pl apps/server -am spotless:check checkstyle:check
corepack pnpm format:check
corepack pnpm lint:web
corepack pnpm typecheck:web
