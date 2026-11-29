---
inclusion: always
---

# GhostNet: Architecture

Decisions and their rationale live in `docs/decisions/TDR-0001-technical-decisions.md`. Open questions live in `docs/risk-register.md`.

Current protocol 2 implements consent, optional identity comparison, messaging, routing orchestration and persistence models together in `core/mesh`. Pure `ConnectionPolicy` selects actual peer paths; `RoutingPolicy` handles forwarding. Six local adapters implement `MeshLink` complete-frame transport. Current contract: `.kiro/specs/connection-reliability/design.md`, extending mesh-completion. The diagram below is the original logical decomposition, not a requirement to create empty packages.

Internet integration has been removed from the app; `server/` is historical source. Native Android owns peer proof, consent, encryption, mode selection, persistence and receipts. Desired local modes persist in Room and are reconciled only while foreground/background opt-in allows it. Append signed session-bound capabilities to distinguish shared enabled modes from authenticated live routes.

Keep different transport types to a peer; collapse duplicates within a mode. Manual choices constrain private direct traffic at both endpoints. Auto uses explicit priority among authenticated live paths. Transport ACK waits must never hold the shared MeshService mutex: ordered finite per-link control drains preserve handshake order while allowing other radios and callbacks to progress.

## Layers

```
React Native UI (TypeScript, presentation only)
        | typed native module (narrow, versioned)
        v
:app bridge (Kotlin, thin: marshals calls and events, no logic)
        v
:ghostnet-core (Kotlin library, no React Native dependency)
   +- identity      keys, device profile, fingerprints
   +- pairing       QR payload, SAS confirmation, trust store
   +- peers         PeerManager, adapter registry
   |    +- transport adapters (BLE, later Wi-Fi Direct, optional NSD)
   +- messaging     packet validation, crypto envelope, dedup
   +- routing       neighbour table, relay queue, TTL/hops, retries
   +- storage       Room database (single source of truth)
   +- diagnostics   real counters and state only
```

## Boundaries (enforced in review)

- TypeScript never touches Bluetooth, Wi-Fi, crypto, or the database. It sends commands and observes events.
- `:ghostnet-core` has **no** `com.facebook.react` imports. It is JVM/Android unit-testable without a device or React Native.
- Room in Kotlin is the only persistent store for domain state. No JS storage for messages, peers, keys, or queue state. JS may persist trivial UI preferences only.
- Each data transport implements `MeshLink` and knows nothing about routing, crypto, or storage. Adapters move opaque complete frames.
- Routing is a pure function of (packet, neighbour set, queue state, clock). It runs against a fake transport in tests.
- The clock is injected. No direct `System.currentTimeMillis()` in routing, expiry, or rate limiting.

## Bridge contract rules

- Commands return typed results or typed errors. Errors carry a stable machine code, never exception text containing sensitive data.
- Events are versioned and typed (`PeerDiscovered`, `PeerLost`, `ConnectionStateChanged`, `MessageStateChanged`, `EngineStateChanged`, `PermissionStateChanged`).
- Native emits state; TypeScript renders it. TypeScript never infers connectivity or delivery.
- Private keys, plaintext bodies of other peers' traffic, and raw secrets never cross the bridge. Own-conversation plaintext crosses only to render the chat.

## Transport interface rules

- A transport is **unavailable**, **permission-denied**, **disabled**, **idle**, **discovering**, or **connected**. These states are read from the OS, never assumed.
- Adapters handle framing, chunking, MTU limits, timeouts, partial reads, and disconnects themselves. Higher layers receive complete frames or an error.
- Not all transports can run at once on all devices. The adapter registry reports capability honestly.
- Google Nearby Connections is not a dependency. It may be evaluated later as an additional adapter.

## Lifecycle

- Engine state must survive process death: pending messages and relay queue are restored from Room.
- Foreground service only when continuous nearby operation is genuinely required, with the correct service type for the target SDK. Not needed before M2.
- Doze, OEM battery managers, and permission revocation are expected conditions. UI gives a visible retry path.

## Concurrency

Kotlin coroutines. Engine work on an injected dispatcher. Flows for events. No blocking calls on the main thread. Cancel adapter jobs on stop.

## Repository layout (planned)

```
app/                 React Native project (TS) 
  android/           Gradle root: :app (bridge host), :ghostnet-core
protocol/proto/      .proto sources (M3+)
docs/                architecture, threat model, decisions, risk register
.kiro/               steering, specs, hooks
```

Do not create empty folders to match this diagram.
