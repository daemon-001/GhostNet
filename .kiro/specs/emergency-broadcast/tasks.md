# Tasks: Public Nearby Broadcast

Current contract: `../mesh-completion/` and TDR section 13. Public reports are signed but remain unverified; this is not an emergency service.

- [x] Unknown-sender display policy: explicit public/unencrypted and unverified labels.
- [x] 280 UTF-8 byte limit, one own report/5 minutes and five/hour, persisted own rate counters.
- [x] Signed report creation/verification, 1-hour TTL, hop limit 4, global and per-origin receive limits.
- [x] Routing priority after receipts, bounded storage, mute stops display/forwarding.
- [x] No location/phone/profile fields in the report payload; body-only public text.
- [x] Encrypted local report history, native events, review screen and separate explicit send confirmation.
- [x] Real-crypto simulation for persistent limits/mute and UI test for explicit confirmation.
- [ ] Physical three-phone propagation and abuse/permission-interruption acceptance.
