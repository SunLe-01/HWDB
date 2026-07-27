function Invoke-MySqlStatement {
    param(
        [Parameter(Mandatory = $true)]
        [string]$Executable,
        [Parameter(Mandatory = $true)]
        [string]$HostName,
        [Parameter(Mandatory = $true)]
        [int]$Port,
        [Parameter(Mandatory = $true)]
        [string]$Username,
        [Parameter(Mandatory = $true)]
        [string]$Password,
        [Parameter(Mandatory = $true)]
        [string]$Statement,
        [string]$Database
    )

    $arguments = @(
        "--protocol=tcp",
        "--host=$HostName",
        "--port=$Port",
        "--user=$Username",
        "--batch",
        "--skip-column-names"
    )
    if ($Database) {
        $arguments += "--database=$Database"
    }

    $startInfo = New-Object System.Diagnostics.ProcessStartInfo
    $startInfo.FileName = $Executable
    $startInfo.Arguments = $arguments -join " "
    $startInfo.UseShellExecute = $false
    $startInfo.RedirectStandardInput = $true
    $startInfo.RedirectStandardOutput = $true
    $startInfo.RedirectStandardError = $true
    $startInfo.CreateNoWindow = $true
    $startInfo.EnvironmentVariables["MYSQL_PWD"] = $Password

    $process = New-Object System.Diagnostics.Process
    $process.StartInfo = $startInfo
    if (-not $process.Start()) {
        throw "Unable to start the MySQL client"
    }
    try {
        $process.StandardInput.WriteLine($Statement)
        $process.StandardInput.Close()
        $output = $process.StandardOutput.ReadToEnd()
        $errorOutput = $process.StandardError.ReadToEnd()
        $process.WaitForExit()
        if ($Password) {
            $errorOutput = $errorOutput.Replace($Password, "[REDACTED]")
        }
        return [pscustomobject]@{
            ExitCode = $process.ExitCode
            Output = $output.Trim()
            Error = $errorOutput.Trim()
        }
    }
    finally {
        $process.Dispose()
    }
}

function Get-MySqlExecutable {
    $command = Get-Command mysql -ErrorAction SilentlyContinue
    if ($null -eq $command) {
        throw "MySQL CLI is required and must be available on PATH."
    }
    return $command.Source
}
