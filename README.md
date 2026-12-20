# SENDRO

SENDRO is a lightweight, ad-free Android file-sharing app. It transfers files directly between nearby devices without accounts, cloud storage, advertising, or a backend server.

> **Project status:** Android development is active. Windows support is planned, not implemented yet. Real-device interoperability and performance still require manual testing.

## Downloads and releases

- [Latest Android preview APK](https://github.com/mhamedshasho/sendro-share/releases/tag/sendro-latest) — this rolling link is updated after a successful CI build.
- [All versioned releases](https://github.com/mhamedshasho/sendro-share/releases) — each successful build receives its own version tag and release notes.
- [Release notes](RELEASE_NOTES.md) — features, requirements, known limitations, and signing status for the current preview.

Every published APK is currently a testing build signed with the debug key. It is not a production-signed release.

## Current Android features

- Send multiple files over local Wi-Fi using a direct TCP connection.
- Send files over Bluetooth Classic RFCOMM between devices paired in Android settings.
- Discover SENDRO peers on the same local network using Android NSD/mDNS.
- Enter a receiver's IP address manually when discovery is unavailable.
- Choose files and folders through Android's system document pickers.
- Export supported installed apps for sharing. Apps made of split APKs are packaged as a ZIP; the recipient may need a compatible installer.
- Ask the receiving user to approve or reject each incoming file before it is saved.
- Show transfer progress and speed in the app.
- Verify received file bytes with SHA-256 before reporting success to the sender.
- Save received files under `Downloads/SENDRO`.
- Keep a local history of the latest 30 successful transfers.
- Show local transfer notifications. SENDRO does not send promotional notifications.

## Requirements

- Android 10 (API 29) or newer.
- Wi-Fi transfers: both devices must be reachable on the same local network. Some guest networks and access points isolate clients and prevent direct transfers.
- Bluetooth transfers: Bluetooth must be available and the devices must be paired in Android settings.
- The receiver starts a foreground service from SENDRO and can move the app UI to the background while listening. Each incoming file still requires an explicit Accept or Reject action in the notification; approval times out and rejects by default.
- Notification permission is required for actionable background approval on Android 13 and newer. If notifications are disabled, SENDRO asks the user to enable them before starting the receiver.
- Android 15 applies a system time budget to `dataSync` foreground services (up to six hours in a 24-hour period). SENDRO stops its receiver cleanly when the OS signals that limit; this is not an unlimited always-on service.
- Background listener behavior, notification actions, device-specific battery restrictions, and Wi-Fi/Bluetooth reliability still require real-device testing.

## Build from source

1. Install Android Studio with Android SDK Platform 35.
2. Open the `sendro/` directory in Android Studio.
3. Use JDK 17 and Gradle 8.9 (the Gradle wrapper is included).
4. Build the debug APK:

   ```bash
   cd sendro
   ./gradlew assembleDebug
   ```

5. Run unit tests:

   ```bash
   ./gradlew testDebugUnitTest
   ```

The debug APK is generated at:

```
sendro/app/build/outputs/apk/debug/app-debug.apk
```

## Transfer protocol notes

- Wi-Fi uses TCP port `43821`.
- Bluetooth uses the standard Serial Port Profile (SPP) UUID.
- File names are encoded as strict UTF-8 and limited to 512 bytes on the wire.
- The receiver checks available storage before requesting approval.
- The receiver sends a final acknowledgement only after saving and verifying the received content.
- Failed or incomplete receive operations must not be treated as successful transfers.

## Important security and reliability limitations

- **Transfers are not end-to-end encrypted.**
- **Peers are not cryptographically authenticated.** Approval is a user consent step, not proof of sender identity.
- SHA-256 currently detects accidental corruption; by itself it does not prevent a malicious peer from replacing both the content and its digest.
- Do not use SENDRO to transfer sensitive or confidential material until authenticated encryption and secure peer verification are implemented and reviewed.
- A transfer can stop if Android kills the service, the foreground-service time budget expires, the network changes, or Bluetooth disconnects.
- Transfer resume is not implemented. An interrupted transfer must be started again.
- Wi-Fi discovery depends on local network multicast support; manual IP entry is available as a fallback.
- Android may restrict notifications or background activity according to device and OS settings.

## Planned work

- Harden foreground-service lifecycle handling and validate notification approval behavior across Android versions and manufacturers.
- Add authenticated peer pairing and reviewed transport encryption.
- Improve recovery and cleanup of temporary files.
- Add resumable transfers and broader automated protocol tests.
- Build the Windows desktop client after Android is stable.

## License

No license has been declared yet. Until a license is added, the repository should not be assumed to grant permission to redistribute or reuse the source.
