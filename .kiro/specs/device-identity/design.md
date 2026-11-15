# Design: Device Identity

## Components (`:ghostnet-core`, package `com.daemon.ghostnet.identity`)

| Component | Responsibility |
| --- | --- |
| `IdentityRepository` | Public API. `state: StateFlow<IdentitySnapshot>`, `create`, `load`, `setDisplayName`, `reset`. |
| `KeyStore` abstraction `IdentityKeyProvider` | Interface: `generate()`, `load()`, `publicMaterial()`, `signWithIdentity(bytes)`, `delete()`. Production impl uses Tink `AndroidKeysetManager`. Fake impl for JVM tests. Private keys never returned. |
| `PublicIdentityCodec` | Canonical encode/decode of public identity (`identity_version`, two public keys). Strict length checks. |
| `Fingerprint` | SHA-256 of public identity to Public ID, then grouped hex. |
| `DeviceProfileDao` / `GhostDatabase` | Room, schema v1 with single table. |
| `GhostLog` | Redacting logger. Allowed fields are an allowlist. |

Bridge (`:app`, package `com.daemon.ghostnet.bridge`): `GhostNetModule` maps the four commands and the event to `IdentityRepository`. No logic.

## State machine

```
UNINITIALIZED --create ok--> READY
UNINITIALIZED --create fail--> UNINITIALIZED (error returned)
READY --keys unreadable on load--> KEY_UNAVAILABLE
KEY_UNAVAILABLE --reset--> UNINITIALIZED
READY --reset--> UNINITIALIZED
any --unexpected failure--> ERROR (retryable load)
```

Load algorithm: read `DeviceProfile` row; if absent and no keyset present, `UNINITIALIZED`; if row present, try unwrap keyset: success gives `READY`, failure gives `KEY_UNAVAILABLE`; if row absent but keyset present (interrupted create), delete the orphan keyset and report `UNINITIALIZED`.

## Create sequence (atomicity, IDN-13), as implemented

1. Validate name. Fail with `IDENTITY_EXISTS` if a row exists.
2. `TinkIdentityKeyProvider.generate()`: delete any orphaned material, create the Keystore wrapping key, generate both key sets, write each encrypted key set with `AtomicFile` to `noBackupFilesDir/ghostnet/identity/`.
3. Compute public identity, Public ID, fingerprint.
4. Insert the `device_profile` row (`OnConflictStrategy.ABORT`). If the insert fails, delete the new key material.
5. Emit `READY`.

The row is the commit point. Key material without a row is garbage and is deleted on the next load. A row without usable keys is `KEY_UNAVAILABLE`. The earlier "pending alias then promote" idea was dropped: the row commit already gives the same guarantee with fewer steps.

`AndroidKeysetManager` is not used because it may create a fresh key set when none can be read, which would violate IDN-5.

## Public identity encoding (`identity_version = 1`)

`version(1 byte) | ed25519_pub(32) | x25519_pub(32)` with fixed lengths, rejected on any length mismatch. Public ID is SHA-256 of these 65 bytes. HPKE X25519 public key extraction from the Tink keyset handle is the part the spike must prove (R-20). If Tink does not expose raw public key bytes, encode the Tink public keyset proto bytes and update this section and the TDR.

## Threading

All IO on an injected `CoroutineDispatcher`. Create and load are `suspend`. A `Mutex` serializes create, reset, and load.

## Error mapping

`IDENTITY_EXISTS`, `NO_IDENTITY`, `INVALID_DISPLAY_NAME`, `KEYSTORE_FAILURE`, `STORAGE_FAILURE`, `KEY_UNAVAILABLE`. Exceptions are caught at the repository boundary, logged by type only, and converted. No exception message is forwarded to JS.

## Manifest and storage settings

`allowBackup="false"`, `dataExtractionRules` and `fullBackupContent` excluding database and keyset storage. Verified by a manifest lint test.

## Testing hooks

No debug-only commands ship in the app. KEY_UNAVAILABLE (IDN-5) is tested by instrumented tests that delete the Keystore key or delete or corrupt key-set files.

## Alternatives considered

- Store private keys directly in Keystore: algorithm support uncertain across devices (TDR-0001).
- Generate keys lazily at first send: rejected, identity must exist before pairing and the display name needs onboarding.
