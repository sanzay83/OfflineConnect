# Offline Connect — v0.2 browser / v0.7 Android

[Browser app](https://sanzay83.github.io/OfflineConnect/) · [Download signed Android APK (v0.7.0)](https://sanzay83.github.io/OfflineConnect/downloads/Offline-Connect-0.7.0.apk) · [Native Android source and build guide](android/README.md) · [Standalone HTML](docs/Offline-Connect-Web-0.2.html)

Free and open-source, Apache-2.0. Both versions are early development prototypes, not independently audited; native v0.2 Bluetooth messaging was confirmed by the owner.

## Native Android: eight-digit join code
SHA-256 (APK): `e99480e8668fac16ab8956b8f4e910033bf8c9f2f1acb3f15ccd0bd6f29e318e`.

Android v0.7 shows nearby Android radio devices in a radar and list. Tap the other phone, accept the OS and app connection requests, then enter the receiver's eight-digit code. No QR is used. The new Wi-Fi Direct path scans peers directly instead of DNS-SD; Bluetooth supports direct selection of nearby or bonded devices. Version 0.7 adds speaker/volume, push-to-talk, Bluetooth group voice (host-mediated, up to four), bounded authenticated reconnect/alternate radio fallback, and connection diagnostics. Install v0.7 on all phones. Radio fallback may need permission or peer selection; group host decrypts and mixes audio. Text and foreground two-way voice calls use the authenticated encrypted channel. Bluetooth worked in the previous release; the updated radio paths require physical phone testing.

## Browser companion
A static local-network messenger, no account required in the app itself. Open the same app on both phones or laptops before going offline. No separate router is required: one Android phone can create a hotspot with mobile data off, if supported by the device, and the other phone or laptop can join it. This depends on the operating system, hotspot and browser permitting peer communication. Native Android is still needed for true Wi-Fi Direct or Bluetooth without hotspot setup.

## How to try
1. Join the same local Wi-Fi network or hotspot on the two devices. Enable any local network permission the browser asks for.
2. On device A select Create connection. On device B select Join connection. Scan A's QR code using the in-app scanner (it applies the code automatically), or paste/open A's full offer code.
3. Device B generates an answer; scan/paste/open its answer on A. After the local channel opens, both screens show an 8-character verification code derived from the transcript. Expand the full comparison code for extra verification.
4. Compare **all characters in person**. Both must tap Codes match. Reject any mismatch, unexpected peer or unexpected code.
5. Send a text message in each direction. Try an accepted file up to 10 MB; receiver can save it manually after SHA-256 integrity checking. No file is opened automatically.
6. Keep both tabs open. Try with mobile data disabled. If the connection fails, confirm both devices share the same hotspot and local-network permission is enabled. Some hotspots cannot resolve browser-masked mDNS addresses. Under Connection troubleshooting, each user can optionally enter their own private IPv4 from Wi-Fi/network settings before pairing; this shares additional direct host candidates only with their chosen peer. Use the local gateway address from the connected device’s Wi-Fi details for the hotspot host only if confirmed, not an arbitrary address. This cannot fix hotspot isolation or OS policy blocking direct traffic. Copy connection report provides candidate counts and connection states without including pairing codes or local IP addresses.

**An 8-character code alone cannot establish a serverless browser link.** WebRTC still requires an offer/answer exchange containing network and session negotiation data. QR scanning exchanges these directly; the 8-character code is only for peer verification, not a room lookup. The native Android app now uses Bluetooth and Wi-Fi Direct nearby-device discovery, explicit consent, and an eight-digit numeric join code. A future local signaling helper would be needed for a code-only browser flow.

A hosted HTTPS copy can install a PWA cache after first load. The standalone HTML bundles all program files and can be distributed directly without sign-in or internet; local file execution and camera permissions vary among browsers, so use the paste method where scanning is unavailable. The static web source is in `docs/`, suitable for GitHub Pages from main /docs or any static HTTPS host. The standalone HTML is also available in that folder. The offline app is one-to-one only and uses WebRTC with `iceServers:[]`, no public STUN/TURN, no external backend, no analytics, no ads. Only local/private/mDNS host candidates are allowed. Its browser-to-browser DTLS channel is encrypted; peer verification hashes the exact offer and answer. It is a development prototype, not independently audited, not a substitute for emergency communications.

Limitations: physical phone/PC connections are not yet field-tested; WebRTC may be blocked by browser/local network restrictions. No auto-discovery, Wi-Fi Direct, browser-to-browser Bluetooth, automatic background mesh, Android native interoperability, group chat or voice/video in this prototype. Those need later work and testing. No messages or files saved to a server; chat and files are held in memory, nickname/theme in localStorage, offline application assets in the PWA cache. Pairing code contains local connection metadata; exchange only with your intended peer.

## Developer checks
Run `node tests/protocol.test.cjs` from the repository root (Node 22+). The QR libraries are vendored with license notices. Actual radio and device connectivity requires separate testing. See the Android build guide in `android/README.md`.

The 0.2 browser test suite checks candidate fallback, eight-character verification, diagnostic privacy, answer-window behavior, and existing text/file logic. The optional real WebRTC check in `tests/webrtc-loopback.test.cjs` needs `npm install --no-save @roamhq/wrtc@0.10.0`; the restricted build computer supplied no ICE candidates, so this transport check is not a pass. Test it on a network-enabled machine and on two real phones.
