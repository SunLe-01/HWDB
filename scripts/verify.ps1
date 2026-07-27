Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

& "$PSScriptRoot\scan-secrets.ps1" -AllFiles
& "$PSScriptRoot\mvnw.ps1" -q verify
corepack pnpm format:check
corepack pnpm lint:web
corepack pnpm typecheck:web
corepack pnpm build:web
