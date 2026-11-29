# Tasks: Secure Pairing

Current contract: `../mesh-completion/design.md` and TDR section 13 supersede the original short-SAS sketch. Implementation was authorized by the user's pending-feature request. An independent security audit remains outstanding; the app stays experimental.

- [x] Record protocol review decisions, real Tink API validation, and threat model.
- [x] Strict versioned public QR codec, live-peer/session binding, expiry, bounded single-use tracking.
- [x] Signed identity/nonces possession proof and matching 128-bit comparison on both endpoints.
- [x] Native trust coordinator, explicit mutual confirmation, persistence, offline trust removal, live identity-change rejection.
- [x] Per-link rate/connection limits, bounded peer/challenge stores, stable redacted errors.
- [x] Offline QR PNG generation and ZXing scanner with camera access at use.
- [x] Bridge and premium UI for comparison, scanning, pending confirmation, paired state, and revocation.
- [x] Simulated protocol tests with real Tink, bad signatures/codes, stale QR, replay, unsolicited traffic, and mutual confirmation.
- [ ] Independent cryptographic/protocol review before production claims.
- [ ] Physical two-phone pairing, actual camera scanning, revocation, and OS timeout tests.
