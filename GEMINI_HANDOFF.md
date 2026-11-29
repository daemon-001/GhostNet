# GhostNet handover to Gemini

Updated: 2026-11-29. Workspace: `D:\Workspace\Project\Android-Studio\GhostNet`.

## User instruction at handover

**Stop further development. The user requested this handover file so Gemini can continue.** No additional implementation or testing should be inferred as authorized for the departing agent. Resume work with Gemini under the user's direction.

The latest development objective was:

1. Test the two connected physical phones and fix unreliable connections.
2. Enable connection modes directly from Nearby, without opening a chat.
3. Show each peer's compatible/shared modes and actual connected paths.
4. Automatically select a healthy connection, fall back when it disappears, and reconnect when it returns.
5. Remove the Internet connection option.

The user is frustrated with the time spent testing. Prioritize a clear result and the remaining focused checks. Do not restart a broad redesign or claim that every mode is fully verified.

## Current implementation

- Android app **1.4**, version code **5**.
- Native core **0.5.0**, wire protocol **2**, Room schema **4**.
- React Native 0.88.1 / React 19.3 / TypeScript / Zustand; Kotlin native engine with Tink and Room.
- Keep the existing dark violet ghost/radar visual direction.
- The earlier 1.2/1.3 work already included encrypted chat, chosen-name discovery, mutual contact consent, optional full-code verification, signed delivery receipts, persistence, relay/store-and-forward, public broadcasts, diagnostics and background opt-in.

### Changes implemented in this session

**Nearby and modes**

- Added a compact six-mode switch grid in `app/src/components/NearbyConnections.tsx`.
- Nearby exposes Local Wi-Fi, Hotspot, Wi-Fi Direct, Wi-Fi Aware, Bluetooth Classic and BLE.
- Expanded peer details expose advanced connection/hotspot controls without entering chat.
- Peer chips distinguish **Live** from **Searching**. Searching means mutually enabled modes, not a proven shared LAN or established connection.
- Native peer paths become live after authentication and mode negotiation.
- Chat retains its Auto/manual picker. Manual mode remains strict; an unavailable manual path should queue messages instead of silently using another mode.

**Recovery and protocol**

- Persisted desired enabled modes and their revision in Room.
- Engine reconciliation runs roughly every three seconds while foreground or background opt-in permits it.
- Explicit Stop disables a mode; temporary radio/network loss preserves the desired choice.
- Default backgrounding releases radios; returning to the app resumes enabled choices. Continuous background operation still needs the existing opt-in service.
- Added signed session-bound `CAPABILITIES`, appended to packet kinds without changing DATA or LINK_POLICY encoding.
- LAN now observes Wi-Fi network availability, retains bounded NSD candidates, retries resolution/dialing, prefers usable local IPv4 and uses the actual Wi-Fi network for sockets.
- Registered stream links before their readers can dispatch incoming frames.
- Added retry maintenance for Classic/Direct and capability-gated recovery for other adapters.

**Physical-test fixes**

- Android reported GATT server connectivity even for an outgoing shared ACL. The previous code created a phantom incoming link and later closed it, disrupting the real link. Incoming BLE links are now created only after a valid CCCD subscription.
- Random advertisement token ordering avoids opposite simultaneous BLE dials.
- Every outgoing BLE attempt has a unique session ID, preventing a late disconnect from removing a returning connection.
- Transport ACK waits moved outside the shared MeshService mutex into bounded, ordered per-link control drains. A stalled Wi-Fi handshake should not lock out BLE.
- Only one heartbeat challenge is outstanding per session.
- Bluetooth idle liveness deadline is **45 seconds**; local Wi-Fi-family deadline is **20 seconds**. Active transport failures can close a path earlier. Do not promise instant switching.
- A signed receipt becomes an idle cache entry after successful handoff. Duplicate DATA reactivates it. Route changes no longer repeatedly resend all historical cached receipts; inactive caches are excluded from active backlog counts.
- Reconciliation now ensures the BLE GATT server exists even when discovery still says DISCOVERING. This addresses a forced GATT-server stop while scanning remains active.
- Added redacted BLE close reasons through the existing logger.

