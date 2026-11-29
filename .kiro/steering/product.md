---
inclusion: always
---

# GhostNet: Product

Source of truth: `GHOSTNET_KIRO_BLUEPRINT.md`. If this file and the blueprint disagree, the blueprint wins and this file must be corrected.

## What GhostNet is

An Android-first, offline-first messaging app. Nearby phones exchange and relay encrypted text over Bluetooth LE/Classic and Wi-Fi. Six local modes and per-chat Auto/manual selection are defined in `.kiro/specs/connection-reliability/`. The user removed Internet messaging on 2026-11-29. Hackathon category: Frankenstein.

Each phone is a **client** (writes and reads messages), a **peer** (discovers and connects to neighbours), and a **relay** (stores and forwards opaque packets for others).

## Target demo

Three physical Android phones, internet disabled on all of them. A sends to C. B sits between and relays. A and C have no direct link. B never sees plaintext. A sees `DELIVERED` only after C's authenticated receipt.

## MVP scope (in)

Device identity, mutual Connect/Accept, optional full-code identity comparison, nearby discovery, encrypted text, local persistence, store-and-forward, message states, public broadcasts with rate limits, diagnostics, six capability-gated local connection modes and per-chat Auto/manual selection. The user's adaptive-connections request supersedes the original backend/QR scope.

## Non-goals (out, do not start)

Voice/video, location tracking or sharing, public feeds, large file transfer, AI features, iOS, hosted account services, anonymity claims, guaranteed delivery claims. Internet messaging is out of scope; its earlier optional implementation is archived.

## Product principles (binding)

1. **Offline-first.** Core messaging never needs a server.
2. **Honest connectivity.** UI distinguishes *known*, *discovered*, *connected*, *reachable*. Never display fake peers, signal strength, relay activity, or delivery.
3. **Store-and-forward.** Messages wait safely until a route exists.
4. **Privacy by design.** Relays see only opaque ciphertext plus the minimum routing metadata (documented in `docs/threat-model.md` when written).
5. **Battery-aware.** Discovery and advertising are user-controlled and conservative.
6. **Resilient.** Disconnects, duplicates, restarts, and partial transfers must not corrupt state.
7. **Transparent.** No claims of anonymity, military-grade security, unlimited range, or guaranteed delivery.

## Message states (exact)

`QUEUED`, `SENT_TO_PEER`, `RELAYED`, `DELIVERED`, `FAILED`, `EXPIRED`. `DELIVERED` requires an authenticated receipt from the recipient. A relay accepting a packet is never `DELIVERED`.

## UX direction

Dark-first, high contrast, violet/indigo accent, small amber accent reserved for emergency. Screens: Onboarding, Home/Network status, Nearby devices, Chat, Emergency, Diagnostics. Every screen needs loading, empty, permission-denied, disconnected, and error states, plus screen-reader labels and scalable text.

## Milestones

The original M0–M8 roadmap is historical. The user authorized pending-feature completion and adaptive connections. Current requirements, design and acceptance tasks live in `.kiro/specs/adaptive-connections/`; remaining physical acceptance must not be inferred from implemented code.

## Feature status labelling

README and UI must label each feature as **implemented and tested**, **experimental**, or **roadmap**. Nothing is "complete" without tests that were actually run.
