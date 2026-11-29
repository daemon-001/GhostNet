# GhostNet --- Kiro CLI Development Blueprint

> 2026-11-29: [Connection reliability](.kiro/specs/connection-reliability/design.md) supersedes the Internet scope below. The current app exposes six local modes, Nearby controls, shared/live path badges and automatic recovery. Internet messaging was removed at the user's request.

> Adaptive connection update (2026-11-28): the user authorized seven connection modes including optional Internet through an included self-hosted relay, per-chat Auto/manual controls, and mutual Connect/Accept without QR. [Adaptive connections](.kiro/specs/adaptive-connections/design.md) and TDR section 14 supersede the older no-backend and mandatory-code/QR scope below. Local messaging remains independent of servers. Acceptance and security limits remain explicit.

> Current implementation (2026-11-28): the pending native/UI features are implemented under [mesh-completion](.kiro/specs/mesh-completion/design.md). Protocol, storage, and platform changes from the milestone plan below are recorded in [TDR section 13](docs/decisions/TDR-0001-technical-decisions.md#13-pending-feature-completion-2026-11-28). Physical acceptance and independent security review remain explicit in [testing](docs/testing.md) and the [threat model](docs/threat-model.md). The original milestone plan is retained below.

> **Project:** GhostNet\
> **Hackathon category:** Frankenstein\
> **Elevator pitch:** A decentralized, offline-first communication
> network that lets nearby devices exchange and relay messages over
> Bluetooth and Wi-Fi, even when internet access is unavailable.

This document is the master implementation brief for building GhostNet
with **Kiro CLI**. Give it to Kiro as the project's source of truth,
then implement the project in small, testable milestones. Do not attempt
to generate the entire application in one prompt.

------------------------------------------------------------------------

## 1. Product vision

Build an Android-first application that allows people in the same local
area to communicate when mobile data, internet access, or central
servers are unavailable.

Each participating phone can act as:

1.  **A client** --- creates and receives messages.
2.  **A peer** --- discovers and connects to nearby devices.
3.  **A relay** --- temporarily stores and forwards messages for other
    devices.

The core demonstration should work with at least three physical Android
devices:

-   Phone A sends a message to Phone C.
-   Phone B is between A and C and acts as a relay.
-   A and C do not need a direct connection.
-   The message is encrypted for C, stored temporarily by B, and
    forwarded when a suitable connection is available.
-   The demo works with internet access disabled on all three phones.

### Product principles

-   Offline-first: core messaging must not require a cloud service.
-   Honest connectivity: clearly show whether a peer is discovered,
    connected, reachable, or merely known.
-   Store-and-forward: messages can wait safely until a route becomes
    available.
-   Privacy by design: relays must not be able to read message contents.
-   Battery-aware: discovery and advertising must be controllable and
    conservative.
-   Resilient: disconnections, duplicate packets, app restarts, and
    partial transfers must not corrupt message state.
-   Transparent: do not claim guaranteed delivery, anonymity,
    military-grade security, or unlimited range.

### Explicit MVP scope

Build these features first:

-   Android app.
-   Device identity and secure pairing.
-   Nearby peer discovery.
-   Direct encrypted text messages.
-   Local message persistence.
-   Multi-hop store-and-forward relay.
-   Message status: queued, relayed, delivered, failed/expired.
-   Basic emergency broadcast with clear scope and rate limits.
-   Network/peer diagnostics screen.

Do **not** start with voice/video calls, location tracking, public
social feeds, large file sharing, AI features, iOS support, or a cloud
messaging backend.

------------------------------------------------------------------------

## 2. Recommended architecture and technology

Use a React Native interface with a native Android networking engine.
Keep platform-specific networking out of JavaScript.

### Application layer

  -----------------------------------------------------------------------
  Area                    Technology              Responsibility
  ----------------------- ----------------------- -----------------------
  Mobile UI               React Native +          Screens and user
                          TypeScript              interaction

  Build/runtime           Expo development build  Native Android modules;
                          or React Native CLI     do not rely on Expo Go

  Navigation              React Navigation        App navigation

  State                   Zustand                 UI state and observable
                                                  app state

  UI styling              NativeWind or           Consistent responsive
                          StyleSheet              interface

  Animation               React Native Reanimated Small, purposeful
                                                  transitions

  Icons                   Lucide React Native     Consistent iconography
  -----------------------------------------------------------------------

**Important:** Choose one React Native workflow at project
initialization. Expo Go cannot load arbitrary custom native modules. Use
an Expo development build with a config plugin/prebuild workflow, or use
React Native CLI. Do not mix setup approaches casually. For the most
predictable Android-native networking work, React Native CLI is a
reasonable default.

### Native Android networking layer

  -----------------------------------------------------------------------
  Area                    Technology              Responsibility
  ----------------------- ----------------------- -----------------------
  Native language         Kotlin                  Networking engine and
                                                  Android integration

  Bluetooth               Android Bluetooth LE    Discovery, advertising,
                          APIs                    GATT data transport

  Wi-Fi peer transport    Android Wi-Fi Direct    Higher-throughput
                          APIs                    nearby peer transport

  Local network discovery Android NSD / mDNS      Discover peers on a
                                                  shared local network
                                                  where supported

  Background work         WorkManager             Deferred maintenance
                                                  and retryable work, not
                                                  continuous real-time
                                                  socket hosting

  Native bridge           React Native Native     Typed interface between
                          Module / TurboModule    Kotlin and TypeScript
  -----------------------------------------------------------------------

Treat each transport as an independent adapter. BLE, Wi-Fi Direct, and
local-network discovery have different permissions, connection models,
throughput, and device support. Do not assume they can all be active at
once or that every phone supports every transport.

**Do not make Google Nearby Connections a mandatory dependency for the
MVP.** It can be evaluated as an optional transport adapter if its SDK
availability, terms, device behavior, and offline behavior are verified.
Keep the core protocol independent of any single transport.

### Data and protocol

  -----------------------------------------------------------------------
  Area                    Technology              Responsibility
  ----------------------- ----------------------- -----------------------
  Local database          Room (SQLite)           Peers, messages,
                                                  delivery state, relay
                                                  queue

  Serialization           Protocol Buffers        Versioned, compact
                                                  packet format

  Cryptography            Google Tink or          Authenticated
                          libsodium via a         encryption and key
                          maintained Android      handling
                          integration             

  Key storage             Android Keystore        Protect device private
                                                  keys / wrapping keys

  QR pairing              QR code library         Exchange public
                                                  identity and pairing
                                                  challenge

  Logging                 Structured, redacted    Debugging without
                          logs                    leaking message content
  -----------------------------------------------------------------------

Prefer Room for the native networking engine's database. Do not create
two competing sources of truth by independently storing the same message
state in JavaScript storage and native SQLite.

### Optional backend

The MVP must not depend on a backend. Later, an optional service may
support public documentation, release distribution, or opt-in
diagnostics. It must never be required for peer discovery, routing,
encryption, or message delivery.

------------------------------------------------------------------------

## 3. System architecture

Use a layered architecture:

``` text
React Native UI (TypeScript)
        |
        | typed Native Module API
        v
GhostNet Android SDK / Facade (Kotlin)
        |
        +-- Identity & Pairing
        |
        +-- Peer Manager
        |      +-- BLE Adapter
        |      +-- Wi-Fi Direct Adapter
        |      +-- Optional LAN / NSD Adapter
        |
        +-- Message Service
        |      +-- Packet validation
        |      +-- Encryption / decryption
        |      +-- Deduplication
        |      +-- TTL and expiry
        |
        +-- Routing Engine
        |      +-- Route / neighbor table
        |      +-- Store-and-forward queue
        |      +-- Hop limit
        |      +-- Retry scheduling
        |
        +-- Room Database
        |
        +-- Android Keystore
```

### Architectural boundaries

-   UI must not call Bluetooth or Wi-Fi APIs directly.
-   The Kotlin engine owns transport, routing, persistence, and
    cryptographic operations.
-   TypeScript receives typed events and requests through a narrow
    bridge.
-   Every transport implements a common interface.
-   Routing logic must be testable without real radios.
-   The app must remain useful when a transport is unavailable or
    permission is denied.

### Transport interface

Create a Kotlin interface similar to:

``` kotlin
interface TransportAdapter {
    val transportName: String

    suspend fun startDiscovery()
    suspend fun stopDiscovery()
    suspend fun connect(peerId: String): TransportConnection
    fun observeDiscoveredPeers(): Flow<DiscoveredPeer>
}

interface TransportConnection {
    val peerId: String
    suspend fun send(bytes: ByteArray)
    fun receive(): Flow<ByteArray>
    suspend fun close()
}
```

Adapt the exact API to Android lifecycle and transport constraints.
Handle partial reads, framing, timeouts, MTU limits, and disconnects. A
BLE GATT characteristic write is not a general-purpose unlimited byte
stream; implement chunking, acknowledgements, and reassembly if using it
for packets.

------------------------------------------------------------------------

## 4. Peer identity, pairing, and security

### Device identity

On first launch:

1.  Generate a stable random device identifier.
2.  Generate a cryptographic identity key pair using a reviewed library.
3.  Store private key material securely using Android Keystore-backed
    protection where supported.
4.  Expose only the public identity and a user-editable display name.
5.  Never use a phone number, IMEI, advertising ID, or hardware serial
    number as the device identity.

### Pairing

Implement an explicit pairing flow:

1.  Device A displays a QR code containing a versioned pairing payload
    with its public identity and a short-lived challenge.
2.  Device B scans the QR code.
3.  Both devices display a short authentication code or fingerprint for
    out-of-band comparison.
4.  The user confirms the match on both devices.
5.  The devices establish and store a trusted relationship.
6.  Reject expired, malformed, replayed, or unsupported pairing
    payloads.

Do not treat scanning a QR code alone as proof that the other device is
trusted.

### Message confidentiality

Use a maintained cryptographic library and established primitives. Do
not design custom cryptography.

-   Use authenticated encryption.
-   Use a reviewed key agreement and identity-authentication flow.
-   Bind protocol version, sender identity, recipient identity, and
    message ID into authenticated context.
-   Verify signatures or authenticated identity before accepting
    messages.
-   Relays forward opaque encrypted payloads; they do not receive
    plaintext or recipient private keys.
-   Do not log keys, plaintext message bodies, QR secrets, or full
    sensitive payloads.

Have the implementation document the chosen cryptographic protocol and
threat model. If a secure end-to-end key establishment flow cannot be
implemented and tested correctly, clearly label the prototype as
experimental and do not claim production-grade end-to-end security.

### Threat model

Consider:

-   Malicious or impersonated peers.
-   Replayed packets.
-   Duplicate delivery.
-   Malformed or oversized packets.
-   Relay nodes that drop, delay, or reorder packets.
-   Device loss and local database extraction.
-   Denial-of-service through connection or message floods.
-   Permission revocation and radio shutdown.
-   Clock skew and devices with incorrect system time.

Mitigations should include authentication, packet-size limits, rate
limits, expiry, hop limits, deduplication, safe parsing, database
protection, and clear user controls. A relay can still drop traffic; do
not claim that routing guarantees delivery.

------------------------------------------------------------------------

## 5. Message protocol

Define a versioned Protocol Buffers schema before implementing routing.

A conceptual message envelope:

``` protobuf
syntax = "proto3";

message GhostPacket {
  uint32 protocol_version = 1;
  string message_id = 2;
  bytes sender_public_id = 3;
  bytes recipient_public_id = 4;
  uint64 created_at_epoch_ms = 5;
  uint64 expires_at_epoch_ms = 6;
  uint32 hop_limit = 7;
  uint32 hop_count = 8;
  PacketType packet_type = 9;
  bytes encrypted_payload = 10;
  bytes authentication_data = 11;
}

enum PacketType {
  PACKET_TYPE_UNSPECIFIED = 0;
  DIRECT_MESSAGE = 1;
  DELIVERY_RECEIPT = 2;
  EMERGENCY_BROADCAST = 3;
  PEER_ANNOUNCEMENT = 4;
}
```

This is a starting schema, not a complete security protocol. Review
field choices, canonical encoding, signatures, authentication, and
compatibility before implementation. Never put plaintext content or
private keys in relay-visible packet metadata.

### Routing rules

Implement conservative, understandable routing first:

1.  Every packet has a unique random message ID.
2.  Every packet has a finite expiry time.
3.  Every packet has a finite hop limit.
4.  A node rejects packets with invalid versions, invalid
    authentication, excessive size, expired timestamps, or exhausted hop
    limits.
5.  A node records message IDs it has already seen.
6.  A relay stores an eligible packet and forwards it to a newly
    available neighbor, subject to rate and storage limits.
7.  A relay does not forward a packet back to the connection from which
    it arrived when that can be identified.
8.  A recipient decrypts the payload and generates an authenticated
    delivery receipt.
9.  The sender receives the receipt when a route becomes available.
10. Duplicate packets must not create duplicate visible messages.

Use a simple flooding/gossip strategy with strict TTL, hop count,
duplicate suppression, and rate limits for the first demo. Do not claim
an optimal route algorithm. Later, evaluate a neighbor-based routing
strategy using measured delivery rate, latency, radio cost, and battery
consumption.

### Message states

Use explicit states:

-   `QUEUED`: saved locally and waiting for a route.
-   `SENT_TO_PEER`: transmitted to a directly connected peer.
-   `RELAYED`: accepted by a relay for forwarding.
-   `DELIVERED`: recipient has authenticated and acknowledged receipt.
-   `FAILED`: permanent failure or retry policy exhausted.
-   `EXPIRED`: packet exceeded its expiry time.

Do not mark a message as `DELIVERED` merely because a nearby relay
accepted it.

------------------------------------------------------------------------

## 6. Database model

Use Room entities and migrations.

### Required tables

**DeviceProfile** - local device ID - display name - public identity -
key reference / Keystore alias - created timestamp - protocol version

**Peer** - peer ID - display name - public identity - trust status -
last seen timestamp - supported transports - last known connection state

**Message** - message ID - sender ID - recipient ID - encrypted
payload - created timestamp - expiry timestamp - hop count - hop limit -
delivery state - conversation ID

**RelayQueue** - message ID - encrypted packet - received from peer ID -
retry count - next retry timestamp - expiry timestamp - queue priority

**SeenPacket** - message ID - first seen timestamp - expiry timestamp

Add indexes for message ID, conversation ID, delivery state, expiry, and
retry scheduling. Use database transactions when updating packet state
and relay queue state. Implement migrations and test them.

------------------------------------------------------------------------

## 7. Application screens and UX

Build a polished, accessible interface. Use a distinctive GhostNet
visual identity without sacrificing readability.

### Screen 1 --- Onboarding

-   Explain that GhostNet uses nearby radios and does not require
    internet for core messaging.
-   Explain that range and delivery depend on nearby participating
    devices.
-   Request permissions only when the user starts the relevant feature.
-   Let the user create a display name.
-   Create the local device identity.

### Screen 2 --- Home / Network status

Display:

-   Current network status: Offline mode / Internet available (internet
    is not required).
-   Discovery status.
-   Nearby peer count.
-   Active connections.
-   Pending messages.
-   Relay queue count.
-   Start/stop discovery control.
-   Clear explanation of missing permissions or unsupported hardware.

Do not display fake peer counts, simulated connectivity, or invented
signal strength.

### Screen 3 --- Nearby devices

-   List discovered peers.
-   Show display name, short device fingerprint, supported transport,
    and last-seen time.
-   Show trust state.
-   Allow pairing or opening an existing trusted conversation.
-   Make it clear that discovery does not automatically establish trust.

### Screen 4 --- Chat

-   Conversation list and individual chat.
-   Compose and send text.
-   Display message status and timestamps.
-   Show a clear queued/relayed/delivered/expired state.
-   Support resend where safe.
-   Prevent duplicate visible messages.
-   Never imply delivery before an authenticated receipt.

### Screen 5 --- Emergency broadcast

-   User must deliberately select the emergency action.
-   Explain the broadcast's actual reach: nearby peers and relays only.
-   Use a confirmation step.
-   Apply strict rate limits and expiry.
-   Clearly label emergency broadcasts as unverified user-generated
    reports.
-   Do not silently transmit GPS or personal information.

### Screen 6 --- Diagnostics

Show real measured values:

-   Adapter availability.
-   Permission status.
-   Discovery state.
-   Active transport connections.
-   Last successful packet exchange.
-   Pending relay queue.
-   Packet rejection reason counts.
-   Protocol version.

Never expose private keys, message plaintext, or sensitive identifiers
in diagnostics.

### Design direction

-   Dark-first interface with high-contrast text.
-   Restrained violet/indigo accent with a small amber emergency accent.
-   Clear typography and generous spacing.
-   Subtle network-node visualization only when based on real peer data.
-   Loading, empty, permission-denied, disconnected, and error states.
-   Screen-reader labels and scalable text.
-   Avoid excessive glow, visual clutter, and decorative fake network
    activity.

------------------------------------------------------------------------

## 8. Android permissions and lifecycle

Research the exact permissions required for the Android SDK versions
being targeted. Android permission behavior changes across OS versions.

Potential permissions include:

-   Bluetooth scan and connect permissions on newer Android versions.
-   Bluetooth advertise permission where advertising is used.
-   Legacy Bluetooth permissions with appropriate SDK caps for older
    versions.
-   Nearby Wi-Fi device permissions where required.
-   Wi-Fi state and change permissions where required by the selected
    APIs.
-   Location permission only if a selected Android API/OS version
    requires it; explain why and avoid collecting location.
-   Notification permission for foreground-service notifications on
    applicable versions.
-   Foreground service permissions and service types appropriate to the
    actual operation and target SDK.

Do not copy a generic permission list blindly. Confirm each permission
against the official Android API documentation and target SDK.

### Lifecycle requirements

-   Handle app backgrounding and process death.
-   Use a foreground service only when continuous nearby communication
    is genuinely necessary and permitted by current Android policy.
-   Show a persistent notification when required.
-   Stop discovery when the user stops it or when policy/lifecycle
    requires it.
-   Restore pending messages from Room after restart.
-   Avoid promising reliable always-on background mesh operation;
    Android battery management and OEM restrictions can interrupt it.
-   Provide a visible reconnect/retry path.

------------------------------------------------------------------------

## 9. Repository structure

Use a monorepo with clear separation:

``` text
ghostnet/
├── .kiro/
│   ├── steering/
│   │   ├── product.md
│   │   ├── architecture.md
│   │   ├── security.md
│   │   └── coding-standards.md
│   ├── specs/
│   │   ├── device-identity/
│   │   ├── peer-discovery/
│   │   ├── secure-pairing/
│   │   ├── messaging/
│   │   ├── mesh-routing/
│   │   └── emergency-broadcast/
│   └── hooks/
├── app/
│   ├── src/
│   │   ├── components/
│   │   ├── screens/
│   │   ├── navigation/
│   │   ├── state/
│   │   ├── services/
│   │   ├── native/
│   │   ├── theme/
│   │   └── types/
│   └── android/
├── protocol/
│   ├── proto/
│   └── README.md
├── docs/
│   ├── architecture.md
│   ├── threat-model.md
│   ├── protocol.md
│   ├── testing.md
│   └── demo-script.md
├── scripts/
├── .gitignore
├── LICENSE
├── README.md
└── package.json
```

Adapt the structure to the chosen React Native workflow. Keep native
Kotlin code in the Android project or a dedicated Android library
module. Do not create empty folders solely to match this example.

------------------------------------------------------------------------

## 10. Kiro CLI workflow

Use Kiro CLI as the development agent, but keep every important decision
in repository files so the project remains reproducible.

### Step 1 --- Initialize the repository

Create the Git repository and initialize the React Native Android
project. Confirm that it builds and runs on a physical Android device
before implementing networking.

Then open Kiro CLI in the repository root.

### Step 2 --- Create steering files

Ask Kiro:

``` text
Read the GhostNet master development blueprint in GHOSTNET_KIRO_BLUEPRINT.md.

Create project steering documents under .kiro/steering:
- product.md
- architecture.md
- security.md
- coding-standards.md

The documents must capture the product goals, MVP scope, architecture boundaries,
Android-first constraints, offline-first requirement, threat model, coding conventions,
testing expectations, and non-goals.

Do not implement application features yet. Avoid inventing SDK capabilities.
Identify any unresolved technical decisions and list them explicitly.
```

Review the generated files and commit them.

### Step 3 --- Create Kiro specs

Use Kiro spec-driven development. Create separate specs for:

1.  Device identity.
2.  Peer discovery.
3.  Secure pairing.
4.  Direct messaging.
5.  Message persistence.
6.  Mesh routing and store-and-forward.
7.  Emergency broadcast.
8.  Diagnostics and UI.

Prompt:

``` text
Create a Kiro spec for the device-identity feature.

Include:
- user stories and measurable acceptance criteria
- functional and non-functional requirements
- Android platform constraints
- security and privacy requirements
- data model and API contracts
- error and lifecycle cases
- unit, integration, and device test plans

Keep requirements testable. Do not implement the feature until the spec is reviewed.
Call out assumptions and unresolved decisions.
```

Repeat for each feature. Do not combine the entire application into one
enormous spec.

### Step 4 --- Implement in vertical slices

For every spec:

1.  Review requirements.
2.  Review the proposed design.
3.  Approve or revise the task breakdown.
4.  Implement one task at a time.
5.  Run relevant tests after each task.
6.  Review the diff for security, lifecycle, and architecture issues.
7.  Update docs and acceptance criteria.
8.  Commit a working milestone.

### Step 5 --- Use Kiro CLI effectively

Use the installed Kiro CLI help output as the authority for the commands
supported by your installed version. CLI commands and flags can change.

Start with:

``` bash
kiro-cli --help
```

Then inspect the available agent, chat, spec, and hook workflows for
that installed version. Do not assume commands from a different Kiro
release.

Use prompts like:

``` text
Inspect the current repository and summarize its architecture.
Do not change files. Identify build failures, missing tests, and risky assumptions.
```

``` text
Implement only the next incomplete task in the approved peer-discovery spec.
Do not change unrelated modules. Add tests and report the exact files changed.
```

``` text
Review this diff as a senior Android networking and application-security engineer.
Look for permission errors, lifecycle leaks, insecure packet handling, duplicate
message bugs, unbounded queues, and false delivery states. Do not modify files yet.
```

``` text
Run the relevant unit tests, lint, type checking, and Android build.
Fix only failures caused by the current task. Report commands and results honestly.
```

### Step 6 --- Add Kiro hooks

After the basic project is stable, configure hooks using the hook format
supported by your installed Kiro version.

Useful automation ideas:

-   After editing TypeScript: run formatting, lint, and type checks.
-   After editing Kotlin: run Kotlin formatting and relevant unit tests.
-   After changing protocol definitions: regenerate generated code and
    run protocol compatibility tests.
-   Before a commit: run the fast test suite and check for accidental
    secrets.
-   When a spec changes: flag implementation and documentation that may
    now be outdated.

Hooks must be safe, bounded, and documented. Do not automatically run
destructive commands or expose secrets.

### Step 7 --- Kiro Crew / multi-agent work

If Kiro Crew is available in your installed environment, use separate
specialist roles:

-   **Android networking engineer:** BLE, Wi-Fi Direct, lifecycle and
    permissions.
-   **Protocol engineer:** packet format, routing, deduplication and
    retries.
-   **Security engineer:** identity, pairing, encryption and threat
    review.
-   **Frontend engineer:** React Native screens and native bridge
    integration.
-   **QA engineer:** unit, integration, multi-device and failure
    testing.

Give agents bounded tasks and shared interface contracts. Do not allow
multiple agents to edit the same core files concurrently without
coordination. If Crew is not available in your installed CLI version,
use sequential specialist prompts instead.

------------------------------------------------------------------------

## 11. Development milestones and acceptance criteria

### Milestone 0 --- Build foundation

Deliver: - React Native Android app boots on a physical phone. - Kotlin
native module is callable from TypeScript. - CI or local scripts run
lint, type checking, tests, and Android build. - Steering files and
initial specs are committed.

Acceptance: - Clean checkout can be built using documented steps. - No
networking feature is falsely shown as working.

### Milestone 1 --- Device identity

Deliver: - Local device ID and display name. - Public identity. -
Private-key protection plan. - Identity persistence across app restarts.

Acceptance: - Restarting the app does not silently create a new
identity. - Private key material is not logged or exposed to JavaScript.

### Milestone 2 --- Peer discovery

Deliver: - BLE discovery and advertising on supported Android devices. -
Nearby peer list. - Permission and adapter diagnostics.

Acceptance: - Two physical devices discover each other with internet
disabled. - Denied permissions produce clear UI guidance. - Unsupported
devices fail gracefully.

### Milestone 3 --- Direct connection and messaging

Deliver: - Connect to a selected peer. - Exchange framed packets. - Send
and receive a text message. - Persist messages in Room.

Acceptance: - Two phones exchange a message with internet disabled. -
App restart preserves message history. - Disconnect during send does not
mark the message delivered.

### Milestone 4 --- Secure pairing and encryption

Deliver: - QR pairing and fingerprint confirmation. - Authenticated peer
relationship. - Encrypted message payload. - Safe key storage.

Acceptance: - Untrusted peers cannot silently impersonate trusted
identities. - Modified or invalid packets are rejected. - Relay-visible
payload contains no readable message text.

### Milestone 5 --- Three-device relay

Deliver: - Relay queue. - Message ID deduplication. - Hop limit and
expiry. - Forwarding on a newly available connection. - Delivery
receipts.

Acceptance: - A sends to C through B while A and C cannot communicate
directly. - B cannot read the message plaintext. - Repeated packet
delivery does not create duplicate chat messages. - The sender is marked
delivered only after C acknowledges.

### Milestone 6 --- Wi-Fi transport

Deliver: - Wi-Fi Direct adapter on supported Android devices. -
Transport selection/fallback. - Chunking and reassembly where
required. - Transfer and disconnect tests.

Acceptance: - Devices can exchange packets using the selected Wi-Fi
transport without internet. - BLE-only operation remains functional if
Wi-Fi Direct is unavailable. - Transport switching does not duplicate
messages.

### Milestone 7 --- Emergency broadcast and diagnostics

Deliver: - Explicit emergency broadcast flow. - Expiry and rate
limits. - Network diagnostics. - Clear delivery and reach limitations.

Acceptance: - Broadcasts are visibly distinguished from private
messages. - No hidden location sharing. - Diagnostics show real engine
state.

### Milestone 8 --- Hackathon polish

Deliver: - Consistent UI and onboarding. - README and architecture
documentation. - Public repository and license. - Demo script and short
video. - Reproducible build instructions.

------------------------------------------------------------------------

## 12. Testing strategy

A simulated network is useful for fast routing tests, but it is not
proof that Android radios work.

### Unit tests

Test:

-   Packet encoding and decoding.
-   Invalid protocol versions.
-   Oversized packets.
-   Message ID deduplication.
-   Hop-limit enforcement.
-   Expiry.
-   Retry scheduling.
-   Queue limits.
-   Routing decisions.
-   State transitions.
-   Key and authentication failure handling.

### Integration tests

Test:

-   Kotlin engine with Room.
-   Native module event delivery.
-   BLE adapter connection and disconnect.
-   Wi-Fi Direct connection and disconnect.
-   Database recovery after process restart.
-   Transport fallback.

### Physical-device tests

Use at least three real Android phones from different manufacturers if
possible.

Test cases:

1.  A and B discover each other.
2.  A and B exchange a direct message.
3.  A, B, and C discover peers.
4.  A sends to C through B.
5.  Internet is disabled on every phone.
6.  B is temporarily disconnected and later reconnects.
7.  The app is backgrounded and reopened.
8.  Bluetooth permission is revoked.
9.  Bluetooth is switched off during transfer.
10. A duplicate packet is delivered.
11. An expired packet is received.
12. A malformed or oversized packet is rejected.

Record device models, Android versions, transport used, measured time,
and actual result.

### Performance and reliability

Measure rather than invent:

-   Peer discovery time.
-   Connection setup time.
-   Message delivery latency.
-   Delivery success rate over repeated trials.
-   Relay queue size.
-   Battery impact during a fixed test.
-   Behavior under intermittent connectivity.

------------------------------------------------------------------------

## 13. Demo plan for judges

Prepare a reliable three-phone demo. Do not depend on a simulated UI.

### Suggested 2--3 minute sequence

**0:00--0:20 --- The problem**

Explain that internet and cellular networks can become unavailable
during outages and emergencies.

**0:20--0:45 --- Show the network**

Show three phones: GhostNet A, B, and C. Disable internet on all
devices. Show real peer discovery and connection status.

**0:45--1:20 --- Demonstrate multi-hop delivery**

Keep A and C outside direct communication range or disable their direct
transport path in a controlled test. Keep B connected to both. Send a
message from A to C. Show B relaying an opaque packet and C receiving
the decrypted message.

**1:20--1:45 --- Demonstrate resilience**

Temporarily disconnect a peer, queue a message, reconnect, and show
store-and-forward behavior.

**1:45--2:10 --- Show security**

Show trusted peer identity, pairing confirmation, encrypted relay
payload, and delivery receipt. Do not reveal secrets.

**2:10--2:40 --- Show engineering**

Briefly show the architecture, Kiro specs, selected Kiro hooks, test
results, and repository structure.

**2:40--3:00 --- Close**

Explain the limits honestly: range depends on radio conditions,
participating devices, Android restrictions, and the available relay
path.

### Demo reliability checklist

-   Charge all phones.
-   Test with the exact devices and Android versions used in the
    recording.
-   Disable mobile data and Wi-Fi internet access without disabling the
    local peer transport needed by the demo.
-   Prepare a backup recording of a successful real-device run.
-   Keep logs free of private keys and message plaintext.
-   Do not edit a demo to imply that a simulated relay was a real one.
-   Show the actual app build and real message status.

------------------------------------------------------------------------

## 14. README and submission checklist

The public GitHub repository should include:

-   Project overview and elevator pitch.
-   Category: Frankenstein.
-   Problem statement and intended users.
-   Features implemented versus planned.
-   Architecture diagram.
-   Transport limitations and supported Android versions.
-   Setup and build instructions.
-   Permission explanations.
-   Test instructions and actual test results.
-   Security and privacy notes.
-   Screenshots and demo video.
-   License.
-   Kiro usage explanation.
-   `.kiro/` directory and relevant specs/steering/hooks, as required by
    the event rules.

Never claim that a feature is complete unless it has been implemented
and tested. Clearly separate actual capabilities, experimental
capabilities, and roadmap items.

------------------------------------------------------------------------

## 15. Master prompt for Kiro CLI

After placing this file at the repository root as
`GHOSTNET_KIRO_BLUEPRINT.md`, start Kiro CLI and use this prompt:

``` text
You are the lead engineer for GhostNet, an Android-first offline mesh
communication application. Read GHOSTNET_KIRO_BLUEPRINT.md completely and
treat it as the product and engineering source of truth.

Your first task is NOT to build the entire app.

PHASE A:
1. Inspect the repository and current toolchain.
2. Identify the installed React Native workflow and Android SDK configuration.
3. Identify the installed Kiro CLI capabilities and available spec/hook workflows.
4. Create .kiro/steering documents for product, architecture, security, and coding standards.
5. Create a technical decision record for transport choices, Android versions,
   cryptographic library, and React Native native-module approach.
6. Create separate Kiro specs for identity, discovery, pairing, messaging,
   persistence, routing, emergency broadcast, and diagnostics.
7. Write a risk register identifying technical uncertainties and device-specific
   constraints.

PHASE B:
Do not proceed until the Phase A artifacts are reviewable.
Then implement only Milestone 0 and Milestone 1 from the blueprint.

ENGINEERING RULES:
- Kotlin owns Android radio APIs, routing, persistence, and cryptography.
- TypeScript owns presentation and user interaction.
- Keep transport adapters independent.
- The core messaging flow must work without a cloud backend.
- Use established cryptographic libraries; never invent cryptography.
- Do not log private keys or plaintext messages.
- Do not fake peer discovery, connectivity, relay, or delivery states.
- Every feature needs tests and documented acceptance criteria.
- Handle permissions, Android lifecycle, process death, and device limitations.
- Do not silently expand scope.
- Do not modify unrelated files.
- Do not claim tests passed unless you actually ran them.

At the end of each milestone, report:
1. What was implemented.
2. Files created or modified.
3. Commands actually executed.
4. Tests and build results.
5. Known limitations and unresolved decisions.
6. The next smallest safe task.

Begin with repository inspection and Phase A. Ask for clarification only when
a decision is genuinely blocking; otherwise document the assumption and proceed
with the safest reversible option.
```

------------------------------------------------------------------------

## 16. Final engineering advice

The hardest part of GhostNet is not the chat interface. It is making
real Android devices discover one another, maintain connections within
OS limits, and forward messages correctly across multiple hops.

Prioritize a working **three-device offline relay** over a large feature
list. A small, reliable, measurable prototype will make a stronger
hackathon submission than a visually impressive application whose
networking is simulated.
