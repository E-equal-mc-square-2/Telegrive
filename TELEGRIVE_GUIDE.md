# Telegrive — Setup, Architecture, Licensing & Build Guide

## 1. Platform Scope Note
This repository provides:
- **Native Android Application (`:app`)** built with Kotlin, Jetpack Compose (Material 3), TDLib (`io.github.tdlib-android:core`), Room, WorkManager, Media3 ExoPlayer, AndroidX Biometric, and BouncyCastle Ed25519 cryptography.
- **Standalone Owner License Generator (`:license-generator`)** built as an isolated Kotlin/JVM tool completely excluded from the customer Android APK.

*Note on Flutter / iOS*: Because this AI Studio workspace is a native Android Gradle environment, `:app` targets Android directly (Kotlin + Jetpack Compose) rather than Flutter/iOS. An iOS `.ipa` build requires Xcode on macOS.

---

## 2. Required Configuration (Telegram MTProto API)
Telegrive communicates directly with Telegram via MTProto through TDLib (no Bot API, no developer-owned storage backend).

1. Obtain an API ID and API Hash from https://my.telegram.org.
2. In AI Studio **Secrets** (or local `.env`, never committed to Git), configure:
   ```properties
   TELEGRAM_API_ID=12345678
   TELEGRAM_API_HASH=your_32_char_api_hash
   TELEGRIVE_LICENSE_PUBLIC_KEY=<Base64 SPKI Ed25519 public key from license-generator>
   ```
3. Never place the owner's Ed25519 private signing key in `.env`, `:app`, or Git.

---

## 3. Owner License Generator Usage (`:license-generator`)
Official Sales & Support: **@E_equal_mc_squared** (`https://t.me/E_equal_mc_squared`)

Run commands from the project root:
```bash
# 1. Generate encrypted owner Ed25519 keypair (~/.telegrive-owner/owner_keys.enc)
./gradlew :license-generator:run --args="init-keys"

# 2. Issue a new account-bound license (e.g., 50 GB Monthly for Telegram User ID 987654321)
./gradlew :license-generator:run --args="issue 987654321 50 '50 GB Monthly' MONTHLY 30 5000 'KBZPay-1042'"

# 3. Renew an existing license (extends expiry if active, or starts from now if expired)
./gradlew :license-generator:run --args="renew TGL-ABCD1234 MONTHLY 30 5000 'KBZPay-2099'"

# 4. View issued license ledger & export encrypted backup
./gradlew :license-generator:run --args="list"
./gradlew :license-generator:run --args="backup /secure/backup/telegrive_ledger.enc"

# 5. Generate a signed revocation list
./gradlew :license-generator:run --args="revoke TGL-ABCD1234"
```

### Offline Licensing Architecture Note
Telegrive uses offline-verifiable Ed25519 signed certificates with zero developer-owned backend servers. Consequently, offline-only licensing cannot guarantee instantaneous remote revocation unless the client imports an updated signed revocation list.

---

## 4. Building Android APK / AAB & Running Tests
```bash
# Run all Android unit & Robolectric tests + Owner License Generator tests
./gradlew :app:testDebugUnitTest :license-generator:test

# Build Android Debug APK
./gradlew :app:assembleDebug

# Build Release AAB (requires signing environment variables)
./gradlew :app:bundleRelease
```

---

## 5. Privacy & Telegram API Compliance Summary
- **No developer file servers**: Files are stored exclusively in the customer's private Telegram channel (`Telegrive Private Cloud`).
- **Session privacy**: TDLib stores session data strictly in local app-private storage (`filesDir/tdlib_db`).
- **Zero broad media permissions**: Imports use the Android Photo Picker (`PickVisualMedia`) and Storage Access Framework (`OpenDocument` / `OpenDocumentTree`).
- **Private Space**: Offers optional on-device AES-256-GCM encryption before upload; App Lock (Biometric/PIN) is clearly distinguished from Telegram cloud storage security.
