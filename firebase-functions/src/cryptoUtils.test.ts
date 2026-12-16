import { test } from "node:test";
import * as assert from "node:assert/strict";
import * as crypto from "node:crypto";
import {
  buildCanonicalLicenseString,
  createSignedCertificate,
  generateFormattedLicenseKey,
  hashLicenseKey,
  maskLicenseKey,
  signDownloadTicket,
  verifyCanonicalEd25519,
  verifyDownloadTicket,
} from "./cryptoUtils";

test("Ed25519 TGV1 license signing matches canonical verifier format", () => {
  const { publicKey, privateKey } = crypto.generateKeyPairSync("ed25519");
  const privB64 = privateKey.export({ format: "der", type: "pkcs8" }).toString("base64");
  const pubB64 = publicKey.export({ format: "der", type: "spki" }).toString("base64");

  const payload = {
    licenseId: "TGL-1234ABCD",
    telegramUserId: 987654321,
    quotaBytes: 50 * 1024 * 1024 * 1024,
    planName: "Vanta Pulse (50 GB)",
    planType: "MONTHLY" as const,
    issuedAtEpochMs: 1_700_000_000_000,
    activatedAtEpochMs: 1_700_000_000_000,
    expiresAtEpochMs: 1_702_592_000_000,
    version: 1,
    note: "",
  };

  const { certificate, token } = createSignedCertificate(payload, privB64);
  assert.ok(token.startsWith("TGV1."));
  const decodedJson = JSON.parse(Buffer.from(token.slice(5), "base64url").toString("utf8"));
  assert.equal(decodedJson.payload.licenseId, "TGL-1234ABCD");

  const canonical = buildCanonicalLicenseString(payload);
  assert.equal(verifyCanonicalEd25519(canonical, certificate.signatureBase64, pubB64), true);

  // Tampered payload fails verification
  const tamperedCanonical = buildCanonicalLicenseString({
    ...payload,
    quotaBytes: 999999999999,
  });
  assert.equal(verifyCanonicalEd25519(tamperedCanonical, certificate.signatureBase64, pubB64), false);
});

test("License key generation, normalization, masking, and hashing are deterministic", () => {
  const key = generateFormattedLicenseKey();
  assert.match(key, /^TG-PREM-[A-Z2-9]{4}-[A-Z2-9]{4}-[A-Z2-9]{4}-[A-Z2-9]{4}$/);
  assert.equal(hashLicenseKey(key), hashLicenseKey(` ${key.toLowerCase()} `));
  assert.ok(maskLicenseKey(key).includes("****"));
});

test("Download ticket HMAC verification enforces signature and expiration", () => {
  const secret = "super-secret-ticket-key";
  const now = 1_700_000_000_000;
  const ticket = signDownloadTicket(
    {
      tid: "ticket_1",
      releaseId: "rel_1",
      telegramFileId: "BQACAgIAAxkBAA",
      apkSizeBytes: 52428800,
      sha256: "a".repeat(64),
      exp: now + 180_000,
    },
    secret
  );

  const valid = verifyDownloadTicket(ticket, secret, now + 10_000);
  assert.ok(valid);
  assert.equal(valid!.releaseId, "rel_1");

  // Expired ticket fails
  assert.equal(verifyDownloadTicket(ticket, secret, now + 200_000), null);
  // Tampered signature fails
  assert.equal(verifyDownloadTicket(`${ticket}x`, secret, now + 10_000), null);
});
