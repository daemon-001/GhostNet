# Broadcast chat, alerts and network setup guidance

Status: implemented in code; verification results are recorded in `docs/testing.md` only after physical runs. Authorized by the user's request on 2026-12-01 ("separate nearby broadcast chat, notifications and popups, Nearby setup menu, overall UI/UX").

Extends `adaptive-connections`, `emergency-broadcast` and `network-experience`. No wire protocol, crypto or storage change.

| ID | Acceptance criterion |
| --- | --- |
| BC-1 | The Messages tab shall pin a Nearby broadcast conversation at the top of the list, with the latest broadcast as its preview. Opening it shall show public broadcasts as a chat feed, oldest at the top and newest at the bottom. The app shall not add a separate navigation tab for it. |
| BC-2 | Each received broadcast shall show the sender's username and `#` plus the first 4 characters of the sender's identity fingerprint. |
| BC-3 | When the sender is not a known peer, the feed shall show "Unknown ghost" with the tag. It shall never invent a name. |
| BC-4 | The feed shall state that names are chosen by senders and that the 4-character tag is a hint, not proof of identity. |
| BC-5 | A broadcast shall still need an explicit public-send confirmation, and the 280-byte limit and the native rate-limit wait shall remain visible. |
| AL-1 | The app shall alert the user with Android system notifications for a new connection request, an incoming private message and an incoming broadcast. It shall not show an in-app popup or banner for them. |
| AL-2 | While GhostNet is visible, an alert for the screen the user is already viewing (that chat, the Messages list for requests, the broadcast chat) shall not be posted. Alerts for other screens shall. |
| AL-3 | The first state after startup, and history already stored, shall not raise alerts. |
| AL-4 | Notifications shall be posted while GhostNet is in the background, when notification permission is granted. Nearby connections only run in the background when Keep connections in background is on, and the Alerts section shall say so and offer to turn it on. Nothing can arrive after Android ends the process. |
| AL-5 | Private message notifications shall not contain the message body. Lock-screen visibility shall be private. |
| AL-6 | Notification permission shall be requested only when the user turns alerts on, with the reason shown first. Denial shall leave a visible path to app settings. |
| NS-1 | The Nearby tab shall list what the phone needs (Bluetooth, Nearby access, Wi-Fi, a shared network, a link to the person) with state read from native snapshots. |
| NS-2 | Opening a device shall show an "Expanding network" popup with the same checklist for that person, live progress, and the next action. |
| NS-3 | Where Android blocks a switch, the app shall open the system Wi-Fi or hotspot settings instead of claiming to change them. |
| NS-4 | A step shall be marked done only when native state says so. Progress shall never be simulated. |
| UX-14 | Every new control has an accessibility label, a 48dp minimum target, scalable text, and loading, empty and error states where data is asynchronous. |
