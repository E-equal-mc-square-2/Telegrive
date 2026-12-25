import { initializeApp, getApps } from "firebase-admin/app";
import { getFirestore } from "firebase-admin/firestore";
import { getAuth } from "firebase-admin/auth";
import { getStorage } from "firebase-admin/storage";
import { defineSecret } from "firebase-functions/params";

export const APP_PACKAGE_NAME = "com.kiloodrive.mm.app";
export const MAX_APK_BYTES = 250 * 1024 * 1024; // 250 MB
export const MAX_STAGING_BYTES = 300 * 1024 * 1024; // 300 MB staging threshold
export const FIRESTORE_DATABASE_ID =
  process.env.FIRESTORE_DATABASE_ID ||
  "ai-studio-android-telegriv-84be94b5-0669-49bd-b713-c70cf1db2e26";

// Secrets bound from Google Cloud Secret Manager (never stored in Firestore or client builds)
export const SECRET_BOT_TOKEN = defineSecret("BOT_TOKEN");
export const SECRET_ED25519_PRIVATE_KEY = defineSecret("ED25519_PRIVATE_KEY");
export const SECRET_DOWNLOAD_TICKET = defineSecret("DOWNLOAD_TICKET_SECRET");
export const SECRET_RELAY_INTERNAL = defineSecret("RELAY_INTERNAL_SECRET");
export const SECRET_TELEGRAM_WEBHOOK = defineSecret("TELEGRAM_WEBHOOK_SECRET");
export const SECRET_OWNER_BOOTSTRAP = defineSecret("OWNER_BOOTSTRAP_SECRET");

export const OWNER_EMAIL = (process.env.OWNER_EMAIL || "").trim().toLowerCase();
export const OWNER_TELEGRAM_ID = Number(process.env.OWNER_TELEGRAM_ID || "0");
export const TELEGRAM_UPDATE_CHANNEL_ID = (process.env.TELEGRAM_UPDATE_CHANNEL_ID || "").trim();
export const TELEGRAM_BOT_API_BASE_URL = (
  process.env.TELEGRAM_BOT_API_BASE_URL || "https://api.telegram.org"
).replace(/\/+$/, "");
export const RELAY_PUBLIC_BASE_URL = (process.env.RELAY_PUBLIC_BASE_URL || "").replace(/\/+$/, "");
export const EXPECTED_SIGNING_CERT_SHA256 = (process.env.EXPECTED_SIGNING_CERT_SHA256 || "")
  .trim()
  .toLowerCase();

let cachedApp = getApps()[0];
export function ensureAdminApp() {
  if (!cachedApp) {
    cachedApp = initializeApp();
  }
  return cachedApp;
}

export function adminDb() {
  return getFirestore(ensureAdminApp(), FIRESTORE_DATABASE_ID);
}

export function adminAuth() {
  return getAuth(ensureAdminApp());
}

export function adminStorage() {
  return getStorage(ensureAdminApp());
}
