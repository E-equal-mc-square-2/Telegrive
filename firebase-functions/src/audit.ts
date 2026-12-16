import { FieldValue } from "firebase-admin/firestore";
import { HttpsError, CallableRequest } from "firebase-functions/v2/https";
import { adminAuth, adminDb, FIRESTORE_DATABASE_ID } from "./config";

export type AuditCategory =
  | "auth"
  | "release"
  | "license"
  | "customer"
  | "telegram"
  | "security"
  | "system";

export async function writeAuditLog(params: {
  actorUid: string;
  actorEmail: string;
  action: string;
  category: AuditCategory;
  targetId: string;
  summary: string;
  severity?: "info" | "warning" | "error";
}): Promise<void> {
  try {
    await adminDb().collection("auditLogs").add({
      actorUid: params.actorUid,
      actorEmail: params.actorEmail,
      action: params.action,
      category: params.category,
      targetId: params.targetId,
      summary: params.summary.slice(0, 500),
      severity: params.severity ?? "info",
      createdAt: FieldValue.serverTimestamp(),
    });
  } catch (err) {
    console.error("Failed to write audit log:", err);
  }
}

export async function requireAuthenticatedCaller(
  request: CallableRequest<unknown>
): Promise<{ uid: string; email: string }> {
  if (!request.auth) {
    throw new HttpsError("unauthenticated", "Authentication is required.");
  }
  const uid = request.auth.uid;
  const email = (request.auth.token.email as string | undefined) || "";
  return { uid, email };
}

export async function requireOwnerCaller(
  request: CallableRequest<unknown>
): Promise<{ uid: string; email: string }> {
  const { uid, email } = await requireAuthenticatedCaller(request);
  const claims = request.auth?.token as Record<string, unknown> | undefined;
  const hasOwnerClaim = claims?.owner === true && claims?.email_verified === true;

  if (hasOwnerClaim) {
    return { uid, email };
  }

  // Cross-check /admins/{uid} doc provisioned via Admin SDK
  const adminSnap = await adminDb().collection("admins").doc(uid).get();
  if (adminSnap.exists && adminSnap.data()?.active === true && adminSnap.data()?.role === "owner") {
    return { uid, email };
  }

  await writeAuditLog({
    actorUid: uid,
    actorEmail: email || "unknown",
    action: "UNAUTHORIZED_OWNER_ATTEMPT",
    category: "security",
    targetId: FIRESTORE_DATABASE_ID,
    summary: `Non-owner attempted protected admin operation.`,
    severity: "warning",
  });
  throw new HttpsError("permission-denied", "Owner privileges required.");
}

// Simple Firestore-backed sliding rate limiter for sensitive public endpoints
export async function enforceRateLimit(
  bucketKey: string,
  maxRequests: number,
  windowMs: number
): Promise<void> {
  const safeKey = bucketKey.replace(/[^a-zA-Z0-9_:\-]/g, "_").slice(0, 120);
  const ref = adminDb().collection("_rateLimits").doc(safeKey);
  const now = Date.now();
  await adminDb().runTransaction(async (tx) => {
    const snap = await tx.get(ref);
    const data = snap.data();
    const windowStart = typeof data?.windowStart === "number" ? data.windowStart : 0;
    const count = typeof data?.count === "number" ? data.count : 0;
    if (now - windowStart > windowMs) {
      tx.set(ref, { windowStart: now, count: 1 });
    } else if (count >= maxRequests) {
      throw new HttpsError("resource-exhausted", "Too many requests. Please wait and retry.");
    } else {
      tx.update(ref, { count: count + 1 });
    }
  });
}
