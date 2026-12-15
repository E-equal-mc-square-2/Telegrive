# Telegrive GitHub Release and Auto-Update Guide

This document describes how automated releases and in-app updates work for **Telegrive** (`com.telegrive.mm.app`).

## 1. Repository Details
- **GitHub Repository**: [E-equal-mc-square-2/Telegrive](https://github.com/E-equal-mc-square-2/Telegrive)
- **Workflow**: `.github/workflows/android-release.yml`

## 2. Setting Up Repository Secrets for Signing
To produce officially signed release APKs in GitHub Actions, configure the following repository secrets under **Settings > Secrets and variables > Actions**:
1. `ANDROID_KEYSTORE_BASE64`: Base64-encoded JKS release keystore file (`base64 -w 0 release.jks`).
2. `ANDROID_KEYSTORE_PASSWORD`: Password for the keystore.
3. `ANDROID_KEY_ALIAS`: Key alias.
4. `ANDROID_KEY_PASSWORD`: Key password.

If these secrets are not configured, GitHub Actions will build a default-signed release APK.

## 3. Triggering a Release
To release a new version:
1. Create and push a git tag matching `v*.*.*` (e.g. `v1.0.1`):
   ```bash
   git tag v1.0.1
   git push origin v1.0.1
   ```
2. Alternatively, trigger the workflow manually via **Actions > Android Release > Run workflow**, providing the version tag (e.g., `v1.0.1`).

## 4. In-App Auto-Update System
The app includes a built-in update manager that:
- Periodically or on-demand checks `https://raw.githubusercontent.com/E-equal-mc-square-2/Telegrive/main/latest.json` (or latest GitHub release release assets).
- Compares version names/codes.
- Verifies APK SHA-256 checksums securely.
- Prompts the user with release notes and a one-tap update/install flow via `FileProvider`.
