Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"
. "$PSScriptRoot\lib\Process.ps1"

$tests = "*SecurityRegressionTests,*SecurityRegressionFixtureIntegrityTests"
& "$PSScriptRoot\mvnw.ps1" -B "-Dtest=$tests" "-Dsurefire.failIfNoSpecifiedTests=false" test
Assert-LastExitCode "Deterministic security regression"
