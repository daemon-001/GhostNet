# GhostNet

Android-first, offline-first messaging over Bluetooth and Wi-Fi. Internet messaging has been removed at the user's request. Nearby phones exchange encrypted private messages and carry packets for saved contacts. Hackathon category: Frankenstein.

**Demo site:** https://ghostnet.niteshk151617.workers.dev/

Product and engineering source of truth: [`GHOSTNET_KIRO_BLUEPRINT.md`](GHOSTNET_KIRO_BLUEPRINT.md). Decisions: [`docs/decisions/TDR-0001-technical-decisions.md`](docs/decisions/TDR-0001-technical-decisions.md). Risks: [`docs/risk-register.md`](docs/risk-register.md). Tests and results: [`docs/testing.md`](docs/testing.md).

## Status

| Feature | Status |
| --- | --- |
| Local identity, key protection, onboarding, editable name | Implemented; emulator and physical Pixel Keystore tests. |
| Premium dark violet UI, real names in Nearby, ghost/radar details | Implemented. A signed identity exchange carries the person's chosen name; random advertising aliases are never used as usernames. |
| BLE discovery and GATT frame transfer | Implemented, experimental; multi-phone radio acceptance remains unverified. |
| Connect / Accept pairing, optional full-code identity verification | Implemented; mutual signed consent and negative protocol tests. Accepting a contact saves their key; it does not verify the person. No QR or camera workflow. |
| Encrypted chat, signed delivery receipts, persisted history, retry/resend | Implemented; native crypto and simulated transport tests. |
| Store-and-forward relay, queue limits, expiry and relay switch | Implemented; three-node simulation. Physical three-phone acceptance remains unverified. |
| Per-chat Auto / manual connection picker | Implemented; actual authenticated paths to that peer, preference negotiation, conflict/queue states and heartbeat expiry tested. |
| Shared Wi-Fi, offline hotspot, Bluetooth Classic, Wi-Fi Direct, Wi-Fi Aware | Implemented, experimental; two-phone hardware/OEM acceptance remains unverified. Capability and permission gates are visible. |
| Background opt-in | Implemented; Android service limits and OEM acceptance apply. |
| Public nearby broadcasts, confirmation, mute, rate limits | Implemented. Broadcast text is public, signed, and explicitly unverified. |
| Room migrations, periodic cleanup, redacted diagnostics export | Implemented through schema 4. Checks and exact results are recorded in `docs/testing.md`. |

The current implementation contract is [adaptive connections](.kiro/specs/adaptive-connections/design.md), extending [mesh completion](.kiro/specs/mesh-completion/design.md). Decisions are recorded in TDR sections 13-14. App 1.5 (build 6) retains wire protocol 2 and Room schema 4. Install this build on both phones for the nearby broadcast chat, alerts and setup guidance.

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
server/              archived optional broker; no active app integration
scripts/             helper scripts used by the build runners
releases/            signed APKs saved by build-and-save.bat
GhostNet-site/      project website source (Astro)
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

Both runners find the Android SDK/JDK and install locked JS dependencies if missing. The default release keystore matches Wellzy: `%USERPROFILE%\.keystore\markvii`. Override it with `-KeystorePath "C:\path\release.jks"`; use `-KeyAlias` if needed. Passwords are entered securely, never supplied as command-line arguments. To skip the prompts, fill in the git-ignored `signing.local.json` in the project root (`keystorePath`, `keyAlias`, `storePassword`, `keyPassword`; an empty `keyPassword` reuses the store password, and empty values fall back to prompts). It stores the passwords in plain text, so keep it only on a machine you control; `-KeystorePath` and `-KeyAlias` on the command line override it. Runner signing uses your release key without changing Gradle's existing test-signing setup. A signing-key mismatch stops installation and preserves the installed app's data.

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

Release APK (bundles JS, no Metro):

```powershell
cd app\android
.\gradlew.bat :app:assembleRelease
```

Running Gradle directly signs the release build with the template's debug keystore, for sideloading tests only. Use `build-and-save.bat` to sign with your release key.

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

Bluetooth modes request Nearby Devices permissions when used. Hotspot, Wi-Fi Direct and Wi-Fi Aware require Android 13+ and request `NEARBY_WIFI_DEVICES` at use; unsupported phones retain available modes. Shared Wi-Fi does not require Bluetooth permission. Android may require Location Mode for Wi-Fi service discovery; GhostNet requests no location access and reads no coordinates. There is no camera permission.

Release declares normal socket/network/Wi-Fi permissions. No Internet messaging client, public endpoint, account system or analytics is configured. The normal INTERNET permission remains necessary for local TCP sockets. The connected-device foreground service runs only after opting into background connections. Radios are optional hardware. Debug adds developer-tooling permissions.

## Try the current milestone

