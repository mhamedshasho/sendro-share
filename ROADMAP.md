# SENDRO roadmap and release gates

This roadmap describes the intended product, not claims that unfinished features already work.

## Product principles

- Ad-free, no tracking, no account requirement, no cloud relay, and no backend dependency for local transfers.
- Three primary destinations: **Send**, **Receive**, and **Transfers**.
- A short path from launch to file transfer: select files, select a nearby receiver, approve on the receiving device.
- Original SENDRO identity and interface; familiar, predictable file-sharing interaction patterns without copying another app's branding.
- Ask for Android permissions only when a feature needs them. Never require disabling a VPN if local connectivity is working.
- Never auto-open or auto-install received files or APKs.

## Release 0.2 — Transfer foundation

**Current baseline; not yet release-qualified.**

Already present in the repository:
- Local Wi-Fi TCP transfer and NSD/mDNS receiver discovery.
- Bluetooth Classic RFCOMM for devices paired in Android settings.
- QR code that currently carries a local IP address and port; manual IP fallback.
- Android system file and folder pickers, plus supported installed-app export.
- Explicit incoming-file approval, progress, cancellation, SHA-256 integrity verification, history, and local notifications.
- Profile display name and appearance themes.

Release gate:
- CI build, lint, and unit tests must pass.
- Complete the physical-device matrix in REAL_DEVICE_TEST_PLAN.md.
- No false success for incomplete transfers; no incomplete file may be published.

## Release 0.3 — Authenticated pairing and secure transport

**Not implemented. Security work blocks a production release.**

- Bind the short-lived one-time pairing secret to the actual live connection handshake.
- Authenticate the peer on both Wi-Fi and Bluetooth paths.
- Use a reviewed, modern authenticated encrypted transport with explicit peer identity verification.
- Prevent replay, downgrade, token reuse, and cross-session confusion.
- Do not trust a QR address as proof of device identity.
- Add negative tests for malformed, expired, replayed, and mismatched pairing sessions.
- Update the security model and threat model; obtain independent review before making security guarantees.

## Release 0.4 — Recovery and transfer reliability

**Not implemented.**

- Resumable transfers using verified chunk boundaries and a persistent transfer identifier.
- Retry and recovery after Wi-Fi/Bluetooth interruption.
- Atomic final publication only after complete integrity verification.
- Duplicate-name handling and safe overwrite policy.
- Large-file, low-storage, process-death, and device-sleep test coverage.

## Release 0.5 — Nearby experience and usability

**Partially implemented; real-device verification required.**

- Receiver availability state with clear start/stop behavior.
- Nearby receiver cards with friendly device names.
- QR scan flow that pairs and authenticates, rather than only filling an IP address.
- Clear manual fallback and diagnostics for client isolation, permissions, VPN routes, and multicast limitations.
- Arabic/English localization and full RTL review.
- Consistent onboarding, accessibility, and dark/light/system theme behavior.

## Release 0.6 — Communication

**Not implemented.**

- Optional text chat only between explicitly connected peers.
- Push-to-talk voice only while an authenticated peer session is active.
- Explicit microphone permission, visible recording/transmission state, and immediate stop controls.
- No background microphone access, recording history, or unsolicited communication.
- Clear behavior when the peer disconnects or transfer session ends.

## Release 1.0 — Production Android

Release only when all required gates pass:
- Security review completed; encrypted authenticated sessions enabled by default.
- All core physical-device tests pass across supported Android versions and multiple manufacturers.
- Accessibility, Arabic RTL, lifecycle, battery, notification, and storage checks pass.
- No unresolved critical/high severity security or data-loss defects.
- Signed release build uses an owner-controlled private signing key, never the debug key.
- Privacy policy, license, support and issue-reporting process, and reproducible release notes are published.

## Later: Windows

Windows desktop support starts after Android 1.0 protocol stability. It must interoperate with Android using the same documented, versioned protocol and authenticated encrypted session design.
