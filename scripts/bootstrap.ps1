Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

& "$PSScriptRoot\mvnw.ps1" -q -pl apps/server -am test
corepack pnpm install --frozen-lockfile
git config core.hooksPath .githooks

Write-Host "HuaweiDB baseline dependencies installed and Git hooks enabled."
