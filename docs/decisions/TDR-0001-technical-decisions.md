# TDR-0001: Technical decisions for GhostNet

Status: **Accepted with answers (sections 10 to 12). Phase A proposals below are kept for the record; section 11 lists what changed during implementation.**
Scope: React Native workflow, native-module approach, Android versions, transports, cryptographic library, and the deferred decisions list.

Legend: **[Verified]** observed on this machine or in official docs during Phase A. **[Assumed]** my choice, reversible, flagged for your confirmation. **[Spike]** must be proven by a small experiment before anything depends on it.

## 1. Environment inventory (observed)

| Item | Observed | Notes |
| --- | --- | --- |
| Repository | Only `GHOSTNET_KIRO_BLUEPRINT.md`. **Not a git repository.** | `git init` is a Phase B / M0 step. |
| OS | Windows 10.0.26300 (reported by adb), PowerShell | |
| Node / npm | 24.13.0 / 11.6.2 | React Native `latest` (0.88.1 on npm) requires `^22.13 \|\| ^24.3 \|\| >=26`. Satisfied. |
| yarn, watchman | Not installed | Use npm. Metro works without watchman. |
| Global RN CLI | Not installed | `@react-native-community/cli` 21.0.0 (npm latest) needs Node >= 20.19.4. Use via `npx`. |
| React Native project | **None exists.** No workflow is installed. | Decision in section 2. |
| JDK on PATH | Oracle Java **26** | RN docs recommend JDK 17 and warn about newer versions. Do not use for Gradle. |
| `JAVA_HOME` | Android Studio JBR, OpenJDK **21.0.10** | Build with this. Untested with RN 0.88. See R-01. |
| `ANDROID_HOME` | `C:\Users\nites\AppData\Local\Android\Sdk` | `ANDROID_SDK_ROOT` unset (fine, deprecated). |
| SDK platforms | android-35, android-36, android-36.1 | RN docs require platform 35. |
| Build-tools | 35.0.0, 36.0.0, 36.1.0 | RN docs ask for 36.0.0. Present. |
| NDK / CMake | NDK 27.1.12297006, 28.2.13676358; CMake 3.22.1 | Needed for New Architecture codegen builds. |
| `cmdline-tools` | **Missing** (directory empty) | `sdkmanager` and `avdmanager` unavailable from CLI. Install via Android Studio SDK Manager. See R-02. |
| platform-tools | adb 36.0.2 | |
| Emulator | AVD `Pixel_7a`; system images android-36, android-36.1 | **No BLE or Wi-Fi Direct peers** in emulator. |
| Physical devices | **None attached** (`adb devices` empty) | See R-03. M0 "boots on a physical phone" cannot be verified yet. |
| Android Studio | AI-261.25134.95 | |
| Gradle | Not installed globally | RN template ships a Gradle wrapper. |
| Kiro CLI | 3.3.0 | See section 7. |

## 2. Decision: React Native workflow

**Decision [Assumed, matches blueprint default]:** React Native CLI (bare workflow), not Expo.
Create with `npx @react-native-community/cli init` pinned to the current stable RN at init time (npm `latest` is 0.88.1 today; confirm the template and docs at M0 start).

| Option | For | Against |
| --- | --- | --- |
| **RN CLI (chosen)** | `android/` is source-controlled and hand-editable. Custom Gradle modules and manifest entries need no config plugins. Matches the blueprint's "most predictable" guidance. | No Expo tooling. Upgrades are manual. |
| Expo dev build + prebuild | Good DX, managed upgrades. | `android/` is generated. Hand-written Kotlin modules and manifest edits need config plugins or fighting prebuild. Adds a layer between us and radio code. Expo is not installed. |
| Expo Go | None for us. | Cannot load custom native modules. Excluded by blueprint. |

Consequences: Gradle root is `app/android`. Do not mix Expo in later. Reversible before M0 ends, costly after.

## 3. Decision: native-module approach

**Decision [Assumed] [Spike in M0]:**

1. **All engine code lives in a Kotlin Android library module `:ghostnet-core` with no React Native dependency.** It holds identity, storage, crypto, routing, transports.
2. A thin **bridge** in the `:app` module exposes a typed API to TypeScript. It contains no business logic.
3. Bridge technology: **TurboModule with a TypeScript codegen spec** (`NativeGhostNet.ts`), Kotlin implementation. Events via the spec's event emitter support or `NativeEventEmitter`, whichever the pinned RN version supports cleanly.
4. **M0 must prove** (on a real build) one command round trip, one error path, and one native-to-JS event before further work builds on the bridge.
5. **Fallback:** if TurboModule codegen blocks progress, use a classic `ReactContextBaseJavaModule` through the interop layer. Because logic sits in `:ghostnet-core`, only the thin bridge changes.

