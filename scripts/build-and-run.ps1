#Requires -Version 5.1
<#
.SYNOPSIS
Build, sign, install and launch GhostNet. Run without arguments for a signing menu.
.EXAMPLE
.\build-and-run.bat -Mode Release -BuildOnly
.EXAMPLE
.\build-and-run.bat -Mode Debug -DeviceSerial emulator-5554 -NoPause
.EXAMPLE
.\build-and-save.bat
#>
[CmdletBinding()]
param(
    [ValidateSet('Debug', 'Release')][string]$Mode,
    [string]$KeystorePath = (Join-Path ([Environment]::GetFolderPath('UserProfile')) '.keystore\markvii'),
    [string]$KeyAlias,
    [string]$DeviceSerial,
    [switch]$BuildOnly,
    [switch]$NoPause,
    [switch]$AutoSelectKey,
    [ValidateRange(1024, 65535)][int]$MetroPort = 8081
)

function ConvertTo-GhostNetNativeArgument {
    param([AllowEmptyString()][string]$Value)
    # Windows native argument quoting, including embedded quotes and trailing slashes.
    '"' + [regex]::Replace([regex]::Replace($Value, '(\\*)"', '$1$1\"'), '(\\+)$', '$1$1') + '"'
}

function Invoke-GhostNetNative {
    param(
        [Parameter(Mandatory)][string]$FilePath,
        [string[]]$ArgumentList = @(),
        [Security.SecureString[]]$InputSecrets = @()
    )
    $startInfo = New-Object Diagnostics.ProcessStartInfo
    $startInfo.FileName = $FilePath
    $startInfo.Arguments = ($ArgumentList | ForEach-Object { ConvertTo-GhostNetNativeArgument $_ }) -join ' '
    $startInfo.UseShellExecute = $false
    $startInfo.CreateNoWindow = $true
    $startInfo.RedirectStandardInput = $true
    $startInfo.RedirectStandardOutput = $true
    $startInfo.RedirectStandardError = $true
    $utf8 = New-Object Text.UTF8Encoding($false)
    $startInfo.StandardOutputEncoding = $utf8
    $startInfo.StandardErrorEncoding = $utf8
    $process = New-Object Diagnostics.Process
    $process.StartInfo = $startInfo
    $writer = $null
    try {
        [void]$process.Start()
        $stdout = $process.StandardOutput.ReadToEndAsync()
        $stderr = $process.StandardError.ReadToEndAsync()
        # Windows PowerShell 5.1 lacks StandardInputEncoding. Write UTF-8 explicitly.
        $writer = New-Object IO.StreamWriter($process.StandardInput.BaseStream, $utf8)
        foreach ($secret in $InputSecrets) {
            $pointer = [IntPtr]::Zero
            $characters = New-Object char[] $secret.Length
            try {
                $pointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secret)
                for ($index = 0; $index -lt $characters.Length; $index++) {
                    $characters[$index] = [char]([int][Runtime.InteropServices.Marshal]::ReadInt16($pointer, $index * 2) -band 0xffff)
                }
                $writer.Write($characters, 0, $characters.Length)
                $writer.WriteLine()
            } finally {
                [Array]::Clear($characters, 0, $characters.Length)
                if ($pointer -ne [IntPtr]::Zero) { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer) }
            }
        }
        $writer.Dispose()
        $writer = $null
        $process.WaitForExit()
        [pscustomobject]@{ ExitCode = $process.ExitCode; Output = $stdout.GetAwaiter().GetResult(); Error = $stderr.GetAwaiter().GetResult() }
    } finally {
        if ($writer) { $writer.Dispose() }
        $process.Dispose()
    }
}

function Read-GhostNetSigningConfig {
    # Optional, git-ignored signing.local.json in the project root. Empty values fall back to prompts.
    param([string]$ProjectRoot)
    $path = Join-Path $ProjectRoot 'signing.local.json'
    if (-not (Test-Path -LiteralPath $path -PathType Leaf)) { return $null }
    try {
        $config = Get-Content -LiteralPath $path -Raw -Encoding UTF8 | ConvertFrom-Json
    } catch {
        # Do not include the parser message: it can quote file content, including passwords.
        throw "signing.local.json is not valid JSON. Fix or delete $path."
    }
    [pscustomobject]@{
        KeystorePath  = [string]$config.keystorePath
        KeyAlias      = [string]$config.keyAlias
        StorePassword = [string]$config.storePassword
        KeyPassword   = [string]$config.keyPassword
    }
}

