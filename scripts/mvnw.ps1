Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$repositoryRoot = Split-Path -Parent $PSScriptRoot
$localJdkRoot = Join-Path $repositoryRoot ".tools\jdk-21"
$localJdk = Get-ChildItem -LiteralPath $localJdkRoot -Directory -ErrorAction SilentlyContinue |
    Where-Object { Test-Path (Join-Path $_.FullName "bin\java.exe") } |
    Sort-Object Name -Descending |
    Select-Object -First 1

if ($null -ne $localJdk) {
    $env:JAVA_HOME = $localJdk.FullName
    $env:Path = "$(Join-Path $env:JAVA_HOME 'bin');$env:Path"
}

if (-not $env:JAVA_HOME) {
    throw "JDK 21 is required. Set JAVA_HOME or install it under .tools/jdk-21."
}

$javaExecutable = Join-Path $env:JAVA_HOME "bin\java.exe"
if (-not (Test-Path -LiteralPath $javaExecutable)) {
    throw "JAVA_HOME does not contain bin/java.exe: $env:JAVA_HOME"
}

$javaVersion = & $javaExecutable --version | Select-Object -First 1
if ($javaVersion -notmatch '\b21\.') {
    throw "HuaweiDB requires JDK 21, found: $javaVersion"
}

Push-Location $repositoryRoot
try {
    & (Join-Path $repositoryRoot "mvnw.cmd") @args
    if ($LASTEXITCODE -ne 0) {
        exit $LASTEXITCODE
    }
}
finally {
    Pop-Location
}
