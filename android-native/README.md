# Rinvo native Android

The v3 Android client uses native Android Views for all eight
modules. It shares the existing versioned REST API and no longer embeds a
browser to render the application. The isolated engine handles sign-in, HTTPS links and Markdown preview.

The native client uses the standard Cloudflare Access CLI login protocol, the
same protocol as `cloudflared access login`, instead of Managed OAuth. It
creates a fresh ephemeral X25519 key for each attempt, opens the normal
Access sign-in page, and receives an encrypted application JWT from the
Cloudflare transfer service. The default server pins the Access issuer and audience. Custom HTTPS roots require compatible Access metadata and the Irin v1 API. The JWT is only saved after the audience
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

## Build & release

Android 14+ (API 34). Use JDK 17, Gradle 9.3.1, SDK 37.0 and NDK 28.2.13676358.
The WebView and GeckoView source sets each supply BrowserPane. Only the GeckoView flavor includes Mozilla's runtime. The packages share a signing identity and replace one another.

Run the Android native workflow from main. The job resolves stable Mozilla metadata once, then builds both variants and validates the ABI, signature and checksums for both APKs. Signing is isolated in the android-signing environment. Manual builds require the publish checkbox for a release. Scheduled builds run at 02:00 UTC on the 1st and 16th. Scheduled patch numbers count slots since January 2027. Reserve a new minor release and higher versionCode range when advancing the release line.

For compatibility with older updaters, each release contains `Irin-<version>-<engine>-<abi>.apk` for both engines on `arm64-v8a` only from 5.1.0. The separate emulator smoke test uses `-PirinSmokeEmulator=true` for x86_64 debug builds with release variants disabled. The updater matches the engine and ABI of the installed binary exactly. Verify the complete set with `sha256sum -c SHA256SUMS.txt` or compare a single APK against its entry.

 Choose webview for a smaller download or geckoview for an independent browser engine. The v2 updater does not understand flavor-specific filenames. Install v3 manually once.

## Data

The calendar uses countdown events with a day and an optional time in the note. POST /api/v1/planner/draft only produces editable suggestions. Saving uses the existing module endpoints. Original photos use a bounded private LRU. Native resources are bundled. Clear cache removes images, response snapshots and browser resource caches while retaining authorization and downloads.
