# GhostNet

Android-first, offline-first messaging over nearby radios. Phones pass end-to-end encrypted messages to each other over Bluetooth LE (and later Wi-Fi Direct) with no internet and no server. Hackathon category: Frankenstein.

Product and engineering source of truth: [`GHOSTNET_KIRO_BLUEPRINT.md`](GHOSTNET_KIRO_BLUEPRINT.md). Decisions: [`docs/decisions/TDR-0001-technical-decisions.md`](docs/decisions/TDR-0001-technical-decisions.md). Risks: [`docs/risk-register.md`](docs/risk-register.md). Tests and results: [`docs/testing.md`](docs/testing.md).

## Status

| Feature | Status |
| --- | --- |
| Build foundation (M0): React Native app, Kotlin engine module, typed TurboModule bridge, check scripts | Implemented and tested (emulator). Physical-phone boot **not yet verified**. |
| Device identity (M1): Ed25519 + X25519 keys via Google Tink, Keystore-wrapped, persisted, fingerprint, onboarding | Implemented and tested (emulator, API 36). Physical phones **not yet verified**. |
| Premium network experience: onboarding, Network/Nearby/Messages/Identity tabs, ghost/radar visuals, identity editing, native diagnostics | Implemented; current checks in `docs/testing.md`. |
| Foreground BLE discovery (M2a): balanced scanning and random session broadcasts, permissions, real sightings, expiry, lifecycle cleanup | Experimental. Unit/bridge validation tested; two-phone radio behavior **not yet verified**. |
| GATT connections, messaging, pairing, relay, emergency broadcast | Roadmap (specs in `.kiro/specs/`). Not present in the app. |

GhostNet is an **experimental prototype**. Do not rely on it for safety-critical communication. It makes no claims of anonymity, guaranteed delivery, or production-grade security.

## Repository layout

```
.kiro/steering/      product, architecture, security, coding standards (Kiro steering)
.kiro/specs/         one spec per feature: requirements.md, design.md, tasks.md
docs/                decisions (TDR), risk register, testing
app/                 React Native (TypeScript) app
app/src/             UI only: screens, components, state, native bridge wrapper
app/android/app/     Android host app + thin Kotlin bridge (com.daemon.ghostnet.bridge)
app/android/ghostnet-core/   Kotlin engine library, no React Native dependency
```

## Requirements (verified on the development machine)

- Windows, PowerShell.
- Node 24.13.0 and npm 11.6.2 (React Native 0.88.1 needs Node `^22.13 || ^24.3 || >=26`).
- JDK: **Android Studio's bundled JBR 21** via `JAVA_HOME`. A JDK 26 on `PATH` is not used by the build. React Native recommends JDK 17; JDK 21 worked here.
- Android SDK at `ANDROID_HOME` with platform 36, build-tools 36.0.0, NDK 27.1.12297006, CMake 3.22.1.
- Gradle 9.4.1 is downloaded by the wrapper. AGP 9.2.1 and Kotlin 2.2.0 come from React Native 0.88.1.

## Build and run

Windows runners (same workflow as Wellzy):

- **`build-and-run.bat`**: choose Debug or Release, select a connected USB/wireless device or running emulator, build, install as an update, and launch. Debug starts/reuses GhostNet's Metro server in the background and forwards its port. Release prompts securely for the release-key passwords.
- **`build-and-save.bat`**: build Release, sign with the configured release key, and save a verified APK in `releases/`; no device is required and there are no mode/device menus. Existing APKs are preserved.

Both runners find the Android SDK/JDK and install locked JS dependencies if missing. The default release keystore matches Wellzy: `%USERPROFILE%\.keystore\markvii`. Override it with `-KeystorePath "C:\path\release.jks"`; use `-KeyAlias` if needed. Passwords are entered securely, never supplied as command-line arguments. Runner signing uses your release key without changing Gradle's existing test-signing setup. A signing-key mismatch stops installation and preserves the installed app's data.

