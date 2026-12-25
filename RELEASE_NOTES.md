# SENDRO Android — SHAREit-style release notes

## What changed

SENDRO now follows the SHAREit flow: a Home screen with **Send** and **Receive** cards and a radar that sweeps for nearby SENDRO phones, a bottom bar (Home, Records, Files, Me), and a tap-to-connect screen where the sender just taps a receiver's avatar. The receiver taps **Receive**, and the sender finds the phone either by tapping it in the list or by scanning the Receive QR code. After connecting, the sender can add more files without reconnecting. Records, received files, themes, and the Arabic/English switch are built in. There are no ads, no game center, no account, and no analytics.

## File picker (1.1.0)

**Send** now opens a SHAREit-style picker: a "Select files" bar with search, tabs for Music, Photos, Apps, Videos and Files with an underline indicator, a 3-column thumbnail grid grouped by Today/Yesterday, a grid/list switch, a "Selected (n)" sheet where you can review or remove picks, and a **Next** button that opens the send-preparation screen. Preparation checks Wi-Fi (with an Open button) and reminds you to turn off your hotspot (Settings button), and shows an Allow button when the nearby-devices permission is missing. The Files tab lists folders from your storage and still offers Browse all files and Whole folder. Add more files during a transfer opens the same picker.

## What SENDRO does differently from SHAREit

| Area | SHAREit | SENDRO |
| --- | --- | --- |
| Incoming transfers | Arrive automatically | Receiver approves each connection and each incoming file |
| Encryption | Not documented | ECDH P-256 key exchange, HKDF session keys, AES-256-GCM frames |
| Integrity | Not documented | SHA-256 checked after every file |
| Repeat transfers | Re-pair | Saved rooms resume with a stored secret in one tap |
| Simultaneous senders | Not documented | Up to 4 senders at once, each with its own progress |
| Ads / game center | Present | None |

# SENDRO Android Preview — Release notes

## Included functionality

- Android application built with Kotlin and Jetpack Compose.
- Local Wi-Fi file transfer over TCP with SENDRO QR pairing.
- Nearby SENDRO receiver discovery using Android NSD/mDNS on a shared local network.
- Short-lived, one-use 256-bit pairing credentials carried by SENDRO QR codes.
- HMAC-SHA256 proof-of-possession handshake and per-session AES-256-GCM authenticated frames for the Wi-Fi path.
- Explicit receiver approval or rejection before incoming file content is accepted.
- Multi-file Wi-Fi transfer with progress, speed, cancellation, and SHA-256 whole-file verification.
- Bluetooth Classic RFCOMM transfer to already-paired devices. Bluetooth remains on the legacy, unencrypted protocol.
- System file and folder selection, folder ZIP packaging, and installed-app export where Android permits it.
- Received files saved under `Downloads/SENDRO`.
- Local history of the latest 30 successful transfers.
- Three appearance themes, device profile name, and update checks.
- No account, cloud service, advertising, analytics SDK, or promotional notifications.

## Latest preview refinements

- The receive screen no longer starts Wi-Fi listening automatically; choose Wi-Fi or Bluetooth explicitly.
- The send screen explains why a secure SENDRO QR scan is required, and clears the one-use pairing token after each Wi-Fi attempt.
- The launcher icon, splash screen, and in-app header now share the SENDRO red-and-white send-mark identity.
- The black-and-red appearance uses a dark surface palette with corrected text and status-chip contrast.

## File selection and preview notes

The selection list now identifies file categories and extensions, shows file sizes, and loads bounded image/video thumbnails. Audio and video duration metadata is displayed when available. APK previews attempt to read the embedded application label and icon. A missing or unreadable thumbnail does not prevent transfer.

The current picker implementation stages selected document URIs into app cache for transfer. It does not yet retain persistable URI grants as the long-term selection model; large selections can therefore consume temporary cache storage.

## QR and SHAREit compatibility

The scanner accepts SENDRO's own pairing URI only. SHAREit QR payloads, SHAREit device discovery, authentication, and transfer protocol compatibility are not implemented or verified. Reading a QR image is not equivalent to being able to connect to the device represented by that QR code.

## Requirements and known limitations

- Android 10 (API 29) or newer.
- Wi-Fi peers must be reachable on the same local network; client isolation, guest networks, VPN routing, or firewall rules can prevent discovery or transfer.
- Wi-Fi authenticated encryption is experimental and has not received an independent cryptographic audit or comprehensive physical-device interoperability validation.
- Bluetooth Classic is not end-to-end encrypted or cryptographically authenticated. Do not use it for sensitive transfers.
- Interrupted transfers cannot currently resume; a failed transfer must be restarted.
- The receiver runs as a foreground service subject to Android lifecycle and execution limits.
- Real-device interoperability, camera scanning, notifications, Bluetooth behavior, and performance require manual validation on physical Android devices.

## Build and signing

- GitHub Actions runs unit tests and assembles an APK.
- Without the configured owner-controlled signing secrets, CI produces a debug preview APK only.
- A successful CI build does not prove real-device interoperability or production security.
- Do not distribute a debug-signed preview as a production release.
