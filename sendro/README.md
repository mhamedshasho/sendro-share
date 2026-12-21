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
