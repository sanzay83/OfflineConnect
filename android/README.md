# Offline Connect — Android v0.9.0
A free, open-source offline communicator. Android first (Android 8.0 / API 26 and newer), iPhone later.

**Development/field-test build; not an audited secure messenger or emergency service.** Install v0.9 on all phones; new one-to-one recovery preflight is incompatible with earlier versions. Wi-Fi Direct or Bluetooth requires no internet, router, hotspot or third-party server. Android's INTERNET permission is required for local TCP.

## Nearby radar and request-first pairing
1. Open the app on both phones; choose the same radio. For Bluetooth approve visibility and any system pairing prompt. For Wi-Fi Direct turn on Wi-Fi and Location, and grant Nearby Devices permission. Mobile data can be off.
2. Tap the other phone in the radar or device list. The names come from Android's radio discovery, not a verified app identity. Previously paired Bluetooth devices are listed even when not currently visible. Radar positions are illustrative, not actual direction or distance.
3. Accept Android's connection invitation if prompted. The receiving app then displays a connection request. Accept only the person you expect.
4. Only after acceptance, the receiver sees an eight-digit code (including leading zeros). Share it in person. The sender's input prompt appears after acceptance. Enter the code on the requesting phone.
5. Once the code is authenticated and both peers are ready, send messages or tap Voice call. If a request fails, choose the radio again; codes are fresh per request. If both phones tap each other simultaneously, retry with only one sender.

## Changes in v0.9
- Native one-to-one call screen now follows the design boards: full-height layout with prominent peer monogram, caller name, real elapsed call timer, speech activity waveform sampled from already-transmitted/played audio, and two rows of three circular icon-only buttons (mute, hold, speaker; volume, push-to-talk, hang up). A small chat icon allows messaging during a live call; the top call icon returns to the call screen. Incoming/outgoing states show a clear cancel/hang-up icon. No audio recording or additional audio transmission is added.
- Connected chat matches the preview layout: avatar and connected indicator at the top, compact rounded incoming/outgoing bubbles sized to actual text, local time stamps (not remote delivery/read receipts), pill-shaped composer and circular send button. No duplicate sender label or discovery controls after connection. Full text remains explicitly measured with the v0.8 blank-message repair and long-press copy. All six themes still have light/dark choices.
- Existing v0.8 networking, encryption, Wi-Fi Direct group calls, Bluetooth, call control, recovery, proximity and push-to-talk logic remain unchanged; only UI presentation and a transient local audio activity meter are added. San confirmed v0.8 functionality worked; v0.9 software checks and build pass do not replace handset UI testing.

## Changes in v0.8
- Six selectable design themes: Neon Pulse, Liquid Glass, Material You (default), Ocean Minimal, Sunset Soft, and Slate Pro. Each supports light and dark modes. Open the gear on discovery, preview options and apply. Design and mode are saved locally and carried into group voice and dialogs. These are lightweight native UI interpretations, not bitmap replicas of the mockups.
- Message display layout uses explicitly sized rows and visible, contrasting multiline text instead of nested wrap-content selectable text. Long-press a message to copy it. Composer keeps meaningful whitespace and Unicode, rejects empty/invisible-only messages and oversize UTF-8 payloads. Encrypted round-trip software tests check exact text in both directions (including Nepali, Telugu, Arabic, emoji and line breaks); the reported blank display needs field confirmation.
- During live earpiece calls, Android's front proximity wake lock turns the display off when supported; sensor-based touch suppression is the fallback. Protection releases on speakerphone, call end, or app background. A phone without a usable proximity sensor retains normal touch controls. Hardware screen behavior must be tested on the target phones.
- Wi-Fi Direct group voice (beta): first open **Group voice → Host Wi-Fi Direct group** on one device. Other phones select **Join Wi-Fi Direct group** and the host in nearby discovery. Allow Android's Wi-Fi invitation, then separately accept each app request and authenticate using the host's fresh eight-digit code. A host plus up to three guests use a real local P2P group, no external router/hotspot or internet. Local TCP binds to the P2P interface; Bluetooth groups remain available. Use a trusted host because group audio is decrypted and mixed on the host, not E2EE among guests. Keep the group screen open. Wi-Fi Direct concurrency, discovery, permissions and physical voice quality still require handset testing.
- The website's separate browser prototype is unchanged except the Android installer link. Pairing, authenticated direct calls, recovery and push-to-talk remain supported in the native app.