| Option | Verdict |
| --- | --- |
| TurboModule + codegen (chosen) | Typed contract, current RN direction. Codegen toolchain adds build complexity. |
| Classic NativeModule | Simpler, but legacy. Kept as fallback. |
| JSI/C++ | Unneeded complexity. Rejected. |
| Logic inside the RN module | Rejected. Not unit-testable without RN and violates the architecture boundary. |

Things I could not confirm from the docs I fetched, so M0 must check: whether RN 0.88 requires the New Architecture (no legacy option), and the supported event-emitter pattern for Kotlin TurboModules.

## 4. Decision: Android versions

| Setting | Value | Status |
| --- | --- | --- |
| `minSdk` | **31** (Android 12) | [Assumed] |
| `compileSdk` / `targetSdk` | Whatever the RN 0.88 template sets (expected 35 or 36). Both platforms are installed. Record the value at M0. | [Assumed] |
| Test matrix | Emulator API 36 for logic/UI. Physical phones for every radio claim. | |

Why minSdk 31:

- Android 12 introduced the split `BLUETOOTH_SCAN`, `BLUETOOTH_ADVERTISE`, `BLUETOOTH_CONNECT` permissions. Below it, BLE scanning requires `ACCESS_FINE_LOCATION` and legacy `BLUETOOTH`/`BLUETOOTH_ADMIN` **[Verified, Android docs: bt-permissions]**. Starting at 31 means one permission model and no location permission for BLE.
- Fewer OS-specific code paths and a smaller device-test matrix for a hackathon prototype.
- Cost: excludes Android 11 and older phones. This matters for a disaster-communication product. Lowering minSdk later is additive (legacy permission branch) and does not change the protocol.

Facts that shape later milestones:

- Android 14 (API 34) and later require a declared foreground-service type plus matching permission. For nearby radios the candidate is `connectedDevice` with `FOREGROUND_SERVICE_CONNECTED_DEVICE`. Its prerequisites include holding a Bluetooth runtime permission or declaring a listed network-state permission **[Verified: fgs service-types]**. The same page suggests the Bluetooth scan API or CompanionDeviceManager as alternatives in some cases. Decide in the peer-discovery spec, not now.
- Wi-Fi Direct needs `NEARBY_WIFI_DEVICES` on API 33+, and `ACCESS_FINE_LOCATION` on API 32 and below. `discoverPeers`, `discoverServices`, and `requestPeers` also require **Location mode enabled** at the system level **[Verified: wifi-direct docs]**. With minSdk 31, devices on API 31 and 32 need location permission for Wi-Fi Direct (M6). Wi-Fi Direct sockets also need `INTERNET` **[Verified]**.
- `neverForLocation` on `BLUETOOTH_SCAN` filters some BLE beacons from scan results **[Verified]**. GhostNet scans for its own service UUID, which should be unaffected **[Spike in M2]**.
- Distribution: GhostNet is sideloaded for the hackathon. If it later goes to Google Play, the then-current target-API requirement applies. Not researched now.

Proposed `applicationId`: `com.daemon.ghostnet` [Assumed]. Change before first release only.

## 5. Decision: transports

| Transport | Role | Milestone | Notes |
| --- | --- | --- | --- |
| **BLE GATT** | Primary. Discovery, advertising, and packet transport. | M2 to M5 | Needs chunking, acknowledgement, and reassembly. A characteristic write is not a stream. |
| BLE L2CAP CoC | Optional throughput upgrade inside the BLE adapter. | Evaluate after M3 | API 29+. Device support varies. [Spike] |
| **Wi-Fi Direct** | Higher-throughput adapter. | M6 | Group formation prompts, single-group limits, and OEM quirks. Not guaranteed alongside BLE or home Wi-Fi on every phone. |
| NSD / mDNS | Optional. Only helps when devices share a LAN. | Deferred | Not an offline-scenario transport. Do not build for MVP. |
| Google Nearby Connections | **Not used.** | | Blueprint forbids a mandatory dependency. May be evaluated later as an extra adapter. |

BLE design constraints recorded now so specs inherit them:

