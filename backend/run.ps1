param([string]$GoExe='go', [switch]$Init)
$ErrorActionPreference='Stop'
Push-Location $PSScriptRoot
try {
    if ($Init) {
        & $GoExe run ./cmd/initconfig
        if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    }
    if (-not (Test-Path -LiteralPath '.env')) { throw 'Run .\run.ps1 -Init once to generate .env.' }
    foreach ($line in Get-Content -LiteralPath '.env') {
        if ([string]::IsNullOrWhiteSpace($line) -or $line.TrimStart().StartsWith('#')) { continue }
        $entry=$line -split '=',2
        if ($entry.Count -ne 2 -or $entry[0] -notmatch '^[A-Z_][A-Z0-9_]*$') { throw 'Invalid .env entry.' }
        [Environment]::SetEnvironmentVariable($entry[0],$entry[1],'Process')
    }
    if (Test-Path -LiteralPath 'bin/server.exe') { & '.\bin\server.exe' }
    else { & $GoExe run ./cmd/server }
    exit $LASTEXITCODE
} finally { Pop-Location }