**Internet removal**

- Removed the Internet UI, native bridge APIs, Internet adapter implementation, its Android integration test and the direct OkHttp dependency.
- Active mode lists contain six local modes.
- Legacy `INTERNET` enum/history handling and the old storage column remain for migration/read compatibility, not as an available option.
- Schema 3→4 clears obsolete relay configuration and resets old Internet preferences to Auto without deleting identities/history/verified contacts.
- `server/` remains archived source; its README is marked accordingly. Do not reconnect it to the app.
- Android's normal `INTERNET` permission remains necessary for **local TCP sockets**. It is not evidence of an Internet messaging feature.

## Important files

| Area | Files |
| --- | --- |
| Current spec | `.kiro/specs/connection-reliability/{requirements,design,tasks}.md` |
| Engine/recovery | `app/android/ghostnet-core/src/main/kotlin/com/daemon/ghostnet/core/GhostNetEngine.kt` |
| Domain/selection | `.../core/mesh/MeshService.kt`, `ConnectionPolicy.kt`, `MeshProtocol.kt` |
| Persistence | `.../core/mesh/MeshStorage.kt`, `.../core/storage/GhostDatabase.kt` |
| BLE | `.../core/transport/ble/BleDiscovery.kt`, `BleMeshTransport.kt` |
| Other adapters | `.../core/transport/{LanTransport,StreamMeshLink,ClassicBluetoothTransport,WifiDirectTransport,AwareTransport,HotspotTransport}.kt` |
| Bridge | `app/android/app/src/main/java/com/daemon/ghostnet/bridge/GhostNetModule.kt` |
| Native TS shapes | `app/src/native/{NativeGhostNet,connections,connectionModes,mesh}.ts` |
| UI | `app/src/components/{NearbyConnections,ConnectionHub,ConnectionPicker}.tsx`, `app/src/screens/NearbyScreen.tsx` |
| Tests | `app/__tests__/`, `app/test-utils/connectionFixtures.ts`, native `ConnectionPolicyTest.kt` and `MeshStorageTest.kt` |
| Physical harness | native `src/androidTest/kotlin/com/daemon/ghostnet/core/transport/PhysicalConnectionsTest.kt` |
| Host controls | `scripts/physical-coordinator.mjs`, `scripts/physical-scenarios.py` |
| Documentation | `README.md`, `docs/threat-model.md`, TDR section 15, `.kiro/steering/` |

`.../core/` above means `app/android/ghostnet-core/src/main/kotlin/com/daemon/ghostnet/core/`.

## Verified results and limits

### Automated checks

- **88 native JVM tests passed**, zero failures/errors across eleven suites.
- **61 JavaScript tests passed** across six suites.
- TypeScript, ESLint and Prettier checks passed.
- Final normal Debug/Release builds and separate QA Release build completed successfully.
- Final Android lint tasks for core and host completed successfully; warnings remain.
- New schema-4 Android migration tests were compiled, but the complete current Android instrumentation suite still needs running. Do not reuse the older 26/26 result from the previous version as current schema-4 evidence.

### Actual two-phone evidence

Physical native tests use real Tink crypto and actual radios under an isolated test UID, not mocked transports or the owner's app storage.

Observed successes during this session:

- Authenticated Local Wi-Fi paths, chosen-name exchange, mutual contact consent.
- Encrypted messages and recipient-signed Delivered receipts in both directions over Local Wi-Fi.
- BLE established beside Wi-Fi; manual BLE agreed on both phones.
- Encrypted messages and signed receipts in both directions over BLE.
- BLE remained authenticated during a 25-second stability check and exchanged messages afterward.
- Auto upgraded from BLE to a live Local Wi-Fi path.
- Controlled Wi-Fi loss on the USB Moto fell back to BLE and exchanged messages successfully.
- Wi-Fi return reconnected automatically and upgraded Auto, followed by successful Wi-Fi delivery.

