# GhostNet testing

Latest feature results are in **Pending feature completion (2026-11-28)** below. Earlier milestone sections record historical scope and do not describe the current feature set.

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

## Pending feature completion (2026-11-28)

Build: app 1.1 (versionCode 2), core 0.3.0, wire protocol 2, Room schema 2. Existing Windows/JBR 21 toolchain. Tests use real Tink cryptography; the transport in JVM simulations is explicitly fake and exists only in test sources.

| Executed check | Actual result |
| --- | --- |
| `npm.cmd run typecheck` | Passed. |
| `npm.cmd run lint` | Passed. |
| `npm.cmd run format:check` | Passed. |
| `npm.cmd test -- --runInBand --silent` | **49 passed in five suites.** Chosen-name rendering, explicit comparison confirmation, failed-send draft retention, broadcast review/confirmation, UTF-8 byte counts, bridge validation, history bounds, duplicate-tap guards, subscriptions and existing identity/discovery tests. |
| `:ghostnet-core:testDebugUnitTest` | **73 passed in nine suites, zero failures/errors.** Includes 19 mesh service scenarios and seven protocol/framing/routing tests. |
| `:ghostnet-core:lintDebug :app:lintDebug` | Passed. The existing pinned-dependency advisory is retained. |
| `:app:assembleDebug :app:assembleRelease` | Both passed, including generated TurboModule code and bundled release JavaScript. Release does not need Metro. |
| `:ghostnet-core:assembleDebugAndroidTest`, then `adb install -r` and `adb shell am instrument -w com.daemon.ghostnet.core.test/androidx.test.runner.AndroidJUnitRunner` | **24/24 passed** on the connected Pixel 7 Pro. Tests execute under the isolated core test package/UID, not the owner's GhostNet storage. |
| Merged release manifest inspection | minSdk 31, targetSdk 36; Bluetooth/camera/Wi-Fi hardware optional, no location permission, backup disabled, connected-device and cleanup services correctly declared. INTERNET is now required for local Wi-Fi sockets. |
| Final `git diff --check` | Passed after documentation completion; LF/CRLF notices are repository configuration notices. |

Early verification caught an Android Room test using `use` on a database that is not Closeable, a native build observing edits between compilation tasks, and Kotlin's ambiguous ConcurrentHashMap `contains` syntax. These were corrected and the final checks rerun successfully. A Bluetooth service-start timeout is translated into a domain failure so it cannot leave a JS promise pending as coroutine cancellation. Native framing still reports transport timeout separately from a delivery receipt.

### Native behavior covered by automated tests

- Signed chosen Unicode names and live rename; identical names never confer trust. An identity change on a live connection closes that session without adding or trusting the replacement.
- Matching live comparison on both sides; wrong code, unpaired sender, stale/reused QR and tampered packets rejected.
- Actual HPKE encryption, Ed25519 verification, authenticated context binding, local-body AEAD, and persisted Android keysets.
- A→C through B with no A/C link in the simulated topology; B cannot read the body. Relay disabled, queued restart recovery, route healing, duplicates, expiry and malicious receipts are covered.
- Delivered only from the original intended recipient. A receipt signed by a different trusted peer cannot upgrade the message.
- Offline trust removal fails/removes pending own packets. Pending-per-conversation limit and stable equal-timestamp history pagination are covered.
- Real Android SQLite schema 1→2 migration preserves the original profile bytes/name; atomic duplicate receive, allowed message-state transitions, expiry, and 205-row pagination are exercised against Room.
- Persistent own-broadcast rate limits and mute, redacted diagnostics with zero/unknown initial measurements, no names/IDs/bodies in runtime counters.

### Emulator behavior actually observed

AVD Pixel_7a, Android 16/API 36, x86_64. Cold boot with `-no-snapshot-load`, no data wipe. The existing install initially did not resolve its launch activity; an in-place `adb install -r` of the new release restored launch and retained the stored GhostPilot identity created on November 26. No new identity, fake peer, or sample conversation was injected.

