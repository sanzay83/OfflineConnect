# Offline Connect — v0.1

[Browser app](https://sanzay83.github.io/OfflineConnect/) · [Native Android source and build guide](android/README.md) · [Standalone HTML](docs/Offline-Connect-Web-0.1.html)

Free and open-source, Apache-2.0. Both versions are early development prototypes, not independently audited or field tested.

## Browser companion
A static local-network messenger, no account required in the app itself. Open the same app on both phones or laptops before going offline. No separate router is required: one Android phone can create a hotspot with mobile data off, if supported by the device, and the other phone or laptop can join it. This depends on the operating system, hotspot and browser permitting peer communication. Native Android is still needed for true Wi-Fi Direct or Bluetooth without hotspot setup.

## How to try
1. Join the same local Wi-Fi network or hotspot on the two devices. Enable any local network permission the browser asks for.
2. On device A select Create connection. On device B select Join connection. Scan A's QR code or paste/open A's offer code.
3. Device B generates an answer; scan/paste/open its answer on A. Both screens should show four groups of hexadecimal characters.
4. Compare **all characters in person**. Both must tap Codes match. Reject any mismatch, unexpected peer or unexpected code.
5. Send a text message in each direction. Try an accepted file up to 10 MB; receiver can save it manually after SHA-256 integrity checking. No file is opened automatically.
6. Keep both tabs open. Try with mobile data disabled. If there are no ICE candidates or the connection fails, try another local network and check browser/network permissions or hotspot isolation.

A hosted HTTPS copy can install a PWA cache after first load. The standalone HTML bundles all program files and can be distributed directly without sign-in or internet; local file execution and camera permissions vary among browsers, so use the paste method where scanning is unavailable. The static web source is in `docs/`, suitable for GitHub Pages from main /docs or any static HTTPS host. The standalone HTML is also available in that folder. The offline app is one-to-one only and uses WebRTC with `iceServers:[]`, no public STUN/TURN, no external backend, no analytics, no ads. Only local/private/mDNS host candidates are allowed. Its browser-to-browser DTLS channel is encrypted; peer verification hashes the exact offer and answer. It is a development prototype, not independently audited, not a substitute for emergency communications.

Limitations: physical phone/PC connections are not yet field-tested; WebRTC may be blocked by browser/local network restrictions. No auto-discovery, Wi-Fi Direct, browser-to-browser Bluetooth, automatic background mesh, Android native interoperability, group chat or voice/video in this prototype. Those need later work and testing. No messages or files saved to a server; chat and files are held in memory, nickname/theme in localStorage, offline application assets in the PWA cache. Pairing code contains local connection metadata; exchange only with your intended peer.

## Developer checks
Run `node tests/protocol.test.cjs` from the repository root (Node 22+). The QR libraries are vendored with license notices. Actual radio and device connectivity requires separate testing. See the Android build guide in `android/README.md`.
