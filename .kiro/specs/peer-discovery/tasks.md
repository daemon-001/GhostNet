# Tasks: Peer Discovery (Milestone 2)

- [ ] 1. Define `TransportAdapter`, state types, `FakeAdapter` and `AdapterRegistry` (core, no Android). Tests: registry, fake behavior. (DSC-16)
- [ ] 2. `PeerManager`: peer table, aging with fake clock, connection cap, tie-break. Tests for each. (DSC-8, 9, 12, 13)
- [ ] 3. Permission status provider and manifest entries (`BLUETOOTH_SCAN` with `neverForLocation`, `ADVERTISE`, `CONNECT`, `bluetooth_le` feature `required=false`). Tests: manifest check. (DSC-1, 2)
- [ ] 4. Bluetooth state receiver and adapter state mapping. Tests with fake Android shims. (DSC-3, 4)
- [ ] 5. `BleScanner` with service-UUID filter, throttling guard, back-off. (DSC-5, 11)
- [ ] 6. `BleAdvertiser` with token, unsupported path. (DSC-6, 7)
- [ ] 7. Advertisement token decision recorded in TDR, then implemented with tests. (DSC-6)
- [ ] 8. GATT server and client skeleton with serialized operation queue. Device test needed. (DSC-10, 14)
- [ ] 9. `HELLO` handshake frames with strict size limits and malformed-input tests. (DSC-10)
- [ ] 10. Foreground-service spike and decision (device required).
- [ ] 11. Bridge commands/events and TS wrapper; Home and Nearby screens with all states (loading, empty, permission denied, disabled, unsupported). No simulated peers anywhere. (DSC-1 to 4, 8, 15)
- [ ] 12. Device test run per acceptance criteria. Record models, Android versions, times. If devices are unavailable, mark **not verified**.