- Release opens without Metro; Nearby and Messages show genuine empty states, chosen-name guidance, Wi-Fi controls, and the existing dark violet/ghost design.
- Native diagnostics detail returned core 0.3.0, protocol 2, app 1.1, identity READY, actual Bluetooth grants, camera/Wi-Fi not yet granted, zero queues/connections/counters, and null last-exchange times. No identity, name, message text, QR, or address appeared in the exported model.
- Background opt-in started `.bridge.GhostNetService` with `isForeground=true`, notification ID 7410, connected-device type `0x10`. It remained active after Home; turning the option off removed the service. The setting was restored to off.
- Discovery started through the new GATT service path and showed an actual countdown with zero connected peers. UIAutomator could not reach idle during the once-per-second countdown, so the active state was checked with a screenshot instead of treating a stale XML dump as evidence.
- Leaving the app without background opt-in and reopening showed DISCOVERY OFF and Find nearby devices, with no silent resume.

Previews: [identity after upgrade](previews/mesh-identity.png), [Nearby](previews/mesh-nearby.png), [Messages](previews/mesh-messages.png), [active scan](previews/mesh-scan.png). These are empty-state/emulator captures, not radio-delivery evidence.

The connected Pixel accepted the release upgrade with `adb install -r`, preserving app data, and the process started without a captured AndroidRuntime/ReactNativeJS startup error. Its keyguard was showing and input-restricted, so its UI was not unlocked or inspected. Physical UI acceptance is not inferred from the install.

After the last Bluetooth timeout/capacity and queue-expiry guards, both APKs and all 73 native unit checks/lint passed again, and the Pixel accepted that final APK. Reinstalling that final native revision on the emulator was blocked by `INSTALL_FAILED_INSUFFICIENT_STORAGE` (389 MB available). Android's cache trim did not free space; no app data or identity was wiped. The UI captures above are from the preceding 1.1 revision with the same JavaScript and feature flows. Final APK SHA-256: `3fe3912f50004598fc1bb58a4d7b0fcc23cc1c269bcb416215423ab5898e0137`.

### Remaining physical acceptance procedure

Use the same new build on each phone; protocol 1 and 2 do not interoperate. Preserve the existing signing key when upgrading. Keep internet/mobile data unavailable but Bluetooth/Wi-Fi enabled for the chosen transport; record model, Android version, transport, times, states, and failures.

1. **Two-phone BLE:** start discovery on both; verify each sees the exact chosen name, rename one, compare codes/scan a live QR, confirm on both, exchange messages and verify signed Delivered receipts. Try rejection, stale QR, trust removal, reconnect, and a recreated identity with the same name.
2. **Persistence:** queue to a previously paired offline recipient, force-stop the sender, relaunch, restore a route, and verify one received copy and one receipt. Interrupt a transfer and wait for expiry/resend as separate checks. Never reset the owner's identity for a smoke test.
3. **Three-phone relay:** pair A/C first and disconnect them. Pair B with A or C; establish A/B and B/C only. Send A→C and observe B's relay count plus C's receipt at A. Ensure diagnostics show no A/C direct link. Physically separate/shield or use controlled adapters so a hidden direct route cannot invalidate the result.
4. **Wi-Fi Direct:** Android 13+, allow Nearby Wi-Fi permission at use, enable the OS Location Mode required for DNS-SD, discover the other phone, accept Android's group dialog, and exchange the same encrypted protocol. Exercise disconnect, Bluetooth/Wi-Fi switch, denial, radio-off and stale discovery callbacks.
5. **Public reports:** review then explicitly confirm one public report. Check unverified labeling, duplicate suppression, rate-limit feedback, propagation and mute. No real emergency claim or third-party destination is needed.
6. **Lifecycle/diagnostics:** test permission revocation during transfer, Bluetooth/Wi-Fi shutdown, opt-in service stop action, default background stop, actual connected-link survival, Doze and OEM battery behavior. Compare diagnostic counters/reasons/timestamps with the actions. Check largest system fonts and reduced motion.