function Get-GhostNetSignature {
    param([string]$Java, [string]$BuildTools, [string]$ApkPath)
    $result = Invoke-GhostNetNative $Java @('-Dfile.encoding=UTF-8', '-jar', (Join-Path $BuildTools 'lib\apksigner.jar'), 'verify', '--print-certs', $ApkPath)
    if ($result.ExitCode -ne 0) { throw "APK signature verification failed: $($result.Error)" }
    $digest = [regex]::Match($result.Output, '(?m)^Signer #1 certificate SHA-256 digest: ([a-fA-F0-9]{64})\s*$')
    if (-not $digest.Success) { throw 'The APK has no readable signing certificate.' }
    [pscustomobject]@{ Sha256 = $digest.Groups[1].Value.ToLowerInvariant(); IsDebug = $result.Output -match 'certificate DN:.*CN=Android Debug(?:,|\s|$)' }
}

function New-GhostNetSignedApk {
    param(
        [string]$Java, [string]$BuildTools, [string]$UnsignedApk, [string]$OutputApk,
        [string]$KeystorePath, [string]$KeyAlias,
        [Parameter(Mandatory)][Security.SecureString]$StorePassword,
        [Parameter(Mandatory)][Security.SecureString]$KeyPassword
    )
    if (Test-Path -LiteralPath $OutputApk) { throw "An APK already exists at $OutputApk. Choose a new output filename." }
    $outputDirectory = Split-Path -Parent $OutputApk
    [void][IO.Directory]::CreateDirectory($outputDirectory)
    $temporaryStem = Join-Path $outputDirectory ('.signing-' + [guid]::NewGuid().ToString('N'))
    $aligned = $temporaryStem + '-aligned.apk'
    $signed = $temporaryStem + '-signed.apk'
    try {
        $alignment = Invoke-GhostNetNative (Join-Path $BuildTools 'zipalign.exe') @('-P', '16', '-f', '4', $UnsignedApk, $aligned)
        if ($alignment.ExitCode -ne 0) { throw "APK alignment failed: $($alignment.Error)" }
        $signArguments = @('-Dfile.encoding=UTF-8', '-jar', (Join-Path $BuildTools 'lib\apksigner.jar'), 'sign', '--ks', $KeystorePath,
            '--ks-pass', 'stdin', '--key-pass', 'stdin', '--v4-signing-enabled', 'false', '--out', $signed)
        if ($KeyAlias) { $signArguments += @('--ks-key-alias', $KeyAlias) }
        $signArguments += $aligned
        $signing = Invoke-GhostNetNative $Java $signArguments @($StorePassword, $KeyPassword)
        if ($signing.ExitCode -ne 0) {
            # Keep signer diagnostics out of logs for processes receiving credentials.
            throw 'Release signing failed. Check the keystore password, key alias and key password. If the keystore has multiple keys, specify -KeyAlias. The existing APKs have been preserved.'
        }
        $signature = Get-GhostNetSignature $Java $BuildTools $signed
        if ($signature.IsDebug) { throw 'The selected keystore contains an Android debug key. Use your release key for Release mode.' }
        $check = Invoke-GhostNetNative (Join-Path $BuildTools 'zipalign.exe') @('-c', '-P', '16', '4', $signed)
        if ($check.ExitCode -ne 0) { throw 'The signed APK failed alignment verification.' }
        # Move only after every check passes; File.Move refuses to replace an existing release.
        [IO.File]::Move($signed, $OutputApk)
        $signature
    } finally {
        foreach ($temporaryFile in @($aligned, $signed)) {
            if (Test-Path -LiteralPath $temporaryFile) { Remove-Item -LiteralPath $temporaryFile -Force }
        }
    }
}

