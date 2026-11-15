# Milestone 0 on-device smoke check. Requires: one device or emulator attached, Metro running
# (npm start) for debug builds, and the debug APK built (npm run android:build).
# It installs the APK, launches the app, taps the self-test buttons by accessibility label,
# and prints the text the app actually shows. It does not decide pass/fail for you: read the output.
param(
    [string]$Serial = "",
    [string]$Apk = "$PSScriptRoot\..\android\app\build\outputs\apk\debug\app-debug.apk"
)
$ErrorActionPreference = "Continue"
$adbArgs = @()
if ($Serial) { $adbArgs = @("-s", $Serial) }
function Invoke-Adb { & adb.exe @adbArgs @args }

function Get-UiNodes {
    Invoke-Adb shell uiautomator dump /sdcard/ghostnet-ui.xml | Out-Null
    $tmp = Join-Path $env:TEMP "ghostnet-ui.xml"
    Invoke-Adb pull /sdcard/ghostnet-ui.xml $tmp 2>$null | Out-Null
    [xml](Get-Content $tmp -Raw)
}

function Tap-ByDescription([string]$desc) {
    $ui = Get-UiNodes
    $node = $ui.SelectNodes("//node") | Where-Object { $_.'content-desc' -eq $desc } | Select-Object -First 1
    if (-not $node) { throw "Element with accessibility label '$desc' not found" }
    $m = [regex]::Match($node.bounds, '\[(\d+),(\d+)\]\[(\d+),(\d+)\]')
    $x = ([int]$m.Groups[1].Value + [int]$m.Groups[3].Value) / 2
    $y = ([int]$m.Groups[2].Value + [int]$m.Groups[4].Value) / 2
    Invoke-Adb shell input tap $x $y | Out-Null
}

function Show-Text {
    $ui = Get-UiNodes
    $ui.SelectNodes("//node") | ForEach-Object { $_.text } | Where-Object { $_ } | ForEach-Object { "  $_" }
}

Invoke-Adb install -r $Apk | Out-Null
Invoke-Adb reverse tcp:8081 tcp:8081 | Out-Null
Invoke-Adb shell am force-stop com.daemon.ghostnet
Invoke-Adb shell am start -n com.daemon.ghostnet/.MainActivity | Out-Null
Start-Sleep -Seconds 20
"After launch:"; Show-Text
Tap-ByDescription "Run bridge self-test"; Start-Sleep -Seconds 3
Tap-ByDescription "Test error path"; Start-Sleep -Seconds 3
"After self-test and error-path taps:"; Show-Text
exit 0