These multi-phone radio/camera and OEM cases remain **unverified**. No independent protocol audit has been performed. No light theme or automatic boot/force-stop restart is implemented; the accepted visual direction is dark violet and background operation is explicitly opt-in.

## Adaptive connections and conversation UX (2026-11-28)

App 1.2 / versionCode 3, core 0.4.0, wire protocol 2, Room schema 3. This section supersedes the older QR-led acceptance procedure above. Historical screenshots and results remain attached to their original builds.

| Executed check | Actual result |
| --- | --- |
| TypeScript, ESLint, Prettier | Passed. |
| JavaScript tests | **60 passed in six suites.** Includes explicit Connect/Accept, no camera/QR flow, draft retention through contact details, compact chat navigation and a picker enabling only the actual peer's live negotiated modes. Native bridge validation rejects inconsistent selected modes and malformed adapter lists; LAN does not request Bluetooth permission. |
| Native JVM tests | **83 passed in eleven suites, zero failures/errors.** Includes seven connection-policy cases, real loopback framed streams, simultaneous complete-frame ACKs, heartbeat expiry, mixed peer paths, manual selection/conflicts, consent without a false verified flag and a single-timestamp TTL regression. |
| Android lint (core and host) | Passed with zero errors; existing template/dependency advisories remain (2 core, 15 host warnings). No blanket baseline was added. |
| Node relay tests | **8 passed.** Fresh possession challenge, replay/bad authentication rejection, invite lookup, opaque frame/ACK forwarding, unauthorized route rejection, canonical size bounds, contact reconnection, disconnect cleanup, rate/capacity limits. |
| Pixel 7 Pro Android instrumentation | **26/26 passed.** Isolated core test UID; includes real Keystore/Tink persistence, Room 1→2 and 2→3 migration, retained profile/body/queue/retry values and native-to-Node relay authentication/encrypted frame exchange with transport ACK. Existing main-app storage was not cleared. |

The relay integration test uses two native clients with temporary real Tink keys and an ADB reverse tunnel to a local Node process. It tests key authentication, expected peer-ID binding, invite resolution, HPKE ciphertext round trip and ACK. It does not test public TLS hosting or complete two-phone chat. JVM domain tests cover consent, chat, receipts and adaptive selection with simulated links. No simulated peer is added to production data.

Early native checks caught the missing library network-state permission and a Windows lock on a generated classes JAR. Declaring the normal permission and running sequential Gradle tasks with the in-process Kotlin compiler resolved these. Review also tightened old-socket relay timeout recovery, stale NSD callbacks and LAN retry after a failed server start.

### Final builds and release UI smoke (2026-11-29)

Both `:app:assembleDebug` and `:app:assembleRelease` pass. After moving Connections above the Bluetooth empty state, TypeScript, ESLint, Prettier and all 60 JavaScript checks passed again and both APKs rebuilt. No native source changed in this final layout refinement, so the passing native/device checks above remain applicable.

The Pixel accepted the preceding 1.2 build with `adb install -r`, preserving identity/history; package metadata confirmed versionCode 3 and versionName 1.2. The phone was no longer attached for the final Nearby placement update. The final APK was installed and visually inspected on a separate workspace QA AVD (API 36, x86_64, 1080×2400); the existing Pixel_7a emulator data was untouched.

- Bundled release opens without Metro. A new local QA identity can be created; no sample peer, conversation or delivery was injected.
- Nearby shows Connections before the Bluetooth empty card. The expanded hub displays actual permission/capability states: Aware is unavailable on this emulator, Internet asks for a relay, and Bluetooth/Hotspot/Direct request access at use.
- Local Wi-Fi discovery starts without a Bluetooth permission dialog. The hub reports one active adapter while the peer counter remains zero. Its Stop control returns it to Off.
- The redesigned Messages empty state renders correctly with a clear next action and four-tab navigation. Focused chat, manual-mode availability, contact acceptance and draft retention are covered by JS tests; no new two-phone chat visual capture is claimed.
- APK inspection confirms app 1.2, minSdk 31, target/compileSdk 36, network permissions present and camera permission absent. APK signature verification passes with the existing Gradle test key. Private distribution signing remains available through the BAT runners.

