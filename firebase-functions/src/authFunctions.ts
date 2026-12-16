import { FieldValue } from "firebase-admin/firestore";
import { onCall, HttpsError } from "firebase-functions/v2/https";
import * as crypto from "node:crypto";
import {
  adminAuth,
  adminDb,
  OWNER_EMAIL,
  SECRET_OWNER_BOOTSTRAP,
} from "./config";
import {
  enforceRateLimit,
  requireAuthenticatedCaller,
  requireOwnerCaller,
  writeAuditLog,
} from "./audit";

export const bootstrapOwner = onCall(
  { secrets: [SECRET_OWNER_BOOTSTRAP] },
  async (request) => {
    const { uid, email } = await requireAuthenticatedCaller(request);
    await enforceRateLimit(`bootstrap:${uid}`, 5, 60_000);

    const emailVerified = request.auth?.token.email_verified === true;
    if (!emailVerified || !email) {
      throw new HttpsError("failed-precondition", "A verified email address is required.");
    }

    const data = (request.data ?? {}) as { bootstrapSecret?: string };
    const configuredSecret = SECRET_OWNER_BOOTSTRAP.value().trim();
    const adminsCol = adminDb().collection("admins");
    const existingAdmins = await adminsCol.where("active", "==", true).limit(1).get();

    const matchesOwnerEmail =
      OWNER_EMAIL.length > 0 && email.trim().toLowerCase() === OWNER_EMAIL;

    const providedSecret = (data.bootstrapSecret || "").trim();
    let matchesSecret = false;
    if (configuredSecret.length > 0 && providedSecret.length > 0) {
      const a = Buffer.from(configuredSecret, "utf8");
      const b = Buffer.from(providedSecret, "utf8");
      matchesSecret = a.length === b.length && crypto.timingSafeEqual(a, b);
    }

    // Bootstrap succeeds if caller already has active /admins/{uid}, OR matches configured OWNER_EMAIL,
    // OR presents the valid OWNER_BOOTSTRAP_SECRET while no active owner exists yet.
    const alreadyAdmin = (await adminsCol.doc(uid).get()).exists;
    if (!alreadyAdmin && !matchesOwnerEmail && !(existingAdmins.empty && matchesSecret)) {
      await writeAuditLog({
        actorUid: uid,
        actorEmail: email,
        action: "BOOTSTRAP_OWNER_DENIED",
        category: "security",
        targetId: uid,
        summary: "Owner bootstrap rejected: email/secret mismatch or owner already initialized.",
        severity: "warning",
      });
      throw new HttpsError("permission-denied", "Not authorized to bootstrap owner account.");
    }

    const userRecord = await adminAuth().getUser(uid);
    const mergedClaims = {
      ...(userRecord.customClaims ?? {}),
      owner: true,
      role: "owner",
    };
    await adminAuth().setCustomUserClaims(uid, mergedClaims);

    await adminsCol.doc(uid).set(
      {
        uid,
        email: email.trim().toLowerCase(),
        role: "owner",
        active: true,
        createdAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );

    await adminDb()
      .collection("users")
      .doc(uid)
      .set(
        {
          userId: uid,
          email: email.trim().toLowerCase(),
          displayName: userRecord.displayName || "Telegrive Owner",
          role: "owner",
          createdAt: FieldValue.serverTimestamp(),
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      );

    await writeAuditLog({
      actorUid: uid,
      actorEmail: email,
      action: "BOOTSTRAP_OWNER_SUCCESS",
      category: "auth",
      targetId: uid,
      summary: `Owner privileges granted and custom claims provisioned for ${email}.`,
      severity: "info",
    });

    return {
      isOwner: true,
      uid,
      email,
      claims: mergedClaims,
    };
  }
);

export const verifyOwnerAccess = onCall(async (request) => {
  const { uid, email } = await requireOwnerCaller(request);
  const expSeconds = Number(request.auth?.token.exp ?? 0);
  await writeAuditLog({
    actorUid: uid,
    actorEmail: email,
    action: "OWNER_SESSION_VERIFIED",
    category: "auth",
    targetId: uid,
    summary: "Owner session and custom claims verified.",
  });
  return {
    isOwner: true,
    uid,
    email,
    expiresAtEpochMs: expSeconds > 0 ? expSeconds * 1000 : Date.now() + 3600_000,
    claims: {
      owner: true,
      role: "owner",
    },
  };
});

export const refreshOwnerClaims = onCall(async (request) => {
  const { uid, email } = await requireOwnerCaller(request);
  const userRecord = await adminAuth().getUser(uid);
  const mergedClaims = {
    ...(userRecord.customClaims ?? {}),
    owner: true,
    role: "owner",
  };
  await adminAuth().setCustomUserClaims(uid, mergedClaims);
  return {
    refreshed: true,
    uid,
    email,
    claims: mergedClaims,
  };
});
