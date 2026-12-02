# Design: Auto mesh network

## Components

| Component | Where | Role |
| --- | --- | --- |
| `NetworkRolePolicy` | `core/mesh` | Pure function: peers, offers, capability and timers in, actions out (`StartHosting`, `StopHosting`, `Join`, `Invite`). |
| `NetworkOrchestrator` | `core/mesh` | Reads trusted connected peers from `MeshService`, applies the policy every reconcile tick (3 s) and throttles host retries (20 s) and invites (30 s). |
| `HotspotTransport` | `core/transport` | Tracks hosting and joining separately so a Hub can do both. Refuses the combination when `isStaApConcurrencySupported()` is false. |
| `RadioGuard` + `RadioEnablePolicy` | `core/transport` | Reads Wi-Fi and Bluetooth state each tick and calls a `RadioEnabler` when a needed radio is off. |
| `radioEnabler` | `GhostNetModule` | Starts `ACTION_REQUEST_ENABLE` (Bluetooth) or `Settings.Panel.ACTION_WIFI` (Wi-Fi) from the foreground activity. |
| `autoStart` | `discoveryStore.ts` | Requests access once and calls `startDiscovery` on launch and on return to foreground. |
| `NetworkStatus` | `components` | Read-only radios and role. |

## Flow

1. BLE finds a phone and the existing consent/handshake makes it a trusted connected contact.
2. The orchestrator sees a contact without a HOTSPOT path. A concurrent phone hosts at once, others wait 8 s.
3. The host sends the hotspot invitation through `MeshService.inviteToNetwork` (HPKE encrypted, expires after 120 s).
4. The receiver accepts automatically, and Android asks the user to approve joining.
5. Messages cross hotspots through existing routing, because each hotspot is a separate subnet.

## Decisions

- Offers are not keyed off a new capability bit. Changing `CAPABILITIES` would break mixed versions, so concurrency is local knowledge and ID order resolves ties.
- Default modes are BLE, Local Wi-Fi and Hotspot. Wi-Fi Direct, Aware and Classic stay available to the engine but are not turned on automatically, because they compete for the Wi-Fi radio or need a visible discoverability prompt.
- A Hub keeps hosting while any trusted peer is in reach, even when no newcomer needs it. Stopping early would drop the extension just as a phone arrives.
