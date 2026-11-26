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

## Results: Network experience and foreground discovery, M2a (2026-11-26)

Environment: existing Windows/Android Studio toolchain, React Native 0.88.1. AVD `Pixel_7a`, Android 16/API 36, x86_64. No physical phone was connected for this milestone. The saved emulator snapshot initially left ADB unauthorized; a cold boot with `-no-snapshot-load` restored access without wiping app data.

| Executed check | Result |
| --- | --- |
| `npm run typecheck` | Passed. |
| `npm run lint` | Passed with no JS warnings after moving static icon dimensions into styles. |
| `npm run format:check` | Passed. |
| `npm test -- --runInBand --silent` | 34 tests in 4 suites, all passed. Includes permission timing/denial, no automatic scan, native rename, message-development disclosure, malformed discovery data, event removal, and repeated-tap guarding. |
| `:ghostnet-core:testDebugUnitTest` | 47 tests in 7 classes, zero failures. Four added tests cover alias payload versions/lengths, deduplication, bounded capacity, and monotonic-clock aging. |
| `:ghostnet-core:lintDebug` | Passed. One advisory warns that a newer coroutines dependency exists; the existing pinned dependency is retained. |
| `:app:compileDebugKotlin` | Passed, including the generated TurboModule contract. |
| `:app:assembleDebug :app:assembleRelease` | Both built successfully, all configured ABIs. Release runs without Metro. Final build also includes a native ghost launcher icon and dark launch screen. |
| PowerShell parser on updated smoke scripts | No syntax errors. Complete smoke-script reruns were not performed; the flows below were exercised directly with ADB. |
| `git diff --check` | Passed; only Git's existing LF/CRLF notices were printed. |

### Emulator behavior actually observed

- Created `GhostPilot` through onboarding; no identity was created automatically. The system stores actual Tink/Keystore identity material and returns the fingerprint to the UI.
- Compared the sample fingerprint before and after repeated `adb install -r` updates of the release APK: unchanged. The background emulator was stopped after the final verification; no Metro server was required.
- Four tabs render correctly. Nearby, Identity, and diagnostics navigation were exercised; Messages explicitly discloses development status.
- First discovery action presented Android's Nearby Devices permission dialog. Denying it showed the retry guidance with no scan; subsequently allowing it started a real Android scan session with a countdown and an empty peer list.
- Captured an active session showing 60 seconds remaining, immediately backgrounded the app, reopened it, and observed `DISCOVERY OFF` and **Find nearby devices**. No automatic resume.
- Left a new scan in the foreground and checked after 61 seconds: `DISCOVERY OFF` and **Find nearby devices** were shown. The one-minute timeout was observed on the emulator.
- Measured dark-surface contrast: body text 16.42:1, secondary text 8.00:1, and accent labels 7.56:1. The first primary-button color measured 4.42:1 and was darkened; the final color measures 4.87:1.
- Identity -> Under the hood: Kotlin call passed with core 0.1.0; native event received; error-path check returned `INVALID_ARGUMENT`.
- Inspected screenshots at the default 1080x2400 display, approximately 375dp width (984x2100 at the original density), and a wide/short 2100x984 display. Content scrolls with the tab bar in normal layout. Display size was restored afterward.
- Original ghost and consistent dark violet styling render natively. Dashboard action was moved before metrics and the radar made more compact after inspecting the first screenshot.

Previews: [`onboarding`](previews/onboarding.png), [`network`](previews/network.png), [`nearby scan`](previews/nearby.png), [`small phone`](previews/small-phone.png), [`wide/short layout`](previews/landscape.png). The background-check image records the active scan immediately before backgrounding.

### Still unverified or outside this slice

Two-phone BLE discovery, physical-radio advertising reception, OEM lifecycle/battery behavior, permanent-denial recovery via Settings, Bluetooth shutdown/revocation mid-session, largest system text size, and the reduced-motion OS toggle still require device checks. Reduced-motion/background handling is implemented in the radar; its OS toggle was not exercised in this run. GATT connections, handshake/trust, encrypted messaging, relay, and emergency broadcast do not exist yet. No light theme is implemented.

## Windows runners (2026-11-27)

Added the Wellzy-style `build-and-run.bat` and `build-and-save.bat` entry points, backed by `scripts/build-and-run.ps1`. GhostNet additionally needs Metro for Debug; Release bundles JavaScript.

| Check | Result |
| --- | --- |
| PowerShell syntax parsing and `git diff --check` | Passed. |
| `build-and-run.bat -Mode Debug -BuildOnly -NoPause` | Passed: Gradle build, GhostNet package/universal-APK metadata, signature verification, and checksums. No ADB/device needed. |
| Release signing with a temporary JKS key and separate store/key passwords | Passed: re-signed the existing release APK, verified signature and alignment. The real release keystore was not accessed. |
| Existing release protection and wrong-password handling | Passed: existing APK remained unchanged; bad credentials left no final APK. |
| Hidden Metro startup and readiness on a temporary local port | Passed after fixing Windows PowerShell's byte-array response for `/status`; startup failures also clean up their own process. |
| Metro project-root isolation | Passed: a server for another project root is rejected. Test servers and signing fixtures were cleaned up. |

Device selection/install/launch and interactive signing with the owner's real key were not exercised in this runner check. The new runners preserve installed app data on signing/version mismatches and never uninstall automatically.
