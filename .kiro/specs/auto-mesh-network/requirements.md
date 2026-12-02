# Requirements: Auto mesh network

Extends `connection-reliability`. Source: user request to form a device-only network with no manual Wi-Fi or Bluetooth controls.

| ID | Requirement |
| --- | --- |
| AMN-1 | When the identity is ready, the app shall request missing Nearby access once and then start BLE, Local Wi-Fi and Hotspot modes without a start button. |
| AMN-2 | The UI shall not show a control that turns Wi-Fi, Bluetooth or a connection mode on or off. The only permitted action is opening app settings after Android blocked Nearby access. |
| AMN-3 | While the app is in the foreground and a needed radio is off, the app shall show Android's own enable prompt, and shall wait 30 s before repeating it. After 3 prompts without the radio turning on it shall wait 5 min. |
| AMN-4 | The app shall not claim it turned a radio on silently. Android 10+ does not allow that. |
| AMN-5 | A phone whose radio supports station and access-point operation together (concurrent) shall host a local-only hotspot as soon as a trusted connected contact has no hotspot path, and shall keep hosting after it joins a parent (Hub). |
| AMN-6 | A phone that cannot do both shall wait 8 s for an invitation before hosting, shall never host while joined (Leaf), and shall stop hosting without clients to join a parent. |
| AMN-7 | When two phones both host, the phone with the higher public ID shall accept the lower ID's invitation, so both do not join each other. |
| AMN-8 | Hotspot invitations shall be sent only to trusted, currently connected contacts, at most once per 30 s per contact, and shall be accepted only from such contacts. |
| AMN-9 | The hotspot password shall not cross the React Native bridge. |
| AMN-10 | Messages between phones on different hotspots shall be relayed by the existing routing policy over authenticated links, not by IP forwarding. |

## Limits

- Joining a hotspot uses `WifiNetworkSpecifier`, so Android shows its own approval dialog. It cannot be skipped.
- `LocalOnlyHotspot` allows one hotspot per app and chooses its own name and password. Client count is device-limited.
- Hosting and joining at once depends on `WifiManager.isStaApConcurrencySupported()`. Reported support can be wrong on some chipsets.
- Hotspot needs Android 13+ (`NEARBY_WIFI_DEVICES`). Phones on Android 12 use BLE only.
- Requests for permissions happen when the app opens after identity setup, not at the first app launch. Product owner chose this over per-feature prompts on 2026-12-02.
