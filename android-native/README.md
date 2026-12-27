# Irin native Android

The second-generation Android client uses native Android Views for all eight
modules. It shares the existing versioned REST API and no longer embeds a
browser to render the application. Browser use is restricted to account sign-in.

The native client uses the standard Cloudflare Access CLI login protocol, the
same protocol as `cloudflared access login`, instead of Managed OAuth. It
creates a fresh ephemeral X25519 key for each attempt, opens the normal
Access sign-in page, and receives an encrypted application JWT from the
Cloudflare transfer service. The JWT is only saved after the pinned audience
and issuer checks and authenticated `/api/v1/session` verification.
Only the app JWT is stored, encrypted by Android Keystore; the organization
token is discarded. Requests use the documented `CF-Access-Token` header.
No account credentials, Access service secrets or signing keys are included.
No additional public business API or server-side authentication endpoint is
required. Sign-out removes the local credential. Expired Access sessions use
normal browser sign-in again.

The Android SEND and SEND_MULTIPLE handlers receive granted content URIs;
incoming files are staged in the app-private inbox. The user confirms a
destination folder before any upload. The R2 upload protocol uses server
parts, SHA-256 fingerprints, and resumable 32 MiB requests. Nothing is
uploaded to the public image host by the share receiver. The inbox retains
failed files and removes local staging files after confirmed completion.

Build with JDK 17, Gradle 8.13, Android SDK 36 and NDK 28.2.13676358. The APK requires Android 14 (API 34) and is built separately for armeabi-v7a, arm64-v8a and x86. Download signed APKs from [Releases](https://github.com/irinsann/irin-app/releases).

```sh
cd android-native
gradle :app:testReleaseUnitTest :app:assembleRelease \
  -PirinOrigin=https://app.example.com \
  -PirinAccessAudience=<64-hex-character-Access-application-audience> \
  -PirinAccessIssuer=https://<team-name>.cloudflareaccess.com
```

Sign the generated unsigned APK locally using the original Android signer
with Android build-tools apksigner. Never generate a new signer for an
upgrade to the same application ID. The CI workflow intentionally produces
unsigned APKs; the signing private key remains on the owner's Mac.