- A legacy advertisement payload is very small. Advertise the GhostNet service UUID and a short non-identifying token. Exchange full identity after connecting. Rotating or hashed tokens are decided in the peer-discovery spec (privacy versus complexity).
- Each phone must be able to act as both scanner/GATT client and advertiser/GATT server. Peripheral advertising is not supported on every device. Capability must be read from the OS, not assumed.
- Android limits concurrent connections and throttles scan starts. Exact limits vary per device **[Unverified, R-05]**. The adapter must cap connections and back off.
- Duplicate-connection tie-break (both sides connecting to each other) is decided by deterministic peer-ID ordering. Detail goes in the peer-discovery design.
- Transport adapters expose capability and state honestly (unavailable, permission-denied, disabled, idle, discovering, connected).

## 6. Decision: cryptographic library

**Decision [Assumed] [Spike in M1]:** **Google Tink for Android** (`com.google.crypto.tink:tink-android`; latest on Maven Central at inspection: **1.24.0**; pin at M1 and record).

| Purpose | Primitive | Where |
| --- | --- | --- |
| Identity signatures | Ed25519 (Tink `PublicKeySign` / `PublicKeyVerify`) | M1 key generation, M4 use |
| Message confidentiality to recipient | Tink HPKE hybrid encryption using DHKEM X25519 with HKDF-SHA256 and an AEAD | M4 |
| Key-at-rest protection | `AndroidKeysetManager` with an AES-GCM master key in Android Keystore | M1 |
| Local message body encryption | Tink AEAD (AES-GCM), key wrapped by Keystore, message ID as associated data | M3/M4 |
| Fingerprints | SHA-256 over the canonical public identity encoding | M1 |

Rationale: maintained by Google, misuse-resistant APIs, built-in Keystore integration. Private keys never leave `:ghostnet-core`.

Why not hardware-backed Ed25519/X25519 directly in Keystore: algorithm availability differs by Android version and device, and I have not verified it **[Unverified]**. Tink keysets wrapped by a Keystore key give uniform behavior at minSdk 31.

Proposed message envelope (M4, **needs security review before implementation**): HPKE-encrypt the plaintext to the recipient's X25519 public key. Bind protocol version, sender ID, recipient ID, and message ID through the HPKE context info. The sender signs the canonical header plus ciphertext with Ed25519. Relays can verify the signature without reading content.
Known properties: HPKE base mode gives no forward secrecy against later recipient-key compromise, and signatures reveal the sender ID to relays. These are documented limitations, not bugs.

| Rejected option | Reason |
| --- | --- |
| libsodium via lazysodium-android | Valid fallback. Adds JNA and native binaries. Keep if Tink HPKE or Ed25519 fails the M1 spike. |
| Raw JCA/Conscrypt | Ed25519/X25519 availability and behavior vary by API level, and we would hand-compose protocols. Violates "never invent cryptography". |
| libsignal | Heavy, and I believe it is AGPL-licensed. Verify the license before reconsidering. |
| Noise framework | No vetted Android library identified. |

Identity encoding carries an `identity_version` so a later change of key types does not silently alter existing identities.

**Spike (first M1 task):** prove on the emulator and a JVM test that Tink 1.24.0 at minSdk 31 can generate and persist an Ed25519 keyset and an HPKE X25519 keyset wrapped by Keystore, and survive process restart. If not, switch to the libsodium fallback and update this record.

## 7. Kiro CLI capabilities (observed, v3.3.0)

- Commands: `chat`, `agent`, `crew`, `mcp`, `powers`, `settings`, `diagnostic`, `serve`, `update`, plus `login`/`logout`/`whoami`/`profile`.
- `chat` flags include `--model`, `--list-models`, `--agent`, `--effort`, `--resume`, `--trust-tools`, `--trust-workspace`, `--no-interactive`.
- `kiro-cli agent` manages custom agent configs. `kiro-cli crew` launches Kiro Crew (installs it on first use). I have **not** run it.
- **Specs** are three files per feature at `.kiro/specs/<name>/`: `requirements.md`, `design.md`, `tasks.md` **[Verified: kiro.dev/docs/specs]**. There is no `kiro-cli spec` subcommand in the installed help. Specs are produced through chat or by writing the files. The CLI docs table lists feature specs, bugfix specs, and quick spec for the CLI.
- **Hooks:** JSON files at `.kiro/hooks/<id>.json` (`version: "v1"`, `hooks[]` with `name`, `trigger`, optional `matcher`, `action` of type `command` or `agent`, optional `timeout`, `enabled`). Triggers include `PostFileSave`, `PreToolUse`, `PostToolUse`, `Stop` **[Verified: kiro.dev/docs/hooks]**. The blueprint's hook ideas map onto these. The full trigger list is a separate docs page I did not fetch. Check it before writing hooks.
- **Steering:** `.kiro/steering/*.md` with front-matter `inclusion` modes **[Verified: kiro.dev/docs/steering]**. The four GhostNet steering files use `inclusion: always`.
- Model list is available through `kiro-cli chat --list-models`. The default is `auto`.

