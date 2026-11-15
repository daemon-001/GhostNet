# GhostNet testing

Rule: a result is only listed here if the command was actually run. Emulator results are never presented as physical-device results, and simulated tests are never presented as radio results.

## Test levels

| Level | Where | Command (from `app/`) |
| --- | --- | --- |
| TypeScript type check | `tsc --noEmit` | `npm run typecheck` |
| Lint and format | ESLint, Prettier | `npm run lint`, `npm run format:check` |
| JS unit/UI | Jest + react-test-renderer, native module mocked | `npm test` |
| Kotlin unit (JVM) | `:ghostnet-core/src/test` | `cd android; .\gradlew.bat :ghostnet-core:testDebugUnitTest` |
| Android lint | `:ghostnet-core` | `cd android; .\gradlew.bat :ghostnet-core:lintDebug` |
| Kotlin instrumented | `:ghostnet-core/src/androidTest`, real Keystore, Tink, Room | `cd android; .\gradlew.bat :ghostnet-core:connectedDebugAndroidTest` |
| On-device smoke | `scripts/device-smoke.ps1`, `scripts/identity-smoke.ps1` | see README |
| All fast checks | `scripts/check.ps1` | see README |

## Results: Milestones 0 and 1 (2026-11-15)

Environment: Windows 10.0.26300, Node 24.13.0, JBR OpenJDK 21.0.10, Gradle 9.4.1, AGP 9.2.1, Kotlin 2.2.0, React Native 0.88.1. Emulator: AVD `Pixel_7a`, Android 16 (API 36), x86_64. **No physical phone was attached during these runs.**

| Check | Result |
| --- | --- |
| `scripts/check.ps1` (typecheck, ESLint, Prettier, Jest, Kotlin unit, core lint, debug build all ABIs) | All steps passed |
| Jest | 19 tests, 3 suites, all passed |
| Kotlin JVM unit tests | 43 tests, 6 classes, 0 failures (BridgeSelfTest 4, GhostNetCore 2, DisplayName 8, PublicIdentity 8, GhostLog 4, IdentityRepository 17) |
| Kotlin instrumented tests on emulator | 20 tests, 0 failures (TinkIdentityKeyProvider 10, IdentityPersistence 4, DeviceProfileDao 6). The first run had 1 failure caused by a wrong expected value in the test (`UPDATE_FAILED` instead of the more specific `NO_ROW`); the test was corrected and the rerun passed. |
| `:app:assembleRelease` (x86_64) | Built. Merged manifest: minSdk 31, targetSdk 36, `allowBackup=false`, `dataExtractionRules` set, no `INTERNET`, no runtime permissions. |
| Bridge smoke (`device-smoke.ps1`, debug, emulator) | Screen showed "Core version: 0.1.0", "Kotlin call: Passed", "Kotlin event: Passed: native event received", "Error path: Passed: INVALID_ARGUMENT returned". |
| Identity smoke (`identity-smoke.ps1 -Reset`, debug, emulator) | Fresh install showed onboarding. Same fingerprint after create and after force-stop + relaunch. `am kill` did **not** end the debug process (still running), so that step proved nothing. Reset returned to onboarding. Only GhostNet log line: `identity.created version=1`. |
| Identity smoke (`identity-smoke.ps1`, release APK, emulator, no Metro) | Same fingerprint after create, after force-stop + relaunch, and after background `am kill` (process confirmed gone) + relaunch. |

### Acceptance criteria status

Milestone 0 (blueprint section 11):

| Criterion | Status |
| --- | --- |
| App boots on a physical phone | Verified on Pixel 7 Pro, Android 17 (debug build). Release build on a phone not yet run. |
| Kotlin native module callable from TypeScript | Verified on emulator: call, error code, and native-to-JS event. |
| Local scripts run lint, type checking, tests, Android build | Verified (`scripts/check.ps1`). No CI. |
| Steering files and initial specs committed | **Not done.** Files exist; no git writes were made, per instruction. |
| Clean checkout builds with documented steps | Partly verified: built from this working tree with the README steps. Not tried from a fresh clone. |
| No networking feature is falsely shown as working | Verified by UI tests and on screen: "Not implemented yet". |

Milestone 1:

| Criterion (spec `device-identity`) | Status |
| --- | --- |
| 1. Fresh install `UNINITIALIZED`; create gives `READY` and fingerprint | Verified (Jest, JVM, emulator smoke) |
| 2. Same Public ID and device ID after force-stop and relaunch | Verified (instrumented `identitySurvivesRestart`, emulator smoke debug and release) |
| 3. Keyset or Keystore key lost: `KEY_UNAVAILABLE`, no new identity | Verified (instrumented tests delete the Keystore key, delete or corrupt keyset files) |
| 4. Private key bytes absent from logs, bridge, Room | Verified by design and tests: provider API has no private-key accessor; bridge map has public fields only; JVM test checks logs and snapshot; instrumented test shows stored key sets are encrypted. |
| 5. Invalid display names rejected | Verified (JVM `DisplayNameTest`, Jest error-message test) |
| 6. Second create fails with `IDENTITY_EXISTS` | Verified (JVM, instrumented DAO `ABORT`) |
| 7. Killed during creation leaves no partial identity | Verified by simulation (orphan keys without a row are deleted on load; failed insert rolls back keys). Not tested by killing the process at that exact instant. |
| 8. Tests ran and are reported | This document |

## Physical-device procedure (to run when phones are attached)

Record device model, Android version, build type, and the script output for each phone.

1. `adb devices` and note each serial.
2. Debug build: start Metro (`npm start`), then per phone:
   `scripts\device-smoke.ps1 -Serial <serial>` and `scripts\identity-smoke.ps1 -Serial <serial>`.
   `adb reverse` is per device. Running two phones at once is fine; Metro serves both.
3. Release build: `scripts\identity-smoke.ps1 -Serial <serial> -Apk android\app\build\outputs\apk\release\app-release.apk` (build release for all ABIs first: `.\gradlew.bat :app:assembleRelease`).
4. Instrumented tests on a phone: `$env:ANDROID_SERIAL="<serial>"; .\gradlew.bat :ghostnet-core:connectedDebugAndroidTest`. This is the real check of Tink + Keystore on that vendor's Keystore (risk R-22).
5. Manual: Settings > Apps > GhostNet > Force stop, reopen, confirm the fingerprint is unchanged.

### Physical-device results

| Date | Device | Android | Build | Test | Result |
| --- | --- | --- | --- | --- | --- |
| 2026-11-15 | Google Pixel 7 Pro (`cheetah`), arm64-v8a | 17 (API 37), build CP3A.261005.002.A1, patch 2026-10-05 | debug test APK | `connectedDebugAndroidTest` (real Keystore, Tink, Room) | 20/20 passed |
| 2026-11-15 | same | same | debug, Metro | `device-smoke.ps1` | App booted. Kotlin call passed, native event received, error path returned `INVALID_ARGUMENT`. An identity created by the phone's owner already existed and was shown with its fingerprint. |
| 2026-11-15 | same | same | debug | `identity-smoke.ps1` (first version) | **Invalid run.** The notification shade was open, so UI dumps were empty. The old script then typed `SmokeTest` and sent Escape and Home key events to the system UI. It found no tap targets, so no taps were sent. The script has since been fixed (below). No result recorded. |

Script fixes after that run: default mode no longer uninstalls (owner's identity kept); only GhostNet's own UI nodes are read; every tap, text, or key event is preceded by a check that GhostNet is the focused window, otherwise the script exits with code 2 before sending input.
