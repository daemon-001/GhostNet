# Tasks: Messaging

Current contract: `../mesh-completion/` and TDR section 13. The early unencrypted M3 stage and protobuf sketch were replaced by one encrypted protocol 2 implementation.

- [x] Bounded canonical packet codec, version/size/UTF-8/time/hop/type checks and malformed-input tests.
- [x] Native send/receive and protected state transitions; persist before sending.
- [x] BLE MTU-aware chunking, full-frame ACK, reassembly bounds, gaps and timeouts.
- [x] Tink HPKE envelope and Ed25519 signature/context binding; round-trip and tamper tests.
- [x] Trusted-peer-only private messages and intended-recipient-only signed delivery receipts.
- [x] Atomic sender-qualified deduplication and AEAD-encrypted local history.
- [x] Offline retry, 20-attempt backoff, expiry, explicit new-ID resend, and simulated restart recovery.
- [x] Conversation/chat UI, native status, preserved failed drafts, 1,000 UTF-8 byte limit and paged history.
- [x] Real-crypto direct/relay simulations, duplicate and forged-receipt tests, plus Android local-key persistence tests.
- [ ] Physical A/B exchange, restart, partial-transfer interruption, Bluetooth shutdown, and permission-revocation acceptance.