1. Install the updated build on both phones, preserving the signing key used for the existing installation. Create a name or keep your existing identity; the database upgrade preserves it.
2. Tap **Find nearby devices** on both phones and allow Nearby Devices. Scans last one minute. After a connection, Nearby shows the name set on the other phone. Before that, it says **Nearby phone** / **Learning their name...**. Renaming in Identity updates live peers.
3. Tap **Connect** on one phone and **Accept** on the other. Open Messages once both have accepted. For stronger identity checking, open contact details > **Identity details** and compare the entire live code on both phones, then confirm on each. A chosen name is a label, not identity verification.
4. Open Messages and send text. **Queued**, **Sent to a nearby phone**, **Accepted by a relay**, and **Delivered** have distinct meanings. Only the intended recipient's signed receipt produces Delivered. Offline messages wait for a route; failed/expired messages have an explicit resend action.
5. For relay testing, first pair A with C, then disconnect A/C. Pair B with A or C and connect A/B plus B/C. Avoid a direct A/C link during the test. See the physical acceptance procedure in `docs/testing.md`.
6. Expand **Connections** in Nearby, or **Manage connections** in the chat picker. Start the desired adapters on both phones. Shared Wi-Fi discovers GhostNet on the same reachable LAN; router client isolation can block it. Hotspot can invite an existing connected contact with encrypted credentials, or join using the host's Wi-Fi details. Classic uses Android's discoverability/bonding dialog. Direct and Aware require supported Android hardware and may conflict with other Wi-Fi modes.
7. Messages pins a **Nearby broadcast** chat at the top. It shows public broadcasts with the sender's name and the first 4 characters of their fingerprint, and sends only after a review and explicit confirmation. Nearby shows a phone setup checklist and an Expanding network popup for each device. Identity > Network controls lets you allow notifications for requests, messages and broadcasts. Identity > Network controls contains relay, mute, and background opt-in. Identity > Under the hood contains measured counters and user-initiated redacted sharing.

By default, leaving the app stops radios and links. Background opt-in can keep existing connections active through an Android connected-device service; it does not create unlimited scans, bypass Doze, or restart a force-stopped app. For judging preparation and factual Kiro evidence, see [`docs/hackathon-demo.md`](docs/hackathon-demo.md).

## Auto and manual connections

The chat's connection pill opens Auto plus six local modes. A manual option is enabled only after that specific peer has an authenticated live path and supports preference negotiation. Being connected to a router alone never makes a peer online.

Auto prefers shared Wi-Fi, hotspot, Wi-Fi Direct, Wi-Fi Aware, Bluetooth Classic, then Bluetooth LE among usable paths. This is a transport priority, not a measured throughput claim. Losing a path lets Auto choose another; half-open negotiated links expire through signed heartbeats. A fixed selection on either phone restricts both directions. Conflicting fixed choices queue messages and ask the users to agree. Manual modes are direct-only and never silently fall back through another mode or relay. Auto retains store-and-forward when no agreed direct path exists.

## Discovery and automatic recovery

Nearby exposes six mode switches without opening a chat: Local Wi-Fi, Hotspot, Wi-Fi Direct, Wi-Fi Aware, Bluetooth Classic and BLE. A peer's **Live** badge means an authenticated path exists. **Searching** means both phones enabled that mode; it does not prove that a shared network or OS connection has been established. Expand a peer for hotspot invitations and advanced setup.

Enabled choices persist locally. Active discovery uses bounded windows and retries; LAN also watches Wi-Fi network changes. Explicitly stopping a mode disables its retries. Default backgrounding releases radios and resumes choices on return to the app; continuous background work still needs the existing opt-in service. Android reconnection and radio timeouts apply, so recovery is not promised to be instantaneous.

The previous self-hosted Internet client and controls have been removed. Schema 4 retires obsolete Internet preferences without dropping identities, verified contacts, message history or queues. Historical server source and tests are retained in `server/` as archived work.

## Security and privacy notes

- Identity keys are generated with Google Tink 1.24.0: Ed25519 (signing) and HPKE DHKEM-X25519/HKDF-SHA256/AES-256-GCM (private-message encryption).
- Key sets are stored encrypted with an AES-256-GCM key held in Android Keystore, in no-backup storage. Backup and device-to-device transfer of app data are disabled.
- Private keys never reach JavaScript. Logs go through a redacting logger that can only output event names and stable codes.
- If the Keystore key is lost, the app shows "Identity keys unavailable" and never creates a replacement on its own.
- Message bodies are AEAD-encrypted before entering Room. Names, trust, public IDs, timestamps, and routing metadata are not database-encrypted. Static recipient keys do not provide forward secrecy. See the [threat model](docs/threat-model.md).

## Kiro usage

Steering files in `.kiro/steering/` constrain every Kiro session (scope, architecture boundaries, security rules, coding standards). Each feature has a spec in `.kiro/specs/<feature>/` with EARS requirements whose IDs (e.g. `IDN-5`) are referenced by tests. Hooks are planned once the build is stable (see coding standards).

## License

Not chosen yet. Required before public release (blueprint section 14).
