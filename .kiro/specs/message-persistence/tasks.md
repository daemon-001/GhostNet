# Tasks: Message Persistence

- [x] 1. (M1, shared with device-identity task 5) Room setup, KSP, schema export, `DeviceProfile` v1, DAO test. (PER-1, PER-10) Done 2026-11-15; schema at `ghostnet-core/schemas/.../1.json`.
- [ ] 2. (M3) Add `Peer`, `Message`, `SeenPacket` at v2 with migration v1 to v2 and migration test. (PER-1, 3, 7)
- [ ] 3. (M3) `StorageTransactor` and transactional receive with duplicate handling test. (PER-2)
- [ ] 4. (M3) `BodyCipher` with fake and Tink implementation; test that DB bytes contain no plaintext. (PER-8)
- [ ] 5. (M3) Restart recovery test with forced process kill. (PER-4)
- [ ] 6. (M5) `RelayQueue` v3 with migration and test. (PER-1, 7)
- [ ] 7. (M5) Bounds and eviction with flood tests; evicted own messages become `FAILED(EVICTED)`. (PER-5)
- [ ] 8. (M5) Periodic purge via WorkManager (deferred cleanup only). (PER-6)
- [ ] 9. Storage failure surfaces in engine state; no auto-wipe test. (PER-9)