Latest focused recovery output before handover:

- Wi-Fi loss → both sides selected BLE: **16.48 seconds**.
- Subsequent bidirectional BLE delivery check passed: **10.73 seconds** after messages were submitted.
- Wi-Fi return → Auto selected Local Wi-Fi: **5.34 seconds**.
- Subsequent bidirectional Wi-Fi delivery check passed: **1.22 seconds**.

These are observed timings, not guarantees. Earlier attempts failed and led to the fixes above. Preserve that distinction.

### Still unfinished / not verified

1. The latest focused run was stopped at the user's handover request after the first forced `dropBle` command. **Two forced BLE-server recovery cycles are not yet signed off.** The reconciliation fix is implemented and unit checks pass; finish the physical assertion.
2. **Physical strict manual Wi-Fi queue/recovery testing is unfinished.** Unit tests cover no fallback and route healing. Run `--case strict` for device evidence.
3. The final six-switch Nearby UI has **not yet been visually checked on the phones**. Its JS tests pass. The native physical harness does not validate the whole React Native lifecycle/UI.
4. Bluetooth Classic, Wi-Fi Direct and Hotspot have not completed two-phone interoperability checks in this session.
5. Wi-Fi Aware reports **UNSUPPORTED on the Moto**; Pixel reports available/idle. An Aware pair test cannot succeed with this Moto as its second endpoint.
6. OEM background/Doze, actual walking out of range, all radio concurrency combinations and independent protocol review remain unverified.
7. Existing screenshots under `docs/previews/adaptive-*.png` are from the preceding 1.2 emulator checks, not final 1.4 phone screenshots.

The task checklist and `docs/testing.md` have not yet been fully reconciled with the final partial physical results. This handover is the more current checkpoint for this session.

## Phones and signing: preserve user data

| Phone | ADB serial | Android API |
| --- | --- | --- |
| Moto G54 5G, USB | `ZD222HP9MF` | 35 |
| Pixel 7 Pro, wireless | `adb-35181FDH3000PN-q3kRR0._adb-tls-connect._tcp` | 37 |

- Verify with `adb devices -l`; wireless identifiers can change.
- The Moto briefly became unauthorized. The user accepted the Android USB authorization prompt and it was restored.
- Do not repeatedly ask approval for already authorized ordinary ADB tests. Actual Android RSA/device authorization is a separate requirement if it becomes unauthorized again.
- Do not kill the global ADB server casually; it disrupts the wireless phone.
- Do not disable Wi-Fi on the wireless Pixel. Only the USB Moto was used for controlled OS Wi-Fi off/on tests, with restoration.
- Moto Wi-Fi was restored to enabled at handover. Bluetooth had also been enabled for testing.
- **Never uninstall or clear the owner's `com.daemon.ghostnet` data to solve a signing mismatch.** Do not reset its identity.
- The Moto's installed 1.3 app uses the owner's private release certificate, different from the Gradle test key. Its APK was pulled to `build/physical-tests/moto-installed.apk` and installed with `-r` on Pixel to align the initial baseline. No owner app was uninstalled or cleared.
- Native tests use `com.daemon.ghostnet.core.test`, with QA identities `QA moto` and `QA pixel`.
- The optional sibling app is `com.daemon.ghostnet.qa`, labeled **GhostNet QA**, built with `-PghostnetQa=true`. **This sibling UI app has not been installed on the phones yet.** Do not confuse it with the already installed core instrumentation APK.
- Existing owner app data and the older emulator's GhostPilot identity were preserved.

## Final artifacts at handover

All paths are relative to the workspace root.

