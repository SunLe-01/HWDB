param(
    [switch]$IncludeCompose,
    [switch]$IncludeQueryProxy
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

function Wait-HttpOk {
    param([string]$Name, [string]$Uri)

    $deadline = (Get-Date).AddMinutes(2)
    do {
        try {
            $response = Invoke-WebRequest -UseBasicParsing -Uri $Uri -TimeoutSec 3
            if ($response.StatusCode -eq 200) {
                Write-Host "$Name is healthy."
                return
            }
        }
        catch {
            Start-Sleep -Seconds 2
        }
    } until ((Get-Date) -gt $deadline)
    throw "$Name did not become healthy within two minutes."
}

Wait-HttpOk "HuaweiDB API" "http://127.0.0.1:8080/actuator/health"
Wait-HttpOk "HuaweiDB Web" "http://127.0.0.1:3000"
if ($IncludeQueryProxy) {
    Wait-HttpOk "HuaweiDB Query Proxy" "http://127.0.0.1:8081/actuator/health"
}
if ($IncludeCompose) {
    Write-Host "Compose services are reachable through their health endpoints."
}
