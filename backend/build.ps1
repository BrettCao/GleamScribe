param([string]$GoExe='go')
$ErrorActionPreference='Stop'
Push-Location $PSScriptRoot
try {
    & $GoExe test ./... -count=1
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    & $GoExe vet ./...
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    New-Item -ItemType Directory -Path 'bin' -Force | Out-Null
    & $GoExe build -trimpath -o bin/server.exe ./cmd/server
    exit $LASTEXITCODE
} finally { Pop-Location }