## 8. Other decisions made now (small, reversible)

| Topic | Decision | Status |
| --- | --- | --- |
| Local database | Room (SQLite) in `:ghostnet-core`. Exported schemas. Migration tests from v2 onward. | [Assumed] |
| DB encryption | No SQLCipher in MVP. Relay queue holds ciphertext. Message bodies encrypted with Tink AEAD before storage. Revisit if metadata at rest matters. | [Assumed] |
| Backups | `allowBackup=false` and data-extraction rules excluding keys and DB. Keystore keys do not restore across devices. | [Assumed] |
| Package manager | npm (yarn not installed). | [Verified] |
| JS state | Zustand fed only by native events. | [Assumed, from blueprint] |
| JS navigation | React Navigation. | [Assumed, from blueprint] |
| JS styling | `StyleSheet`, not NativeWind (one less dependency). | [Assumed] |
| DI in Kotlin | Manual constructor injection. No Hilt/Dagger. | [Assumed] |

## 9. Decisions deferred (not needed for M0/M1)

| Decision | Needed by | Candidates |
| --- | --- | --- |
| Protobuf runtime | M3 | `protobuf-javalite`, Square Wire |
| QR generation/scanning library | M4 | CameraX + bundled ML Kit barcode model, or ZXing. Must work offline. |
| Kotlin lint/format tool | M2 | ktlint, Spotless. Android Lint is used for now (section 11). |
| Foreground-service strategy | M2 | `connectedDevice` FGS, scan API, CompanionDeviceManager |
| Advertised-ID privacy scheme | M2 | Static token, rotating token, hashed identity prefix |
| Emergency broadcast signing and rate policy | M7 | See `emergency-broadcast` spec |

## 10. Answers received (2026-11-15)

1. minSdk 31: **accepted.**
2. Package name: **`com.daemon.ghostnet`** (applicationId, namespace, Kotlin root package). Engine library namespace `com.daemon.ghostnet.core`, bridge package `com.daemon.ghostnet.bridge`.
3. Physical phones: **three available**, not attached during Phase B. Device acceptance stays unverified until they are.
4. **No git write commands in this workspace.** React Native was initialized with `--skip-git-init`. An empty `.git` directory (no commits) appeared in the workspace root at 14:27, before any Phase B command; it was not created by Kiro and has not been touched.
5. Relay policy (RTE-10): delegated to me. Decision recorded in section 12.

## 11. Phase B outcomes (Milestones 0 and 1)

