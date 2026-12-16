import * as crypto from "node:crypto";

export type PlanType = "MONTHLY" | "YEARLY" | "CUSTOM";

export interface LicensePayload {
  licenseId: string;
  telegramUserId: number;
  quotaBytes: number;
  planName: string;
  planType: PlanType;
  issuedAtEpochMs: number;
  activatedAtEpochMs: number;
  expiresAtEpochMs: number;
  version: number;
  note: string;
}

export interface SignedLicenseCertificate {
  payload: LicensePayload;
  signatureBase64: string;
}

export interface DownloadTicketClaims {
  tid: string;
  releaseId: string;
  telegramFileId: string;
  apkSizeBytes: number;
  sha256: string;
  exp: number;
}

const KEY_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

export function generateFormattedLicenseKey(): string {
  const bytes = crypto.randomBytes(16);
  const chars: string[] = [];
  for (let i = 0; i < 16; i++) {
    chars.push(KEY_ALPHABET[bytes[i] % KEY_ALPHABET.length]);
  }
  const raw = chars.join("");
  return `TG-PREM-${raw.slice(0, 4)}-${raw.slice(4, 8)}-${raw.slice(8, 12)}-${raw.slice(12, 16)}`;
}

export function normalizeLicenseKey(rawKey: string): string {
  return rawKey.trim().toUpperCase().replace(/[^A-Z0-9-]/g, "");
}

export function hashLicenseKey(rawKey: string): string {
  const normalized = normalizeLicenseKey(rawKey);
  return crypto.createHash("sha256").update(normalized, "utf8").digest("hex");
}

export function maskLicenseKey(rawKey: string): string {
  const normalized = normalizeLicenseKey(rawKey);
  if (normalized.length <= 12) return normalized;
  return `${normalized.slice(0, 12)}-****-${normalized.slice(-4)}`;
}

/**
 * Exact canonical payload string verified by Telegrive Android `Ed25519LicenseVerifier.kt`.
 */
export function buildCanonicalLicenseString(payload: LicensePayload): string {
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
  ].join("|");
}

export function signCanonicalEd25519(
  canonicalMessage: string,
  privateKeyPkcs8Base64: string
): string {
  const derBytes = Buffer.from(privateKeyPkcs8Base64.trim(), "base64");
  const keyObj = crypto.createPrivateKey({
    key: derBytes,
    format: "der",
    type: "pkcs8",
  });
  const signature = crypto.sign(null, Buffer.from(canonicalMessage, "utf8"), keyObj);
  return signature.toString("base64");
}

export function verifyCanonicalEd25519(
  canonicalMessage: string,
  signatureBase64: string,
  publicKeySpkiBase64: string
): boolean {
  try {
    const pubDer = Buffer.from(publicKeySpkiBase64.trim(), "base64");
    const pubKey = crypto.createPublicKey({
      key: pubDer,
      format: "der",
      type: "spki",
    });
    const sigBytes = Buffer.from(signatureBase64.trim(), "base64");
    return crypto.verify(null, Buffer.from(canonicalMessage, "utf8"), pubKey, sigBytes);
  } catch {
    return false;
  }
}

export function encodeTgv1Token(cert: SignedLicenseCertificate): string {
  const jsonText = JSON.stringify(cert);
  return "TGV1." + Buffer.from(jsonText, "utf8").toString("base64url");
}

export function createSignedCertificate(
  payload: LicensePayload,
  privateKeyPkcs8Base64: string
): { certificate: SignedLicenseCertificate; token: string } {
  const canonical = buildCanonicalLicenseString(payload);
  const signatureBase64 = signCanonicalEd25519(canonical, privateKeyPkcs8Base64);
  const certificate: SignedLicenseCertificate = { payload, signatureBase64 };
  return {
    certificate,
    token: encodeTgv1Token(certificate),
  };
}

export function signDownloadTicket(claims: DownloadTicketClaims, secret: string): string {
  const encodedPayload = Buffer.from(JSON.stringify(claims), "utf8").toString("base64url");
  const sig = crypto
    .createHmac("sha256", secret)
    .update(encodedPayload, "utf8")
    .digest("base64url");
  return `${encodedPayload}.${sig}`;
}

export function verifyDownloadTicket(
  token: string,
  secret: string,
  nowEpochMs: number = Date.now()
): DownloadTicketClaims | null {
  const parts = token.split(".");
  if (parts.length !== 2) return null;
  const [encodedPayload, providedSig] = parts;
  const expectedSig = crypto
    .createHmac("sha256", secret)
    .update(encodedPayload, "utf8")
    .digest("base64url");

  const a = Buffer.from(providedSig, "utf8");
  const b = Buffer.from(expectedSig, "utf8");
  if (a.length !== b.length || !crypto.timingSafeEqual(a, b)) {
    return null;
  }
  try {
    const claims = JSON.parse(
      Buffer.from(encodedPayload, "base64url").toString("utf8")
    ) as DownloadTicketClaims;
    if (!claims.releaseId || !claims.telegramFileId || claims.exp <= nowEpochMs) {
      return null;
    }
    return claims;
  } catch {
    return null;
  }
}
