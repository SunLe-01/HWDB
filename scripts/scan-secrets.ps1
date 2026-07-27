param(
    [switch]$AllFiles
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$repositoryRoot = Split-Path -Parent $PSScriptRoot
Push-Location $repositoryRoot
try {
    if ($AllFiles) {
        $candidateFiles = @(git ls-files --cached --others --exclude-standard)
    }
    else {
        $candidateFiles = @(git diff --cached --name-only --diff-filter=ACMR)
    }

    $patterns = @(
        @{ Name = "OpenAI-style API key"; Regex = 'sk-[A-Za-z0-9_-]{20,}' },
        @{ Name = "AWS access key"; Regex = 'AKIA[0-9A-Z]{16}' },
        @{ Name = "GitHub token"; Regex = 'gh[pousr]_[A-Za-z0-9]{30,}' },
        @{ Name = "Private key"; Regex = '-----BEGIN (RSA |EC |OPENSSH )?PRIVATE KEY-----' }
    )

    $violations = @()
    foreach ($relativePath in $candidateFiles) {
        if (-not $relativePath -or $relativePath -eq "scripts/scan-secrets.ps1") {
            continue
        }

        $path = Join-Path $repositoryRoot $relativePath
        if (-not (Test-Path -LiteralPath $path -PathType Leaf)) {
            continue
        }

        try {
            $content = Get-Content -Raw -LiteralPath $path -ErrorAction Stop
        }
        catch {
            continue
        }

        foreach ($pattern in $patterns) {
            if ($content -match $pattern.Regex) {
                $violations += "${relativePath}: $($pattern.Name)"
            }
        }
    }

    if ($violations.Count -gt 0) {
        $violations | ForEach-Object { Write-Error "Potential secret detected: $_" }
        exit 1
    }

    Write-Host "Secret scan passed for $($candidateFiles.Count) file(s)."
}
finally {
    Pop-Location
}