## Changes in v0.7
- Speakerphone button selects the Android communication route when supported. The call volume slider changes only that session's playback gain; mute and hold remain independent. Call icons stay compact.
- Walkie-talkie icon on an active one-to-one call enables push-to-talk on both peers. Hold the microphone icon to transmit, then release to listen. Leaving walkie-talkie mode opens only the local mic with explicit user action; the peer chooses independently. Hold/mute cancels any press.
- Group voice (Bluetooth beta): open Group voice, one phone hosts and up to three guests join. Each guest accepts and authenticates with a separate eight-digit code. The host decrypts and mixes audio using bounded four-frame per-source/per-peer queues; encrypted links to the host, **not group end-to-end encryption between guests**. Only a trusted host should be used. All phones must remain in the group screen. Initial Android Bluetooth bonding/visibility may be required.
- Auto recovery keeps the existing chat in RAM after an unexpected link loss, pauses calls, and attempts three bounded rounds (42 seconds per round): original transport, alternate, original. Uses fresh challenge/response with a 256-bit key derived from the previous mutually authenticated session, then a fresh ECDH channel. No automatic connection to an unknown identity and no silent downgrade to a new code pairing. Explicit disconnect signals session end and erases the recovery key. Process death, timeouts, denied permissions or absent peer can require fresh pairing. No persisted identity or automatic call/microphone restart.
- Transport hints are exchanged only within a verified session; remembered radio address or unique radio name is used only to select a candidate. If the alternate radio lacks permission, the system may ask for it. If the device cannot be identified, the original requester can select the peer manually; cryptographic proof is still mandatory. Recovery is bounded and foreground-oriented, not seamless background handoff or autonomous mesh.
- Connection diagnostics show enabled radio state, discovered peer counts, session status, recovery round and last 20 connection-stage messages for copyable troubleshooting. No codes or key material logged; device nicknames may appear. Open from discovery, or long-press the connection label during chat.
- Existing v0.6 direct calls were confirmed working by the user. V0.7 compiles and passes software checks for group mixing/relay, authenticated recovery, PTT and the prior pairing/voice paths. Speakerphone routing, group radio concurrency, auto radio switching and actual call quality still need multi-phone testing.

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
Next: validate v0.8 message display, light/dark themes, proximity behavior, Wi-Fi Direct groups, recovery and voice on actual hardware; then file transfers, full group messaging, and video. Keep the app focused on messaging and calls. No guarantee of communication beyond radio range.

## Build
Open the project in Android Studio with JDK 17+, Android SDK 35, AGP 8.7.3 and Gradle 8.9. Run the app configuration or `gradle assembleDebug`.
The provided `build-cli.sh` is the reproducible standalone path using SDK Platform 35 r02, Build Tools 35.0.1, ECJ 3.38.0 and Java 21. For the CLI build, download Bouncy Castle bcprov-jdk18on 1.83 from Maven Central to tools/bcprov.jar (SHA-256: 82cf3a2af766c3bc874f6d36b9f20a8b99a8f09762dc776e8a227a45d8daaafb), or set BC_JAR. Set ANDROID_JAR, BUILD_TOOLS, ECJ_JAR and SIGN_KEY as appropriate. Set OFFLINE_SIGN_PASSWORD in the environment or enter it interactively. Keep private signing keys/passwords outside source and distribution.

Protocol-only testing: compile SecureChannel.java, JoinCode.java, PairRequest.java, CallMediaState.java, VoiceCodec.java and all four tests with Bouncy Castle on the classpath, then run each test class. The CLI script performs this before creating a signed APK.

Android transport references:
- https://developer.android.com/develop/connectivity/wifi/wifi-direct
- https://developer.android.com/develop/connectivity/bluetooth/connect-bluetooth-devices
- https://developer.android.com/develop/connectivity/bluetooth/bt-permissions
- https://developer.android.com/develop/connectivity/wifi/wifi-permissions
