Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

& "$PSScriptRoot\verify.ps1"
& "$PSScriptRoot\dependency-audit.ps1"
