# Spec: Emergency Broadcast (Milestone 7)

> Historical milestone draft. The implemented protocol 2 contract is [mesh-completion](../mesh-completion/design.md), authorized by the user's 2026-11-28 pending-feature request. TDR section 13 supersedes differing protocol/storage/platform sketches here; current acceptance is tracked in tasks.md and docs/testing.md.

Status: **Draft for review. Do not implement until approved.** Depends on: mesh-routing, secure-pairing.

## Goal

A deliberate, rate-limited broadcast of a short text to nearby peers and relays. It is an unverified user report with limited reach, not an alert system.

## Functional requirements (EARS)

| ID | Requirement |
| --- | --- |
| EMG-1 | THE SYSTEM SHALL require a deliberate multi-step action: open Emergency screen, enter or pick text, read the reach explanation, confirm. |
| EMG-2 | THE SYSTEM SHALL state in the UI that the broadcast reaches nearby devices and relays only, with no guarantee, and is unverified user-generated content. |
| EMG-3 | THE SYSTEM SHALL cap emergency text at 280 UTF-8 bytes. |
| EMG-4 | THE SYSTEM SHALL rate-limit own broadcasts (default 1 per 5 min, max 5 per hour) and show the remaining time when blocked. |
| EMG-5 | THE SYSTEM SHALL give broadcasts a short expiry (default 1 h) and a hop limit (default 4). |
| EMG-6 | THE SYSTEM SHALL sign broadcasts with the sender's identity. Broadcasts are **not encrypted** (anyone nearby can read them). The UI SHALL say so. |
| EMG-7 | THE SYSTEM SHALL relay received broadcasts under stricter per-origin and global limits and dedup them by message ID. |
| EMG-8 | THE SYSTEM SHALL display received broadcasts in a visually distinct view with the amber accent, labelled "Unverified", with sender fingerprint and trust state. |
| EMG-9 | THE SYSTEM SHALL NOT attach GPS, location, contacts, or other personal data. Any location text is typed by the user. |
| EMG-10 | THE SYSTEM SHALL let the user mute emergency relaying and display. |
| EMG-11 | THE SYSTEM SHALL drop broadcasts that are malformed, oversized, expired, unsigned, invalidly signed, or over limits, with counted reasons. |
| EMG-12 | THE SYSTEM SHALL NOT claim delivery counts. It MAY show "handed to N neighbours" only from real connection data. |

## Security and abuse

Spam and impersonation are the main risks. Signed sender identity limits forgery but any identity can broadcast. Rate limits and per-origin quotas bound abuse. Open decision: whether untrusted identities' broadcasts are displayed by default or hidden behind a "show unverified senders" setting. Proposal: shown, clearly marked.

## Acceptance criteria

1. Broadcast is visibly distinct from private messages.
2. No location or personal data is transmitted (packet content test).
3. Rate limits and expiry enforced by tests.
4. Plaintext broadcast is documented as readable by relays.
5. Device test on 3 phones shows reach limits honestly.

## Test plan

Unit: limits, expiry, signature verification, dedup. Simulation: storms across topologies. UI tests: confirmation flow, blocked state. Device: three-phone relay.

## Open decisions

Default display policy for unknown senders. Whether broadcasts are signed with the same identity key (yes, proposed) and how that interacts with metadata privacy. Priority and eviction behavior relative to direct messages.
