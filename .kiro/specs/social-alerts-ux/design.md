# Design

## Alerts

`ActivityAlerts.plan(previous, current)` (Kotlin, `core/mesh`) compares two consecutive mesh snapshots:

- no `previous`, or `previous.loaded == false`: baseline, no alerts (AL-3)
- request: a peer with `confirmedRemote && !confirmedLocal`, not BLOCKED, that was not in that state before
- message: an incoming, non-emergency message id not present before
- broadcast: an incoming emergency message id not present before, unless broadcasts are muted

Each alert carries a `target` (`messages`, `peer:<id>`, `broadcast`). There is no in-app popup. `AlertNotifier` (app module) collects `engine.mesh.state` for the life of the process and posts to channel `ghostnet_alerts` (default importance, `VISIBILITY_PRIVATE`, generic lock-screen version) when `POST_NOTIFICATIONS` is granted. If GhostNet is visible and `alert.target == engine.viewing` it posts nothing. JS reports `viewing` through `setViewing` whenever the open screen changes. A limiter caps notifications at 6 per minute. Content intents open `ghostnet://messages` or `ghostnet://broadcast`; the activity only selects a screen from that URL. Private message text never goes into a notification.

Background: without the foreground service (Keep connections in background) the engine stops its radios shortly after the app leaves the screen, so no new packets arrive. The Alerts section on the Identity tab states this and offers the setting.

## Broadcast chat

`BroadcastScreen` replaces `EmergencyScreen` and opens as a detail screen from a pinned row at the top of Messages, like a chat. Notifications open `ghostnet://broadcast`, which selects Messages and opens that screen. Sender display: own messages "You"; known peer: `peer.name`; otherwise "Unknown ghost". Tag: `#` + first 4 hex characters of the public ID upper-cased. This equals the first group of the fingerprint (`PublicIdentity.fingerprint()` is the first 16 bytes of the public ID).

Limits: 4 hex characters are 16 bits. Someone can grind a keypair that collides with a given tag, and names are free text, so the tag is a hint only (BC-4).

## Network setup

`networkSetup.ts` derives steps from `ConnectionsSnapshot`, `DiscoverySnapshot` and the peer:

1. Bluetooth on (`bluetoothOn`)
2. Nearby access (discovery state not PERMISSION_*)
3. Wi-Fi on (`wifiOn`)
4. Shared network: HOTSPOT adapter `HOSTING`/`JOINED`, or LOCAL_WIFI not `DISABLED/JOIN_WIFI_FIRST`
5. Link to the person: a path with `online`

Actions use existing native calls (`acceptHotspotInvite`, `inviteToHotspot`) and `Linking.sendIntent` for system settings. Android 10+ does not let apps toggle Wi-Fi or tethering, so those steps open settings (NS-3).

## Threats

Spoofed sender names: mitigated only by the tag hint and wording; not solved. Notification content leakage: bodies omitted for private messages. Deep link: carries only a tab name.
