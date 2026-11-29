# Spec: Secure Pairing (Milestone 4)

> Historical milestone draft. The implemented protocol 2 contract is [mesh-completion](../mesh-completion/design.md), authorized by the user's 2026-11-28 pending-feature request. TDR section 13 supersedes differing protocol/storage/platform sketches here; current acceptance is tracked in tasks.md and docs/testing.md.

Status: **Draft for review. Needs a security review before implementation.** Depends on: device-identity, peer-discovery, messaging (direct transport).

## Goal

Establish an authenticated, user-confirmed trust relationship between two devices using a QR code and out-of-band comparison of a short authentication string. Scanning a QR code alone is never trust.

## User stories

- As a user, I show a QR code and a friend scans it, then we both compare a short code and confirm.
- As a user, I can see which peers are trusted and remove trust.
- As a user, I am warned when a peer's identity changes.

## Functional requirements (EARS)

| ID | Requirement |
| --- | --- |
| PAIR-1 | WHEN the user opens "Show pairing QR", THE SYSTEM SHALL generate a versioned payload with protocol version, public identity, a random single-use challenge (>= 128 bits), and an expiry (default 2 min). |
| PAIR-2 | WHEN a scanned payload is malformed, has an unsupported version, is expired, or has a mismatched length, THE SYSTEM SHALL reject it with a specific counted reason and change no trust state. |
| PAIR-3 | WHEN a challenge has been used or the displayer closes the screen, THE SYSTEM SHALL invalidate it. Replayed payloads SHALL be rejected. |
| PAIR-4 | WHEN the scanner has a valid payload, THE SYSTEM SHALL connect over an available transport to the displayer and run an authenticated key-confirmation exchange bound to both public identities and the challenge. |
| PAIR-5 | WHEN the exchange completes, THE SYSTEM SHALL compute a short authentication string (SAS) identical on both devices and display it on both. |
| PAIR-6 | WHEN both users confirm the match, THE SYSTEM SHALL mark the peer `TRUSTED` and store its public identity. IF either user rejects or a timeout occurs, THEN no trust SHALL be stored. |
| PAIR-7 | THE SYSTEM SHALL treat a peer whose claimed Public ID differs from the stored identity for the same Public ID as an impersonation attempt and reject it. |
| PAIR-8 | WHEN a trusted peer presents a new identity under the same display name, THE SYSTEM SHALL show it as a new untrusted peer. It SHALL NOT replace the old one silently. |
| PAIR-9 | THE SYSTEM SHALL allow the user to remove trust. Existing conversation history is kept; new messages require re-pairing. |
| PAIR-10 | THE SYSTEM SHALL rate-limit pairing attempts per peer and globally. |
| PAIR-11 | THE SYSTEM SHALL NOT log challenges, SAS inputs, or key material. |
| PAIR-12 | THE SYSTEM SHALL use only Tink primitives. The exact protocol is specified and reviewed in `design.md` before code is written. |
| PAIR-13 | THE SYSTEM SHALL work with internet disabled and use no server. |

## Non-functional

Pairing completes within 30 s of a successful scan on two devices in range (measured, not guaranteed). QR size remains scannable (payload < 300 bytes).

## Security requirements and threats

Man-in-the-middle during transport: defeated only by SAS comparison; document that SAS length (e.g., 6 digits) bounds attack odds per attempt and attempts are rate-limited. QR photographed by an attacker: single-use, short expiry. Malicious displayer or scanner: both verify identity bindings. Replay: challenge single-use. Downgrade: reject unsupported versions rather than fall back.

## Data model

`Peer` table (see `message-persistence`): `publicId`, `publicIdentity`, `displayName`, `trustStatus` (`UNTRUSTED`, `TRUSTED`, `BLOCKED`), `pairedAtEpochMs`, `lastSeen`. `PairingAttempt` (in-memory only): challenge, expiry, state.

## Bridge API

`startPairingAsDisplayer()`, `startPairingAsScanner(qrPayload)`, `confirmSas(match: boolean)`, `removeTrust(publicId)`; events `PairingStateChanged { state, sasDigits? , peerFingerprint }`. SAS digits cross the bridge for display only and are not persisted or logged.

## Error and lifecycle cases

Camera permission denied, app backgrounded mid-pairing (abort), transport drop (abort cleanly), both users scan each other simultaneously, clock wrong (expiry uses a monotonic timer locally), user rotates screen, process death (pairing aborts, no partial trust).

## Acceptance criteria

1. Valid pairing with matching SAS stores trust on both devices.
2. Mismatching or rejected SAS stores nothing.
3. Expired, replayed, malformed, or unsupported-version payloads are rejected with tests.
4. Impersonation of a trusted Public ID with a different key is rejected.
5. No secrets in logs.
6. Security review notes recorded before implementation merge.

## Test plan

Unit: payload codec, expiry, replay, SAS derivation vectors, state machine, rate limiting. Integration: two in-process engines over `FakeAdapter`. Device: two phones, MITM simulation is a documented manual test where feasible, otherwise marked not verified.

## Open decisions

Exact key-confirmation protocol and SAS derivation using Tink primitives only (HKDF/HMAC via Tink-provided APIs). Whether Tink exposes the needed MAC/HKDF primitives adequately; if not, spike alternatives. QR library choice (offline).
