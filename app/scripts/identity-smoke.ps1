# Milestone 1 identity check on one device or emulator. Requires Metro (npm start) for debug builds.
# Default mode is NON-DESTRUCTIVE: installs as an update (keeps app data), uses the existing identity if one
# exists, then checks force-stop + relaunch and background kill + relaunch keep the same fingerprint.
# -CleanInstall UNINSTALLS first, which deletes the identity on that device. -Reset deletes it at the end.
# Both destroy data: only use them on test devices.
#
# Safety: the script reads only GhostNet's own UI nodes, and aborts before sending any tap, text, or key
# event unless GhostNet is the focused window. Leave the phone unlocked and idle while it runs.
#   powershell -NoProfile -ExecutionPolicy Bypass -File scripts\identity-smoke.ps1 [-Serial <id>] [-CleanInstall] [-Reset]
param(
    [string]$Serial = "",
    [string]$Apk = "$PSScriptRoot\..\android\app\build\outputs\apk\debug\app-debug.apk",
    [string]$Name = "SmokeTest",
    [switch]$CleanInstall,
    [switch]$Reset
)
$ErrorActionPreference = "Continue"
$pkg = "com.daemon.ghostnet"
$adbArgs = @(); if ($Serial) { $adbArgs = @("-s", $Serial) }
function Invoke-Adb { & adb.exe @adbArgs @args }

function Assert-GhostNetFocused([string]$step) {
    $focus = (Invoke-Adb shell dumpsys window | Select-String 'mCurrentFocus=' | Select-Object -First 1).Line
    if ($focus -notmatch [regex]::Escape("$pkg/")) {
        Write-Host "ABORT at '$step': GhostNet is not in the foreground. No input was sent. Leave the phone idle and unlocked, then rerun."
        exit 2
    }
}

function Get-Nodes {
    $remote = "/sdcard/ghostnet-ui.xml"
    $tmp = Join-Path $env:TEMP "ghostnet-ui.xml"
    Invoke-Adb shell uiautomator dump $remote | Out-Null
    Invoke-Adb pull $remote $tmp 2>$null | Out-Null
    Invoke-Adb shell rm -f $remote | Out-Null
    if (-not (Test-Path $tmp)) { return @() }
    $nodes = ([xml](Get-Content $tmp -Raw)).SelectNodes("//node")
    Remove-Item $tmp -ErrorAction SilentlyContinue
    # Never keep other apps' or system UI text (notifications can contain personal data).
    $nodes | Where-Object { $_.package -eq $pkg }
}
function Get-Texts { Get-Nodes | ForEach-Object { $_.text } | Where-Object { $_ } }
function Tap([string]$desc) {
    Assert-GhostNetFocused "tap $desc"
    $node = Get-Nodes | Where-Object { $_.'content-desc' -eq $desc } | Select-Object -First 1
    if (-not $node) { Write-Host "MISSING element '$desc'"; return $false }
    $m = [regex]::Match($node.bounds, '\[(\d+),(\d+)\]\[(\d+),(\d+)\]')
    if (-not $m.Success -or [int]$m.Groups[3].Value -le [int]$m.Groups[1].Value -or [int]$m.Groups[4].Value -le [int]$m.Groups[2].Value) {
        Write-Host "OFFSCREEN element '$desc': scroll it into view before retrying. No tap was sent."
        return $false
    }
    Invoke-Adb shell input tap (([int]$m.Groups[1].Value + [int]$m.Groups[3].Value) / 2) (([int]$m.Groups[2].Value + [int]$m.Groups[4].Value) / 2) | Out-Null
    return $true
}
function Get-Fingerprint {
    $nodes = Get-Nodes
    if ($nodes | Where-Object { $_.'content-desc' -eq 'Identity tab' }) { Tap 'Identity tab' | Out-Null }
    Get-Texts | Where-Object { $_ -match '^([0-9A-F]{4} ){7}[0-9A-F]{4}$' } | Select-Object -First 1
}
function Launch { Invoke-Adb shell am start -n "$pkg/.MainActivity" | Out-Null; Start-Sleep -Seconds 15 }

if ($CleanInstall) { Invoke-Adb uninstall $pkg 2>$null | Out-Null }
Invoke-Adb install -r $Apk | Out-Null
Invoke-Adb reverse tcp:8081 tcp:8081 | Out-Null
Invoke-Adb logcat -c
Launch
Assert-GhostNetFocused "read screen after launch"
"1. After launch shows:"; Get-Texts | Select-Object -First 4 | ForEach-Object { "   $_" }
$fp1 = Get-Fingerprint
if ($fp1) {
    "2. Existing identity kept, not recreated: fingerprint = $fp1"
} elseif (Get-Texts | Where-Object { $_ -eq 'Create your identity' }) {
    if (-not (Tap "Display name")) { exit 2 }
    Assert-GhostNetFocused "type display name"
    Invoke-Adb shell input text $Name | Out-Null
    Assert-GhostNetFocused "close keyboard"
    Invoke-Adb shell input keyevent 111 | Out-Null # ESCAPE closes the keyboard
    Start-Sleep -Seconds 1
    Tap "Create identity" | Out-Null
    Start-Sleep -Seconds 5
    $fp1 = Get-Fingerprint
    "2. After create: fingerprint = $fp1"
} else {
    Write-Host "ABORT: GhostNet shows neither an identity nor onboarding. Nothing was typed."
    exit 2
}

Invoke-Adb shell am force-stop $pkg
Launch
Assert-GhostNetFocused "read screen after force-stop"
$fp2 = Get-Fingerprint
"3. After force-stop + relaunch: fingerprint = $fp2"

Assert-GhostNetFocused "press HOME"
Invoke-Adb shell input keyevent 3 | Out-Null # HOME
Start-Sleep -Seconds 2
Invoke-Adb shell am kill $pkg
$alive = (Invoke-Adb shell pidof $pkg) -join ''
"4. Process after background kill: " + $(if ($alive) { "still running (pid $alive); step 5 does not prove process death" } else { "gone" })
Launch
Assert-GhostNetFocused "read screen after background kill"
$fp3 = Get-Fingerprint
"5. After background kill + relaunch: fingerprint = $fp3"

"6. Same identity across restarts: " + [bool]($fp1 -and $fp1 -eq $fp2 -and $fp1 -eq $fp3)

"7. GhostNet log lines (redacted logger):"
Invoke-Adb logcat -d -s GhostNet:V | Select-String -Pattern 'GhostNet' | ForEach-Object { "   $($_.Line)" }

if ($Reset) {
    Tap "Reset identity" | Out-Null; Start-Sleep -Seconds 1
    Tap "Confirm delete identity" | Out-Null; Start-Sleep -Seconds 3
    "8. After reset shows:"; Get-Texts | Select-Object -First 3 | ForEach-Object { "   $_" }
}
exit 0
