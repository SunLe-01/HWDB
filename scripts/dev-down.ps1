param(
    [switch]$RemoveVolumes
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

. "$PSScriptRoot\lib\ContainerRuntime.ps1"
$repositoryRoot = Split-Path -Parent $PSScriptRoot
$composeFile = Join-Path $repositoryRoot "infra\compose\compose.yml"
$environmentFile = Join-Path $repositoryRoot ".env.compose.local"
if (-not (Test-Path -LiteralPath $environmentFile)) {
    throw "Local Compose environment file does not exist."
}

$arguments = @("down")
if ($RemoveVolumes) {
    $arguments += "--volumes"
}
Invoke-HuaweiDbCompose -EnvironmentFile $environmentFile -ComposeFile $composeFile `
    -Arguments $arguments
if ($LASTEXITCODE -ne 0) {
    throw "Unable to stop the local Compose project."
}
Stop-HuaweiDbContainerRuntimeKeepAlive -StateDirectory (Join-Path $repositoryRoot ".tools")
