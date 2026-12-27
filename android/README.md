# Offline Connect — Android v0.6.0
A free, open-source offline communicator. Android first (Android 8.0 / API 26 and newer), iPhone later.

**Development/field-test build; not an audited secure messenger or emergency service.** Install v0.6 on both phones; the authenticated call-control protocol is not compatible with earlier versions. Wi-Fi Direct or Bluetooth requires no internet, router, hotspot or third-party server. Android's INTERNET permission is required for local TCP.

## Nearby radar and request-first pairing
1. Open the app on both phones; choose the same radio. For Bluetooth approve visibility and any system pairing prompt. For Wi-Fi Direct turn on Wi-Fi and Location, and grant Nearby Devices permission. Mobile data can be off.
2. Tap the other phone in the radar or device list. The names come from Android's radio discovery, not a verified app identity. Previously paired Bluetooth devices are listed even when not currently visible. Radar positions are illustrative, not actual direction or distance.
3. Accept Android's connection invitation if prompted. The receiving app then displays a connection request. Accept only the person you expect.
4. Only after acceptance, the receiver sees an eight-digit code (including leading zeros). Share it in person. The sender's input prompt appears after acceptance. Enter the code on the requesting phone.
5. Once the code is authenticated and both peers are ready, send messages or tap Voice call. If a request fails, choose the radio again; codes are fresh per request. If both phones tap each other simultaneously, retry with only one sender.

## Changes in v0.6
- Connected screen shows only chat, peer name, connection indicator and fixed icon-only call/disconnect toolbar. The discovery screen, app header and large action buttons are hidden during verified chat.
- During calls, the toolbar phone icon becomes a red hang-up icon; microphone mute and hold/resume icons appear with accessible labels. Mute blocks outgoing microphone frames only. Hold suspends both audio directions and communicates encrypted hold/resume events to the peer. Each side must release its own hold before audio resumes; text chat remains available.
- Wi-Fi Direct and Bluetooth radio paths and request-first eight-digit pairing remain unchanged. Both peers must update to v0.6 for the extended authenticated control frames (protocol 3). No phone/emulator UI or audio measurements were available; field testing is required.

## Changes in v0.5
- Redesigned native interface with an indigo palette, improved light/dark themes, local profile card, selected connection type, peer radar, and device count.
- Request-first pairing is preserved. Code display and numeric input are larger and easier to read. Nearby results no longer recreate radar buttons on unchanged scans.
- Discovery controls are hidden in verified conversations; chat has distinct outgoing/incoming bubbles and a dedicated composer, call and disconnect controls.
- Transport, authenticated pairing, voice and encryption remain unchanged. The user liked the v0.4 interface; this release has compile/protocol checks but requires handset visual and connection testing.

## Changes in v0.4
- Direct Android Wi-Fi P2P peer scanning replaces DNS-SD service discovery. Both phones scan, accept OS invitations, poll real group formation, and establish local sockets regardless of which device becomes group owner. Group socket setup waits for the local IPv4 address and binds to the P2P interface when available; connection failures show the stage.
- Both Bluetooth devices expose the same app RFCOMM service and can receive requests. Discovered phones are selectable immediately and bonded peers can be selected without waiting for a full scan or sequential SDP checks. Bluetooth radio discovery and initial Android bonding can still take time.
- The app-level request is sent over the local link before the eight-digit prompt. The receiving person accepts or declines. The nickname shown during the request is not authenticated; the code itself is never sent over the connection. The J-PAKE (RFC 8236) handshake and fresh P-256 ECDH/HKDF-SHA256 with directional AES-256-GCM keys protect verified text and voice. Codes are freshly generated with SecureRandom and the request/code exchange expires within the bounded handshake window (65 seconds per user decision, 150 seconds overall). One attempt per session.
- On an authenticated connection, tap Voice call. Both participants must grant microphone permission and stay in the app. Encrypted two-way G.711 audio, bounded playback queue and platform echo/noise suppression where supported. Video is not implemented.
- Local nicknames, light/dark theme and temporary messages remain. No persistent identity, message history, background mesh, groups or file transfer yet.
- Software tests exercise acceptance-before-code, decline, simultaneous requests, wrong-code rejection, both group-owner/requester permutations, encrypted text and two-way voice frames. Bluetooth worked on the owner's phones in v0.3, but Wi-Fi Direct did not. Real v0.4 radio discovery, UI and call latency still need physical handset testing. If Wi-Fi still fails, note the exact stage and phone models/Android versions.
- This prototype is unaudited. Short codes have limited entropy; use in-person code exchange, not for high-risk or sensitive communication.

## Browser limitation
The GitHub Pages browser app is a separate WebRTC prototype. A static offline page has no local discovery/signaling mechanism to resolve an eight-digit code. A phone-hosted local signaling helper could enable a code-based browser flow in a future release; no internet signaling service is added. Browser v0.2 still uses QR-based exchange and is not compatible with this native code protocol.

## Roadmap
Next: verify voice and Wi-Fi Direct on real phones, reliable reconnection and privacy controls; then encrypted groups/relaying, file transfers and video. Keep the app focused on messaging and calls. No guarantee of communication beyond radio range.

## Build
Open the project in Android Studio with JDK 17+, Android SDK 35, AGP 8.7.3 and Gradle 8.9. Run the app configuration or `gradle assembleDebug`.
The provided `build-cli.sh` is the reproducible standalone path using SDK Platform 35 r02, Build Tools 35.0.1, ECJ 3.38.0 and Java 21. For the CLI build, download Bouncy Castle bcprov-jdk18on 1.83 from Maven Central to tools/bcprov.jar (SHA-256: 82cf3a2af766c3bc874f6d36b9f20a8b99a8f09762dc776e8a227a45d8daaafb), or set BC_JAR. Set ANDROID_JAR, BUILD_TOOLS, ECJ_JAR and SIGN_KEY as appropriate. Set OFFLINE_SIGN_PASSWORD in the environment or enter it interactively. Keep private signing keys/passwords outside source and distribution.

Protocol-only testing: compile SecureChannel.java, JoinCode.java, PairRequest.java, CallMediaState.java, VoiceCodec.java and all four tests with Bouncy Castle on the classpath, then run each test class. The CLI script performs this before creating a signed APK.

Android transport references:
- https://developer.android.com/develop/connectivity/wifi/wifi-direct
- https://developer.android.com/develop/connectivity/bluetooth/connect-bluetooth-devices
- https://developer.android.com/develop/connectivity/bluetooth/bt-permissions
- https://developer.android.com/develop/connectivity/wifi/wifi-permissions
