import { FieldValue, Timestamp } from "firebase-admin/firestore";
import { onCall, HttpsError } from "firebase-functions/v2/https";
import * as crypto from "node:crypto";
import { adminDb, SECRET_ED25519_PRIVATE_KEY } from "./config";
import {
  enforceRateLimit,
  requireAuthenticatedCaller,
  requireOwnerCaller,
  writeAuditLog,
} from "./audit";
import {
  createSignedCertificate,
  generateFormattedLicenseKey,
  hashLicenseKey,
  maskLicenseKey,
  normalizeLicenseKey,
  PlanType,
} from "./cryptoUtils";

const DAY_MS = 24 * 60 * 60 * 1000;

export const generateLicenseKeys = onCall(async (request) => {
  const { uid, email } = await requireOwnerCaller(request);
  const data = (request.data ?? {}) as {
    quantity?: number;
    planId?: string;
    planName?: string;
    planType?: string;
    quotaBytes?: number;
    durationDays?: number;
    fixedExpiresAtEpochMs?: number;
    paymentStatus?: string;
    paymentAmountMmk?: number;
    note?: string;
  };

  const quantity = Math.max(1, Math.min(100, Number(data.quantity || 1)));
  const planId = (data.planId || "tier_50gb").trim();
  const planName = (data.planName || "Vanta Pulse (50 GB)").trim().slice(0, 120);
  const planType: PlanType =
    data.planType === "YEARLY" || data.planType === "CUSTOM" ? data.planType : "MONTHLY";
  const quotaBytes = Number(data.quotaBytes || 50 * 1024 * 1024 * 1024);
  const fixedExpiresAtEpochMs = Math.max(0, Number(data.fixedExpiresAtEpochMs || 0));
  const defaultDays = planType === "YEARLY" ? 365 : 30;
  const durationDays = fixedExpiresAtEpochMs > 0
    ? 0
    : Math.max(1, Math.min(36500, Number(data.durationDays || defaultDays)));

  const paymentStatus =
    data.paymentStatus === "paid" ||
    data.paymentStatus === "rejected" ||
    data.paymentStatus === "refunded"
      ? data.paymentStatus
      : "pending";
  const paymentAmountMmk = Math.max(0, Number(data.paymentAmountMmk || 0));
  const note = (data.note || "").trim().slice(0, 500);

  if (quotaBytes <= 0) {
    throw new HttpsError("invalid-argument", "quotaBytes must be positive.");
  }

  const db = adminDb();
  const batch = db.batch();
  const generated: Array<{
    licenseId: string;
    rawKey: string;
    keyPrefix: string;
    planName: string;
    planType: PlanType;
    durationDays: number;
    fixedExpiresAtEpochMs: number;
  }> = [];

  for (let i = 0; i < quantity; i++) {
    const rawKey = generateFormattedLicenseKey();
    const keyHash = hashLicenseKey(rawKey);
    const keyPrefix = maskLicenseKey(rawKey);
    const ref = db.collection("licenses").doc();

    batch.set(ref, {
      keyHash,
      keyPrefix,
      planId,
      planName,
      planType,
      quotaBytes,
      durationDays,
      fixedExpiresAtEpochMs,
      status: "unused",
      boundTelegramUserId: 0,
      paymentStatus,
      paymentAmountMmk,
      note,
      createdByUid: uid,
      createdAt: FieldValue.serverTimestamp(),
      expiresAtEpochMs: fixedExpiresAtEpochMs,
      updatedAt: FieldValue.serverTimestamp(),
    });

    generated.push({
      licenseId: ref.id,
      rawKey,
      keyPrefix,
      planName,
      planType,
      durationDays,
      fixedExpiresAtEpochMs,
    });
  }

  await batch.commit();

  await writeAuditLog({
    actorUid: uid,
    actorEmail: email,
    action: "LICENSE_KEYS_GENERATED",
    category: "license",
    targetId: generated[0].licenseId,
    summary: `Generated ${quantity} license key(s) for ${planName} (${planType}).`,
  });

  // Raw keys are returned ONCE here and never stored unhashed in Firestore
  return {
    count: generated.length,
    keys: generated,
  };
});