Actual release captures: [Nearby](previews/adaptive-nearby.png), [connection capability states](previews/adaptive-connections.png), [LAN active / zero peers](previews/adaptive-lan.png), [Messages](previews/adaptive-messages.png).

Final release APK: `app/android/app/build/outputs/apk/release/app-release.apk`. SHA-256: `e7b25eae7635b12218897f0e0cc2fed605b3301c7edb2cebaea968849c3f5614`. Node/Metro helpers from the earlier run were no longer running after the resumed session; the dedicated QA emulator was stopped after inspection. No existing identity or app data was wiped.

### Physical acceptance still required

Use the same 1.2 build on both phones, preserve signing keys and existing identities, and record models, Android versions, selected modes and receipt evidence.

1. Start BLE on both, confirm the exact chosen names, tap Connect/Accept, exchange messages and inspect Delivered detail. Optionally compare the full live identity code on both and verify the separate badge. Reject/remove/reconnect without resetting identity.
2. On a reachable shared LAN, start Shared Wi-Fi on both. Check router client isolation, Wi-Fi off/rejoin, network loss and discovery restart. Adapter activity alone must not make an unrelated contact online.
3. Create a local-only hotspot, invite a live accepted contact, join with Android consent and exchange messages. Also test manual Wi-Fi details, cancellation, expiry, host stop and return to the original router. Radio concurrency varies by device.
4. Start Bluetooth Classic on both, accept discoverability/bonding, select an actual GhostNet candidate and exchange messages. Test denial, existing bonds, radio off and reconnection. Test Direct and Aware on supported hardware with their OS dialogs; unsupported or unavailable hardware must remain disabled.
5. With two genuine paths to the same peer, select Bluetooth manually and verify private traffic uses it in both directions. Disable that path: messages must queue even if Internet/Wi-Fi is live. Select conflicting fixed modes on opposite phones, then Auto to resolve. In Auto, remove the preferred path and observe fallback after actual liveness/close evidence. Add a third phone on a different path and confirm it does not create a path for the selected contact.
6. Deploy the broker behind valid public TLS, configure the same address on both phones, connect by invite and accept. Verify no history at the server, server restart/reconnect, invalid codes, wrong TLS and offline recipient queueing. Public deployment is not verified by local loopback checks.
7. Repeat three-phone Auto relay without a hidden direct sender/recipient link, then repeat background opt-in/stop, permission revocation, large system fonts, small/landscape screens and OEM battery constraints. Manual modes are direct-only; control traffic can use other established paths.

These radio/OEM/public-hosting cases and independent protocol review remain unverified. No measured throughput-based ranking, read receipts, default public relay, account recovery, anonymity or guaranteed delivery is claimed.

## Connection reliability, app 1.4 (2026-12-01)

App 1.4 / versionCode 5, core 0.5.0, wire protocol 2, Room schema 4. The Internet mode is removed. This section supersedes the 1.2 acceptance list above for the modes it covers. Everything in it was run in this session.

Devices: Moto G54 5G (USB, Android API 35) and Pixel 7 Pro (wireless ADB, API 37), on the same home Wi-Fi network.

| Executed check | Actual result |
| --- | --- |
| Native JVM tests (`:ghostnet-core:testDebugUnitTest`) | **89 passed, 0 failures/errors.** |
| Core Android instrumentation | **27/27 passed on each phone.** Includes Room 1→2→3→4 and 3→4 migration (Internet mode retired, contact identity and verified flags kept). The physical harness test skips without its coordinator argument. |
| TypeScript, ESLint, Prettier, Jest | Passed; **61 JS tests in six suites**, after the chat empty-state fix below. |

### Two-phone physical harness (real radios, real Tink, isolated test UID)

`scripts/physical-scenarios.py` with the coordinator on loopback 17990. Times are single observed runs, not guarantees.

