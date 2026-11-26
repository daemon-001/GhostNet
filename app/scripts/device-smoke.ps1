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
    for ($attempt = 0; $attempt -lt 4; $attempt++) {
        $focus = (Invoke-Adb shell dumpsys window | Select-String 'mCurrentFocus=' | Select-Object -First 1).Line
        if ($focus -notmatch 'com\.daemon\.ghostnet/') { throw 'GhostNet must be focused before sending input' }
        $ui = Get-UiNodes
        $nodes = $ui.SelectNodes("//node") | Where-Object { $_.package -eq 'com.daemon.ghostnet' }
        $node = $nodes | Where-Object { $_.'content-desc' -eq $desc } | Select-Object -First 1
        if ($node) {
            $m = [regex]::Match($node.bounds, '\[(\d+),(\d+)\]\[(\d+),(\d+)\]')
            if ($m.Success -and [int]$m.Groups[3].Value -gt [int]$m.Groups[1].Value -and [int]$m.Groups[4].Value -gt [int]$m.Groups[2].Value) {
                Invoke-Adb shell input tap (([int]$m.Groups[1].Value + [int]$m.Groups[3].Value) / 2) (([int]$m.Groups[2].Value + [int]$m.Groups[4].Value) / 2) | Out-Null
                return
            }
        }
        $scroll = $nodes | Where-Object { $_.class -eq 'android.widget.ScrollView' } | Select-Object -First 1
        if (-not $scroll) { break }
        $b = [regex]::Matches($scroll.bounds, '\d+') | ForEach-Object { [int]$_.Value }
        $x = [int]($b[0] + ($b[2] - $b[0]) * 0.92)
        Invoke-Adb shell input swipe $x ([int]($b[1] + ($b[3] - $b[1]) * 0.85)) $x ([int]($b[1] + ($b[3] - $b[1]) * 0.3)) 400 | Out-Null
    }
    throw "Visible element with accessibility label '$desc' not found"
}

function Show-Text {
    $ui = Get-UiNodes
    $ui.SelectNodes("//node") | Where-Object { $_.package -eq 'com.daemon.ghostnet' } | ForEach-Object { $_.text } | Where-Object { $_ } | ForEach-Object { "  $_" }
}

Invoke-Adb install -r $Apk | Out-Null
Invoke-Adb reverse tcp:8081 tcp:8081 | Out-Null
Invoke-Adb shell am force-stop com.daemon.ghostnet
Invoke-Adb shell am start -n com.daemon.ghostnet/.MainActivity | Out-Null
Start-Sleep -Seconds 20
"After launch:"; Show-Text
Tap-ByDescription "Identity tab"
Tap-ByDescription "Open diagnostics"
Tap-ByDescription "Run bridge self-test"; Start-Sleep -Seconds 3
Tap-ByDescription "Test error path"; Start-Sleep -Seconds 3
"After self-test and error-path taps:"; Show-Text
exit 0
