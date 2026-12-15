import { db } from 'sdk';
import { issuedLicenses } from '../schema.js';
import {
  bytesToBase64,
  bytesToBase64UrlNoPad,
  bytesToHex,
  exportPublicKeySpkiBase64,
  parsePrivateSeed,
  signEd25519,
  utf8Encode,
} from './ed25519.js';
import { getBotConfig } from './config.js';

const DAY_MS = 24 * 60 * 60 * 1000;

export function randomLicenseId() {
  const bytes = new Uint8Array(4);
  crypto.getRandomValues(bytes);
  return `TGL-${bytesToHex(bytes).toUpperCase()}`;
}

export function randomOrderCode() {
  const bytes = new Uint8Array(4);
  crypto.getRandomValues(bytes);
  return `ORD-${bytesToHex(bytes).toUpperCase()}`;
}

/**
 * Exact canonical signing string expected by Android's Ed25519LicenseVerifier.kt.
 */
export function buildCanonicalSigningString(payload) {
  return [
    `v=${payload.version}`,
    `id=${payload.licenseId}`,
    `uid=${payload.telegramUserId}`,
    `quota=${payload.quotaBytes}`,
    `plan=${payload.planName}`,
    `type=${payload.planType}`,
    `iat=${payload.issuedAtEpochMs}`,
    `act=${payload.activatedAtEpochMs}`,
    `exp=${payload.expiresAtEpochMs}`,
  ].join('|');
}

export function createSignedCertificate({
  privateKeyInput,
  telegramUserId,
  quotaBytes,
  planName,
  planType,
  durationDays,
  note = '',
  nowMs = Date.now(),
}) {
  const seed = parsePrivateSeed(privateKeyInput);
  const licenseId = randomLicenseId();
  const expiresAtEpochMs = nowMs + Number(durationDays) * DAY_MS;

  const payload = {
    licenseId,
    telegramUserId: Number(telegramUserId),
    quotaBytes: Number(quotaBytes),
    planName: String(planName),
    planType: String(planType),
    issuedAtEpochMs: nowMs,
    activatedAtEpochMs: nowMs,
    expiresAtEpochMs,
    version: 1,
    note: String(note ?? ''),
  };

  const canonical = buildCanonicalSigningString(payload);
  const sigBytes = signEd25519(utf8Encode(canonical), seed);
  const signatureBase64 = bytesToBase64(sigBytes);
  const certificate = { payload, signatureBase64 };
  const token = `TGV1.${bytesToBase64UrlNoPad(utf8Encode(JSON.stringify(certificate)))}`;
  const publicKeySpkiBase64 = exportPublicKeySpkiBase64(seed);

  return { token, certificate, publicKeySpkiBase64 };
}

export async function issueAndRecordLicense({
  telegramUserId,
  quotaBytes,
  planName,
  planType,
  durationDays,
  amountMmk = 0,
  issuedBy = 'BOT_SALE',
  note = '',
}) {
  const cfg = await getBotConfig();
  if (!cfg.signingSeedHex) {
    throw new Error('Signing key is not configured in KV. Run: npx tgcloud run tasks/setup ...');
  }

  const { token, certificate, publicKeySpkiBase64 } = createSignedCertificate({
    privateKeyInput: cfg.signingSeedHex,
    telegramUserId,
    quotaBytes,
    planName,
    planType,
    durationDays,
    note,
  });

  const p = certificate.payload;
  await db
    .insert(issuedLicenses)
    .values({
      licenseId: p.licenseId,
      telegramUserId: p.telegramUserId,
      planName: p.planName,
      planType: p.planType,
      quotaBytes: p.quotaBytes,
      durationDays: Number(durationDays),
      amountMmk: Number(amountMmk),
      issuedBy,
      note: p.note,
      issuedAtMs: p.issuedAtEpochMs,
      expiresAtMs: p.expiresAtEpochMs,
      revoked: false,
    })
    .run();

  return { token, payload: p, publicKeySpkiBase64 };
}
