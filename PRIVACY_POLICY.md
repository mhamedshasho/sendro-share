# SENDRO Privacy Policy

**Last updated:** 21 December 2026

SENDRO is an ad-free, local-first file-sharing application. This policy explains what the Android app handles and what happens when optional features are used.

## 1. Information stored on your device

SENDRO stores the following information locally on the device:

- Your chosen display name and appearance preferences.
- A limited transfer history containing file names, transfer direction, file sizes, and timestamps.
- Temporary transfer and pairing state needed to operate the app.

Received files are saved in the Android Downloads/SENDRO folder. SENDRO does not upload transferred file contents to a SENDRO cloud service.

## 2. Nearby connections and file transfers

When you use Send or Receive, SENDRO uses local network connections and/or Bluetooth to discover peers and transfer the files you choose. The receiving device asks for approval before accepting a file.

The app may use Android's nearby-device, Bluetooth, network-state, and notification permissions to provide these features. You can manage permissions in Android settings.

**Security notice:** The current transfer protocol verifies file integrity with SHA-256, but does not yet provide end-to-end encryption or cryptographic peer authentication. Do not use the current build to transfer confidential or highly sensitive information over untrusted networks.

## 3. Update checks

When an internet connection is available, SENDRO checks the public GitHub Releases API for stable application releases. This request is made directly from your device to GitHub. GitHub may receive ordinary connection metadata such as your IP address, request time, and user-agent under GitHub's own privacy policy.

SENDRO stores the last check time and the latest release metadata locally to reduce repeated requests. Update checks are best-effort and are not required for local file transfers.

## 4. Ads, analytics, and accounts

SENDRO does not include advertising, ad personalization, an in-app account service, or a SENDRO analytics/telemetry service. Your display name is a local profile preference, not a cloud account.

## 5. Third-party services

The optional update check uses GitHub's public API. QR scanning uses Google's ML Kit Code Scanner dependency. These services are governed by their respective providers' privacy terms and Android's platform behavior.

## 6. Data sharing and retention

SENDRO does not operate a server that collects your transferred files or local transfer history. Local preferences and history remain on your device until you clear app data or uninstall the app. Files you receive remain in your device storage until you delete them.

## 7. Children's privacy

SENDRO is a general-purpose file-sharing utility. It does not knowingly collect personal information from children through a SENDRO-operated account or analytics service.

## 8. Changes to this policy

This policy may be updated when SENDRO's features or data practices change. The latest version is published in the SENDRO source repository.

## 9. Contact

For privacy questions or reports, use the public issue tracker:
https://github.com/mhamedshasho/sendro-share/issues
