# Runs every local check GhostNet has, in order, and stops at the first failure.
# Usage (from app/):  powershell -NoProfile -ExecutionPolicy Bypass -File scripts\check.ps1 [-SkipAndroid]
# Gradle runs with JAVA_HOME. Use the Android Studio JBR (JDK 21); the JDK 26 on PATH is not supported by the build.
param([switch]$SkipAndroid)
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot

function Step([string]$name, [scriptblock]$body) {
    Write-Host "=== $name"
    & $body
    if ($LASTEXITCODE -ne 0) { Write-Host "FAILED: $name (exit $LASTEXITCODE)"; exit $LASTEXITCODE }
    Write-Host "OK: $name"
}

Push-Location $root
try {
    Step "TypeScript type check" { npm run --silent typecheck }
    Step "ESLint" { npm run --silent lint }
    Step "Prettier format check" { npm run --silent format:check }
    Step "Jest" { npm test --silent }
    if (-not $SkipAndroid) {
        if (-not $env:JAVA_HOME) { Write-Host "JAVA_HOME is not set"; exit 1 }
        Push-Location (Join-Path $root "android")
        try {
            Step "Kotlin unit tests (:ghostnet-core)" { .\gradlew.bat :ghostnet-core:testDebugUnitTest --console=plain -q }
            Step "Android lint (:ghostnet-core)" { .\gradlew.bat :ghostnet-core:lintDebug --console=plain -q }
            Step "Android debug build" { .\gradlew.bat :app:assembleDebug --console=plain -q }
        } finally {
            # Release the daemon so callers that capture output are not kept waiting on its handles.
            .\gradlew.bat --stop -q | Out-Null
            Pop-Location
        }
    }
    Write-Host "All checks passed."
} finally { Pop-Location }
