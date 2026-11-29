# Mesh completion: tasks

- [x] Exchange signed chosen names and update Nearby and live rename behavior (CMP-1/2).
- [x] Implement bounded protocol 2 encoding, GATT framing/ACK, handshake, and deterministic duplicate-link selection.
- [x] Implement mutual trust, full-code comparison, offline trust removal, live-session QR generation and scanner bridge (CMP-3/4).
- [x] Implement real Tink HPKE/signatures, encrypted local chat history, signed recipient receipts, resend, and pagination (CMP-5/6).
- [x] Implement Room v2 migration, atomic receive/send, bounded queue/history, expiry, restart recovery, and radio-free scheduled cleanup (CMP-7).
- [x] Implement relay policy, signed relay acceptance, retry/backoff, deduplication, quotas, and live controls (CMP-8).
- [x] Implement optional Wi-Fi Direct adapter and permission/OS recovery UI (CMP-9).
- [x] Implement signed public reports, explicit review/send, mute, TTL, and rate limits (CMP-10).
- [x] Implement background opt-in service and lifecycle/radio cleanup (CMP-11).
- [x] Implement redacted diagnostic detail and export (CMP-12).
- [x] Connect premium screens to actual native state; preserve failed drafts and Android back navigation (CMP-13).
- [x] Add meaningful native protocol, real-crypto, simulated routing, Room migration, and JS behavior tests.
- [x] Complete automated checks, APK builds, isolated Pixel tests and emulator smoke checks; record actual results in `docs/testing.md`.
- [ ] Independent security review before production security claims.
- [ ] Physical two-/three-phone BLE, Wi-Fi switch, QR camera, Doze, permission revocation, and OEM acceptance. These cannot be satisfied by fake peers or a simulated transport.

The final two items are release/device acceptance, not missing feature implementations. Publication, licensing, and the demo recording require the owner's release workflow.
