# Design: Message Persistence

> Historical milestone draft. The implemented protocol 2 contract is [mesh-completion](../mesh-completion/design.md), authorized by the user's 2026-11-28 pending-feature request. TDR section 13 supersedes differing protocol/storage/platform sketches here; current acceptance is tracked in tasks.md and docs/testing.md.

## Structure

`com.daemon.ghostnet.storage`: `GhostDatabase` (single instance, `@Database(version=N, exportSchema=true)`), entities, DAOs, `Converters`, `StorageTransactor` (wraps `withTransaction` so services stay Room-agnostic and testable), `BodyCipher` (Tink AEAD, Keystore-wrapped, interface with fake).

KSP for Room compiler. Schema export directory `:ghostnet-core/schemas/`, committed.

## Versioning plan

| Version | Introduced | Content |
| --- | --- | --- |
| 1 | M1 | `DeviceProfile` |
| 2 | M3 | `Peer`, `Message`, `SeenPacket` |
| 3 | M5 | `RelayQueue` (plus fields needed for receipts) |

Each bump ships a hand-written `Migration` and a migration test. Schema JSON files are never edited manually.

## Transactions

- Receive: insert `SeenPacket` (unique) then `Message` or `RelayQueue` entry. Unique violation means duplicate, handled without error.
- Forward: update `RelayQueue.retryCount`/`nextRetryAt` and message state together.
- Receipt: update `Message.state` to `DELIVERED` only if the current state is not terminal, in one transaction.

## Eviction

Run inside the insert transaction when a bound would be exceeded. Order: expired rows, then lowest `priority`, then oldest `receivedAt`. Evicted queue entries that correspond to own messages move the message to `FAILED` with reason `EVICTED` rather than silently disappearing. Counters feed diagnostics.

## Body protection

`Message.encryptedBody` = AEAD(plaintext, AAD = messageId). Keyset created at first need under Keystore wrapping, separate from identity keys. Loss of this key makes old bodies unreadable, which surfaces as a per-message `BODY_UNAVAILABLE` state rather than a crash.

## Restart recovery

On engine start: open DB, purge expired, reload `QUEUED`/`SENT_TO_PEER` messages into the retry scheduler, reload queue schedule. No in-memory state is authoritative.

## Failure handling

DB open errors surface as engine state `STORAGE_FAILURE`. No auto-wipe. Disk-full errors fail the operation and leave prior state intact.

## Alternatives

DataStore or MMKV from JS: rejected (two sources of truth, forbidden by blueprint). SQLCipher: deferred.
