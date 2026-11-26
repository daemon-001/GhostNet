# Network Experience (M2a)

Status: implemented; verification results in `docs/testing.md`. Authorized as part of the user's development continuation on 2026-11-26. Visual direction confirmed: dark violet with subtle ghost/radar details.

## Goal

Turn the identity foundation into an understandable Android communications app while implementing foreground BLE sightings. This slice does not implement connections, trust, messaging, or relay.

| ID | Acceptance criterion |
| --- | --- |
| UX-1 | First launch explains local identity, accepts a name, and creates identity only on explicit action. |
| UX-2 | Network, Nearby, Messages, and Identity have labeled tabs and Android back navigation. |
| UX-3 | The dashboard reports actual native state; unknown counts show a dash. No simulated peers or activity. |
| UX-4 | Discovery starts on explicit tap, after the Nearby Devices permission explanation and system prompt. |
| UX-5 | Bluetooth off, access denied, permanent denial, unsupported hardware, scan error, and no sightings have a useful next step. |
| UX-6 | Each scan lasts at most 60 seconds, stops on background/bridge destruction, and never resumes automatically. |
| UX-7 | Advertisements contain only a protocol version and fresh random 64-bit session alias, without device names, addresses, or public identity. |
| UX-8 | Observations are bounded to 64 aliases, age to KNOWN after 30 seconds, and expire after 120 seconds on the next table read. |
| UX-9 | Sightings show measured RSSI in dBm, never estimated distance or verified identity. |
| UX-10 | The original ghost guides setup and empty/error states; instructions retain clear action labels. |
| UX-11 | Radar animation uses the native driver, stops in background, and respects reduced motion. All controls have labels, pressed states, and at least 48dp tap areas. |
| UX-12 | Identity supports native name changes, selectable fingerprints, and the existing two-step reset. |
| UX-13 | Messages disclose their development status. Diagnostics report actual call/event/error results. |

Physical-radio acceptance still requires two Android phones; an emulator or fake cannot satisfy it.
