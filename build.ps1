param([switch]$Clean, [switch]$IncludeTests)
$ErrorActionPreference = 'Stop'
$taskSdk = $env:ANDROID_HOME
if (-not $taskSdk -and (Test-Path -LiteralPath "$PSScriptRoot/local.properties")) {
    $taskSdk = (Get-Content -LiteralPath "$PSScriptRoot/local.properties" | Where-Object { $_ -match '^sdk\.dir=' } | Select-Object -First 1) -replace '^sdk\.dir=', ''
}
$taskArgs = @()
if ($Clean) { $taskArgs += 'clean' }
$taskArgs += 'assembleDebug'
if ($IncludeTests) { $taskArgs += 'assembleDebugAndroidTest' }
$taskAapt = if ($taskSdk) { Join-Path $taskSdk 'build-tools/35.0.0/aapt2.exe' } else { '' }
if ($taskAapt -and (Test-Path -LiteralPath $taskAapt)) { $taskArgs += "-Pandroid.aapt2FromMavenOverride=$taskAapt" }
$taskGradle = if (Test-Path -LiteralPath "$PSScriptRoot/.tooling/gradle-8.9/bin/gradle.bat") { "$PSScriptRoot/.tooling/gradle-8.9/bin/gradle.bat" } else { "$PSScriptRoot/gradlew.bat" }
& $taskGradle @taskArgs --no-daemon
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
