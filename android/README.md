# Irin Android

This is a Trusted Web Activity shell, not a local replica of the web app. It
opens the configured HTTPS origin via the device's supported browser and
retains its browser authentication/session, PWA cache and upload/download
behavior. Other origins and unverified browser providers remain visible in a
browser tab. No account credentials or personal data are bundled.

Package: `im.irin.app`; version: 1.0.0; minimum Android 7 (API 24).
For the full-screen experience the configured website must publish precisely
the signed APK's Digital Asset Links statement at `/.well-known/assetlinks.json`.
Keep other application paths authenticated.

## Build locally

Use JDK 17, Android SDK 36 / build tools 36.0.0 and Gradle 8.13.

```sh
cd android
gradle :app:assembleRelease -PirinOrigin=https://app.example.invalid
```

For a signed build, set IRIN_KEYSTORE and IRIN_KEYSTORE_PASSWORD in a private
environment and use a PKCS12 keystore whose alias is `irin`. Do not commit the
key or password. Keep the same signing certificate for updates; increase
`irinVersionCode` and `irinVersionName` as appropriate.

The one-off Android build workflow creates a signing key in an ephemeral
runner, verifies the signed APK and encrypts the signing backup to the recovery
certificate. Retain the encrypted backup and its separate private recovery
key securely; neither unencrypted keystores nor passwords belong in GitHub.
For later releases, restore the original signer rather than generating a new
key. The public recovery certificate is not an app signing certificate.

The reproducible first-release CI workflow is on the `android-twa` branch.
For subsequent signed releases, use the existing keystore with the local
build command above (or provision a protected signing environment); do not
rerun the initial key-generation workflow. For self-hosted instances, replace
the asset-links statement with your own package and actual signing certificate.
