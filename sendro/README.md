# SENDRO

**Fast. Direct. Private.** An Android-first, offline file transfer app. No accounts, cloud backend, analytics SDK, or advertisements.

## Current MVP

- Android application written in Kotlin with Jetpack Compose.
- Local Wi-Fi transfer over TCP (both devices must be on the same reachable network).
- Nearby SENDRO receiver discovery over Android Network Service Discovery (NSD/mDNS) on the same Wi-Fi network.
- Bluetooth Classic RFCOMM transfer to an already-paired device.
- Requires explicit receiver approval for each incoming file over Wi-Fi or Bluetooth; the prompt shows the filename and size, and unanswered requests expire after 60 seconds.
- Checks available storage before requesting approval and rejects files that would leave less than a 32 MiB safety reserve; Wi-Fi reads use a 30-second idle timeout.
- Computes a SHA-256 digest before sending and verifies the received bytes before keeping the file; incomplete or mismatched files are deleted. The receiver sends a final success response only after saving and verifying the file, so the sender does not report success prematurely.
- Receives approved files into `Downloads/SENDRO` using Android MediaStore.
- Select and send multiple files in one batch through Android's Storage Access Framework.
- Select a complete folder; SENDRO packages its directory tree into a ZIP archive before transfer.
- APK files can be selected and shared like any other file.
- Export launchable, non-system installed apps to APK files; apps using Android split APKs are exported as a ZIP containing the base and split APK parts.
- Optional Android notifications for completed and failed transfers, with a first-run permission explanation (Android 13+). No promotional notifications.
- Local transfer history (latest 30 successful items), stored only on the device; no cloud sync or account.
- One-tap copy for the Wi-Fi receiver address.
- Arabic-ready layout foundation (`supportsRtl` enabled); Arabic-first RTL screen is included; a full language switcher is not yet included.

## Requirements

- Android Studio with Android SDK Platform 35.
- JDK 17.
- Gradle 8.9.
- Android 10 (API 29) or newer.

## Build

Open the project in Android Studio with JDK 17 and Android SDK 35, or use a machine with Gradle 8.9 installed. This source snapshot does not include the Gradle wrapper JAR.

```bash
gradle testDebugUnitTest
gradle assembleDebug
gradle assembleRelease
```

The APK is generated at `app/build/outputs/apk/<buildType>/app-<buildType>.apk`.

## Wi-Fi transfer

1. Connect both Android devices to the same local Wi-Fi network.
2. On the receiving device, tap **Start Wi-Fi receiver**.
3. Share the displayed IP address and port `43821` with the sender.
4. Review the incoming filename and size on the receiving device, then accept or reject the transfer. Requests expire if unanswered for 60 seconds. The sender waits for the receiver's decision before transmitting file contents, so a rejected transfer is reported as rejected rather than appearing to complete.
4. On the sender, tap **Search for nearby SENDRO devices** and select a discovered receiver, or enter its IP manually.
5. Select files or a folder archive and tap **Send over Wi-Fi**.

Some guest Wi-Fi networks enable client isolation; those networks block device-to-device connections. Use a private local network instead.

## Bluetooth transfer

1. Pair the two devices in Android Bluetooth settings.
2. On the receiving device, tap **Start Bluetooth receiver**.
3. On the sending device, choose the paired receiver from the Bluetooth device list.
4. Select one or more files, or add a folder archive, then send. Items are transferred sequentially.

Bluetooth support depends on Android device policy and Bluetooth Classic availability. This MVP uses RFCOMM/SPP and does not yet provide automatic Bluetooth discovery or Wi-Fi Direct negotiation.

## Notifications

SENDRO creates a local notification channel for transfer results. On Android 13 and newer, the app explains why notifications are useful and asks for notification permission. If permission is denied, transfers still work and their status remains visible inside the app. Notifications are only used for completed or failed transfers; SENDRO does not send advertisements or remote notifications.

## GitHub Actions

`.github/workflows/build-apk.yml` runs unit tests, builds a release APK, uploads it as an artifact, and publishes it to a rolling GitHub Release on pushes to `main` and manual workflow runs.

The initial workflow signs the release APK with the debug signing key so CI can produce an installable test build. Before public distribution, configure a private keystore using GitHub Actions secrets and replace the debug signing configuration.

## Security and limitations

- Incoming-file approval lets the receiver reject unsolicited files, but it does not authenticate the sender or protect the connection from interception. Only receive files from devices you trust.
- SHA-256 detects accidental corruption or modification during transfer, but the digest is sent alongside the file and is not keyed; it does not authenticate the sender or prevent a malicious sender from replacing both data and digest. There is no pairing PIN or end-to-end encryption yet. The approval dialog is a consent feature, not a security boundary.
- The wire format includes a receiver approval response before payload transfer, a 32-byte SHA-256 digest, and a final receiver acknowledgement after the file is saved and verified. The sender reads exactly the file size announced in the header and reports an error if the source file becomes shorter during checksum calculation or transmission. Both devices must run a SENDRO version using the same transfer protocol; older builds are not wire-compatible.
- The receiving server runs while the app process is alive; do not force-stop the app during a transfer.
- The local history stores only completed transfers (filename, direction, size, and timestamp) in app-private preferences; it is not synced and is removed if app data is cleared.
- The current MVP does not implement transfer resume, a foreground background-transfer service, Wi-Fi Direct, QR pairing, or desktop support. Wi-Fi sockets use a 30-second idle/read timeout; Bluetooth RFCOMM timeout behavior depends on the Android Bluetooth stack. Installed-app export is limited to launchable non-system apps visible to the app; split packages are exported as a ZIP and may need a compatible installer on the receiving device. Nearby discovery uses NSD/mDNS and therefore requires both devices to be on the same local network with multicast discovery allowed; it is not a Wi-Fi Direct connection. To share an app, select its APK file if you already have it. Notifications do not keep a transfer alive after Android terminates the app process.
- Transfer protocol is a simple length-prefixed stream with an unkeyed SHA-256 content check. It still needs authenticated pairing and end-to-end encryption before production use.

## Design tokens

- Primary: `#123B32`
- Secondary: `#1D6B57`
- Accent: `#C6A96B`
- Surface: `#FFFFFF`
- Background: `#F5F7F4`
- Text: `#17231F`
- Typography: Android system sans; Arabic font integration is planned for the localization pass.