| Topic | Outcome | Status |
| --- | --- | --- |
| RN project | `npx @react-native-community/cli@latest init GhostNet --directory app --package-name com.daemon.ghostnet --pm npm --skip-git-init --version 0.88.1` | [Verified] |
| Template defaults changed | Template set compileSdk 37 and build-tools 37.0.0, which are not installed. Changed to compileSdk 36, build-tools 36.0.0 (installed). minSdk 24 changed to 31. targetSdk 36 kept. The template's package directory `com/com.daemon.ghostnet` was moved to `com/daemon/ghostnet`. | [Verified] |
| Toolchain as resolved | Gradle 9.4.1 (wrapper), AGP 9.2.1, Kotlin 2.2.0, NDK 27.1.12297006, New Architecture on (`newArchEnabled=true`), Hermes on. | [Verified] |
| JDK | JBR OpenJDK 21.0.10 via `JAVA_HOME` builds debug and release. Risk R-01 closed for this machine. | [Verified] |
| Native-module approach (section 3) | TurboModule with codegen spec `app/src/native/NativeGhostNet.ts`, `codegenConfig` name `GhostNetSpec`, Java package `com.daemon.ghostnet.bridge`. Codegen `EventEmitter` properties generate `emitOn<Name>()` in the Java spec; events reach JS on the emulator. Fallback not needed. | [Verified on emulator] |
| INTERNET permission | Removed from the main manifest. Declared in `src/debug/AndroidManifest.xml` only, for Metro. Release APK declares none. | [Verified] |
| Kotlin lint/format tool | Android Lint on `:ghostnet-core` for now. ktlint/Spotless deferred: they add a Gradle plugin and a formatting pass over generated template code, which is outside M0/M1 scope. Revisit before M2. | [Decided] |
| Crypto spike (section 6) | Tink 1.24.0 on API 36 emulator: Ed25519 `NO_PREFIX` key set and HPKE (DHKEM_X25519_HKDF_SHA256, HKDF_SHA256, AES_256_GCM, `NO_PREFIX`) key set generate; raw 32-byte public keys come from `Ed25519PublicKey.getPublicKeyBytes()` and `HpkePublicKey.getPublicKeyBytes()`. Key sets are wrapped with `TinkProtoKeysetFormat.serializeEncryptedKeyset(..., RegistryConfiguration.get())` using `AndroidKeystore.getAead()` (AES-256-GCM key generated by `AndroidKeystore.generateNewAes256GcmKey`). libsodium fallback not needed. Physical-phone Keystore behavior still unverified (R-22). | [Verified on emulator] |
| Key storage design change | `AndroidKeysetManager` was not used, because it can generate a new key set when none is readable. GhostNet must never regenerate silently (IDN-5). Instead, key sets are explicit files in `noBackupFilesDir/ghostnet/identity/` written with `AtomicFile`, and loading never creates keys. | [Decided] |
| Room | 2.8.4 with KSP 2.2.0-2.0.2 (matches Kotlin 2.2.0). Schema v1 exported to `ghostnet-core/schemas/`. | [Verified] |
| Coroutines | kotlinx-coroutines 1.10.2, `api` dependency of `:ghostnet-core` because `StateFlow` is in its public API. | [Verified] |
| JS state | Zustand 5.1.0 (pinned). React Navigation not added yet: M1 has no navigation needs (YAGNI). | [Decided] |
| Identity loading state | Added `LOADING` to the identity states so the UI never shows a guessed state before Kotlin answers. | [Decided] |
| Backup | `allowBackup=false` plus `data_extraction_rules.xml` excluding all domains from cloud backup and device transfer. | [Verified in release manifest] |

### Dependencies added