export const activateLicense = onCall(
  { secrets: [SECRET_ED25519_PRIVATE_KEY] },
  async (request) => {
    const { uid, email } = await requireAuthenticatedCaller(request);
    await enforceRateLimit(`activate:${uid}`, 10, 60_000);

    const data = (request.data ?? {}) as {
      licenseKey?: string;
      telegramUserId?: number;
      telegramUsername?: string;
      displayName?: string;
      installationId?: string;
    };

    const normalizedKey = normalizeLicenseKey(data.licenseKey || "");
    const telegramUserId = Number(data.telegramUserId || 0);
    const installationId = (data.installationId || "").trim();

    if (!normalizedKey.startsWith("TG-PREM-") || normalizedKey.length < 20) {
      throw new HttpsError("invalid-argument", "Invalid Telegrive license key format.");
    }
    if (!Number.isInteger(telegramUserId) || telegramUserId <= 0) {
      throw new HttpsError("invalid-argument", "Valid numeric Telegram User ID is required to bind license.");
    }
    if (!installationId || installationId.length > 128) {
      throw new HttpsError("invalid-argument", "Valid device installationId is required.");
    }

    const privateKeyB64 = SECRET_ED25519_PRIVATE_KEY.value().trim();
    if (!privateKeyB64) {
      throw new HttpsError("failed-precondition", "ED25519_PRIVATE_KEY secret is not configured.");
    }

    const keyHash = hashLicenseKey(normalizedKey);
    const db = adminDb();
    const matchSnap = await db
      .collection("licenses")
      .where("keyHash", "==", keyHash)
      .limit(1)
      .get();

    if (matchSnap.empty) {
      await writeAuditLog({
        actorUid: uid,
        actorEmail: email,
        action: "LICENSE_ACTIVATION_UNKNOWN_KEY",
        category: "security",
        targetId: uid,
        summary: "Attempted activation with unrecognized license key.",
        severity: "warning",
      });
      throw new HttpsError("not-found", "License key not found.");
    }

    const licenseRef = matchSnap.docs[0].ref;
    const customerRef = db.collection("customers").doc(uid);

    const result = await db.runTransaction(async (tx) => {
      const snap = await tx.get(licenseRef);
      if (!snap.exists) {
        throw new HttpsError("not-found", "License record disappeared.");
      }
      const lic = snap.data()!;
      const nowMs = Date.now();

      if (lic.status === "revoked" || lic.status === "locked") {
        throw new HttpsError("permission-denied", `License is ${lic.status}. Contact support.`);
      }
      if (lic.status === "expired") {
        throw new HttpsError("failed-precondition", "License has already expired.");
      }

      // Single-use claim enforcement + same-user re-activation / binding check
      if (lic.status === "active") {
        if (lic.assignedUid && lic.assignedUid !== uid) {
          throw new HttpsError("already-exists", "License key is already claimed by another account.");
        }
        if (lic.boundTelegramUserId && lic.boundTelegramUserId !== telegramUserId) {
          throw new HttpsError(
            "failed-precondition",
            `License is bound to Telegram ID ${lic.boundTelegramUserId}.`
          );
        }
        if (lic.boundInstallationId && lic.boundInstallationId !== installationId) {
          throw new HttpsError(
            "failed-precondition",
            "License is bound to another device. Request Owner binding reset to move devices."
          );
        }
        if (typeof lic.expiresAtEpochMs === "number" && lic.expiresAtEpochMs > 0 && lic.expiresAtEpochMs <= nowMs) {
          tx.update(licenseRef, { status: "expired", updatedAt: FieldValue.serverTimestamp() });
          throw new HttpsError("failed-precondition", "License has expired.");
        }
        // Idempotent re-fetch for same owner+telegram+device
        if (lic.signedCertificateToken) {
          return {
            licenseId: snap.id,
            issuedCertificateId: lic.issuedCertificateId,
            certificateToken: lic.signedCertificateToken,
            expiresAtEpochMs: lic.expiresAtEpochMs,
            planName: lic.planName,
            status: "active",
          };
        }
      }

      const fixedExp = Number(lic.fixedExpiresAtEpochMs || 0);
      const expiresAtEpochMs =
        fixedExp > 0 ? fixedExp : nowMs + Number(lic.durationDays || 30) * DAY_MS;

      if (expiresAtEpochMs <= nowMs) {
        tx.update(licenseRef, { status: "expired", updatedAt: FieldValue.serverTimestamp() });
        throw new HttpsError("failed-precondition", "License expiration date has already passed.");
      }

      const certId =
        lic.issuedCertificateId || `TGL-${crypto.randomUUID().slice(0, 8).toUpperCase()}`;

      const { token } = createSignedCertificate(
        {
          licenseId: certId,
          telegramUserId,
          quotaBytes: Number(lic.quotaBytes),
          planName: String(lic.planName),
          planType: lic.planType as PlanType,
          issuedAtEpochMs: nowMs,
          activatedAtEpochMs: nowMs,
          expiresAtEpochMs,
          version: 1,
          note: String(lic.note || ""),
        },
        privateKeyB64
      );

      tx.update(licenseRef, {
        status: "active",
        assignedUid: uid,
        boundTelegramUserId: telegramUserId,
        boundInstallationId: installationId,
        issuedCertificateId: certId,
        signedCertificateToken: token,
        activatedAt: FieldValue.serverTimestamp(),
        expiresAtEpochMs,
        updatedAt: FieldValue.serverTimestamp(),
      });

      const custSnap = await tx.get(customerRef);
      const existingPaid = Number(custSnap.data()?.totalPaidMmk || 0);
      const addedPaid = lic.paymentStatus === "paid" ? Number(lic.paymentAmountMmk || 0) : 0;

      tx.set(
        customerRef,
        {
          userId: uid,
          telegramUserId,
          telegramUsername: (data.telegramUsername || "").trim(),
          displayName: (data.displayName || email || `Telegram ${telegramUserId}`).trim().slice(0, 120),
          email,
          activeLicenseId: snap.id,
          activePlanName: lic.planName,
          licenseStatus: "active",
          paymentStatus: lic.paymentStatus || "pending",
          totalPaidMmk: custSnap.exists ? existingPaid : addedPaid,
          notes: String(custSnap.data()?.notes || lic.note || ""),
          lastDeviceInstallationId: installationId,
          createdAt: custSnap.exists ? custSnap.data()!.createdAt : FieldValue.serverTimestamp(),
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      );

      return {
        licenseId: snap.id,
        issuedCertificateId: certId,
        certificateToken: token,
        expiresAtEpochMs,
        planName: lic.planName,
        status: "active",
      };
    });

    await writeAuditLog({
      actorUid: uid,
      actorEmail: email,
      action: "LICENSE_ACTIVATED",
      category: "license",
      targetId: result.licenseId,
      summary: `Activated ${result.planName} (${result.issuedCertificateId}) for Telegram ID ${telegramUserId}.`,
    });

    return result;
  }
);

export const validateLicense = onCall(async (request) => {
  const { uid } = await requireAuthenticatedCaller(request);
  const data = (request.data ?? {}) as { licenseId?: string; issuedCertificateId?: string };
  const db = adminDb();

  let docSnap;
  if (data.licenseId) {
    docSnap = await db.collection("licenses").doc(data.licenseId.trim()).get();
  } else if (data.issuedCertificateId) {
    const q = await db
      .collection("licenses")
      .where("issuedCertificateId", "==", data.issuedCertificateId.trim())
      .limit(1)
      .get();
    docSnap = q.docs[0];
  } else {
    throw new HttpsError("invalid-argument", "licenseId or issuedCertificateId required.");
  }

  if (!docSnap || !docSnap.exists) {
    return { valid: false, status: "not_found" };
  }
  const lic = docSnap.data()!;
  if (lic.assignedUid && lic.assignedUid !== uid && request.auth?.token.owner !== true) {
    throw new HttpsError("permission-denied", "Cannot inspect another customer's license.");
  }

  const now = Date.now();
  const expired =
    typeof lic.expiresAtEpochMs === "number" &&
    lic.expiresAtEpochMs > 0 &&
    lic.expiresAtEpochMs <= now;
  const effectiveStatus = expired && lic.status === "active" ? "expired" : lic.status;

  return {
    valid: effectiveStatus === "active",
    status: effectiveStatus,
    planName: lic.planName,
    quotaBytes: lic.quotaBytes,
    expiresAtEpochMs: lic.expiresAtEpochMs,
    boundTelegramUserId: lic.boundTelegramUserId,
    certificateToken: lic.signedCertificateToken || null,
  };
});

export const revokeLicense = onCall(async (request) => {
  const { uid, email } = await requireOwnerCaller(request);
  const data = (request.data ?? {}) as { licenseId?: string; reason?: string; lockOnly?: boolean };
  const licenseId = (data.licenseId || "").trim();
  if (!licenseId) throw new HttpsError("invalid-argument", "licenseId is required.");

  const db = adminDb();
  const ref = db.collection("licenses").doc(licenseId);
  const snap = await ref.get();
  if (!snap.exists) throw new HttpsError("not-found", "License not found.");

  const nextStatus = data.lockOnly ? "locked" : "revoked";
  const lic = snap.data()!;
  await ref.update({
    status: nextStatus,
    note: data.reason ? String(data.reason).slice(0, 500) : lic.note || "",
    updatedAt: FieldValue.serverTimestamp(),
  });

  if (lic.assignedUid) {
    await db
      .collection("customers")
      .doc(String(lic.assignedUid))
      .set(
        {
          licenseStatus: nextStatus,
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
  }

  await writeAuditLog({
    actorUid: uid,
    actorEmail: email,
    action: data.lockOnly ? "LICENSE_LOCKED" : "LICENSE_REVOKED",
    category: "license",
    targetId: licenseId,
    summary: `Set license ${licenseId} status to ${nextStatus}. Reason: ${data.reason || "none"}`,
    severity: "warning",
  });

  return { licenseId, status: nextStatus };
});

export const extendLicense = onCall(
  { secrets: [SECRET_ED25519_PRIVATE_KEY] },
  async (request) => {
    const { uid, email } = await requireOwnerCaller(request);
    const data = (request.data ?? {}) as {
      licenseId?: string;
      additionalDays?: number;
      newExpiresAtEpochMs?: number;
    };
    const licenseId = (data.licenseId || "").trim();
    if (!licenseId) throw new HttpsError("invalid-argument", "licenseId is required.");

    const db = adminDb();
    const ref = db.collection("licenses").doc(licenseId);
    const snap = await ref.get();
    if (!snap.exists) throw new HttpsError("not-found", "License not found.");
    const lic = snap.data()!;

    const nowMs = Date.now();
    const additionalDays = Math.max(0, Number(data.additionalDays || 0));
    const currentExp = Number(lic.expiresAtEpochMs || 0);
    const baseExp = currentExp > nowMs ? currentExp : nowMs;
    const newExpiresAtEpochMs =
      data.newExpiresAtEpochMs && data.newExpiresAtEpochMs > nowMs
        ? Number(data.newExpiresAtEpochMs)
        : baseExp + additionalDays * DAY_MS;

    let updatedToken = lic.signedCertificateToken || "";
    const tgId = Number(lic.boundTelegramUserId || 0);
    const privB64 = SECRET_ED25519_PRIVATE_KEY.value().trim();

    if (tgId > 0 && privB64) {
      const certId =
        lic.issuedCertificateId || `TGL-${crypto.randomUUID().slice(0, 8).toUpperCase()}`;
      updatedToken = createSignedCertificate(
        {
          licenseId: certId,
          telegramUserId: tgId,
          quotaBytes: Number(lic.quotaBytes),
          planName: String(lic.planName),
          planType: lic.planType as PlanType,
          issuedAtEpochMs: nowMs,
          activatedAtEpochMs: nowMs,
          expiresAtEpochMs: newExpiresAtEpochMs,
          version: 1,
          note: `Extended by owner`,
        },
        privB64
      ).token;
    }

    const nextStatus = lic.assignedUid ? "active" : lic.status;
    await ref.update({
      status: nextStatus,
      durationDays: Number(lic.durationDays || 0) + additionalDays,
      expiresAtEpochMs: newExpiresAtEpochMs,
      signedCertificateToken: updatedToken,
      updatedAt: FieldValue.serverTimestamp(),
    });

    if (lic.assignedUid) {
      await db.collection("customers").doc(String(lic.assignedUid)).set(
        {
          licenseStatus: nextStatus,
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
    }

    await writeAuditLog({
      actorUid: uid,
      actorEmail: email,
      action: "LICENSE_EXTENDED",
      category: "license",
      targetId: licenseId,
      summary: `Extended license ${licenseId} by ${additionalDays} day(s).`,
    });

    return {
      licenseId,
      expiresAtEpochMs: newExpiresAtEpochMs,
      certificateToken: updatedToken || null,
    };
  }
);

export const renewLicense = onCall(
  { secrets: [SECRET_ED25519_PRIVATE_KEY] },
  async (request) => {
    const { uid, email } = await requireOwnerCaller(request);
    const data = (request.data ?? {}) as {
      licenseId?: string;
      durationDays?: number;
      paymentAmountMmk?: number;
      planName?: string;
      quotaBytes?: number;
    };
    const licenseId = (data.licenseId || "").trim();
    if (!licenseId) throw new HttpsError("invalid-argument", "licenseId is required.");

    const db = adminDb();
    const ref = db.collection("licenses").doc(licenseId);
    const snap = await ref.get();
    if (!snap.exists) throw new HttpsError("not-found", "License not found.");
    const lic = snap.data()!;

    const nowMs = Date.now();
    const durationDays = Math.max(1, Number(data.durationDays || lic.durationDays || 30));
    const currentExp = Number(lic.expiresAtEpochMs || 0);
    // Renewal rule: before expiration -> stack; after expiration -> start from now
    const newExpiresAtEpochMs =
      currentExp > nowMs ? currentExp + durationDays * DAY_MS : nowMs + durationDays * DAY_MS;

    const quotaBytes = Number(data.quotaBytes || lic.quotaBytes);
    const planName = (data.planName || lic.planName).trim();
    const tgId = Number(lic.boundTelegramUserId || 0);
    const privB64 = SECRET_ED25519_PRIVATE_KEY.value().trim();

    let updatedToken = lic.signedCertificateToken || "";
    const newCertId = `TGL-${crypto.randomUUID().slice(0, 8).toUpperCase()}`;
    if (tgId > 0 && privB64) {
      updatedToken = createSignedCertificate(
        {
          licenseId: newCertId,
          telegramUserId: tgId,
          quotaBytes,
          planName,
          planType: lic.planType as PlanType,
          issuedAtEpochMs: nowMs,
          activatedAtEpochMs: nowMs,
          expiresAtEpochMs: newExpiresAtEpochMs,
          version: 1,
          note: `Renewed from ${lic.issuedCertificateId || licenseId}`,
        },
        privB64
      ).token;
    }

    const nextStatus = lic.assignedUid ? "active" : "unused";
    await ref.update({
      status: nextStatus,
      planName,
      quotaBytes,
      durationDays,
      issuedCertificateId: newCertId,
      signedCertificateToken: updatedToken,
      expiresAtEpochMs: newExpiresAtEpochMs,
      paymentStatus: "paid",
      paymentAmountMmk: Number(data.paymentAmountMmk ?? lic.paymentAmountMmk ?? 0),
      updatedAt: FieldValue.serverTimestamp(),
    });

    if (lic.assignedUid) {
      await db.collection("customers").doc(String(lic.assignedUid)).set(
        {
          activePlanName: planName,
          licenseStatus: nextStatus,
          paymentStatus: "paid",
          totalPaidMmk: FieldValue.increment(Number(data.paymentAmountMmk ?? 0)),
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
    }

    await writeAuditLog({
      actorUid: uid,
      actorEmail: email,
      action: "LICENSE_RENEWED",
      category: "license",
      targetId: licenseId,
      summary: `Renewed license ${licenseId} for ${durationDays} day(s) (${planName}).`,
    });

    return {
      licenseId,
      issuedCertificateId: newCertId,
      expiresAtEpochMs: newExpiresAtEpochMs,
      certificateToken: updatedToken || null,
    };
  }
);

export const resetLicenseBinding = onCall(async (request) => {
  const { uid, email } = await requireOwnerCaller(request);
  const data = (request.data ?? {}) as { licenseId?: string; clearTelegramBinding?: boolean };
  const licenseId = (data.licenseId || "").trim();
  if (!licenseId) throw new HttpsError("invalid-argument", "licenseId is required.");

  const db = adminDb();
  const ref = db.collection("licenses").doc(licenseId);
  const snap = await ref.get();
  if (!snap.exists) throw new HttpsError("not-found", "License not found.");

  const updateMap: Record<string, unknown> = {
    boundInstallationId: "",
    updatedAt: FieldValue.serverTimestamp(),
  };
  if (data.clearTelegramBinding) {
    updateMap.boundTelegramUserId = 0;
    updateMap.assignedUid = FieldValue.delete();
    updateMap.status = "unused";
    updateMap.signedCertificateToken = FieldValue.delete();
  }

  await ref.update(updateMap);

  await writeAuditLog({
    actorUid: uid,
    actorEmail: email,
    action: "LICENSE_BINDING_RESET",
    category: "license",
    targetId: licenseId,
    summary: `Reset device binding (clearTelegram=${Boolean(data.clearTelegramBinding)}) on ${licenseId}.`,
    severity: "warning",
  });

  return { licenseId, reset: true };
});

export const getLicenseDetails = onCall(async (request) => {
  await requireOwnerCaller(request);
  const data = (request.data ?? {}) as { licenseId?: string };
  const licenseId = (data.licenseId || "").trim();
  if (!licenseId) throw new HttpsError("invalid-argument", "licenseId is required.");

  const db = adminDb();
  const snap = await db.collection("licenses").doc(licenseId).get();
  if (!snap.exists) throw new HttpsError("not-found", "License not found.");
  const lic = snap.data()!;
  let customer = null;
  if (lic.assignedUid) {
    const custSnap = await db.collection("customers").doc(String(lic.assignedUid)).get();
    if (custSnap.exists) customer = { id: custSnap.id, ...custSnap.data() };
  }
  return { license: { id: snap.id, ...lic }, customer };
});

export const listCustomers = onCall(async (request) => {
  await requireOwnerCaller(request);
  const data = (request.data ?? {}) as { paymentStatus?: string; limit?: number };
  const limit = Math.max(1, Math.min(200, Number(data.limit || 50)));
  const db = adminDb();
  let q = db.collection("customers").orderBy("updatedAt", "desc").limit(limit);
  if (data.paymentStatus && ["pending", "paid", "rejected", "refunded"].includes(data.paymentStatus)) {
    q = db
      .collection("customers")
      .where("paymentStatus", "==", data.paymentStatus)
      .orderBy("updatedAt", "desc")
      .limit(limit);
  }
  const snap = await q.get();
  return {
    customers: snap.docs.map((d) => ({ id: d.id, ...d.data() })),
  };
});

export const getCustomerDetails = onCall(async (request) => {
  await requireOwnerCaller(request);
  const data = (request.data ?? {}) as { customerId?: string };
  const customerId = (data.customerId || "").trim();
  if (!customerId) throw new HttpsError("invalid-argument", "customerId is required.");

  const db = adminDb();
  const custSnap = await db.collection("customers").doc(customerId).get();
  if (!custSnap.exists) throw new HttpsError("not-found", "Customer not found.");

  const licSnap = await db
    .collection("licenses")
    .where("assignedUid", "==", customerId)
    .limit(50)
    .get();

  return {
    customer: { id: custSnap.id, ...custSnap.data() },
    licenses: licSnap.docs.map((d) => ({ id: d.id, ...d.data() })),
  };
});

export const updatePaymentStatus = onCall(async (request) => {
  const { uid, email } = await requireOwnerCaller(request);
  const data = (request.data ?? {}) as {
    customerId?: string;
    licenseId?: string;
    paymentStatus?: string;
    totalPaidMmk?: number;
    notes?: string;
  };
  const paymentStatus = data.paymentStatus || "";
  if (!["pending", "paid", "rejected", "refunded"].includes(paymentStatus)) {
    throw new HttpsError("invalid-argument", "Invalid paymentStatus.");
  }

  const db = adminDb();
  if (data.customerId) {
    const patch: Record<string, unknown> = {
      paymentStatus,
      updatedAt: FieldValue.serverTimestamp(),
    };
    if (typeof data.totalPaidMmk === "number") patch.totalPaidMmk = Math.max(0, data.totalPaidMmk);
    if (typeof data.notes === "string") patch.notes = data.notes.slice(0, 500);
    await db.collection("customers").doc(data.customerId.trim()).set(patch, { merge: true });
  }
  if (data.licenseId) {
    await db.collection("licenses").doc(data.licenseId.trim()).update({
      paymentStatus,
      updatedAt: FieldValue.serverTimestamp(),
    });
  }

  await writeAuditLog({
    actorUid: uid,
    actorEmail: email,
    action: "PAYMENT_STATUS_UPDATED",
    category: "customer",
    targetId: data.customerId || data.licenseId || "unknown",
    summary: `Updated paymentStatus to ${paymentStatus}.`,
  });

  return { updated: true, paymentStatus };
});
