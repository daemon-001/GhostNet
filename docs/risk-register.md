# GhostNet Risk Register

Status: Phase A draft. Likelihood and impact are my judgement (L/M/H), not measurements. "Verified" means observed on this machine or in official docs during Phase A. Anything else is an open uncertainty that a spike or device test must resolve.

## A. Toolchain and build

| ID | Risk | L | I | Evidence | Mitigation / resolving action | Owner milestone |
| --- | --- | --- | --- | --- | --- | --- |
| R-01 | RN 0.88 + Gradle/AGP may misbehave on JDK 21 (JBR). RN docs recommend JDK 17. PATH `java` is JDK 26 and could be picked up by mistake. | M | M | Verified: JAVA_HOME=JBR 21.0.10, PATH java=26 | Build with `JAVA_HOME` JBR 21 explicitly in scripts. If build fails, install JDK 17 and set `org.gradle.java.home`. Record result in TDR. | M0 |
| R-02 | `cmdline-tools` missing, so `sdkmanager`/`avdmanager` unusable from CLI. Licenses dir exists. | H | L | Verified: directory empty | Install "Android SDK Command-line Tools" through Android Studio. Gradle can still build with present platforms and build-tools. | M0 |
| R-03 | No physical Android device attached. Emulator cannot test BLE, Wi-Fi Direct, or OEM behavior. | H | H | Verified: `adb devices` empty; only AVD Pixel_7a | User supplies at least 2 phones (3 for M5). Until then M0 "boots on physical phone" and all radio acceptance criteria stay **unverified** and are reported as such. | M0, M2+ |
| R-04 | New Architecture codegen, NDK, and CMake add build fragility on Windows (path length, toolchain mismatch). | M | M | NDK 27/28 and CMake 3.22.1 present | Keep repo path short, enable Windows long paths if needed, pin RN version, CI-style clean-build script in M0. | M0 |
| R-05b | No `watchman`, no `yarn`. | L | L | Verified | Use npm. Metro works without watchman. | M0 |
| R-05c | Project is not under version control. | H | M | Verified | `git init` first thing in Phase B (needs your OK). | M0 |

## B. Bridge and runtime

| ID | Risk | L | I | Mitigation | Milestone |
| --- | --- | --- | --- | --- | --- |
| R-10 | TurboModule event emission from Kotlin may differ between RN versions. | M | M | M0 spike proves call, error, event. Fallback to classic NativeModule via interop. Logic stays in `:ghostnet-core`. | M0 |
| R-11 | Metro/JS reload hides native process death bugs. | M | M | Test process death explicitly with `adb shell am kill` and force-stop. | M1 |

## C. Cryptography and identity

| ID | Risk | L | I | Mitigation | Milestone |
| --- | --- | --- | --- | --- | --- |
| R-20 | Tink 1.24.0 may lack or restrict Ed25519 or HPKE X25519 on Android, or require newer minSdk. Unverified. | L | H | M1 spike first. Fallback libsodium (lazysodium). TDR updated. | M1 |
| R-21 | Keystore key can be invalidated or lost (OEM bugs, factory-reset-like events, lock-screen changes, restore from backup). Identity becomes unreadable. | M | H | Explicit `KeyUnavailable` state, never silent regeneration, backups disabled, user-driven reset flow with warning that peers must re-pair. | M1 |
| R-22 | Keystore behavior differs by OEM (StrongBox availability, slow key generation, bugs on some Samsung/Xiaomi builds). | M | M | Do not require StrongBox. Measure keygen time. Device matrix. | M1, M4 |
| R-23 | HPKE base mode lacks sender authentication and forward secrecy. Proposed envelope is untested design. | M | H | Sign header+ciphertext. Security review before M4 implementation. Label "experimental". | M4 |
| R-24 | Relays learn sender, recipient, size, timing. | H | M | Documented limitation. Evaluate sealed sender-style metadata hiding post-MVP. No anonymity claims. | M4, M8 |
| R-25 | Clock skew makes valid packets look expired or immortal. | M | M | Bounded tolerance, max TTL enforced by relay, skew shown in diagnostics. | M5 |
| R-26 | QR pairing challenge can be shoulder-surfed or photographed. | M | M | Short expiry, single use, SAS comparison on both devices, rate-limited attempts. | M4 |

## D. BLE (device-specific, all unverified until device tests)