| Dependency | Version | License | Why |
| --- | --- | --- | --- |
| `com.google.crypto.tink:tink-android` | 1.24.0 | Apache-2.0 | Identity keys, key-set encryption |
| `androidx.room:room-runtime` / `room-compiler` | 2.8.4 | Apache-2.0 | Engine database |
| `com.google.devtools.ksp` Gradle plugin | 2.2.0-2.0.2 | Apache-2.0 | Room annotation processing |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android` / `-test` | 1.10.2 | Apache-2.0 | Async engine work, tests |
| `junit:junit` | 4.13.2 | EPL-1.0 | JVM tests |
| `androidx.test:runner`, `androidx.test.ext:junit` | 1.7.0, 1.3.0 | Apache-2.0 | Instrumented tests |
| `zustand` (npm) | 5.1.0 | MIT | UI state store |

## 11a. Foreground discovery and network experience (2026-11-26)

- M2a implements scan/advertise sightings only. GATT, handshakes, and the full transport/frame adapter remain M2 follow-up work. The narrow `DiscoveryTransport` facade keeps radio access out of JS.
- Scan and advertise in balanced mode for at most 60 seconds, with a 10-second restart guard. Stop on background, Bluetooth changes, identity reset, and bridge invalidation. No foreground service and no automatic resume.
- Legacy advertisements use a custom 128-bit service-data UUID, protocol byte, and fresh random 64-bit alias per session (30 bytes including headers/flags). Filter on service-data UUID/version. Never include the display name, identity, or MAC address. Aliases are untrusted observations, not authentication or anonymity.
- The in-memory sighting table is capped at 64; observations age to KNOWN after 30 seconds, expire at 120 seconds on read, and are cleared before a new session. Kotlin uses a monotonic clock. No persistent peer identity exists before a handshake.
- Nearby Devices runtime permissions are requested together on first discovery action; no location permission is requested. See [Android Bluetooth permissions](https://developer.android.com/develop/connectivity/bluetooth/bt-permissions) and [bounded BLE scans](https://developer.android.com/develop/connectivity/bluetooth/ble/find-ble-devices).
- Existing dependencies suffice. Four tabs use a typed local navigation state with Android back handling; no navigation package is needed yet. Original ghost/icons use native views, system fonts load locally, radar pulses use the native animation driver and respect reduced motion/background state.
- Preserve the blueprint's dark violet direction; the generic design-skill suggestion of luxury serif/gold styling does not suit this product. No light theme is implemented in this slice.

## 12. Decision: relay policy (RTE-10)

**Decision:** in MVP, a node relays a direct-message packet only if the packet's sender signature verifies against an identity that the relay itself has paired with (`TRUSTED`), or the recipient is such an identity. Emergency broadcasts are relayed from any valid signed identity, under the stricter emergency rate limits and quotas.

Why: open relaying of any signed packet lets one stranger fill every relay queue (R-60, R-61). Pairing-gated relaying bounds that to people a user actually met. The cost is reach: in the three-phone demo B must be paired with A or C. That cost fits a demo of trusted nearby devices. Revisit after measuring queue behavior in M5. This makes `secure-pairing` a hard prerequisite for `mesh-routing`, which the milestone order already reflects.

## 13. Pending feature completion (2026-11-28)

The user's request to implement all pending features authorizes the consolidated implementation in `.kiro/specs/mesh-completion/`. Earlier milestone sketches are historical proposals where this section differs.

| Topic | Implemented decision and reason |
| --- | --- |
| Usernames | Keep names out of 30-byte BLE advertisements. Signed HELLO exchanges the actual chosen display name; Nearby uses that value, with a neutral unknown state before the exchange. Signed rename updates live connections. |
| Protocol | Version 2 bounded canonical binary framing in `MeshProtocol.kt`, instead of introducing protobuf/code generation for seven small packet kinds. Strict lengths/UTF-8, domain separation, signing, version rejection, and malformed-input tests remain required. Old versions do not interoperate. |
| Pairing review | Replace the unaudited six-digit SAS sketch with a 128-bit transcript comparison (eight groups of four hex characters). Both identity/nonce proofs and both explicit confirmations are required. Live QR validation is optional; it never auto-trusts. Review reasoning and limitations are in `docs/threat-model.md`; independent security review remains outstanding. |
| Crypto API validation | Tink 1.24 public Ed25519 and HPKE key construction/primitive APIs verified against the resolved library. Real-primitive round-trip, signature, context-binding, tamper, local-AEAD and Android persistence tests accompany the protocol. No unencrypted direct-chat milestone is shipped. See [Tink hybrid encryption](https://developers.google.com/tink/hybrid) and [digital signatures](https://developers.google.com/tink/digital-signature). |
| Storage | One explicit Room v1→v2 migration adds messages, peers, queue, seen records, and settings. The originally planned separate queue v3 is unnecessary because both features ship together. Existing profile/key files are preserved. Body AEAD; metadata remains plaintext. |
| Full storage | Reject new work at fixed limits; preserve pending own messages instead of evicting them. Completed history trims to 1,000 records plus pending rows. Seen cap 10,000; queue cap 1,000, origin quota 100. |
| Scheduling | Platform JobScheduler for deferred 15-minute maintenance while battery is not low, instead of adding WorkManager solely for expiry cleanup. No radio work in the job; no boot receiver or automatic restart. |
| QR dependency | `com.journeyapps:zxing-android-embedded:4.3.0`, Apache-2.0, bundled offline QR scanning/generation; no service/model download. Camera permission at scanner use. [Upstream project](https://github.com/journeyapps/zxing-android-embedded). |
| Transport interface | `MeshLink` moves whole opaque frames; separate `DiscoveryTransport` exposes sightings/permissions. This replaces the earlier generalized registry plan with the interfaces actually needed by BLE, Wi-Fi, and the test harness. |
| Wi-Fi Direct | DNS-SD service discovery, random tokens, framework connection dialog, sockets bound to the group interface. Android 13+ only to use Nearby Wi-Fi permission without requesting location; older devices retain BLE. Android Location Mode is still required for DNS-SD; no coordinates are read. [Android Wi-Fi P2P](https://developer.android.com/develop/connectivity/wifi/wifip2p), [service discovery](https://developer.android.com/develop/connectivity/wifi/nsd-wifi-direct). |
| INTERNET permission | Now present in release for local Wi-Fi Direct sockets, superseding the M0/M1 debug-only decision. No cloud endpoint, analytics, account service, or internet discovery. |
| Continuous operation | Explicit opt-in connected-device foreground service; non-sticky, user-stop action, no endless scan or force-stop restart. Default backgrounding stops radios. Scans still end after 60 seconds. Notification visibility follows Android's notification settings. |
| Public reports | Valid signatures from unknown identities may display/relay with an unverified label. Public text never claims E2E encryption. Own quota persisted (one/5 min, five/hour); received per-origin/global caps, 1-hour TTL, hop limit 4, priority after receipts, mute control. |
| Diagnostics | Native snapshots/events drive live facts; explicit detail/export uses an allowlist. Versions, permission states, measured exchange timestamps, rejection reasons, duplicates, and queue counts; no peer labels, IDs, bodies, addresses, keys or pairing data. Session counters reset on process restart. |

Physical multi-phone transport, camera, and OEM background acceptance remain separate from implementation and simulation. No independent audit, emergency-service availability, anonymity, or guaranteed-delivery claim is made.

## 14. Adaptive connections and chat (2026-11-28)

The user authorized seven supported modes, Internet through an included self-hosted relay, per-chat Auto/manual selection and simpler pairing without QR. These decisions supersede the no-backend and mandatory QR/code workflow in the original plan and section 13. App 1.2 / core 0.4.0 retains wire protocol 2; appended control kinds preserve existing DATA encoding. Both phones need this build for the new consent and manual-mode negotiation.

| Topic | Decision and practical limit |
| --- | --- |
| Selection | Pure native `ConnectionPolicy` uses actual authenticated paths to that peer, not local radio switches. Keep different modes simultaneously. Auto priority: shared Wi-Fi, hotspot, Direct, Aware, Internet, Classic, BLE. It is not a measured bandwidth score. |
| Manual mode | Persist per peer; signed revisioned preference exchange. Either fixed endpoint restricts both directions. Conflicting fixed choices queue. Manual is direct-only; Auto may store-and-forward. Control traffic remains separate from the selected private-message path. |
| Liveness | Signed session-bound PING/PONG with 15-second probes and a 45-second negotiated-path deadline, using Android elapsed realtime. Legacy peers keep their older liveness behavior. |
| Storage | Explicit Room v2→v3 adds preferences/revisions, verification flags, message mode and optional relay URL. Preserves identity, body bytes, pending packets and retries. Existing trusted schema-2 contacts remain code-verified. |
| Consent | Both users explicitly Connect/Accept. This establishes TOFU and key continuity, not verified human identity. Optional full-code comparison remains in contact details. UI labels Saved contact separately from Identity verified. Remove camera permission and ZXing dependency. |
| LAN / hotspot | NSD plus bounded acknowledged TCP; fixed port 8989 supports manual hotspot join through the private default gateway. A known live contact can receive an encrypted expiring hotspot invitation. Local-only hotspot and OS network consent use Android 13+ without location access. Router isolation and network concurrency can block a path. [NSD](https://developer.android.com/develop/connectivity/wifi/use-nsd), [local hotspot](https://developer.android.com/develop/connectivity/wifi/localonlyhotspot). |
| Classic | GhostNet-specific SDP UUID with RFCOMM framed streams and Android discoverability/bonding. Only actual GhostNet service candidates are offered. [Android Bluetooth connections](https://developer.android.com/develop/connectivity/bluetooth/connect-bluetooth-devices). |
| Aware | Android 13+, feature/availability gated; publish/subscribe and peer-specific network sockets. Ephemeral PSK bootstrap is not confidential discovery. Application HPKE remains authoritative. Hardware/OEM and concurrency acceptance is outstanding. [Wi-Fi Aware](https://developer.android.com/develop/connectivity/wifi/wifi-aware). |
| Internet | Explicit configured WSS, fresh Ed25519 challenge, temporary invite code and virtual per-peer links through an included no-history Node broker. No default public endpoint. Metadata and first-contact substitution limits documented. Docker/Caddy deployment supplied but not publicly deployed/tested. |
| Dependencies | `com.squareup.okhttp3:okhttp:5.4.0` (Apache-2.0), pinned for native WebSocket. Version 5.5.1 requires compileSdk 37, so retain the project's SDK 36 and compatible 5.4.0. Server `ws:8.23.1` (MIT), exact lockfile. ZXing removed. Caddy/Node container major tags need operator update policy. |
| UI | Focused chat without dashboard chrome, compact grouped bubbles/date separators, real delivery detail, expanding composer and in-memory draft retention. Auto/manual sheet uses peer facts and explains unavailable/conflicting modes. No invented presence, typing, read receipts or throughput. |

See `docs/testing.md` for actual executed checks. Physical multi-radio interoperability, OEM background behavior, public deployment and independent review remain separate acceptance work. This continuation was executed with Codex; repository Kiro artifacts do not prove a Kiro session.

## 15. Nearby controls and connection recovery (2026-11-29)

The user requested real two-phone stability tests, connection controls in Nearby, peer-specific shared/live path display, automatic fallback/reconnect, and removal of Internet. This supersedes section 14's optional Internet scope. App 1.4 / code 5 / core 0.5.0 retains protocol 2 and uses explicit Room schema 4 migration.

| Topic | Decision |
| --- | --- |
| Local scope | Six local adapters; remove the Internet client, bridge APIs, UI and direct OkHttp dependency. Keep legacy enum decoding/storage for migration and old message metadata. The server directory is archived source, not app infrastructure. INTERNET permission is still necessary for local sockets. |
| Desired state | Persist enabled local modes and revision in Room. Reconcile enabled adapters while foreground/background opt-in permits it. Temporary network/radio loss does not clear choices. Explicit Stop disables retries. No automatic boot/force-stop restart. |
| Discovery | Bounded BLE windows restart conservatively; LAN observes Wi-Fi network availability, caches bounded service candidates and retries resolution/dialing. Prefer local IPv4 where available and bind sockets to the actual Wi-Fi network. Classic retries known bonded GhostNet candidates. Direct/Aware keep Android capability/consent gates. |
| Honest peer paths | Append signed nonce-bound CAPABILITIES without changing existing DATA/LINK_POLICY encodings. Live paths require proof and completed mode exchange; Searching means shared enabled modes, not confirmed same-LAN membership. No measured throughput ranking or instant-reconnect promise. |
| BLE physical failure | On these phones, a GATT server callback also appeared for an outgoing shared ACL. Creating a phantom incoming session and timing it out could tear down the client. Create incoming sessions only after a valid subscription. Random alias tie-breaking avoids opposite dials; unique retry IDs prevent late closure callbacks targeting a new session. Redacted close reasons help diagnose radio failures. |
| Concurrency | Never await network ACKs under the shared domain mutex. Bounded ordered per-link control drains preserve handshake order and leave other radios responsive. Domain tests include a stalled Wi-Fi handshake alongside a working BLE conversation. |
| Receipt cache | A successfully handed-off signed receipt becomes idle until duplicate DATA requests it again. Route changes wake active pending work, not all historical receipt caches. This bounds repeated BLE traffic while preserving authenticated delivery and resend recovery. |
| QA isolation | The Moto's installed app uses the owner's private release certificate. Native physical tests use the separate core instrumentation UID; `-PghostnetQa=true` builds a clearly labeled sibling app (`com.daemon.ghostnet.qa`) with independent storage. No uninstall, identity reset or user history migration is used to bypass signing. Normal BAT runners retain their private-signing workflow. |
| Test evidence | Local loopback controls are confined to the opt-in instrumentation APK. The coordinator and scenario runner assert actual owned-device messages, signed receipts, selected modes and recovery; no fake production peers or receipt states. Exact results and unresolved acceptance remain in `docs/testing.md`. |

## 16. Auto mesh network (2026-12-02)

The user asked for a device-only network that forms by itself, extends through phones that can host and join at once, and shows no manual Wi-Fi or Bluetooth controls. Requirements, design and open tasks are in .kiro/specs/auto-mesh-network/.

| Topic | Decision |
| --- | --- |
| Radios | Android 10+ does not let apps switch Wi-Fi or Bluetooth on silently. The app detects the state every 3 s and shows the system prompt (Bluetooth enable dialog, Wi-Fi settings panel) while in the foreground, with back-off. It does not claim silent control. |
| Roles | Pure NetworkRolePolicy: Root hosts, Hub joins and hosts (needs isStaApConcurrencySupported()), Leaf only joins. Ties between two hosts go to the lower public ID. No wire change. |
| Hotspot adapter | Host and join state are separate. The old shared generation counter cancelled a host start when a join began, which blocked Hub behaviour. |
| Secrets | Hotspot password no longer crosses the bridge. |
| Permissions | Requested on app open after identity setup, at the product owner's request, instead of on a per-feature tap. |
| Dependencies | None added. |

