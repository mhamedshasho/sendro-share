# SENDRO Android Preview — Release notes

## Included in this preview

- Direct multi-file transfer over local Wi-Fi (TCP) and Bluetooth Classic (paired devices).
- Nearby SENDRO receiver discovery on supported local networks, with manual IP fallback.
- QR code display on the receiving screen and QR scanning on the sending screen to fill the receiver address.
- Scanned QR addresses are validated as private or IPv4 link-local network addresses before being accepted by the sender.
- Incoming transfer approval or rejection before a file is saved.
- Transfer progress, speed feedback, cancellation, and completion notifications.
- SHA-256 content verification to detect accidental corruption.
- Received files saved to `Downloads/SENDRO`.
- Local history of the latest 30 completed transfers.
- Local device profile name and three appearance themes.
- Installed-app export where Android permits it; split APK packages are shared as ZIP archives.
- No account, cloud service, backend, advertisements, or promotional notifications.

## Requirements and known limitations

- Android 10 (API 29) or newer.
- Wi-Fi peers must be reachable on the same local network. Client isolation, guest networks, VPN routing, or firewall rules can prevent discovery or transfer.
- Bluetooth devices must be paired in Android settings.
- The receiver must be running and each incoming transfer requires user approval.
- QR currently carries the local IP address and port only. It is not authenticated pairing and does not prove device identity.
- Transfers are **not end-to-end encrypted** and peers are **not cryptographically authenticated**. SHA-256 here detects accidental corruption; it is not protection against a malicious peer.
- Interrupted transfers cannot currently resume.
- Real-device interoperability, background behavior, and performance still require manual testing.

## Build and signing

- CI runs unit tests before assembling the APK.
- The current release APK is signed with the debug signing key and is for testing only.
- Do not treat this preview as a production or security-reviewed release.
- Windows desktop support is planned and is not included in this Android APK.
