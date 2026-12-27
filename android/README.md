# Offline Connect — v0.1.0
A free, open-source offline communicator. Android first (Android 8.0 / API 26 and newer), iPhone later.

**This is a development/field-test build, not an audited secure messenger or emergency service.** Both physical phones must run Offline Connect. No account, server, SIM or internet service is required for these local transport paths. Android declares the INTERNET permission to open ordinary local TCP sockets; the app has no external service endpoints, analytics or ads.

## Test the first milestone on two Android phones
1. Install the same APK on both phones. Allow installation from the source you use. Launch and optionally edit the local nickname.
2. Grant nearby-device permissions when prompted. Keep both apps open.
3. **Wi-Fi Direct:** enable Wi-Fi on both phones (and system Location if Android requires it). Mobile data can be disabled. Tap Wi-Fi Direct on both. On just one phone, choose the other device in the peer list; accept the system connection invitation on the other. Wait for the comparison code. If connection fails, disconnect both, wait a few seconds, and scan again.
4. **Bluetooth:** enable Bluetooth. Tap Bluetooth on both phones. Tap Make BT visible on the receiving phone and accept the Android discoverability prompt. Select that phone on the sending phone and accept system pairing if prompted. A Bluetooth device already paired in Android settings can also appear in the list.
5. Compare **all four groups** of the displayed 16 hexadecimal characters, in person, on both devices. Only tap Codes match when they are identical. Both phones must confirm before text can be sent. Reject any mismatch or unexpected connection.
6. Send several messages in both directions, including Nepali text and emoji. Verify the content on the receiving phone, not just the sender. Walk out of range; verify the app reports a disconnection. Reopen/scan and reconnect, then verify the fresh code again.
7. Try dark mode, rotation, keyboard and denied permissions. Record phone models, Android versions, transport, approximate distance and any error. If Wi-Fi Direct is unavailable, try Bluetooth. Actual range depends on devices, obstacles and radio interference.

## Current implementation
- Small native Java app, light/dark theme, persisted local nickname, nearby Bluetooth discovery (paired and visible devices) and Wi-Fi Direct peer discovery.
- Direct one-to-one Bluetooth RFCOMM or Wi-Fi Direct group-owner TCP connection; system permission, pairing and discovery UI as applicable.
- Experimental per-session P-256 ECDH + HKDF-SHA256 + directional AES-256-GCM authenticated encryption; fresh human comparison code on each connection, explicit confirmation by both ends, bounded input lengths/sequence counters, encrypted text only after matching codes.
- In-memory chat (up to 200 messages in current session); no history or user data uploaded. The current session is not retained across app termination, and the transport is intentionally manually selected.
- Source code under Apache-2.0; no third-party runtime libraries.

## Security and current limitations
- The comparison code must be compared directly with the intended person, not sent over the unverified channel. The initial channel is not authenticated until both users verify. This protocol is experimental; it has no independent security review. Do not use for sensitive/high-risk conversations yet.
- The APK was compiled against Android SDK 35; manifest, resource packaging, APK signatures and ZIP alignment checked. 19 JVM protocol tests used real local TCP sockets; hardware radio discovery, Android runtime UI, connection ranges and physical installation are **not verified** in the build environment. A real two-phone test is the next release gate.
- No stable peer identity, QR scanner, message receipts, persistent history, background reconnection, automatic transport switching, relaying, groups, attachments, walkie-talkie, calls or iOS support in v0.1. These are planned, not supplied as placeholders.
- The app cannot contact someone beyond radio range without intermediate participating devices in a future mesh release. Even that will not guarantee delivery. It is not a replacement for emergency services.
- The development APK uses an experimental signing key; keep previous installers and data until future version signing continuity has been checked.

## Staged roadmap
1. **v0.1:** native direct transport, secure comparison, text; two-device field test.
2. **v0.2:** robust multi-device lifecycle, verified local identity/QR pairing, secure peer and message stores, acknowledgements, retry/outbox, foreground connection service and controlled reconnect. Test interruption and battery behavior.
3. **v0.3:** group creation and codes, group messages, nearby announcements, encrypted multi-hop forwarding with TTL/deduplication and explicit relay opt-in. Test real three-phone routes; do not promise arbitrary distance.
4. **v0.4:** supported photo/file transfers, voice notes and push-to-talk (audio permission only when needed).
5. **v0.5:** full-duplex direct voice calling, then adaptive direct Wi-Fi video and bounded group calls. Measure actual call latency and bandwidth; no Bluetooth video promise.
6. **v1.0:** device compatibility, security review, privacy and battery testing, accessibility and release packaging. Prepare iOS architecture from verified transport limitations.

## Build
Open the project in Android Studio with JDK 17+, Android SDK 35, AGP 8.7.3 and Gradle 8.9. Run the app configuration or `gradle assembleDebug`.
The provided `build-cli.sh` is the reproducible standalone path using SDK Platform 35 r02, Build Tools 35.0.1, ECJ 3.38.0 and Java 21. Set ANDROID_JAR, BUILD_TOOLS, ECJ_JAR and SIGN_KEY as appropriate. Set OFFLINE_SIGN_PASSWORD in the environment or enter it interactively. Keep private signing keys/passwords outside source and distribution.

Protocol-only testing: compile SecureChannel.java and tests/ProtocolTest.java together, then execute org.offlineconnect.ProtocolTest on a JVM. The CLI script performs this before creating a signed APK.

Android transport references:
- https://developer.android.com/develop/connectivity/wifi/wifi-direct
- https://developer.android.com/develop/connectivity/bluetooth/connect-bluetooth-devices
- https://developer.android.com/develop/connectivity/bluetooth/bt-permissions
- https://developer.android.com/develop/connectivity/wifi/wifi-permissions
