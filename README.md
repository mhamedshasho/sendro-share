# SENDRO

SENDRO is a lightweight, ad-free Android file-sharing app. It transfers files directly between nearby devices without accounts, cloud storage, advertising, or a backend server.

> **Project status:** Android development is active. Windows support is planned, not implemented yet. Real-device interoperability and performance still require manual testing.

## Downloads and releases

- [Latest Android preview APK](https://github.com/mhamedshasho/sendro-share/releases/tag/sendro-latest) — this rolling link is updated after a successful CI build.
- [All versioned releases](https://github.com/mhamedshasho/sendro-share/releases) — each successful build receives its own version tag and release notes.
- [Release notes](RELEASE_NOTES.md) — features, requirements, known limitations, and signing status for the current preview.

Every published APK is currently a testing build signed with the debug key. It is not a production-signed release.

## Current Android features

- Prefer Android Wi-Fi Direct for peer-to-peer transfers without a router; the existing reachable same-network Wi-Fi method remains an explicit fallback.
- Explicitly start Wi-Fi or Bluetooth receiving; opening the receive screen does not start a listener unexpectedly.
- Pair Wi-Fi sessions by scanning a QR code containing a short-lived, one-use 256-bit pairing token.
- Require a fresh QR scan for each Wi-Fi session; device discovery and manual IP entry identify an address but do not authenticate a peer.
- Encrypt Wi-Fi session frames with AES-256-GCM and authenticate the pairing handshake with HMAC-SHA256 proofs.
- Send files over Bluetooth Classic RFCOMM between devices paired in Android settings.
- Discover Wi-Fi Direct peers with Android `WifiP2pManager`; bind only the transfer socket to the detected P2P network.
- Discover fallback receivers on the same local network using Android NSD/mDNS or enter their IP address manually.
- Choose files and folders through Android's system document pickers.
- Export supported installed apps for sharing. Apps made of split APKs are packaged as a ZIP; the recipient may need a compatible installer.
- Ask the receiving user to approve or reject each incoming file before it is saved.
- Show transfer progress and speed in the app.
- Verify received file bytes with SHA-256 before reporting success to the sender.
- Save received files under `Downloads/SENDRO`.
- Keep a local history of the latest 30 successful transfers.
- Show local transfer notifications. SENDRO does not send promotional notifications.
- Check the project's published GitHub releases when the app opens (at most once every six hours) and through a WorkManager background check scheduled about every 12 hours when a network is available. Android may defer background work to preserve battery.
- Compare semantic version numbers against stable, non-draft GitHub releases and notify users once per new production release. Preview builds are ignored. If notification permission is unavailable, a new version is still shown in-app when SENDRO is opened. Update checks require an internet connection and do not block file sharing.
- Open the release notes page for update details. Users who installed SENDRO from Aptoide should install updates through the SENDRO Aptoide listing so the store's app-signing and update flow remains consistent.

## Requirements

- Android 10 (API 29) or newer.
- Wi-Fi Direct requires supported devices and Android's runtime Nearby Devices permission (Android 13+) or Location permission (Android 10–12). Device implementations, location settings, and route availability vary; select the same-network fallback if Direct cannot be established.
- Same-network fallback requires both devices to be reachable on the same local network. Guest networks and access points may isolate clients.
- Bluetooth transfers: Bluetooth must be available and the devices must be paired in Android settings. Bluetooth still uses the legacy unencrypted transport; use Wi-Fi QR pairing for the current authenticated-encryption path.
- The receiver starts a foreground service from SENDRO and can move the app UI to the background while listening. Each incoming file still requires an explicit Accept or Reject action in the notification; approval times out and rejects by default.
- The receiver can start even when notification permission is denied. When SENDRO is open, incoming requests are shown as an in-app approval dialog. To approve requests while SENDRO is in the background on Android 13 and newer, allow notifications so the actionable approval notification can be shown; otherwise keep SENDRO open to respond.
- Android 15 applies a system time budget to `dataSync` foreground services (up to six hours in a 24-hour period). SENDRO stops its receiver cleanly when the OS signals that limit; this is not an unlimited always-on service.
- Wi-Fi Direct, background listener behavior, notification actions, device-specific battery restrictions, and Wi-Fi/Bluetooth reliability require two-device physical testing. Wi-Fi Direct is integrated but remains experimental and is not claimed as verified on real devices.

## Privacy policy

The app-store privacy statement is available in [PRIVACY_POLICY.md](PRIVACY_POLICY.md). Review it against the exact APK and the current Aptoide listing before submission.

## Production release signing

Production APKs must use the same owner-controlled upload key for every store update. Configure the four GitHub Actions secrets documented in [RELEASE_SIGNING.md](RELEASE_SIGNING.md). Without them, the APK workflow produces a debug preview only and does not publish a production release. Never upload a debug preview to Aptoide.

## Build from source

1. Install Android Studio with Android SDK Platform 35.
2. Open the `sendro/` directory in Android Studio.
3. Use JDK 17 and Gradle 8.9. The repository currently does not include the Gradle wrapper scripts, so use a local Gradle 8.9 installation.
4. Build the debug APK:

   ```bash
   gradle -p sendro assembleDebug
   ```

5. Run unit tests:

   ```bash
   gradle -p sendro testDebugUnitTest
   ```

The debug APK is generated at:

```
sendro/app/build/outputs/apk/debug/app-debug.apk
```

GitHub Actions runs the same build, lint, and unit-test tasks on pushes and pull requests. Successful runs upload the debug APK as a workflow artifact; CI success does not prove real-device networking or production security.

## Physical-device testing

Follow [REAL_DEVICE_TEST_PLAN.md](REAL_DEVICE_TEST_PLAN.md) before treating a build as a release candidate. It covers discovery, QR/manual pairing, Wi-Fi and Bluetooth transfers, storage, notifications, lifecycle, cancellation, and security gates.

## Transfer protocol notes

- Wi-Fi uses TCP port `43821`.
- Bluetooth uses the standard Serial Port Profile (SPP) UUID.
- File names are encoded as strict UTF-8 and limited to 512 bytes on the wire.
- The receiver checks available storage before requesting approval.
- The receiver sends a final acknowledgement only after saving and verifying the received content.
- Failed or incomplete receive operations must not be treated as successful transfers.

## Important security and reliability limitations

- Wi-Fi transfers now use a short-lived, one-use QR pairing token, an HMAC-SHA256 proof-of-possession handshake, and AES-256-GCM authenticated frames. The session key is derived separately for each connection.
- This is a newly integrated custom transport protocol and has **not** received an independent cryptographic audit or real-device interoperability testing. Treat it as experimental; do not transfer highly sensitive or confidential material until the protocol is independently reviewed.
- Bluetooth remains on the legacy transport and is **not end-to-end encrypted or cryptographically authenticated**. Use Wi-Fi QR pairing for the current protected path.
- SHA-256 still provides an additional whole-file integrity check; authenticated encryption protects individual Wi-Fi transport frames against undetected modification.
- Incoming-file approval is user consent, not a substitute for peer authentication.
- A transfer can stop if Android kills the service, the foreground-service time budget expires, the network changes, or Bluetooth disconnects.
- Transfer resume is not implemented. An interrupted transfer must be started again.
- Wi-Fi Direct peer discovery and route binding vary by Android device. The same-network fallback uses multicast-based NSD discovery or manual IP entry.
- Wi-Fi Direct is SENDRO's transport only; it does not implement SHAREit's QR format, authentication, discovery protocol, or transfer protocol. Local hotspot/tethering mode is not implemented.
- Android may restrict notifications or background activity according to device and OS settings.

## Planned work

- Complete cryptographic review of the Wi-Fi handshake and encrypted framing; add formal downgrade, replay, expiry, and multi-device interoperability tests.
- Bring Bluetooth onto the authenticated encrypted protocol or explicitly keep it disabled for sensitive transfers.
- Validate Wi-Fi Direct group formation, socket routing, permissions, and authenticated transfers across two or more physical devices and Android versions; handle unsupported devices with the same-network fallback.
- Harden foreground-service lifecycle handling and validate notification approval behavior across Android versions and manufacturers.
- Implement durable resumable transfers with verified chunk offsets, restart recovery, and temporary-file cleanup.
- Add text chat and voice sessions after authenticated peer identity is stable.
- Build the Windows desktop client after Android is stable.

## License

No license has been declared yet. Until a license is added, the repository should not be assumed to grant permission to redistribute or reuse the source.


## QR interoperability boundary

SENDRO's scanner accepts only the authenticated SENDRO pairing URI:

`sendro://connect?host=<private-ip>&port=43821&token=<one-time-token>`

A QR scanner being able to decode a SHAREit QR image does **not** make SENDRO compatible with SHAREit's discovery, authentication, or transfer protocol. SHAREit QR payloads and wire-protocol interoperability are not implemented or verified in this project. The app must report unsupported QR formats rather than treating an extracted IP address as an authenticated SENDRO peer.