| Case | Step | Result |
| --- | --- | --- |
| `recovery` | Local Wi-Fi + BLE both live, Auto | PASS (17.4 s setup) |
| | Moto Wi-Fi off → both select BLE | PASS, 21.1 s |
| | Bidirectional ciphertext + recipient-signed receipts over BLE | PASS, 15.8 s |
| | Wi-Fi on → Auto returns to Local Wi-Fi | PASS, 4.6 s |
| | Bidirectional delivery over Local Wi-Fi | PASS |
| | Forced BLE stop, native reconnect, cycle 1 / cycle 2 | PASS, 9.5 s / 16.2 s |
| `strict` | Manual Local Wi-Fi, Wi-Fi disabled while BLE stays live | Message queued; no BLE fallback. PASS |
| | Local Wi-Fi re-enabled | Queued message resumed over Local Wi-Fi, 2.5 s. PASS |

The first attempt failed before any radio step: the test package's QA identity reported `KEY_UNAVAILABLE` (its Keystore key was gone). Only `com.daemon.ghostnet.core.test` data was cleared and a new QA identity created. A second attempt failed because the Moto's OS Wi-Fi and Bluetooth were off; both were turned on and the runs above followed.

### QA sibling app UI check (`com.daemon.ghostnet.qa`, release, test signing)

Installed next to the owner's 1.3 app on both phones; the owner app and its data were not touched.

- Onboarding created `QA Moto` and `QA Pixel`.
- Nearby shows the six-mode grid. Wi-Fi Aware shows **Unavailable** on the Moto and Off on the Pixel. Local Wi-Fi and BLE switch to "On · auto reconnect" from Nearby without opening a chat.
- Each peer card showed `Local Wi-Fi · Live` and `Bluetooth LE · Live` after both modes were enabled on both phones.
- Connect on the Moto → "Connection request received" on the Pixel → Accept → "You're connected." on both.
- Chat header showed `Auto · Local Wi-Fi`. "Hello from QA Moto" arrived on the Pixel; the Moto bubble showed the delivered double tick.
- Not observed in the UI: the `Searching` badge state (both modes were already live) and a UI-level fallback.

Bug found and fixed: the empty chat state ("Start with a hello.") rendered mirrored left-to-right on Android. React Native inverts vertical lists with `scale: -1` on Android, and the empty state only undid `scaleY`. `ChatScreen.tsx` now applies the matching platform transform. JS checks pass and the QA APK was rebuilt (SHA-256 `48618aae75eddd960c53a6cd906471b56a43bc211a8537bbf82d542ffc72609a`), but the corrected empty state has **not yet been seen on a phone**: the only QA chat already contains a message.

### Still unverified in 1.4

- Bluetooth Classic, Wi-Fi Direct and Hotspot two-phone exchange.
- Wi-Fi Aware: unsupported on the Moto, so no pair test is possible with this pair.
- App-level background/Doze, OEM battery managers, walking out of range, three-phone relay, all radio concurrency combinations, independent protocol review.
- The owner's private-signed 1.4 update path (BAT runners) was not exercised.

Normal release rebuilt after the fix: `app/android/app/build/outputs/apk/release/app-release.apk`, `com.daemon.ghostnet` 1.4 / code 5, Gradle test signing, SHA-256 `11666b99e3dd49f6eb66835edcf4214401f65454830b35536b7fe403c9051abd`.

### Classic, Direct and Hotspot harness cases (2026-12-01)

New `--case classic|direct|hotspot` in `scripts/physical-scenarios.py` (not part of `all`; they need Android system dialogs). BLE carries consent and link policy; the mode under test is then selected manually, so delivery must use that mode. The harness test now reports Wi-Fi Direct state and has a `direct` connect command.