```powershell
.\build-and-run.bat -Mode Debug -DeviceSerial emulator-5554 -NoPause
.\build-and-run.bat -Mode Debug -BuildOnly -NoPause
.\build-and-run.bat -Mode Debug -MetroPort 8082
.\build-and-save.bat -KeystorePath "C:\path\release.jks" -KeyAlias release
```

Debug Metro logs are in `app/metro.runner.out.log` and `app/metro.runner.err.log`. It remains running for Fast Refresh; the runner reuses it on the next launch. Use another `-MetroPort` if a different project already uses port 8081. Release APKs include JavaScript and need no Metro.

```powershell
cd app
npm ci                                    # install exact JS dependencies
npm start                                 # Metro, needed for debug builds (keep running)
npm run android:build                     # debug APK (all ABIs)
adb install -r android\app\build\outputs\apk\debug\app-debug.apk
adb reverse tcp:8081 tcp:8081
adb shell am start -n com.daemon.ghostnet/.MainActivity
```

Release APK (bundles JS, no Metro, no `INTERNET` permission):

```powershell
cd app\android
.\gradlew.bat :app:assembleRelease
```

The release build is signed with the template's debug keystore. It is for sideloading tests only.

## Checks

```powershell
cd app
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\check.ps1     # TS typecheck, ESLint, Prettier, Jest, Kotlin unit tests, Android lint (core), debug build
cd android; .\gradlew.bat :ghostnet-core:connectedDebugAndroidTest         # instrumented tests (Keystore, Tink, Room), needs a device or emulator
```

On-device smoke scripts (read their output, they report what the screen shows):

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\device-smoke.ps1   [-Serial <adb serial>]   # bridge call/event/error path
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\identity-smoke.ps1 [-Serial <adb serial>] [-Reset]   # identity persistence
```

### Known build pitfall

If you change `codegenConfig` in `app/package.json` after the first native build, delete `app/android/app/.cxx` before rebuilding. Otherwise CMake keeps its old configuration and the app ships without the GhostNet TurboModule (JS then reports `NATIVE_MODULE_UNAVAILABLE`).

## Permissions

The release app declares `BLUETOOTH_SCAN` (`neverForLocation`), `BLUETOOTH_ADVERTISE`, and `BLUETOOTH_CONNECT`, requested only when you start discovery. Bluetooth LE is optional so unsupported devices can still use identity. Release still has no `INTERNET`. Debug builds add `INTERNET`, `SYSTEM_ALERT_WINDOW`, and `ACCESS_LOCAL_NETWORK` for React Native developer tooling only.

## Try the current milestone

Create a local identity, then use **Find nearby devices** on Network or Nearby. Allow Nearby Devices when prompted. Enable Bluetooth if needed. A scan lasts one minute and stops when you background the app. Open discovery on a second physical Android phone to look for each other's session aliases. A sighting is unverified and does not establish a connection. Identity contains name editing, the fingerprint, and **Under the hood** diagnostics.

The Messages tab describes the next milestones; this build does not send messages. For judging preparation and honest Kiro evidence, see [`docs/hackathon-demo.md`](docs/hackathon-demo.md).

## Security and privacy notes

- Identity keys are generated with Google Tink 1.24.0: Ed25519 (signing) and HPKE DHKEM-X25519/HKDF-SHA256/AES-256-GCM (encryption, for later milestones).
- Key sets are stored encrypted with an AES-256-GCM key held in Android Keystore, in no-backup storage. Backup and device-to-device transfer of app data are disabled.
- Private keys never reach JavaScript. Logs go through a redacting logger that can only output event names and stable codes.
- If the Keystore key is lost, the app shows "Identity keys unavailable" and never creates a replacement on its own.

## Kiro usage

Steering files in `.kiro/steering/` constrain every Kiro session (scope, architecture boundaries, security rules, coding standards). Each feature has a spec in `.kiro/specs/<feature>/` with EARS requirements whose IDs (e.g. `IDN-5`) are referenced by tests. Hooks are planned once the build is stable (see coding standards).

## License

Not chosen yet. Required before public release (blueprint section 14).