| ID | Risk | L | I | Mitigation | Milestone |
| --- | --- | --- | --- | --- | --- |
| R-30 | Some phones do not support BLE peripheral advertising (`isMultipleAdvertisementSupported` false). A device may only be able to scan. | M | H | Read capability at runtime, report in diagnostics, design flows so a scan-only device can still connect out. | M2 |
| R-31 | Android throttles scanning (start-count limits per window) and restricts background scans. Exact numbers vary by version/OEM. | H | M | Back-off, scan-mode policy, user-controlled start/stop, document measured behavior. | M2 |
| R-32 | Concurrent GATT connection limit varies by chipset and OEM (commonly single digits). | H | M | Connection cap in adapter, LRU eviction, measure per device. | M2, M5 |
| R-33 | GATT quirks: status 133, MTU negotiation failures, stale GATT cache, service discovery races, `onConnectionStateChange` oddities. | H | H | Serialize GATT operations, timeouts, retry with fresh `BluetoothGatt` and close properly, chunking with ACKs and reassembly. | M3 |
| R-34 | Throughput of BLE GATT is low. Large payloads and many relayed packets may take long. | H | M | Small packet cap, measure, optional L2CAP CoC. Do not promise speed. | M3 |
| R-35 | Duplicate simultaneous connections (A to B and B to A). | M | M | Deterministic initiator tie-break by peer ID. | M2/M3 |
| R-36 | `neverForLocation` may filter some advertisements. Verified in docs as filtering some beacons. | L | M | Test GhostNet's own service UUID on target phones. | M2 |
| R-37 | Randomized BLE addresses make device identity unstable at the radio layer. | H | L | Identity comes from authenticated GhostNet identity, never from BLE address. | M2 |
| R-38 | Advertised data can be observed by third parties and used for tracking. | M | M | Choose token scheme (rotating) in peer-discovery design. | M2 |

## E. Wi-Fi Direct (M6)

| ID | Risk | L | I | Mitigation | Milestone |
| --- | --- | --- | --- | --- | --- |
| R-40 | Wi-Fi Direct needs system Location mode enabled for discovery even with permissions granted. Verified in docs. | H | M | Detect and explain in UI. | M6 |
| R-41 | Connection prompts/invitations and group-owner negotiation may need user interaction and can drop home Wi-Fi on some devices. | H | M | Treat as optional adapter, BLE-only must remain functional. | M6 |
| R-42 | Requires `INTERNET` for sockets even though no internet is used. Verified in docs. | H | L | Declare only when adapter ships, explain in README. | M6 |
| R-43 | Single-group limits make 3-device topologies hard. | M | H | Spike early in M6. | M6 |

## F. Lifecycle and OS policy

| ID | Risk | L | I | Mitigation | Milestone |
| --- | --- | --- | --- | --- | --- |
| R-50 | Foreground-service rules (API 34+ types, background-start limits, notification permission on 13+). Verified `connectedDevice` prerequisites. | H | H | Decide service strategy in peer-discovery design. Do not promise always-on mesh. | M2 |
| R-51 | OEM battery managers kill background apps and radios (Xiaomi, Huawei, Samsung, Oppo etc.). | H | H | Document, surface guidance, show actual engine state, retry path. Measure on real devices. | M2+ |
| R-52 | Permission revoked or Bluetooth toggled mid-transfer. | H | M | Transport state machine closed over OS broadcasts, messages stay non-delivered. | M2, M3 |
| R-53 | Process death while queue non-empty. | M | H | All state in Room, idempotent restart, test with force-stop. | M3, M5 |
| R-54 | Doze delays timers and network callbacks. | M | M | No reliance on exact timers, WorkManager for deferred work only. | M5 |

## G. Routing and protocol

| ID | Risk | L | I | Mitigation | Milestone |
| --- | --- | --- | --- | --- | --- |
| R-60 | Flooding amplifies traffic, burns battery, enables DoS. | H | H | Hop limit, TTL, dedup, rate limits, bounded queue, per-peer quotas. | M5 |
| R-61 | Malicious peer fills relay queue. | M | H | Only relay packets with valid signatures from paired or known identities? Decision recorded in mesh-routing spec. Quotas per sender. | M5 |
| R-62 | Receipt loss leaves sender at `RELAYED` forever. | H | L | Honest UI. Expiry to `EXPIRED`. No guarantee claims. | M5 |
| R-63 | Duplicate delivery after transport switch or retry. | M | M | `SeenPacket` and idempotent insert keyed by message ID. | M5, M6 |
| R-64 | Schema or protocol changes break old installs. | M | M | Versioned packets, Room exported schemas, migration tests. | M1+ |

## H. Process and demo