| Artifact | Path / state |
| --- | --- |
| Normal release | `app/android/app/build/outputs/apk/release/app-release.apk` — app ID `com.daemon.ghostnet`, version 1.4/code 5, Gradle test signing |
| Normal debug | `app/android/app/build/outputs/apk/debug/app-debug.apk` |
| QA sibling release | `build/physical-tests/ghostnet-qa-1.4.apk` — separate ID `com.daemon.ghostnet.qa`, test signing |
| Core test APK | `app/android/ghostnet-core/build/outputs/apk/androidTest/debug/ghostnet-core-debug-androidTest.apk` |

Last verified release SHA-256:

`7aecc6b0ac735b5829b3128a633ebbe23face984aa2624888ed4e36430edd677`

Last verified QA sibling SHA-256:

`2b1c665785a026adc4e5ab5da27640d4f6a5336a6b3b2e9bf96bc74ffd4d2729`

Recheck metadata/hash if rebuilding. Building QA overwrites the usual release output temporarily; copy it aside before building normal again. The final output was restored to the normal app ID.

The existing `build-and-run.bat` / `build-and-save.bat` workflows remain. They sign distribution releases with the user's external private keystore, normally `%USERPROFILE%\.keystore\markvii`, via secure password prompts. Passwords are not stored here. Do not substitute the public test key for a private-signed owner update.

## Cleanup already performed

- Stopped the task-owned Python scenario runner.
- Stopped/force-stopped only `com.daemon.ghostnet.core.test` on both phones.
- Removed test ADB reverse mappings for port 17990 on both phones.
- Restored Moto Wi-Fi to enabled.
- Stopped the verified task-owned Node physical coordinator on loopback port 17990.
- Final Gradle build completed successfully; no further development was performed after the handover instruction.

The test APKs/files remain for Gemini. There should be no competing physical-test server or runner. Verify before resuming; do not broadly kill Java/Node/ADB processes.

## Suggested continuation order

1. Read this file and `.kiro/specs/connection-reliability/`.
2. Verify devices and current APK metadata.
3. Finish only the remaining focused `recovery` / `strict` assertions, then stop the harness.
4. Run the current regular Android instrumentation suite, especially schema 3→4 migration.
5. Install the QA sibling safely and verify the six Nearby switches, peer Live/Searching badges, consent and one actual chat. The existing owner install must remain intact.
6. Record exact remaining adapter/OEM limitations, update `docs/testing.md` and the current task checklist, and deliver a concise result. Do not describe all modes as production-ready.

## Build commands and Windows notes

Use `npm.cmd` and `npx.cmd` in PowerShell; bare `npm` can hit script execution-policy restrictions. Use explicit UTF-8 when editing with Python (`read_text(encoding='utf-8')`, `write_text(..., encoding='utf-8')`).

The existing toolchain is SDK 36 / JBR 21 at `C:\Program Files\Android\Android Studio\jbr`. Keep versions pinned. Gradle/ADB needed elevated sandbox execution in Codex; ordinary authorized commands should not prompt the user repeatedly.

From `app`:

```powershell
npm.cmd run typecheck
npm.cmd run lint
npm.cmd run format:check
npm.cmd test -- --runInBand --silent
```

From `app/android`:

```powershell
.\gradlew.bat :ghostnet-core:testDebugUnitTest :ghostnet-core:assembleDebugAndroidTest --no-parallel --max-workers=1 '-Pkotlin.compiler.execution.strategy=in-process' --console=plain
.\gradlew.bat :app:assembleDebug :app:assembleRelease :ghostnet-core:lintDebug :app:lintDebug --no-parallel --max-workers=1 '-Pkotlin.compiler.execution.strategy=in-process' --console=plain
```

Quote the dotted `-P` argument exactly; PowerShell previously split it when unquoted. Sequential tasks and the in-process compiler avoided a Windows generated-JAR lock. Do not broadly delete caches or kill unrelated IDE/Gradle processes.

QA sibling build:

```powershell
.\gradlew.bat :app:assembleRelease -PghostnetQa=true --no-parallel --max-workers=1 '-Pkotlin.compiler.execution.strategy=in-process' --console=plain
```

The root BAT runners use the normal application ID by default.

## Physical harness continuation

The native test uses real transports/crypto but sets engine foreground state directly. It is not a substitute for app UI/background acceptance. It only activates when its explicit coordinator argument is present. Its HTTP client is in instrumentation sources, not the production Internet feature.

1. Start `node scripts/physical-coordinator.mjs` from the workspace root on loopback 17990. For background helpers use `Start-Process -WindowStyle Hidden`, redirect logs under `build/physical-tests/`, and keep the exact PID.
2. Stop owner/QA app radio processes during core tests to avoid competing listeners on local port 8989; this does not mean clearing data.
3. Install the latest core test APK with `adb -s <serial> install -r <apk>` on both phones.
4. Grant only the **test package** its declared BLE scan/advertise/connect and Nearby Wi-Fi runtime permissions if missing.
5. Restore the tunnel on **each** device every run, especially after USB reconnection:

```powershell
adb -s <serial> reverse tcp:17990 tcp:17990
```

6. Reset coordinator queues only after both prior harnesses have stopped:

```powershell
Invoke-RestMethod -Uri http://127.0.0.1:17990/reset -Method Post -ContentType application/json -Body '{}'
```

7. Start one long-running instrumentation command per phone, concurrently, replacing `<role>` with `moto` / `pixel`:

```powershell
adb -s <serial> shell am instrument -w -e class com.daemon.ghostnet.core.transport.PhysicalConnectionsTest -e ghostnetPhysicalControl http://127.0.0.1:17990 -e ghostnetPhysicalRole <role> com.daemon.ghostnet.core.test/androidx.test.runner.AndroidJUnitRunner
```

8. From another process at the workspace root:

```powershell
python scripts/physical-scenarios.py --case recovery --usb ZD222HP9MF
python scripts/physical-scenarios.py --case strict
```

These focused cases seed their own LAN/BLE/consent/Auto setup. `--case all` also repeats basic exchange and a 25-second BLE stability check and takes longer. Keep timeouts bounded and read failure state rather than declaring an unsupported result a success.

9. The coordinator accepts POST `/command` JSON such as `{ "role": "moto", "type": "stop" }`; stop both roles at the end. Restore Moto Wi-Fi, remove port reverses and stop only the task-owned helper.

**Important:** instrumentation `OK (1 test)` only means the command harness exited cleanly. Acceptance assertions/results come from `physical-scenarios.py`, its printed PASS lines, and `build/physical-tests/results-*.json`. Earlier failures and interrupted runs remain there. Do not mistake an old JSON file for the latest run; a killed runner may not have written its final report.

Pixel API 37 sometimes returned a null accessibility root to `uiautomator dump` while the app was visibly running. Use `adb shell screencap -p /sdcard/<file>.png` followed by `adb pull`; do not interpret null XML alone as a crash. Raw screenshots/logs in `build/physical-tests/` are ignored test artifacts and should not be published indiscriminately.

## Repository constraints

- The working tree contains substantial uncommitted/untracked work from earlier sessions. Preserve it. **No git write commands/commits** were authorized; do not use reset/clean to simplify the workspace.
- No destructive owner app/device/emulator data operations.
- Root `.kiro` stays in the repository. Kiro artifacts are configured evidence, not proof that Kiro executed these Codex changes. Do not invent hackathon/Kiro usage claims.
- User authorization to test connected phones already exists; ask only for genuinely missing information or unavoidable device authorization.
- Internet removal is the latest requirement and overrides the earlier request to add a self-hosted relay.

Suggested prompt for Gemini: **"Read GEMINI_HANDOFF.md, preserve my existing identities and work, and continue the remaining focused checks and final UI validation. Do not restart the project or restore Internet messaging."**
