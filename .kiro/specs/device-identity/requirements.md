# Spec: Device Identity (Milestone 1)

Status: **Implemented for Milestone 1 (emulator-verified). Physical-device verification pending.** See `tasks.md` and `docs/testing.md`.
Depends on: Milestone 0 (bridge round trip proven). Shares the Room database foundation with `message-persistence`.

## Goal

On first launch the app creates a stable device identity: a random device ID, a cryptographic identity key set, and a user-editable display name. The same identity survives app restarts and process death. Private keys never leave Kotlin.

## User stories

- As a user, I choose a display name and the app creates my identity without an account or internet.
- As a user, I reopen the app and I am still the same identity.
- As a user, if my identity cannot be read, the app tells me instead of silently creating a new one.
- As a user, I can see a short fingerprint of my identity to compare with a friend.

## Terms

- **Device ID**: random 128-bit UUID, created once, local label only.
- **Public identity**: canonical byte encoding of `identity_version`, Ed25519 public key, and X25519 (HPKE) public key.
- **Public ID**: SHA-256 of the public identity bytes (32 bytes). Used as peer identifier everywhere.
- **Fingerprint**: first 16 bytes of the Public ID rendered as 8 groups of 4 hex characters.

## Functional requirements (EARS)

| ID | Requirement |
| --- | --- |
| IDN-1 | WHEN the engine starts, THE SYSTEM SHALL report `LOADING` until persisted state has been read. WHEN no identity exists, THE SYSTEM SHALL report state `UNINITIALIZED` and SHALL NOT generate keys until `createIdentity(displayName)` is called. |
| IDN-2 | WHEN `createIdentity` is called with a valid display name, THE SYSTEM SHALL generate a random device ID, an Ed25519 signing key set, and an X25519 HPKE key set using Tink, and persist them. |
| IDN-3 | THE SYSTEM SHALL protect private key sets by wrapping them with an AES-GCM key held in Android Keystore (Tink `AndroidKeysetManager`). |
| IDN-4 | WHEN the app restarts, THE SYSTEM SHALL load the existing identity and report `READY` with the same Public ID. |
| IDN-5 | IF the stored key sets cannot be unwrapped or the Keystore key is missing or invalid, THEN THE SYSTEM SHALL report `KEY_UNAVAILABLE` and SHALL NOT create a replacement identity. |
| IDN-6 | WHEN the user explicitly calls `resetIdentity(confirmToken)` from the `KEY_UNAVAILABLE` or `READY` state, THE SYSTEM SHALL delete the old identity data and return to `UNINITIALIZED`. The UI SHALL warn that paired peers must re-pair. |
| IDN-7 | WHEN `createIdentity` is called while an identity exists, THE SYSTEM SHALL fail with `IDENTITY_EXISTS` and change nothing. |
| IDN-8 | THE SYSTEM SHALL validate display names: trimmed, 1 to 32 Unicode code points, no control characters. Invalid names fail with `INVALID_DISPLAY_NAME`. |
| IDN-9 | WHEN `setDisplayName` is called with a valid name, THE SYSTEM SHALL persist it without changing keys, device ID, or Public ID. |
| IDN-10 | THE SYSTEM SHALL expose to TypeScript only: state, device ID, display name, public identity bytes (base64), Public ID (hex), fingerprint string, `identity_version`, created timestamp. |
| IDN-11 | THE SYSTEM SHALL NOT expose private key material, key set bytes, or the Keystore alias contents to TypeScript or logs. |
| IDN-12 | THE SYSTEM SHALL NOT use phone number, IMEI, advertising ID, serial number, or MAC address in any identity field. |
| IDN-13 | WHEN `createIdentity` is interrupted (process killed) before completion, THE SYSTEM SHALL on next start report either a complete `READY` identity or `UNINITIALIZED`, never a partial identity. |
| IDN-14 | THE SYSTEM SHALL emit `IdentityStateChanged` whenever the identity state changes. |

## Non-functional requirements

- NFR-1: Identity creation completes within 5 s on the emulator and is measured and reported (no guarantee for other devices).
- NFR-2: Loading an existing identity does not block the main thread.
- NFR-3: Fingerprint rendering is deterministic and covered by test vectors.
- NFR-4: Public identity encoding is canonical and versioned (`identity_version = 1`).

## Platform constraints