| Case | Result |
| --- | --- |
| `classic` | **PASS.** Moto found the Pixel, RFCOMM path authenticated on both, manual Classic agreed on both, bidirectional ciphertext with recipient-signed receipts tagged `BLUETOOTH_CLASSIC`. No pairing prompt appeared; the Moto already lists a bond to a device named "Bootloop", most likely the Pixel. Unbonded first-time pairing is therefore not verified. |
| `direct` | **PASS** on retry. The Moto found the Pixel's GhostNet DNS-SD service in 17.4 s. The Pixel showed Android's "Device connection" dialog; after Connect, the authenticated path was live on both in 28.1 s. Manual Direct was agreed on both; bidirectional ciphertext with recipient-signed receipts tagged `WIFI_DIRECT`. The Pixel's wireless ADB stayed connected. (The first attempt was stopped while the phones were in personal use.) |
| `hotspot` | **FAIL, partly fixed.** The Pixel hosted a local-only hotspot (2.4 GHz) and the signed invite reached the Moto over BLE. The first join hit `PERMISSION_REQUIRED`: `ConnectivityManager.requestNetwork` needs `CHANGE_NETWORK_STATE`, which no manifest declared, so **the app's Hotspot join could never have worked**. Fixed (below). After the fix Android's join dialog opened on the Moto but stayed on "Searching for device…" until the 30 s request timeout, twice. The hotspot appeared in the Moto's Wi-Fi scans only intermittently. Not yet tried: Moto hosting and Pixel joining (the Pixel reports STA+STA concurrency), or a longer join timeout. |

Harness note: running the full core instrumentation suite in `com.daemon.ghostnet.core.test` leaves the physical harness's stored QA identity with `KEY_UNAVAILABLE`. The suite's identity/Keystore tests share that test UID. This affects only the test package; clear its data before the next physical run. The owner app and the QA sibling use separate UIDs and Keystores.

Fix: `ghostnet-core/src/main/AndroidManifest.xml` now declares the normal permission `android.permission.CHANGE_NETWORK_STATE` (granted at install, no prompt), required by the Android reference for `ConnectivityManager.requestNetwork`. Core and host lint passed; the merged release APK lists the permission. Normal release rebuilt: `com.daemon.ghostnet` 1.4 / code 5, Gradle test signing, SHA-256 `bb75b25e2e700ddd8e8d46fd8af8c2645db3cc1c20cf6e8baa25e443a82a2311`. The QA sibling APK on the phones predates this fix.
## Auto mesh network (2026-12-02)

| Check | Result |
| --- | --- |
| `gradlew :ghostnet-core:testDebugUnitTest --offline` | Passed, 108 tests including `NetworkRolePolicyTest` (11), `NetworkOrchestratorTest` (4), `RadioEnablePolicyTest` (4). |
| `gradlew :app:compileDebugKotlin --offline` | Passed. |
| `npm run typecheck`, `eslint .`, `format:check`, `jest` | Passed, 63 Jest tests. |
| Physical devices | **Not run.** Role selection, Hub (host plus join), radio prompts and cross-hotspot relay are untested on hardware. The earlier hotspot case above still failed at the join step and this change does not address that. |

## Broadcast chat, alerts and network setup (`social-alerts-ux`)

| Check | Result |
| --- | --- |
| `gradlew :ghostnet-core:testDebugUnitTest :app:compileDebugKotlin :app:assembleDebug --offline` | Passed, 118 core unit tests including `ActivityAlertsTest` (10). |
| `tsc --noEmit`, `eslint .`, `jest` | Passed, 79 Jest tests (broadcast helpers, setup steps, viewed-screen reporting, pinned broadcast chat in Messages, Nearby setup). `prettier --check` still flags `KeyboardInset.tsx`, which was already unformatted before this change. |
| Physical devices | **Not run.** Needed: (1) system notification for a request, a message and a broadcast with GhostNet in the background and Keep connections in background on, tapping each opens the right screen; (1b) no notification for the chat or broadcast screen that is open; (2) no message text on the lock screen; (3) Android 13+ notification prompt appears only after "Turn on alerts"; (4) sender name and `#` tag match between two phones; (5) Wi-Fi settings and hotspot invite/join steps update the checklist live. |

