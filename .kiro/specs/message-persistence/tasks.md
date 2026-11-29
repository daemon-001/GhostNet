# Tasks: Message Persistence

Current contract: `../mesh-completion/` and TDR section 13. Queue tables ship in schema v2 with messaging; a separate v3 migration is unnecessary. Platform JobScheduler replaces the proposed WorkManager dependency.

- [x] Room/KSP setup, exported schemas v1/v2, existing DeviceProfile storage.
- [x] Peer, encrypted Message, Queue, Seen, and Settings tables plus explicit non-destructive 1→2 migration.
- [x] Atomic receive/send and duplicate handling.
- [x] Tink local-body AEAD; native persistence/tamper and ciphertext-content tests.
- [x] Native pagination with stable timestamp/key cursor; equal-timestamp tests against real Room.
- [x] Persisted retry state and simulated service restart recovery.
- [x] Bounded storage, periodic expiry/history cleanup; reject new work at capacity to preserve own pending packets.
- [x] Radio-free JobScheduler maintenance and error paths that do not auto-wipe identities or data.
- [x] Android SQLite v1 fixture migration verifies preserved profile and newly empty mesh tables.
- [ ] Physical force-kill while private packets are queued and verify recovery after relaunch.
