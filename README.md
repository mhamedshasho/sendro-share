# SENDRO

SENDRO is a lightweight, ad-free Android file-sharing app. It transfers files directly between nearby devices without accounts, cloud storage, advertising, or a backend server.

> **Project status:** Android development is active. Windows support is planned, not implemented yet. Real-device interoperability and performance still require manual testing.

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
- The receiver must keep SENDRO running while receiving. Background receiving is not yet managed by a dedicated foreground service.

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
- A transfer can stop if Android kills the app process, the app is closed, the network changes, or Bluetooth disconnects.
- Transfer resume is not implemented. An interrupted transfer must be started again.
- Wi-Fi discovery depends on local network multicast support; manual IP entry is available as a fallback.
- Android may restrict notifications or background activity according to device and OS settings.

## Planned work

- Move receiving into a lifecycle-aware Android foreground service with clear ongoing notifications and a reliable approval flow.
- Add authenticated peer pairing and reviewed transport encryption.
- Improve recovery and cleanup of temporary files.
- Add resumable transfers and broader automated protocol tests.
- Build the Windows desktop client after Android is stable.

## License

No license has been declared yet. Until a license is added, the repository should not be assumed to grant permission to redistribute or reuse the source.
