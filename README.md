# KilooDrive

A private-cloud Android client built with Kotlin, Jetpack Compose, Room, Media3 ExoPlayer, WorkManager, and TDLib.

## How Storage Works (Product Truth)

- Files are stored inside **your own private Telegram channel** via your own Telegram login. There are no developer file servers.
- **No KilooDrive-imposed GB/TB storage limit.** Telegram's own rules, file-size limits (2 GB standard), and rate limits still apply.
- **Pro unlocks convenience features only — never storage.** Uploading, downloading, and exporting your files are always free.
- Files larger than 2 GB are split on disk into safe **1.9 GB `.part` chunks** with a JSON manifest and SHA-256 verification. Multi-part videos must be joined before ExoPlayer playback.

## Themes & Performance

- **Clean Original (Default):** Flat solid surfaces with zero live blur or radial shaders for smooth scrolling on mid-range and low-RAM phones.
- **Violet Liquid Glass (Optional):** Static cached chrome with no live blur shaders. Switches instantly in Settings.
- Background transfer progress updates are throttled (max 4 updates/sec) to avoid frame drops.

## De Vanta AI Connector

- Starts **Off** with **no bundled API key**.
- Enter your own API key in **De Vanta AI → Connector Settings** (stored encrypted with Android Keystore).
- Default base URL: `https://kiloo-ai.kilometresscp.workers.dev/v1` (models loaded from `GET /v1/models` with fallback list).
- Permission scopes: `OFF`, `READ_ONLY` (default), `READ_WRITE`, and `FULL_WITH_CONFIRM`. Destructive actions (`delete_to_trash`) always require explicit confirmation even in Full mode.
- Note: **Charlotte Direct** is strictly owner-only and separate from the De Vanta AI connector.

## Build Configuration & Secrets

Never commit real credentials, Telegram sessions, signing keys, or API keys. Configure GitHub Actions / local environment using placeholders only:

- `TELEGRAM_API_ID` — your Telegram API ID
- `TELEGRAM_API_HASH` — your Telegram API hash
- `LICENSE_SIGNING_KEY` — owner Ed25519 signing key (offline only; never bundled in APK)
- `KEYSTORE_BASE64` — base64-encoded release keystore
- `KEYSTORE_PASSWORD` — keystore password
- `KEY_ALIAS` — release signing key alias
- `KEY_PASSWORD` — release signing key password

## Local Verification

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:compileReleaseKotlin
```

> Device-specific frame-time, thermal, and cold-start metrics and live De Vanta AI streaming responses must be verified on a physical Android device with your own API key.
