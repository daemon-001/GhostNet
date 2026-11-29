# Spec: Message Persistence

> Historical milestone draft. The implemented protocol 2 contract is [mesh-completion](../mesh-completion/design.md), authorized by the user's 2026-11-28 pending-feature request. TDR section 13 supersedes differing protocol/storage/platform sketches here; current acceptance is tracked in tasks.md and docs/testing.md.

Status: **Draft for review. Do not implement until approved.** Task 1 is shared with device-identity (Milestone 1). The remaining tables arrive with M3 and M5.

## Goal

Room in `:ghostnet-core` is the single source of truth for domain state. State survives process death and app restarts, transitions are transactional, and schema changes are migrated and tested.

## Functional requirements (EARS)

| ID | Requirement |
| --- | --- |
| PER-1 | THE SYSTEM SHALL store `DeviceProfile`, `Peer`, `Message`, `RelayQueue`, and `SeenPacket` in one Room database with exported schemas. |
| PER-2 | WHEN a message state and its relay queue entry change together, THE SYSTEM SHALL do both in one transaction. |
| PER-3 | THE SYSTEM SHALL index message ID (unique), conversation ID, delivery state, expiry, and retry time. |
| PER-4 | WHEN the process is killed and restarted, THE SYSTEM SHALL restore all messages, peers, queue entries, and seen-packet records and resume per policy. |
| PER-5 | THE SYSTEM SHALL bound `RelayQueue` (default 200 packets, 256 KB) and `SeenPacket` (default 5000 rows) and apply a documented eviction policy: expired first, then lowest priority, then oldest. |
| PER-6 | THE SYSTEM SHALL purge expired `RelayQueue` and `SeenPacket` rows on start and periodically (WorkManager only for deferred cleanup). |
| PER-7 | THE SYSTEM SHALL provide a Room migration for every schema version increase and a test that migrates from each previous exported schema. `fallbackToDestructiveMigration` is forbidden. |
| PER-8 | THE SYSTEM SHALL store message bodies encrypted at rest with a Keystore-wrapped Tink AEAD (see TDR-0001), never plaintext in cleartext columns. |
| PER-9 | WHEN a database open or migration fails, THE SYSTEM SHALL report `STORAGE_FAILURE` and SHALL NOT delete user data automatically. |
| PER-10 | THE SYSTEM SHALL never persist private keys in Room. |
| PER-11 | THE SYSTEM SHALL keep UI-visible message data out of JS storage. JS reads through the bridge. |

## Data model

| Table | Key fields |
| --- | --- |
| `DeviceProfile` | single row (see device-identity) |
| `Peer` | `publicId` PK, displayName, publicIdentity, trustStatus, lastSeen, supportedTransports, lastConnectionState |
| `Message` | `messageId` PK, senderId, recipientId, encryptedBody, createdAt, expiresAt, hopCount, hopLimit, state, conversationId, direction, packetType |
| `RelayQueue` | `messageId` PK, packetBytes, receivedFromPeerId, retryCount, nextRetryAt, expiresAt, priority |
| `SeenPacket` | `messageId` PK, firstSeenAt, expiresAt |

Indexes per PER-3. Foreign keys used where lifetime coupling is real (queue entry requires a seen record). Exact DDL lives in `design.md`.

## Non-functional

DAO calls off the main thread. Queue operations are O(log n) via indexes. Database size growth is bounded by PER-5.

## Security

Relay queue stores ciphertext only. Local database extraction risk is documented. No logs of row content. Backups disabled.

## Error and lifecycle cases

Process death mid-transaction (SQLite rolls back), disk full, corrupted DB, migration failure, clock moving backward (retry times use stored timestamps, handled in routing), two writers (single `GhostDatabase` instance).

## Acceptance criteria

1. Schema v1 (DeviceProfile) ships in M1 with exported JSON.
2. Each later schema version has a passing migration test from every prior version.
3. Kill-and-restart tests prove state restoration.
4. Queue bounds hold under a flood test and eviction order is as documented.
5. A failed migration does not delete user data.
6. No plaintext message body appears in the database file (test greps bytes).

## Test plan

Instrumented Room tests for DAOs, transactions, migrations (`MigrationTestHelper`), bounds, eviction. JVM tests for eviction policy logic. Restart test with forced process kill on emulator.

## Open decisions

SQLCipher not used in MVP (TDR). Revisit if metadata at rest becomes a requirement. Exact numeric bounds after device measurement.
