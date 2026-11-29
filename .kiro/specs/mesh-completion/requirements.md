# Mesh completion: requirements

Authorized by the user's 2026-11-28 request to implement the pending features and show chosen usernames in Nearby. This spec consolidates the original milestone drafts. Existing dark violet styling and local identities are preserved.

| ID | Requirement |
| --- | --- |
| CMP-1 | After a valid HELLO exchange, Nearby SHALL show the exact normalized display name set on the other phone. Advertising aliases and Bluetooth OS names SHALL NOT become usernames. |
| CMP-2 | Renaming SHALL persist locally and update connected peers through a new signed HELLO. Before name exchange, the UI SHALL show a neutral unknown-phone state. |
| CMP-3 | Both endpoints SHALL prove possession of their identity signing keys and bind both identities/nonces into the live connection. Trust SHALL require matching-code confirmation from both sides. |
| CMP-4 | Pairing QR SHALL identify the selected live peer/session, expire, reject replay, and require explicit confirmation. Camera access SHALL be requested at use. |
| CMP-5 | Private text SHALL be limited to 1,000 UTF-8 bytes, encrypted to the trusted recipient with Tink HPKE, signed, and persisted before transmission. Local bodies SHALL be AEAD-encrypted. |
| CMP-6 | Only a valid intended-recipient receipt SHALL set Delivered. Whole-frame ACK, relay acceptance, failure, expiry, and queued states SHALL remain distinct. |
| CMP-7 | Receive SHALL commit deduplication, encrypted history, and required queue records transactionally. Restart recovery SHALL use Room without silently resetting existing data or identities. |
| CMP-8 | Eligible nodes SHALL store and forward opaque signed packets with bounded TTL/hops, retries, queues, deduplication, origin quotas, and an explicit relay control. |
| CMP-9 | Optional Android 13+ Wi-Fi Direct SHALL carry the same protocol and identity; denied/disabled/unsupported/failure states SHALL offer recovery. No cloud service SHALL be required. |
| CMP-10 | Public reports SHALL disclose unencrypted visibility, require review and a second explicit confirmation, be signed/rate-limited, and remain labeled unverified. Mute SHALL stop displaying/forwarding reports. |
| CMP-11 | Background radio work SHALL require opt-in to an Android connected-device service. Leaving the app without opt-in SHALL stop radios, including delayed scan starts. Periodic storage cleanup SHALL never start radios. |
| CMP-12 | Diagnostics SHALL show measured state and provide user-initiated, redacted export. No private keys, message text, peer names/IDs, QR challenges, or radio addresses SHALL enter the report. |
| CMP-13 | The UI SHALL retain the premium dark violet theme, explicit loading/errors, accessible controls, native-owned state, and Android back handling. Failed sends SHALL preserve draft text. |

Acceptance includes passing automated checks, an in-place schema upgrade, direct/relay simulations with real cryptography, and an installable build. Physical BLE/Wi-Fi/QR and OEM acceptance are separately recorded in `docs/testing.md`; simulation never satisfies a physical criterion. Public publishing, licensing, hackathon submission, and independent security audit are separate release work.
