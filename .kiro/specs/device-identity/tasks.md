# Tasks: Device Identity (Milestone 1)

Implement one task at a time, run its tests, report commands and results. Status as of 2026-11-15; evidence in `docs/testing.md`.

- [x] 1. Spike: Tink capability check
  - Done on emulator API 36: Ed25519 and HPKE X25519 key sets, raw public keys, Keystore-wrapped persistence, reload. Recorded in TDR-0001 section 11. Physical phones pending.
  - Requirements: IDN-2, IDN-3. Risk: R-20.
- [x] 2. `GhostLog` redacting logger and redaction test (`GhostLogTest`)
  - Requirements: IDN-11.
- [x] 3. `PublicIdentity` codec, Public ID, fingerprint with independent test vector and malformed-input tests (`PublicIdentityTest`)
  - Requirements: IDN-10, NFR-3, NFR-4.
- [x] 4. Display-name validation with unit tests (`DisplayNameTest`)
  - Requirements: IDN-8.
- [x] 5. Room `GhostDatabase` v1 with `device_profile`, exported schema, DAO tests (`DeviceProfileDaoTest`)
  - Requirements: IDN-2, IDN-4.
- [x] 6. `IdentityKeyProvider` (`TinkIdentityKeyProvider`) and fake provider
  - Requirements: IDN-2, IDN-3, IDN-11, IDN-12.
- [x] 7. `IdentityRepository` state machine, create/load/reset/setDisplayName, mutex, commit point
  - JVM tests with fakes (17) and instrumented persistence tests (4).
- [x] 8. Manifest backup settings
  - `allowBackup=false` + `data_extraction_rules.xml`. Verified by dumping the release APK manifest (manual command in `docs/testing.md`); no automated manifest test yet.
- [x] 9. Bridge commands and `onIdentityStateChanged` event; TS typed wrapper (`identity.ts`) with state validation
- [x] 10. Onboarding, identity card with fingerprint, KEY_UNAVAILABLE screen, two-step reset, loading and error states
  - `setDisplayName` exists in the bridge but has no UI yet (not required by the M1 acceptance criteria).
- [~] 11. Restart and process-death verification
  - Emulator: force-stop + relaunch (debug and release) and background kill + relaunch (release) keep the identity. Physical phones pending.
- [x] 12. Docs: acceptance results, limitations, TDR updates
