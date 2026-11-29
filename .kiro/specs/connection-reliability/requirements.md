# Nearby connections and recovery

Authorized 2026-11-29: test on the connected Moto G54 (USB) and Pixel 7 Pro (wireless), fix connection stability, control all supported modes in Nearby, show each peer's shared/live paths, reconnect when devices return, and remove Internet from the app.

- CR-1: Nearby exposes six local mode toggles before the device list. Each peer shows authenticated live paths and separately labels mutually enabled paths that are still being established.
- CR-2: Native desired-mode settings survive radio/network loss and process restarts. Explicit Stop clears that mode; default backgrounding releases radios but preserves choices for the next foreground session. Background operation still requires opt-in.
- CR-3: Enabled BLE uses bounded scan windows with conservative restart gaps; enabled LAN watches Wi-Fi network changes and retries bounded discovery/resolution. Closing a link must not require opening chat or tapping Scan again.
- CR-4: Auto chooses the highest-priority healthy authenticated path, falls back after real failure evidence, and upgrades when a preferred path returns. Manual mode remains strict and queues if unavailable.
- CR-5: Register a transport before its reader can dispatch frames. Avoid simultaneous opposite BLE dials and use the negotiated server MTU. Keep timeouts, bounds, consent, encryption and signed receipts.
- CR-6: Remove Internet controls, active adapter and network client dependency. Preserve legacy database columns/history and safely retire obsolete Internet preferences.
- CR-7: Test actual encrypted exchange and recovery between both phones, recording exact modes and limits. QA uses isolated app data when the owner's signing key prevents an in-place test update. Do not erase identities or claim instant recovery, physical distance or unsupported-radio success without evidence.
