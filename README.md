# Offline Connect — v0.4.1 browser / v0.10 Android

[Browser app](https://sanzay83.github.io/OfflineConnect/) · [Download signed Android APK (v0.10.0)](https://sanzay83.github.io/OfflineConnect/downloads/Offline-Connect-0.10.0.apk) · [Native Android source and build guide](android/README.md) · [Standalone HTML](docs/Offline-Connect-Web-0.4.1.html)

Free and open-source, Apache-2.0. Both versions are early development prototypes, not independently audited; native v0.2 Bluetooth messaging was confirmed by the owner.

## Native Android: eight-digit join code
SHA-256 (APK): `ac64020583924d5f3116abcc505aabb62998d708b9ffccd2dab0a966ac618d9a`.

Android v0.9 updates direct call and messaging layouts to match the visual concept boards: a dedicated avatar/name/timer/audio activity call screen with two rows of circular controls, and compact chat with peer avatar, local message timestamps and icon-only call/disconnect/send. All existing v0.8 functionality remains. Android has six selectable native UI themes (Neon Pulse, Liquid Glass, Material You, Ocean Minimal, Sunset Soft and Slate Pro) with a saved light/dark mode, improved multiline chat rendering, proximity touch protection during earpiece calls, and group voice over Wi-Fi Direct or Bluetooth (up to four phones). Wi-Fi Direct group calling is beta and no external router or internet is needed. One trusted host creates the group, guests find the host and accept Android's invitation, then each app request is accepted and authenticated with an eight-digit code. The host decrypts and mixes audio, so guests do not have end-to-end encryption with one another. Direct discovery, request-first eight-digit pairing, authenticated text and voice, speakerphone, hold, mute, volume, push-to-talk, bounded reconnect/alternate radio fallback and diagnostics remain supported. Install v0.10 on all phones. The prior direct calls worked on the owner's phones. Software tests cover message payload fidelity, twelve theme appearances, proximity thresholds and group interface selection; physical device UI, proximity and Wi-Fi group voice need field testing.

Incoming direct calls now have a full-screen answer/decline UI. A foreground service and ongoing connection notification retain the session and established calls on ordinary app switches; notification actions open the call or disconnect. Android notification and optional full-screen permission govern background alerts. Force-stop, activity/process destruction, loss of radio link and device power policies can still interrupt a session. Physical handset background behavior remains to be verified.

## Browser companion 0.4.1

- Six selectable appearances (Material You, Neon Pulse, Liquid Glass, Ocean Minimal, Sunset Soft, Slate Pro), each in light and dark mode.
- Responsive chat-only connected view, icon controls, Unicode messages, consent-based file transfers up to 10 MB, and browser-to-browser voice/video call UI.
- Incoming calls have answer/decline buttons. Active calls offer mute, hold/resume, camera toggle for video, and hang-up; return to chat without deliberately ending the call. Microphone is requested only when dialing or answering; the camera is also requested for QR scanning when the user selects Scan QR code. No call recording.
- Compact animated QR pairing splits the full offer and answer into small indexed repeating codes, which the other device collects automatically and checks against a short SHA-256 identifier. Keep the camera pointed at the screen until all parts arrive; a single dense QR remains available for older scanners; code files or paste remain optional fallbacks (including if the connection code exceeds QR capacity). Both compare eight numeric digits in person. QR rendering and decoding use bundled libraries without any external request. Expand the full fingerprint for stronger verification.
- Works on a local Wi-Fi network or one phone's hotspot (mobile data can be off). True phone-to-phone Bluetooth and Wi-Fi Direct require the native app. No server, account, external STUN/TURN, or internet needed after the web app is loaded/cached.

## How to try
1. Open the updated web 0.4.1 on both devices and join the same local network/hotspot. Grant any browser local network permission. Open before losing internet or use the downloadable standalone HTML (local-file support varies).
2. On A choose Create connection. On B choose Join connection, scan A's repeating compact offer QR until all parts are captured, then select Use scanned code.
3. B generates an answer QR; scan it on A until all parts are captured and select Use scanned code. Both compare all eight digits (or the full fingerprint for stronger assurance) in person, then select Codes match. Reject mismatches.
4. Send a message or file, or tap the top phone/video icon to call. The recipient accepts or declines. Grant microphone/camera when placing or answering calls, or camera only when scanning QR codes.
5. Keep both tabs open. Background/lock-screen audio varies by operating system and browser; the web app cannot guarantee continuous background operation. Try Chrome or Edge if a browser rejects WebRTC while offline.
6. If pairing fails, check both devices share the same network and local network permission. Optional private IPv4 fallback may help when masked mDNS addresses are blocked; enter only your own confirmed private address. The connection report contains candidate counts and states, not pairing codes or addresses.

**An eight-digit code alone cannot create a serverless browser link.** The full offer/answer carries required network and session negotiation data; numeric digits verify the peer, not discover a room. Browser v0.4.1 retains the v3 signaling format (update both peers to the latest UI). Native Android uses explicit request-first eight-digit pairing without QR.

Browser text and file data use encrypted WebRTC DTLS; negotiated audio/video use WebRTC encrypted media. Only private/local/mDNS host candidates are allowed in shared descriptions, with no external ICE servers. The offline PWA shell is cached after loading, and the standalone HTML bundles the code and styles. Messages/files are held in session memory; appearance and nickname are stored locally. Not independently audited, not appropriate for emergency communications.

Limitations: one-to-one browser sessions only; no browser Bluetooth/Wi-Fi Direct, native Android interoperability, browser group calls or guaranteed background execution. Real two-device offline connection and media quality need field testing. Some hotspots block peer traffic and some browsers disable WebRTC without a network connection.

## Developer checks
Run `node tests/web-v041-protocol.test.cjs` (Node 22+). The suite tests offline QR encoding/decoding, oversized and malformed QR handling, code exchange, local host filtering, numeric verification, simulated bidirectional message/file transfer, call consent/decline, mute/hold, video toggle and stream cleanup. Tests use simulated channels and tracks, not physical radio or live media; an actual two-device test is still required. See the Android build guide in `android/README.md`.
