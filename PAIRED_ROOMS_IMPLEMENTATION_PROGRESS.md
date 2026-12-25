# SENDRO paired rooms: implementation progress

**Status:** Implemented and CI-verified on `manus/sendro-message-ui-fixes` at commit `4f68ae687c2e7ee59c4f5705d68b861e50e33aaa`. The paired-room changes are not merged to `main` and are not published as a release. Physical two-device testing remains outstanding.

## Implemented

- Added `PairedRoomRepository.kt` for encrypted, app-private room persistence using AES-GCM and an Android Keystore key. It validates saved data and uses `AtomicFile` for writes. At the 100-room cap, new pairing now fails with a clear error instead of silently removing an older room.
- Extended `AuthenticatedSessionCrypto.kt` to authenticate either a one-use QR token or a saved room credential. It identifies which credential authenticated and derives a separate, long-lived room credential from the transient session key.
- Updated `ReceiverForegroundService.kt` to enroll rooms after QR authentication and accept saved credentials on later connections. It rotates the QR token after initial QR authentication. Incoming files and chat records still require approval through `IncomingTransferHandler`.
- Updated `MainActivity.kt` with saved-room selection, repeated sending without another QR scan, first-pair credential persistence, and a receive listener after initial pairing so the peer can initiate a reply. It also provides a confirmation-based “Forget” action that removes the local credential.
- Added per-room chat-history paths in `ChatMessages.kt`. Incoming and outgoing conversation entries are stored separately for each paired room.
- Extended `WifiDirectController.kt` to report peer device addresses for a formed group. Saved Direct rooms require a matching peer address in the active group before Send is enabled, rather than trusting a possibly stale saved IP alone.
- Added a unit test for authenticating a saved credential among multiple candidates and deriving the same distinct room credential on both peers.
- Added room-update broadcasts so the Activity can refresh its saved-room list, and room IDs on incoming chat events so it can open the corresponding conversation.

## Transfer and security behavior

Room credentials are encrypted at rest and are not included in QR codes. Initial pairing uses the existing one-use QR token and SENDRO v2 authenticated framing. A saved room identifies an allowed peer; it does not accept incoming content automatically. The receiver approval step remains in place for every incoming file and chat record.

For Wi-Fi Direct, sending from a saved room requires an active group containing the saved peer identity. If Android does not expose that identity or the group is no longer formed, the Direct Send path remains disabled. Physical testing must confirm the peer-address lookup and reconnection behavior on supported devices.

## Verification and build artifact

- GitHub Actions workflow `Android CI`, run [51829816797](https://github.com/mhamedshasho/sendro-share/actions/runs/51829816797), completed successfully on commit `4f68ae687c2e7ee59c4f5705d68b861e50e33aaa`.
- The workflow's `testDebugUnitTest`, `lintDebug`, and `assembleDebug` command succeeded, and both the debug APK and lint report uploaded successfully.
- The debug APK is available at `paired-room-ci-artifacts/app-debug.apk` in the workspace. SHA-256: `05e34ab3e6fc2f75714a7e1d53737541ce6d310965e874633db3232d7f0d91e0`.
- `git diff --cached --check` passed before the implementation commit. Local Android build was not available because the sandbox checkout has no Gradle wrapper, system Gradle executable, or configured Android SDK; CI supplied the build verification.
- The APK workflow that can publish a GitHub release has not been used. No paired-room changes have been merged or published.

The preceding Wi-Fi Direct route fix is committed at `1149b92` and was reported working by the user.

## Remaining work

1. Test two physical Android devices through first-time QR pairing, repeat file sends without rescanning, chat in both directions, file transfers in both directions, and accept/reject for every incoming item.
2. Verify room persistence and listener availability after both apps restart. Confirm that Wi-Fi Direct groups reconnect to the intended saved peer and that the same-network fallback still works.
3. Confirm that forgetting a room blocks future inbound authentication on that device and that room-specific chat history appears in the intended conversation.
4. Keep all work on the feature branch. Do not merge to `main` or publish without specific authorization.

## Files changed or added

- `sendro/app/src/main/java/com/sendro/share/PairedRoomRepository.kt` — encrypted room storage and room-limit behavior.
- `sendro/app/src/main/java/com/sendro/share/AuthenticatedSessionCrypto.kt` — multi-credential handshake and room-key derivation.
- `sendro/app/src/main/java/com/sendro/share/ReceiverForegroundService.kt` — room enrollment, saved-credential authentication, approval flow, and room-aware chat storage.
- `sendro/app/src/main/java/com/sendro/share/MainActivity.kt` — saved-room UI, send flow, chat selection, and local room revocation.
- `sendro/app/src/main/java/com/sendro/share/WifiDirectController.kt` — current P2P peer identity reporting.
- `sendro/app/src/main/java/com/sendro/share/ChatMessages.kt` — room-specific chat-history paths.
- `sendro/app/src/test/java/com/sendro/share/AuthenticatedSessionCryptoTest.kt` — multi-credential and key-derivation test.
- `PAIRED_ROOMS_IMPLEMENTATION_PROGRESS.md` — this implementation and verification record.
