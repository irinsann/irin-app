# Irin native Android

The second-generation Android client uses native Android Views for all eight
modules. It shares the existing versioned REST API and no longer embeds a
browser to render the application. Browser use is restricted to OAuth sign-in.

The app uses Cloudflare Access Managed OAuth (device authorization grant, authorization code + PKCE, RFC
8707 resource indicator), HTTPS App Links for a single verified callback,
Android Keystore-encrypted tokens, refresh grant and revocation. No account
credentials, Access service secrets or signing keys are included in source or
in the APK. For a self-hosted instance configure the exact
`https://<app-host>/oauth/native-callback` redirect URI in dynamic registration
and enable device authorization in Managed OAuth. Use the public client ID or per-install registration.

The Android SEND and SEND_MULTIPLE handlers receive granted content URIs;
incoming files are staged in the app-private inbox. The user confirms a
destination folder before any upload. The R2 upload protocol uses server
parts, SHA-256 fingerprints, and resumable 32 MiB requests. Nothing is
uploaded to the public image host by the share receiver. The inbox retains
failed files and removes local staging files after confirmed completion.

Build with JDK 17, Gradle 8.13, Android SDK 36 and NDK 28.2.13676358. The APK requires Android 14 (API 34) and arm64-v8a:

```sh
cd android-native
gradle :app:assembleRelease -PirinOrigin=https://app.example.invalid
```

Sign the generated unsigned APK locally using the original Android signer
with Android build-tools apksigner. Never generate a new signer for an
upgrade to the same application ID. The CI workflow intentionally produces
unsigned APKs; the signing private key remains on the owner's Mac.
