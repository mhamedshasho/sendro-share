# SENDRO real-device validation plan

This checklist is for two or more physical Android devices. An emulator-only pass is not sufficient for network discovery, Bluetooth, camera scanning, notifications, or background-service behavior.

## Test setup

- [ ] Install the same CI-built debug APK on at least two Android devices.
- [ ] Record device model, Android version, security patch, and SENDRO version.
- [ ] Test Wi-Fi Direct without relying on a shared router, then test the same-network fallback on a private Wi-Fi network where client-to-client traffic is allowed.
- [ ] Keep a second fallback run available with Wi-Fi client isolation enabled, if the router supports it.
- [ ] Grant permissions only when the corresponding feature is tested.
- [ ] Do not use confidential files during pre-release testing.

## Core send and receive

- [ ] First launch opens the SENDRO home screen without a crash.
- [ ] Home presents the three primary destinations: Send, Receive, and Transfers.
- [ ] Receiver can be started and stopped repeatedly.
- [ ] On Android 13+, Direct requests Nearby Devices permission; on Android 10–12, it requests Location permission and explains if location services must be enabled.
- [ ] Denying Direct permission does not crash the app, leak a receiver group, or prevent the user from selecting same-network fallback.
- [ ] Direct receiver creates a group and displays its QR/address only after Android reports a usable group-owner address.
- [ ] Sender discovers and joins the receiving peer; verify it joins the intended group owner rather than forming a competing group.
- [ ] Direct TCP uses the detected P2P Network when Android exposes one; otherwise it uses an unbound local socket to the group-owner address, as in Android's Wi-Fi P2P guidance; confirm the secure SENDRO handshake succeeds.
- [ ] Direct discovery timeout, unsupported hardware, group-formation error, and an unreachable group-owner route show retry/fallback guidance without silently switching transports.
- [ ] Switching between Direct and fallback requires scanning the active receiver's current QR; stale tokens or a QR from the other transport are not reused.
- [ ] Stopping Direct receiving removes the P2P group and clears the advertised host; restarting works without duplicate listeners.
- [ ] Receiver remains available while the app is backgrounded within Android foreground-service limits.
- [ ] Direct mode works between two supported physical devices without a router.
- [ ] Sender discovers an active SENDRO receiver on the same LAN when fallback is selected.
- [ ] Manual IP fallback works when mDNS discovery is blocked.
- [ ] Receiver sees the incoming file name and size before accepting.
- [ ] Rejecting an incoming file leaves no received file behind.
- [ ] Accepting a small file produces byte-identical content on the receiver.
- [ ] Send screen keeps the primary Send/Cancel action visible above bottom navigation while the file list scrolls.
- [ ] Each selected-file row shows its size and the pinned summary shows the aggregate file size and count.
- [ ] Compose a Unicode text message and send it alone and together with files through a freshly scanned secure QR session.
- [ ] The receiving app asks for explicit approval for a message; accepting displays it in chat history, while rejecting leaves no message entry.
- [ ] A message is bounded to 4 KiB UTF-8, integrity-checked, and invalid/truncated content is not displayed.
- [ ] Older SENDRO builds can receive a new-build message as an ordinary `.txt` transfer; updated receivers display it as chat.
- [ ] Multi-file selection sends every selected file and preserves names.
- [ ] Empty files and large files are handled without reporting false success.
- [ ] Invalid names, malformed lengths, truncated streams, and insufficient storage are rejected safely.
- [ ] Canceling either side closes the active transfer and leaves no published partial file.
- [ ] Transfer history records successful sends and receives and survives app restart.

## File types and storage

- [ ] Photos, videos, audio, documents, and arbitrary files can be selected using Android's system picker.
- [ ] Folder selection follows Android Storage Access Framework permissions.
- [ ] Received files appear under Downloads/SENDRO.
- [ ] Received files open with the expected Android application.
- [ ] Split APK exports are clearly identified as a ZIP bundle and are never installed automatically.
- [ ] Installed-app search matches app labels and package names and shows version, package ID, and APK bundle size before selection.
- [ ] Exporting a split-install app prepares all base/split APK parts into one ZIP; export failures are surfaced without adding a broken selection.
- [ ] Low-storage conditions show a useful error without corrupting existing files.

## Discovery, QR, and connectivity

- [ ] QR scan opens the correct SENDRO connection flow.
- [ ] Malformed QR payloads are rejected.
- [ ] Expired, replayed, and replaced pairing tokens are rejected.
- [ ] QR/manual address handling does not silently trust a peer identity.
- [ ] VPN presence is reported only as a connectivity diagnostic; SENDRO must not demand VPN removal when local routing still works.
- [ ] Wi-Fi loss during transfer produces a clear failure and safe cleanup.
- [ ] Wi-Fi client isolation produces a useful explanation; same-network fallback remains selectable, and Direct mode can be tested independently.
- [ ] Bluetooth receiver and sender work between supported paired devices.
- [ ] Bluetooth permission denial is handled without crashing.

## Notifications and lifecycle

- [ ] Android 13+ notification permission prompt is contextual and optional where possible.
- [ ] Incoming transfer notification actions accept and reject the correct request.
- [ ] Notification actions cannot approve a stale or already completed request.
- [ ] The in-app accept and reject actions match the notification actions; timeout, activity dismissal, and service stop clear the matching prompt.
- [ ] Bluetooth remains file-only for chat-record-shaped filenames; message display is limited to the authenticated Wi-Fi receive path.
- [ ] Screen rotation and activity recreation do not lose receiver service state.
- [ ] App background/foreground transitions do not create duplicate listeners.
- [ ] Android foreground-service timeout is handled and communicated clearly.
- [ ] Force-stop, reboot, and battery-optimization behavior are documented accurately.

## Security release gates

- [ ] No sensitive file content or pairing secret is written to logs.
- [ ] Received names are sanitized against path traversal and reserved names.
- [ ] Protocol lengths and payload sizes are bounded before allocation or disk writes.
- [ ] Peer authentication is implemented and independently reviewed.
- [ ] Transport encryption is enabled and verified on the wire.
- [ ] Replay and downgrade behavior is tested.
- [ ] Temporary and incomplete files are removed after failures.
- [ ] Security limitations are shown in-app and in release notes until each is resolved.

## Release decision

A release is **not ready** if any core transfer test fails, if the receiver can publish incomplete files, or if security claims exceed the implementation. A passing GitHub Actions build proves compilation, lint, and unit-test status only; it does not prove real-device interoperability or production security.

Record results, device details, logs with personal data removed, and reproducible steps for every failure before publishing a release candidate.