function Select-GhostNetDevice {
    param([string]$Adb, [string]$Serial)
    Write-Host 'Looking for connected phones and emulators...'
    $server = Invoke-GhostNetNative $Adb @('start-server')
    if ($server.ExitCode -ne 0) { throw "Could not start adb: $($server.Error)" }
    $listing = Invoke-GhostNetNative $Adb @('devices', '-l')
    if ($listing.ExitCode -ne 0) { throw "Could not list devices: $($listing.Error)" }
    $devices = @($listing.Output -split '\r?\n' | ForEach-Object {
        if ($_ -match '^(\S+)\s+device(?:\s+(.*))?$') {
            [pscustomobject]@{ Serial = $Matches[1]; Details = $Matches[2] }
        } elseif ($_ -match '^(\S+)\s+(unauthorized|offline)\b') {
            Write-Host "Skipping $($Matches[1]): $($Matches[2])"
        }
    })
    if ($Serial) {
        if ($devices.Serial -notcontains $Serial) { throw "Device '$Serial' is not ready. Check adb devices -l." }
        return @($Serial)
    }
    if ($devices.Count -eq 0) {
        throw 'No ready devices found. Enable USB debugging and authorize this computer, connect wireless adb, or start an emulator. Use -BuildOnly to build without a device.'
    }
    Write-Host "`nAvailable devices:"
    for ($index = 0; $index -lt $devices.Count; $index++) {
        $device = $devices[$index]
        $connection = 'USB'
        if ($device.Serial -match ':|_adb-tls-connect') { $connection = 'Wireless' }
        if ($device.Serial -like 'emulator-*') { $connection = 'Emulator' }
        Write-Host "  $($index + 1). [$connection] $($device.Serial) $($device.Details)"
    }
    if ($devices.Count -eq 1) { return @($devices[0].Serial) }
    Write-Host "  A. All $($devices.Count) devices"
    while ($true) {
        $choice = Read-Host 'Choose a device number, A for all devices, or Q to cancel'
        if ($choice -eq 'Q') { return @() }
        if ($choice -eq 'A') { return @($devices | ForEach-Object { $_.Serial }) }
        $number = 0
        if ([int]::TryParse($choice, [ref]$number) -and $number -ge 1 -and $number -le $devices.Count) {
            return @($devices[$number - 1].Serial)
        }
        Write-Host "Enter a number from 1 to $($devices.Count), A, or Q."
    }
}

