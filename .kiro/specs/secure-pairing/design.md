# Design: Secure Pairing

> Historical milestone draft. The implemented protocol 2 contract is [mesh-completion](../mesh-completion/design.md), authorized by the user's 2026-11-28 pending-feature request. TDR section 13 supersedes differing protocol/storage/platform sketches here; current acceptance is tracked in tasks.md and docs/testing.md.

Status: **Protocol sketch only.** It must be reviewed by a security reviewer and validated against Tink's actual API before any code is written. I do not claim this design is secure yet.

## Roles

Displayer (D) shows QR. Scanner (S) scans.

## QR payload (v1)

`magic "GNP1" | version | public_identity(65) | challenge(16 random bytes, 128 bits) | expires_at_epoch_ms | transport hint`. Binary, base64url-encoded in the QR. Total below 300 bytes. Parsed with strict length checks.

## Exchange sketch

1. S scans, validates, connects to D (token hint from QR or discovery, then the same transport).
2. S sends `PAIR_INIT { S.public_identity, challenge_echo, S.nonce }`.
3. D checks challenge is unused and unexpired, burns it, replies `PAIR_RESP { D.nonce }`.
4. Both sides compute a transcript hash over (D.public_identity, S.public_identity, challenge, D.nonce, S.nonce, versions).
5. Each side signs the transcript hash with its Ed25519 identity key and sends the signature. Each verifies the other's signature against the identity key from the QR/INIT. This proves possession of the identity keys and binds the session.
6. SAS = a short decimal string derived from the transcript hash (for example the first 6 digits of a hash-to-integer reduction, with a documented bias note). Displayed on both.
7. Users compare and confirm. On both confirmations each side stores the peer as `TRUSTED`.

Why the SAS matters: the signatures prove key possession, but an active attacker relaying between the two devices could present their own identities. The QR carries D's identity out-of-band, so S would detect a swapped D identity. The reverse direction (S's identity swapped to D) is covered by the SAS, since the transcript includes both identities.

## Open design questions (must be resolved before coding)

- 6-digit SAS gives roughly 1 in a million chance to match by luck for an attacker who can grind. Rate limits and single-use challenge matter. Evaluate a longer SAS or an emoji/word list.
- Use of a commit-then-reveal for nonces to prevent grinding of the SAS. Needed? Likely yes for a short SAS.
- Whether Tink offers a suitable hash/HKDF API without adding a new library. The SHA-256 itself is in the JDK (`MessageDigest`); signing is Tink. Using `MessageDigest` for hashing is acceptable. Combining primitives into a protocol is the risky part, hence the review.

## Components

`PairingCoordinator` (state machine), `PairingPayloadCodec`, `SasDeriver`, `ChallengeStore` (in-memory, single-use, expiry via injected monotonic clock), `TrustStore` (Room `Peer`), `PairingRateLimiter`.

State machine: `IDLE -> DISPLAYING | SCANNED -> EXCHANGING -> AWAITING_SAS -> CONFIRMED_LOCAL -> TRUSTED | REJECTED | FAILED(reason)`. Any transport drop, timeout (60 s), or backgrounding aborts to `FAILED`.

## Bridge and UI

TS shows QR (rendered from payload string returned by native) and SAS. TS never sees keys or the challenge after display (challenge is embedded in the QR string by necessity; it is single-use and short-lived).

Camera access via CameraX (task-time decision). Permission asked only when the user taps Scan.

## Failure handling

All parse and verify failures close the pairing and increment a reason counter. No partial trust writes: trust is written in one transaction after both confirmations.