| ID | Risk | L | I | Mitigation |
| --- | --- | --- | --- | --- |
| R-70 | Temptation to fake peers or relay in demo when hardware misbehaves. | M | H | Steering forbids it. Record a real backup run early. |
| R-71 | Hackathon time pressure leads to untested claims. | H | H | Feature status labels (implemented/experimental/roadmap) in README. |
| R-72 | Physical test matrix is small (maybe one OEM). | H | M | Report exact devices tested and avoid generalizing. |

## Status updates after Milestones 0 and 1 (2026-11-15)

| ID | New status | Evidence |
| --- | --- | --- |
| R-01 | Closed on this machine. JBR 21 builds debug and release. | `docs/testing.md` |
| R-02 | Open, low impact. Not needed so far. | |
| R-03 | Open. User has three phones; none attached yet. Every device criterion is reported as not verified. | |
| R-04 | Materialized once and documented. A CMake configure cache made before `codegenConfig` was added silently left the TurboModule out of the APK. Fix: delete `app/android/app/.cxx`. In README. | Build log, APK inspection |
| R-05c | Changed: no git writes allowed in this workspace (user instruction). Commits are the user's job. | |
| R-10 | Closed on emulator. Call, error code, and native event verified. | `device-smoke.ps1` |
| R-11 | Partly addressed. Release build: background `am kill` + relaunch keeps identity. Debug build: `am kill` did not end the process, so it proved nothing there. | `identity-smoke.ps1` |
| R-20 | Closed on emulator (API 36). Physical phones still to run instrumented tests. | Instrumented tests |
| R-21 | Mitigated and tested: lost or replaced Keystore key and missing or corrupted key sets give `KEY_UNAVAILABLE`, never a silent new identity. | Instrumented tests |
| R-22 | Partly closed: instrumented Keystore/Tink tests pass on Pixel 7 Pro (Android 17). Other vendors (Samsung, Xiaomi, etc.) still untested. | `docs/testing.md` |
| R-61 | Decision made: pairing-gated relaying (TDR section 12). | |

## New risks

| ID | Risk | L | I | Mitigation |
| --- | --- | --- | --- | --- |
| R-80 | Release APK is signed with the template's public debug keystore. Anyone can sign an "update". | H (if distributed) | H | Fine for local tests only. Create a private release keystore before any distribution. |
| R-81 | Uninstall or "Clear data" deletes the identity (expected, Keystore key and files are app-private). Users may not expect it. | M | M | Explain in onboarding/pairing UX (M4). |
| R-82 | npm reported dependency audit findings in the template's dev dependencies. Not reviewed. | M | L | Review `npm audit` before M8 release. |

## Unresolved assumptions pending your confirmation

2026-11-28: protocol 2 implementation and automated checks address the previously missing feature code. Physical multi-phone radio acceptance (R-03, R-72), an independent protocol review, and OEM background behavior remain open. The schema 1→2 migration is tested against an Android SQLite fixture. Direct Gradle APKs still use the test debug key; the existing BAT release runner preserves the owner's private-key signing workflow. See TDR section 13 and `docs/threat-model.md`.

None blocking. See TDR-0001 sections 10 to 12 for answers and decisions.

## Adaptive connection risks (2026-11-28)

| ID | Risk | Mitigation / current evidence |
| --- | --- | --- |
| R-90 | Simplified acceptance can be mistaken for verified identity. | Label Saved contact separately; explain TOFU and optional full-code comparison. Existing verified contacts preserve their flags. Independent protocol review remains open. |
| R-91 | Local Wi-Fi availability is mistaken for a route to another phone. | Native per-peer authenticated paths, signed policy revisions, manual conflict queues and heartbeat expiry. Mixed-mode and third-phone isolation tests pass. |
| R-92 | Android radio concurrency, network isolation and OEM lifecycle prevent an advertised mode from working. | Capability gates, explicit start/recovery controls, OS consent and documented physical acceptance. Two-phone new-adapter interoperability remains unverified. |
| R-93 | Relay hosting leaks metadata or implies an already deployed service. | No default endpoint; WSS outside debug loopback; no-history broker, bounds and server/native tests. Operator DNS/TLS/monitoring and public deployment remain outstanding. |
| R-94 | Manual chat mode is interpreted as turning all other radios off. | Document that manual constrains private direct traffic; policy/control links remain active. Users can explicitly stop adapters. |
| R-95 | Major-tag container images change independently of the dependency lockfile. | Node/npm dependency lock is committed as source; operators must pin and maintain deployment images before production use. |
