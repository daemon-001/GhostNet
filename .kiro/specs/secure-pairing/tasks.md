# Tasks: Secure Pairing (Milestone 4)

Blocked until: security review of `design.md` is complete and recorded.

- [ ] 1. Security review of pairing protocol sketch; update design; record decisions in TDR. (PAIR-12)
- [ ] 2. `PairingPayloadCodec` with strict parsing, version and expiry, malformed-input tests. (PAIR-1, 2)
- [ ] 3. `ChallengeStore` with single-use and expiry using injected monotonic clock. Replay tests. (PAIR-3)
- [ ] 4. `SasDeriver` with test vectors. (PAIR-5)
- [ ] 5. `PairingCoordinator` state machine over `FakeAdapter`, two in-process engines. Negative tests: bad signature, mismatched identity, timeout, reject. (PAIR-4, 6, 7)
- [ ] 6. `TrustStore` (Room `Peer` trust fields, transactions), identity-change handling. (PAIR-6 to 9)
- [ ] 7. Rate limiter. (PAIR-10)
- [ ] 8. Log-redaction test for pairing. (PAIR-11)
- [ ] 9. QR generation and scanning (offline library choice recorded in TDR); camera permission flow.
- [ ] 10. Bridge API and TS UI: show QR, scan, SAS comparison, trusted list, remove trust, identity-changed warning.
- [ ] 11. Two-device test run and report.