- minSdk 31 (TDR-0001). Keystore keys do not survive backup or restore, so `allowBackup=false` and extraction rules exclude identity storage.
- Keystore availability and speed vary by OEM. StrongBox is not required.
- The Ed25519 and HPKE capability of Tink 1.24.0 is not yet verified here. Task 1 is a spike (risk R-20).

## Security and privacy

- Threats covered: key extraction from backups, logging leakage, identity cloning via silent regeneration, bridge leakage.
- Logging uses `GhostLog` with redaction. A test asserts no key bytes appear in log output during create and load.
- Display name is user-chosen and not secret. It is not treated as authenticated until pairing.

## Data model (Room, `DeviceProfile`, schema v1)

| Column | Type | Notes |
| --- | --- | --- |
| `id` | INTEGER PK | Constant 1 (single row) |
| `deviceId` | TEXT | UUID string |
| `displayName` | TEXT | |
| `publicIdentity` | BLOB | canonical encoding |
| `publicId` | BLOB | 32 bytes |
| `keysetAlias` | TEXT | name of the wrapped key set entry, not secret |
| `identityVersion` | INTEGER | 1 |
| `protocolVersion` | INTEGER | 1 |
| `createdAtEpochMs` | INTEGER | |

Wrapped (encrypted) key set blobs are stored through Tink's keyset storage (private app storage), not in a column. Room schema is exported. First migration test starts when schema v2 appears.

## Bridge API contract (TypeScript view)

```ts
type IdentityState = 'LOADING' | 'UNINITIALIZED' | 'READY' | 'KEY_UNAVAILABLE' | 'ERROR';
interface IdentitySnapshot {
  state: IdentityState;
  deviceId?: string; displayName?: string;
  publicIdentityB64?: string; publicIdHex?: string; fingerprint?: string;
  identityVersion?: number; createdAtEpochMs?: number; errorCode?: string;
}
getIdentity(): Promise<IdentitySnapshot>
createIdentity(displayName: string): Promise<IdentitySnapshot>   // errors: IDENTITY_EXISTS, INVALID_DISPLAY_NAME, KEYSTORE_FAILURE
setDisplayName(displayName: string): Promise<IdentitySnapshot>   // errors: NO_IDENTITY, INVALID_DISPLAY_NAME
resetIdentity(confirm: 'RESET_IDENTITY'): Promise<IdentitySnapshot>
event IdentityStateChanged(IdentitySnapshot)
```

Errors are `{ code, message }` with stable codes and no sensitive content.

## Error and lifecycle cases

Keystore key invalidated, keyset file deleted, DB row present but keyset missing (and the reverse), app killed mid-creation, device ID collision (not handled; UUID random), rapid double tap on Create (second call returns `IDENTITY_EXISTS` or is serialized), device clock wrong (not relevant to identity).

## Acceptance criteria

1. Fresh install shows `UNINITIALIZED`. Creating an identity with a valid name yields `READY` and a fingerprint.
2. After force-stop and relaunch, Public ID and device ID are identical.
3. With the keyset file removed or the Keystore key deleted and the DB row intact, state is `KEY_UNAVAILABLE` and no new identity is created. (Verified by instrumented tests instead of a debug-only command, so no test hook ships in the app.)
4. Private key bytes do not appear in log output, bridge payloads, or app-readable Room columns (tests).
5. Invalid display names are rejected with `INVALID_DISPLAY_NAME`.
6. Second `createIdentity` fails with `IDENTITY_EXISTS`.
7. Process killed during creation never leaves a half-built `READY` state.
8. All tests listed below ran and are reported with their commands.

## Test plan

- **Unit (JVM):** display-name validation, canonical encoding, Public ID and fingerprint test vectors, state machine transitions, redaction.
- **Integration (instrumented/Robolectric decision at task time):** create, reload, KEY_UNAVAILABLE path, interrupted creation, Room DAO.
- **TS:** wrapper maps native errors to typed errors, store reflects events, onboarding screen states.
- **Device/emulator manual:** `adb shell am force-stop` restart check, uninstall/reinstall gives a new identity (expected).

## Open decisions

- Instrumented tests versus Robolectric for Keystore (Robolectric's Keystore support is limited; likely instrumented on emulator).
- Whether `deviceId` is ever transmitted (currently no, Public ID is the network identifier).
