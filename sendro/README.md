# SENDRO Android

SENDRO is an ad-free, direct Android file-sharing application built with Kotlin and Jetpack Compose.

## Current functionality

- Three primary app destinations: Send, Receive, and Transfer History, with Settings accessible from the app header.
- Primary peer-to-peer Wi-Fi Direct transfer over TCP on port `43821`, using Android `WifiP2pManager` for discovery and group formation.
- Explicit same-network Wi-Fi TCP fallback through Android NSD/mDNS discovery or manual IP entry.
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
- Wi-Fi Direct is integrated but remains experimental until validated between physical devices; Android's P2P route exposure differs across devices. Use same-network Wi-Fi as the explicit fallback if discovery/group formation/routing fails.
- Android 13+ requires Nearby Devices permission for Wi-Fi Direct; Android 10–12 requires Location permission and may require device location services enabled.
- Same-network fallback discovery depends on multicast support. Direct and fallback both retain SENDRO's authenticated QR-based Wi-Fi transfer protocol.
- SENDRO does not implement SHAREit's QR, discovery, or wire protocol; Wi-Fi Direct is not a SHAREit compatibility layer. Local hotspot/tethering mode is not currently implemented.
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

Use the repository's `REAL_DEVICE_TEST_PLAN.md` before considering the app ready for release. In particular, validate Wi-Fi Direct group formation and actual socket routing on two physical devices, then test the same-network fallback independently, followed by QR pairing, accepted/rejected requests, multi-file integrity, cancellation, storage failures, camera permissions, notifications, and Bluetooth compatibility.

## Release notes

See the repository-root `RELEASE_NOTES.md` and GitHub Releases for the exact build contents and signing status.


## Redesigned SENDRO content hub (current preview)

The Android UI remains native Kotlin + Jetpack Compose to preserve the existing transfer engine. The dashboard has three primary actions for Send, Receive, and Transfer History, plus quick shortcuts for Downloads, Music, Video, and Storage Cleaner. The bottom navigation contains Home, Downloads, Tools, and Account. There is no Games Center, game catalog, game WebView, or game URL feature.

Arabic is the default RTL layout and an English/LTR setting is available. The dashboard, navigation, and storage hub have Arabic/English labels; legacy transfer workflows still contain Arabic-only strings and need a complete localization pass. A local folder browser is powered by Android Storage Access Framework. Folder grants are persisted when Android permits it. The storage analyzer flags same-name/same-size duplicate candidates and files at least 100 MiB; candidates are never deleted automatically.

## Platform integration boundaries and TODOs

- **Wi-Fi Direct:** implemented as the preferred transport through Android `WifiP2pManager`; the existing NSD/mDNS/manual-IP same-network TCP route remains an explicit fallback. Physical-device validation is still outstanding, so Direct remains experimental and unsupported routes should be directed to fallback.
- **Multipeer Connectivity:** iOS-only framework; this Android app cannot use it. A future iOS client would need a separate native implementation and a shared, versioned SENDRO protocol.
- **Nearby Share / Quick Share:** SENDRO does not call or impersonate the proprietary system sharing service. The Android Sharesheet can be considered as an explicit user handoff, not as a guaranteed programmatic peer-to-peer transport.
- **Storage Access Framework (SAF):** folder browsing now uses `ACTION_OPEN_DOCUMENT_TREE` via Compose's `OpenDocumentTree` contract and attempts to persist URI permissions. The send picker still stages picked document content into app cache for the current transfer pipeline; migrate that pipeline to URI-backed streaming before claiming large-file/no-copy support.
- **Media indexing:** current Downloads/Music/Video views inspect the folder the user explicitly selected. They do not silently crawl all device storage or private app directories.
- **Cleaner:** duplicate detection is a review heuristic based on filename and size, not a cryptographic content match. Large-file threshold is 100 MiB. No automatic deletion or fake device-boost operation exists.
- **Localization:** finish translating legacy send, receive, Bluetooth, QR, and history dialogs before claiming complete English localization.
- **Release verification:** run the Android CI and APK workflows on the latest commit, inspect their actual job results and APK artifact, then perform physical-device testing. Do not treat a queued workflow as a successful build.