function Get-GhostNetMetroStatus {
    param([string]$AppRoot, [int]$Port)
    try {
        $response = Invoke-WebRequest -Uri "http://127.0.0.1:$Port/status" -UseBasicParsing -TimeoutSec 2
    } catch {
        return 'Unavailable'
    }
    $reportedRoot = $response.Headers['X-React-Native-Project-Root']
    # Metro's /status can lack a text content type; Windows PowerShell then returns bytes.
    $body = if ($response.Content -is [byte[]]) { [Text.Encoding]::UTF8.GetString($response.Content) } else { [string]$response.Content }
    if ($body.Trim() -eq 'packager-status:running' -and $reportedRoot -and
        [IO.Path]::GetFullPath($reportedRoot).TrimEnd('\') -ieq [IO.Path]::GetFullPath($AppRoot).TrimEnd('\')) {
        return 'Ready'
    }
    return 'OtherProject'
}

function Start-GhostNetMetro {
    param([string]$AppRoot, [int]$Port)
    $status = Get-GhostNetMetroStatus $AppRoot $Port
    if ($status -eq 'Ready') { Write-Host "Using GhostNet Metro on port $Port."; return }
    if ($status -eq 'OtherProject') { throw "Port $Port serves another project. Close that server or choose -MetroPort <port>. Nothing was stopped." }
    $node = (Get-Command node.exe -ErrorAction Stop).Source
    $cli = Join-Path $AppRoot 'node_modules\react-native\cli.js'
    $stdoutLog = Join-Path $AppRoot 'metro.runner.out.log'
    $stderrLog = Join-Path $AppRoot 'metro.runner.err.log'
    $arguments = @($cli, 'start', '--host', '127.0.0.1', '--port', [string]$Port, '--no-interactive')
    $commandLine = ($arguments | ForEach-Object { ConvertTo-GhostNetNativeArgument $_ }) -join ' '
    Write-Host "Starting GhostNet Metro on port $Port (background)."
    $metro = Start-Process -FilePath $node -ArgumentList $commandLine -WorkingDirectory $AppRoot -WindowStyle Hidden `
        -RedirectStandardOutput $stdoutLog -RedirectStandardError $stderrLog -PassThru
    try {
        $deadline = [DateTime]::UtcNow.AddSeconds(60)
        while ([DateTime]::UtcNow -lt $deadline) {
            $status = Get-GhostNetMetroStatus $AppRoot $Port
            if ($status -eq 'Ready') {
                Write-Host "Metro is ready (PID $($metro.Id)). It stays running for Fast Refresh. Logs: $stdoutLog"
                return
            }
            if ($status -eq 'OtherProject' -or $metro.HasExited) { break }
            Start-Sleep -Milliseconds 500
        }
        throw "GhostNet Metro did not become ready. Check $stderrLog and $stdoutLog, or choose -MetroPort <port>."
    } catch {
        # Also clean up unexpected readiness failures. Never stop a pre-existing server.
        if (-not $metro.HasExited) { $metro.Kill(); $metro.WaitForExit() }
        throw
    } finally {
        $metro.Dispose()
    }
}

function Invoke-GhostNetBuildAndRun {
    $projectRoot = Split-Path -Parent $PSScriptRoot
    $appRoot = Join-Path $projectRoot 'app'
    $androidRoot = Join-Path $appRoot 'android'
    if (-not $Mode) {
        Write-Host "`nGhostNet build and install`n  1. Debug   - standard Android debug key`n  2. Release - your release keystore`n  Q. Cancel"
        while (-not $Mode) {
            switch (Read-Host 'Choose signing mode [1/2/Q]') {
                '1' { $Mode = 'Debug' }
                'Debug' { $Mode = 'Debug' }
                '2' { $Mode = 'Release' }
                'Release' { $Mode = 'Release' }
                'Q' { Write-Host 'Cancelled.'; return }
                default { Write-Host 'Enter 1, 2, or Q.' }
            }
        }
    }
    if ($BuildOnly -and $DeviceSerial) { throw '-BuildOnly and -DeviceSerial cannot be used together.' }
    # ValidateSet accepts any letter case; Gradle task names use the canonical case.
    $Mode = if ($Mode -eq 'Release') { 'Release' } else { 'Debug' }
    $signingConfig = $null
    if ($Mode -eq 'Release') {
        $signingConfig = Read-GhostNetSigningConfig $projectRoot
        if ($signingConfig) {
            Write-Host 'Using signing settings from signing.local.json.'
            # Command-line -KeystorePath / -KeyAlias still take precedence over the file.
            if ($signingConfig.KeystorePath -and -not $script:GhostNetBoundParameters.ContainsKey('KeystorePath')) {
                $KeystorePath = [Environment]::ExpandEnvironmentVariables($signingConfig.KeystorePath)
            }
            if ($signingConfig.KeyAlias -and -not $KeyAlias) { $KeyAlias = $signingConfig.KeyAlias }
        }
    }
    if (-not $env:JAVA_HOME -and (Test-Path -LiteralPath "$env:ProgramFiles\Android\Android Studio\jbr\bin\java.exe")) {
        $env:JAVA_HOME = "$env:ProgramFiles\Android\Android Studio\jbr"
    }
    $java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin\java.exe' } else { (Get-Command java.exe -ErrorAction Stop).Source }
    if (-not (Test-Path -LiteralPath $java -PathType Leaf)) { throw 'Java was not found. Set JAVA_HOME to JDK 21 or Android Studio\jbr.' }

    $sdkCandidates = @($env:ANDROID_SDK_ROOT, $env:ANDROID_HOME)
    $localProperties = Join-Path $androidRoot 'local.properties'
    if (Test-Path -LiteralPath $localProperties) {
        $sdkLine = Get-Content -LiteralPath $localProperties | Where-Object { $_ -match '^\s*sdk\.dir\s*=' } | Select-Object -First 1
        if ($sdkLine) { $sdkCandidates += (($sdkLine -replace '^\s*sdk\.dir\s*=\s*', '').Replace('\:', ':').Replace('\\', '\')) }
    }
    if ($env:LOCALAPPDATA) { $sdkCandidates += Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
    $sdk = $sdkCandidates | Where-Object { $_ -and (Test-Path -LiteralPath (Join-Path $_ 'build-tools') -PathType Container) } | Select-Object -First 1
    if (-not $sdk) { throw 'Android SDK was not found. Set ANDROID_HOME or sdk.dir in local.properties.' }
    $buildTools = Get-ChildItem -LiteralPath (Join-Path $sdk 'build-tools') -Directory |
        Where-Object { $_.Name -match '^\d+\.\d+\.\d+$' } | Sort-Object { [version]$_.Name } -Descending | Select-Object -First 1
    if (-not $buildTools) { throw 'No stable Android SDK build-tools installation was found.' }
    $adb = Join-Path $sdk 'platform-tools\adb.exe'
    if ($Mode -eq 'Release') {
        $KeystorePath = (Resolve-Path -LiteralPath $KeystorePath -ErrorAction Stop).Path
        if (-not (Test-Path -LiteralPath $KeystorePath -PathType Leaf)) { throw 'KeystorePath must point to a keystore file.' }
        Write-Host "Release keystore: $KeystorePath"
    }
    if (-not $BuildOnly) {
        $DeviceSerials = @(Select-GhostNetDevice $adb $DeviceSerial)
        if ($DeviceSerials.Count -eq 0) { Write-Host 'Cancelled.'; return }
        Write-Host "Selected device$(if ($DeviceSerials.Count -gt 1) { 's' }): $($DeviceSerials -join ', ')"
    }

    if (-not (Test-Path -LiteralPath (Join-Path $appRoot 'node_modules\react-native\cli.js') -PathType Leaf)) {
        Write-Host 'Installing JavaScript dependencies from package-lock.json...'
        Push-Location -LiteralPath $appRoot
        try {
            & npm.cmd ci --no-audit --no-fund
            if ($LASTEXITCODE -ne 0) { throw "npm ci failed (exit $LASTEXITCODE)." }
        } finally { Pop-Location }
    }
    Push-Location -LiteralPath $androidRoot
    try {
        Write-Host "`nBuilding GhostNet ($Mode)..."
        $gradleArguments = @((':app:assemble' + $Mode), '--console=plain', '--max-workers=2')
        if ($Mode -eq 'Debug') { $gradleArguments += "-PreactNativeDevServerPort=$MetroPort" }
        & (Join-Path $androidRoot 'gradlew.bat') @gradleArguments
        if ($LASTEXITCODE -ne 0) { throw "Gradle build failed (exit $LASTEXITCODE)." }
        $variantDirectory = Join-Path $androidRoot ('app\build\outputs\apk\' + $Mode.ToLowerInvariant())
        $metadata = Get-Content -LiteralPath (Join-Path $variantDirectory 'output-metadata.json') -Raw | ConvertFrom-Json
        $artifacts = @($metadata.elements)
        if ($metadata.applicationId -ne 'com.daemon.ghostnet' -or $artifacts.Count -ne 1 -or @($artifacts[0].filters).Count -ne 0) {
            throw 'Expected one universal GhostNet APK. Review the APK outputs before installing.'
        }
        $artifact = $artifacts[0]
        $apk = Join-Path $variantDirectory $artifact.outputFile
        if ($Mode -eq 'Release') {
            $safeVersion = $artifact.versionName -replace '[^A-Za-z0-9._-]', '_'
            $releaseStem = "ghostnet-$safeVersion-build-$($artifact.versionCode)"
            # Only a build-only run (build-and-save.bat) keeps its APK. A run that installs on a
            # device signs into a temporary folder that is deleted afterwards.
            if ($BuildOnly) {
                $releaseDirectory = Join-Path $projectRoot 'releases'
            } else {
                $temporaryRelease = Join-Path ([IO.Path]::GetTempPath()) ('ghostnet-run-' + [guid]::NewGuid().ToString('N'))
                $releaseDirectory = $temporaryRelease
            }
            $output = Join-Path $releaseDirectory ($releaseStem + '.apk')
            if (Test-Path -LiteralPath $output) {
                $output = Join-Path $releaseDirectory ($releaseStem + '-' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '-' + [guid]::NewGuid().ToString('N').Substring(0, 6) + '.apk')
                Write-Host 'An APK with this version already exists; preserving it and saving a new copy.'
            }
            if (-not $KeyAlias -and -not $AutoSelectKey) { $KeyAlias = Read-Host 'Release key alias (Enter to auto-select if the keystore has one key)' }
            $storePassword = $null
            $keyPassword = $null
            try {
                if ($signingConfig -and $signingConfig.StorePassword) {
                    $storePassword = ConvertTo-SecureString -String $signingConfig.StorePassword -AsPlainText -Force
                    $signingConfig.StorePassword = $null
                    if ($signingConfig.KeyPassword) {
                        $keyPassword = ConvertTo-SecureString -String $signingConfig.KeyPassword -AsPlainText -Force
                    } else {
                        $keyPassword = $storePassword
                    }
                    $signingConfig.KeyPassword = $null
                } else {
                    $storePassword = Read-Host 'Keystore password' -AsSecureString
                    $keyPassword = Read-Host 'Key password (Enter to use the keystore password)' -AsSecureString
                    if ($keyPassword.Length -eq 0) { $keyPassword.Dispose(); $keyPassword = $storePassword }
                }
                Write-Host 'Aligning, signing and verifying the release APK...'
                $signature = New-GhostNetSignedApk $java $buildTools.FullName $apk $output $KeystorePath $KeyAlias $storePassword $keyPassword
            } finally {
                if ($keyPassword -and -not [object]::ReferenceEquals($keyPassword, $storePassword)) { $keyPassword.Dispose() }
                if ($storePassword) { $storePassword.Dispose() }
            }
            $apk = $output
        } else {
            $signature = Get-GhostNetSignature $java $buildTools.FullName $apk
        }
        Write-Host "`nAPK: $apk"
        Write-Host "Version: $($artifact.versionName) (build $($artifact.versionCode))"
        Write-Host "Signing certificate SHA-256: $($signature.Sha256)"
        Write-Host "APK SHA-256: $((Get-FileHash -LiteralPath $apk -Algorithm SHA256).Hash.ToLowerInvariant())"
        if ($BuildOnly) { Write-Host 'Build completed.'; return }

        if ($Mode -eq 'Debug') { Start-GhostNetMetro $appRoot $MetroPort }
        # Every selected device is tried even if one fails, so one bad phone does not block the rest.
        $failures = @()
        foreach ($serial in $DeviceSerials) {
            try {
                Write-Host "`n[$serial] Installing GhostNet..."
                if ($Mode -eq 'Debug') {
                    $reverse = Invoke-GhostNetNative $adb @('-s', $serial, 'reverse', "tcp:$MetroPort", "tcp:$MetroPort")
                    if ($reverse.ExitCode -ne 0) { throw "Could not forward Metro to the selected device: $($reverse.Error)" }
                }
                $install = Invoke-GhostNetNative $adb @('-s', $serial, 'install', '-r', $apk)
                if ($install.ExitCode -ne 0) {
                    $failure = $install.Output + $install.Error
                    if ($failure -match 'INSTALL_FAILED_UPDATE_INCOMPATIBLE|signatures do not match') {
                        throw 'The installed app uses a different signing key. Rebuild with that same key to preserve its data. The script has not uninstalled the app.'
                    }
                    if ($failure -match 'INSTALL_FAILED_VERSION_DOWNGRADE') {
                        throw 'The installed app has a higher version code. Increase versionCode before installing. The script has not uninstalled the app.'
                    }
                    throw "Installation failed: $failure"
                }
                Write-Host $install.Output.Trim()
                $launch = Invoke-GhostNetNative $adb @('-s', $serial, 'shell', 'am', 'start', '-n', 'com.daemon.ghostnet/.MainActivity')
                if ($launch.ExitCode -ne 0 -or ($launch.Output + $launch.Error) -match '(?m)^Error:') {
                    throw "APK installed, but launching failed: $($launch.Output) $($launch.Error)"
                }
                Write-Host "GhostNet is installed and running on $serial."
            } catch {
                Write-Host "[$serial] $($_.Exception.Message)" -ForegroundColor Red
                $failures += $serial
            }
        }
        if ($failures.Count -gt 0) {
            throw "Failed on $($failures.Count) of $($DeviceSerials.Count) device(s): $($failures -join ', ')."
        }
    } finally {
        Pop-Location
        if ($temporaryRelease -and (Test-Path -LiteralPath $temporaryRelease)) {
            Remove-Item -LiteralPath $temporaryRelease -Recurse -Force -ErrorAction SilentlyContinue
        }
    }
}

# Dot-sourcing exposes the signing helpers for validation without starting a build.
if ($MyInvocation.InvocationName -ne '.') {
    $ErrorActionPreference = 'Stop'
    # Lets the build function tell explicit -KeystorePath from the default value.
    $script:GhostNetBoundParameters = $PSBoundParameters
    $exitCode = 0
    while ($true) {
        $failed = $false
        try { Invoke-GhostNetBuildAndRun } catch {
            Write-Host "`nBuild and run stopped: $($_.Exception.Message)" -ForegroundColor Red
            $exitCode = 1
            $failed = $true
        }
        # Unattended runs (-NoPause) report the failure and exit. Interactive runs go back to the
        # start menu after any error, including no connected device, so the user can try again.
        if (-not $failed -or $NoPause) { break }
        $answer = Read-Host "`nPress Enter to return to the main menu, or Q to quit"
        if ($answer -eq 'Q') { break }
        $exitCode = 0
        # -Mode is validated, so drop its validation before clearing it to show the menu again.
        (Get-Variable -Name Mode -Scope Script).Attributes.Clear()
        $script:Mode = $null
        $script:DeviceSerial = $null
    }
    if (-not $NoPause -and -not $failed) { [void](Read-Host 'Press Enter to close') }
    exit $exitCode
}
