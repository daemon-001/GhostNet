# Network Experience: design

## Product direction

GhostNet helps nearby people find each other when internet access disappears. Retain the blueprint's Frankenstein category and Android-first React Native/Kotlin architecture. Use a dark violet communications-tool aesthetic, an original geometric ghost, and restrained circular radar details. Amber stays reserved for future emergency flows.

Three approaches considered: cosmetic updates to the foundation screen; an app shell with foreground discovery; the entire messaging and relay roadmap at once. The middle option gives the user a real next capability and a polished interface while keeping the radio and crypto work testable in stages.

## Presentation

`AppShell` provides four tabs and Android back behavior. Network presents native availability and a discovery action. Nearby lists actual session aliases with unverified status and measured RSSI. Messages explains the next milestones. Identity owns rename, fingerprint, reset, and diagnostics navigation. Independent screens keep tab rendering inexpensive; no new dependencies are added.

Semantic colors live in `src/theme/colors.ts`; timing and width/gutters in `tokens.ts`. System fonts remain local and scale with the OS. Content scrolls within safe areas, has a 640dp maximum width, and leaves the tab bar in normal layout. Ghost and icons are original native vector geometry. The UI is intentionally dark-first; a light theme is outside this slice.

## Native flow

UI -> validated TS discovery wrapper -> narrow TurboModule -> `DiscoveryTransport` -> `BleDiscovery`. A Kotlin StateFlow emits complete immutable snapshots. JavaScript neither invents peers nor persists domain state. `PeerTable` and `DiscoveryAdvertisement` have no Android dependencies and run in JVM tests.

Use Android's balanced scan/advertise modes, a 60-second session limit, a 10-second restart guard, and foreground-only operation. The legacy advertisement contains service data for the custom 128-bit GhostNet UUID plus a one-byte protocol version and eight random bytes. With AD headers and flags this fits in 30 bytes; filter by that service-data UUID/version. Do not add a second service-UUID-list element, which would exceed the legacy limit. A new alias is generated on every manually started session. This is discovery, not anonymity or authentication.

Radio callbacks, OS-state updates, and cleanup serialize on the main dispatcher. Permission requests stay in the Android host bridge. Stop scanning/advertising on timeout, Bluetooth state change, backgrounding, identity reset, or bridge invalidation. Callback instances are checked so late callbacks from previous sessions cannot mutate current state. Scan failure stops the session; advertising failure keeps scanning available with an explicit warning.

## Limits and subsequent milestones

This is M2a, a subset of `.kiro/specs/peer-discovery`. GATT connections, HELLO handshakes, tie-breaks, the complete frame `TransportAdapter`, secure pairing, encrypted direct messages, and relays remain unimplemented. Sightings are short-lived session aliases, not persistent peer identities. No CONNECTED, REACHABLE, TRUSTED, or DELIVERED state is emitted.

## Validation

Jest exercises onboarding/navigation, permission timing/denial, native rename, wrapper validation, event cleanup, and concurrent action guarding. JVM tests exercise advertisement bounds/version and peer deduplication/capacity/aging with an injected clock. Run TypeScript, ESLint, Prettier, core Android lint, Kotlin compilation/tests, debug/release builds, and emulator UI checks. Record physical BLE behavior separately when two phones are available.
