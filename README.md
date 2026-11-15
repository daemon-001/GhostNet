# GhostNet

Android-first, offline-first messaging over nearby radios. Phones pass end-to-end encrypted messages to each other over Bluetooth LE (and later Wi-Fi Direct) with no internet and no server. Hackathon category: Frankenstein.

Product and engineering source of truth: [`GHOSTNET_KIRO_BLUEPRINT.md`](GHOSTNET_KIRO_BLUEPRINT.md). Decisions: [`docs/decisions/TDR-0001-technical-decisions.md`](docs/decisions/TDR-0001-technical-decisions.md). Risks: [`docs/risk-register.md`](docs/risk-register.md). Tests and results: [`docs/testing.md`](docs/testing.md).

## Status

| Feature | Status |
| --- | --- |
| Build foundation (M0): React Native app, Kotlin engine module, typed TurboModule bridge, check scripts | Implemented and tested (emulator). Physical-phone boot **not yet verified**. |
| Device identity (M1): Ed25519 + X25519 keys via Google Tink, Keystore-wrapped, persisted, fingerprint, onboarding | Implemented and tested (emulator, API 36). Physical phones **not yet verified**. |
| Peer discovery, messaging, pairing, relay, emergency broadcast, diagnostics | Roadmap (specs in `.kiro/specs/`). Not present in the app. |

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

The release app currently declares **no** runtime permissions and no `INTERNET`. Debug builds add `INTERNET`, `SYSTEM_ALERT_WINDOW`, and `ACCESS_LOCAL_NETWORK` for React Native developer tooling only. Bluetooth permissions arrive with peer discovery (Milestone 2) and will be requested only when you start discovery.

## Security and privacy notes

- Identity keys are generated with Google Tink 1.24.0: Ed25519 (signing) and HPKE DHKEM-X25519/HKDF-SHA256/AES-256-GCM (encryption, for later milestones).
- Key sets are stored encrypted with an AES-256-GCM key held in Android Keystore, in no-backup storage. Backup and device-to-device transfer of app data are disabled.
- Private keys never reach JavaScript. Logs go through a redacting logger that can only output event names and stable codes.
- If the Keystore key is lost, the app shows "Identity keys unavailable" and never creates a replacement on its own.

## Kiro usage

Steering files in `.kiro/steering/` constrain every Kiro session (scope, architecture boundaries, security rules, coding standards). Each feature has a spec in `.kiro/specs/<feature>/` with EARS requirements whose IDs (e.g. `IDN-5`) are referenced by tests. Hooks are planned once the build is stable (see coding standards).

## License

Not chosen yet. Required before public release (blueprint section 14).
