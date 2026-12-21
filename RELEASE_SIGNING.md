# SENDRO Android release signing

A production APK must be signed with one persistent upload key. Do not publish a debug-signed APK to Aptoide or another app store.

## One-time owner setup

1. Create an Android upload keystore locally using Android Studio's **Build > Generate Signed Bundle / APK** flow. Keep the keystore and its passwords private.
2. Back up the keystore in at least two secure locations. Losing it can prevent future updates, depending on the store's signing arrangement.
3. In the GitHub repository, open **Settings > Secrets and variables > Actions** and add these repository secrets:
   - `SENDRO_KEYSTORE_BASE64`: Base64-encoded bytes of the keystore file.
   - `SENDRO_KEYSTORE_PASSWORD`: keystore password.
   - `SENDRO_KEY_ALIAS`: key alias.
   - `SENDRO_KEY_PASSWORD`: key password.
4. Keep these secrets out of source control, issues, chat messages, build logs, and screenshots.

Example local encoding (run on the machine that stores the keystore; do not commit the output):

```bash
base64 -w 0 sendro-upload.jks
```

On macOS, use `base64 < sendro-upload.jks | tr -d '\\n'`.

## CI behavior

- When all four secrets exist, the APK workflow signs the release variant with that same keystore, uploads a signed release artifact, and publishes versioned release assets.
- If any signing secret is missing, CI builds and uploads a debug preview only. It deliberately does not publish that preview as a production release.
- The Android CI workflow continues to run unit tests, lint, and debug assembly independently of release signing.

## Aptoide continuity

Use the same signing identity for every SENDRO update unless Aptoide has explicitly enrolled the app in a managed signing program and documents the required upload-key process. Keep Android `applicationId` unchanged. Ensure every submitted update has a `versionCode` greater than the currently published app. Do not rotate or replace the keystore casually.

The repository cannot create or recover the owner's private signing key. The owner must create it and configure the GitHub secrets once.
