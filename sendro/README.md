# SENDRO Android

SENDRO is an ad-free, direct Android file-sharing application built with Kotlin and Jetpack Compose.

## Current functionality

- Three primary app destinations: Send, Receive, and Transfer History, with Settings accessible from the app header.
- Wi-Fi transfer over TCP on port `43821`.
- Nearby SENDRO receiver discovery through Android NSD/mDNS on the same reachable local network.
- SENDRO QR pairing with a short-lived, one-use 256-bit credential.
- HMAC-SHA256 proof-of-possession handshake and per-session AES-256-GCM authenticated frames for Wi-Fi transfers.
- Explicit incoming-file approval; unknown requests are not silently accepted.
- Multiple-file transfers, progress and speed feedback, cancellation, SHA-256 file verification, and safe rejection of incomplete files.
- Bluetooth Classic RFCOMM to already-paired devices. Bluetooth remains on a legacy unencrypted protocol and must not be used for sensitive material.
- Android system file and folder pickers, folder ZIP packaging, and installed-app export where Android permits it.
- File selection rows with category, extension, size, image/video thumbnail, media duration where available, and APK application identity where readable.
- Received files saved through MediaStore under `Downloads/SENDRO`.
- Local history of the latest 30 successful transfers.
- Device profile, appearance themes, and release update checks.

## QR interoperability

The scanner accepts SENDRO's own pairing URI only:

`sendro://connect?host=<private-ip>&port=43821&token=<one-time-token>`

SHAREit QR payloads and SHAREit discovery, authentication, and transfer protocol compatibility are not implemented or verified. Decoding a QR image does not establish protocol interoperability.

## Security and reliability limitations

- Wi-Fi authenticated encryption is experimental and has not received an independent cryptographic audit. Do not treat this preview as a production-reviewed security product.
- Bluetooth Classic remains unauthenticated and unencrypted at the SENDRO application protocol layer.
- Interrupted transfers cannot currently resume; a failed transfer must be restarted.
- Selected document URIs are currently staged into app cache for sending. Persistable URI-based selection is not yet the selection model, and very large selections can consume temporary storage.
- Nearby discovery depends on multicast support and does not provide Wi-Fi Direct.
- Android may limit background work and foreground-service duration. Physical-device validation is required for notifications, camera scanning, service lifecycle, Wi-Fi, and Bluetooth behavior.
- SENDRO does not require the user to disable a VPN. VPN presence is a diagnostic only; routing and client-isolation behavior determine whether local transfers work.

## Requirements

- Android 10 (API 29) or newer.
- Android SDK Platform 35.
- JDK 17.
- Gradle 8.9.

## Build and test

The repository does not include the Gradle wrapper JAR. With Gradle 8.9 installed:

```bash
gradle testDebugUnitTest --no-daemon
gradle assembleDebug --no-daemon
```

Debug APK output:

`app/build/outputs/apk/debug/app-debug.apk`

GitHub Actions runs automated tests and APK builds. A successful CI run proves only the checks actually executed; it does not replace physical-device testing. CI uses a debug preview unless all owner-controlled release-signing secrets are configured.

## Physical-device validation

Use the repository's `REAL_DEVICE_TEST_PLAN.md` before considering the app ready for release. At minimum, test QR pairing between two devices, mDNS discovery, accepted and rejected requests, multi-file integrity, cancellation, storage failures, camera permissions, notifications, and Bluetooth compatibility.

## Release notes

See the repository-root `RELEASE_NOTES.md` and GitHub Releases for the exact build contents and signing status.


## Redesigned SENDRO content hub (current preview)

The Android UI remains native Kotlin + Jetpack Compose to preserve the existing transfer engine. The dashboard now has:
- Three circular actions for Send, Receive, and Transfer History.
- Quick shortcuts for Downloads, Music, Video, and Storage Cleaner.
- A five-destination bottom bar with an elevated Games destination.
- A mock game catalog with original color-block artwork, Trending / Offline / My Games filters, and persisted favorites.
- User-supplied HTTPS HTML5 game URLs opened in an Android WebView with file/content access disabled, mixed content blocked, and Safe Browsing enabled.
- Arabic as the default RTL layout and an English/LTR setting. The new dashboard, navigation, Games and storage hub have Arabic/English labels; legacy transfer workflows still contain Arabic-only strings and need a complete localization pass.
- A local folder browser powered by Android Storage Access Framework. Folder grants are persisted when Android permits it. The storage analyzer flags same-name/same-size duplicate candidates and files at least 100 MiB; candidates are never deleted automatically.

The game catalog tiles are mock entries, not bundled playable games. A tile becomes playable only after the user supplies an HTTPS game URL. No third-party game artwork or game code is bundled.

## Platform integration boundaries and TODOs

- **Wi-Fi Direct:** not implemented. Current discovery uses Android NSD/mDNS and current transfer uses TCP on the same reachable local network. Add Wi-Fi Direct only as a separate, tested transport with explicit capability checks and user-visible fallback.
- **Multipeer Connectivity:** iOS-only framework; this Android app cannot use it. A future iOS client would need a separate native implementation and a shared, versioned SENDRO protocol.
- **Nearby Share / Quick Share:** SENDRO does not call or impersonate the proprietary system sharing service. The Android Sharesheet can be considered as an explicit user handoff, not as a guaranteed programmatic peer-to-peer transport.
- **Storage Access Framework (SAF):** folder browsing now uses `ACTION_OPEN_DOCUMENT_TREE` via Compose's `OpenDocumentTree` contract and attempts to persist URI permissions. The send picker still stages picked document content into app cache for the current transfer pipeline; migrate that pipeline to URI-backed streaming before claiming large-file/no-copy support.
- **Media indexing:** current Downloads/Music/Video views inspect the folder the user explicitly selected. They do not silently crawl all device storage or private app directories.
- **Cleaner:** duplicate detection is a review heuristic based on filename and size, not a cryptographic content match. Large-file threshold is 100 MiB. No automatic deletion or fake device-boost operation exists.
- **Game sandbox:** only HTTPS URLs are accepted. WebView file/content access is disabled and mixed content is blocked. Remote game pages remain untrusted web content; review their origin before opening.
- **Localization:** finish translating legacy send, receive, Bluetooth, QR, and history dialogs before claiming complete English localization.
- **Release verification:** run the Android CI and APK workflows on the latest commit, inspect their actual job results and APK artifact, then perform physical-device testing. Do not treat a queued workflow as a successful build.
