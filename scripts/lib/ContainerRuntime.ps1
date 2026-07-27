function Convert-ToWslPath {
    param(
        [Parameter(Mandatory = $true)]
        [string]$Path
    )

    $absolutePath = [IO.Path]::GetFullPath($Path)
    if ($absolutePath -notmatch '^([A-Za-z]):\\(.*)$') {
        throw "Only local drive paths can be passed to the WSL container runtime."
    }
    $drive = $Matches[1].ToLowerInvariant()
    $relative = $Matches[2].Replace("\", "/")
    return "/mnt/$drive/$relative"
}

function Get-ContainerRuntime {
    $nativeDocker = Get-Command docker -ErrorAction SilentlyContinue
    if ($null -ne $nativeDocker) {
        & docker version *> $null
        if ($LASTEXITCODE -eq 0) {
            return [pscustomobject]@{ Mode = "native"; Distribution = $null }
        }
    }

    $wsl = Get-Command wsl -ErrorAction SilentlyContinue
    if ($null -ne $wsl) {
        $distribution = $env:HUAWEIDB_WSL_DISTRO
        if (-not $distribution) {
            $distribution = "Ubuntu-24.04"
        }
        $previousErrorActionPreference = $ErrorActionPreference
        try {
            # Windows PowerShell 5.1 promotes harmless WSL stderr notices to errors.
            $ErrorActionPreference = "Continue"
            & wsl -d $distribution -u root -- docker version *> $null
            $wslExitCode = $LASTEXITCODE
        }
        finally {
            $ErrorActionPreference = $previousErrorActionPreference
        }
        if ($wslExitCode -eq 0) {
            return [pscustomobject]@{ Mode = "wsl"; Distribution = $distribution }
        }
    }

    throw "Docker Compose is required on Windows or in the configured WSL distribution."
}

function Start-HuaweiDbContainerRuntimeKeepAlive {
    param(
        [Parameter(Mandatory = $true)]
        [string]$StateDirectory
    )

    $runtime = Get-ContainerRuntime
    if ($runtime.Mode -ne "wsl") {
        return
    }

    [void][IO.Directory]::CreateDirectory($StateDirectory)
    $pidFile = Join-Path $StateDirectory "wsl-container-runtime.pid"
    if (Test-Path -LiteralPath $pidFile) {
        $existingPid = 0
        if ([int]::TryParse([IO.File]::ReadAllText($pidFile), [ref]$existingPid)) {
            $existingProcess = Get-Process -Id $existingPid -ErrorAction SilentlyContinue
            if ($null -ne $existingProcess -and $existingProcess.ProcessName -eq "wsl") {
                return
            }
        }
        Remove-Item -LiteralPath $pidFile -Force
    }

    $keepAlive = Start-Process -FilePath "wsl.exe" -ArgumentList @(
        "-d", $runtime.Distribution, "-u", "root", "--", "sleep", "infinity"
    ) -WindowStyle Hidden -PassThru
    Start-Sleep -Seconds 2
    if ($keepAlive.HasExited) {
        throw "Unable to keep the WSL container runtime active."
    }
    [IO.File]::WriteAllText($pidFile, $keepAlive.Id.ToString())
}

function Stop-HuaweiDbContainerRuntimeKeepAlive {
    param(
        [Parameter(Mandatory = $true)]
        [string]$StateDirectory
    )

    $pidFile = Join-Path $StateDirectory "wsl-container-runtime.pid"
    if (-not (Test-Path -LiteralPath $pidFile)) {
        return
    }

    $keepAlivePid = 0
    if ([int]::TryParse([IO.File]::ReadAllText($pidFile), [ref]$keepAlivePid)) {
        $keepAlive = Get-Process -Id $keepAlivePid -ErrorAction SilentlyContinue
        if ($null -ne $keepAlive -and $keepAlive.ProcessName -eq "wsl") {
            Stop-Process -Id $keepAlivePid -Force
        }
    }
    Remove-Item -LiteralPath $pidFile -Force
}

function Invoke-HuaweiDbCompose {
    param(
        [Parameter(Mandatory = $true, Position = 0)]
        [string]$EnvironmentFile,
        [Parameter(Mandatory = $true, Position = 1)]
        [string]$ComposeFile,
        [Parameter(Position = 2, ValueFromRemainingArguments = $true)]
        [string[]]$Arguments
    )

    $runtime = Get-ContainerRuntime
    if ($runtime.Mode -eq "native") {
        & docker compose --env-file $EnvironmentFile -f $ComposeFile @Arguments
        return
    }

    $wslEnvironmentFile = Convert-ToWslPath $EnvironmentFile
    $wslComposeFile = Convert-ToWslPath $ComposeFile
    $previousErrorActionPreference = $ErrorActionPreference
    try {
        $ErrorActionPreference = "Continue"
        & wsl -d $runtime.Distribution -u root -- docker compose `
            --env-file $wslEnvironmentFile -f $wslComposeFile @Arguments
        $composeExitCode = $LASTEXITCODE
    }
    finally {
        $ErrorActionPreference = $previousErrorActionPreference
    }
    $global:LASTEXITCODE = $composeExitCode
}
