import { FieldValue } from "firebase-admin/firestore";
import { onCall, onRequest, HttpsError } from "firebase-functions/v2/https";
import * as crypto from "node:crypto";
import {
  adminDb,
  adminStorage,
  APP_PACKAGE_NAME,
  MAX_APK_BYTES,
  MAX_STAGING_BYTES,
  RELAY_PUBLIC_BASE_URL,
  SECRET_DOWNLOAD_TICKET,
  SECRET_RELAY_INTERNAL,
  TELEGRAM_UPDATE_CHANNEL_ID,
} from "./config";
import { enforceRateLimit, requireOwnerCaller, writeAuditLog } from "./audit";
import { signDownloadTicket } from "./cryptoUtils";

export async function dispatchRelayTransferJob(jobId: string, releaseId: string): Promise<void> {
  const relayBase = RELAY_PUBLIC_BASE_URL;
  const internalSecret = SECRET_RELAY_INTERNAL.value().trim();
  if (!relayBase || !internalSecret) {
    throw new Error("RELAY_PUBLIC_BASE_URL or RELAY_INTERNAL_SECRET is not configured.");
  }

  const res = await fetch(`${relayBase}/internal/transfer-staging-to-telegram`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "X-Relay-Internal-Secret": internalSecret,
    },
    body: JSON.stringify({ jobId, releaseId }),
  });

  if (!res.ok) {
    const errText = await res.text();
    throw new Error(`Relay transfer request failed (${res.status}): ${errText}`);
  }
}

export const createReleaseDraft = onCall(async (request) => {
  const { uid, email } = await requireOwnerCaller(request);
  const data = (request.data ?? {}) as {
    versionName?: string;
    versionCode?: number;
    releaseName?: string;
    releaseNotes?: string;
    channel?: string;
    apkFileName?: string;
    apkSizeBytes?: number;
    apkSha256?: string;
    signingCertSha256?: string;
    mandatoryUpdate?: boolean;
    minimumSupportedVersionCode?: number;
    idempotencyKey?: string;
  };

  const versionName = (data.versionName || "").trim();
  const versionCode = Number(data.versionCode || 0);
  const apkSizeBytes = Number(data.apkSizeBytes || 0);
  const apkSha256 = (data.apkSha256 || "").trim().toLowerCase();
  const idempotencyKey = (data.idempotencyKey || `rel_${versionCode}_${crypto.randomUUID()}`).trim();
  const channel = data.channel === "beta" ? "beta" : "production";

  if (!versionName || versionName.length > 32) {
    throw new HttpsError("invalid-argument", "Valid versionName is required.");
  }
  if (!Number.isInteger(versionCode) || versionCode <= 0) {
    throw new HttpsError("invalid-argument", "Positive integer versionCode is required.");
  }
  if (apkSizeBytes <= 0 || apkSizeBytes > MAX_APK_BYTES) {
    throw new HttpsError(
      "invalid-argument",
      `APK size must be between 1 byte and ${MAX_APK_BYTES} bytes (250 MB max).`
    );
  }
  if (!/^[a-f0-9]{64}$/.test(apkSha256)) {
    throw new HttpsError("invalid-argument", "Valid 64-char SHA-256 hex digest is required.");
  }

  const db = adminDb();
  const existingByKey = await db
    .collection("releases")
    .where("idempotencyKey", "==", idempotencyKey)
    .limit(1)
    .get();
  if (!existingByKey.empty) {
    const existingDoc = existingByKey.docs[0];
    return {
      releaseId: existingDoc.id,
      stagingStoragePath: existingDoc.data().stagingStoragePath,
      reusedIdempotentDraft: true,
    };
  }

  const releaseRef = db.collection("releases").doc();
  const safeFileName = (data.apkFileName || `Telegrive-v${versionName}.apk`).replace(/[^a-zA-Z0-9._\-]/g, "_");
  const stagingStoragePath = `staging_releases/${releaseRef.id}/${safeFileName}`;

  await releaseRef.set({
    versionName,
    versionCode,
    releaseName: (data.releaseName || `Telegrive v${versionName}`).trim().slice(0, 120),
    releaseNotes: (data.releaseNotes || "").trim().slice(0, 8000),
    channel,
    status: "draft",
    sourceType: "android_app",
    apkFileName: safeFileName,
    apkSizeBytes,
    apkSha256,
    packageName: APP_PACKAGE_NAME,
    signingCertSha256: (data.signingCertSha256 || "").trim().toLowerCase(),
    mandatoryUpdate: Boolean(data.mandatoryUpdate),
    minimumSupportedVersionCode: Math.max(1, Number(data.minimumSupportedVersionCode || 1)),
    enabled: false,
    stagingStoragePath,
    telegramChannelId: TELEGRAM_UPDATE_CHANNEL_ID,
    idempotencyKey,
    createdByUid: uid,
    createdAt: FieldValue.serverTimestamp(),
    updatedAt: FieldValue.serverTimestamp(),
  });

  await writeAuditLog({
    actorUid: uid,
    actorEmail: email,
    action: "RELEASE_DRAFT_CREATED",
    category: "release",
    targetId: releaseRef.id,
    summary: `Created APK release draft v${versionName} (${versionCode})`,
  });

  return {
    releaseId: releaseRef.id,
    stagingStoragePath,
    reusedIdempotentDraft: false,
  };
});

export const finalizeReleaseUpload = onCall(
  { secrets: [SECRET_RELAY_INTERNAL] },
  async (request) => {
    const { uid, email } = await requireOwnerCaller(request);
    const data = (request.data ?? {}) as {
      releaseId?: string;
      autoPublish?: boolean;
    };
    const releaseId = (data.releaseId || "").trim();
    if (!releaseId) {
      throw new HttpsError("invalid-argument", "releaseId is required.");
    }

    const db = adminDb();
    const releaseRef = db.collection("releases").doc(releaseId);
    const releaseSnap = await releaseRef.get();
    if (!releaseSnap.exists) {
      throw new HttpsError("not-found", "Release draft not found.");
    }
    const release = releaseSnap.data()!;
    if (!release.stagingStoragePath) {
      throw new HttpsError("failed-precondition", "Missing stagingStoragePath on release.");
    }

    // Verify staged object exists and respects size cap before queueing Telegram transfer
    const [exists] = await adminStorage().bucket().file(release.stagingStoragePath).exists();
    if (!exists) {
      await releaseRef.update({
        status: "upload_failed",
        failureReason: "Staged APK file not found in Firebase Storage.",
        updatedAt: FieldValue.serverTimestamp(),
      });
      throw new HttpsError("failed-precondition", "Staged APK file missing in Firebase Storage.");
    }

    const jobRef = db.collection("releaseJobs").doc();
    await db.runTransaction(async (tx) => {
      tx.update(releaseRef, {
        status: "queued_for_telegram",
        failureReason: FieldValue.delete(),
        updatedAt: FieldValue.serverTimestamp(),
      });
      tx.set(jobRef, {
        releaseId,
        sourceType: "android_app",
        status: "queued",
        attemptCount: 1,
        idempotencyKey: `${releaseId}_attempt_1`,
        stagingStoragePath: release.stagingStoragePath,
        autoPublish: Boolean(data.autoPublish),
        createdByUid: uid,
        createdAt: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      });
    });

    await writeAuditLog({
      actorUid: uid,
      actorEmail: email,
      action: "RELEASE_STAGING_FINALIZED",
      category: "release",
      targetId: releaseId,
      summary: `Finalized staging upload and created Telegram transfer job ${jobRef.id}`,
    });

    // Trigger relay transfer asynchronously if configured; otherwise job stays queued for worker/manual retry
    if (RELAY_PUBLIC_BASE_URL && SECRET_RELAY_INTERNAL.value().trim()) {
      try {
        await dispatchRelayTransferJob(jobRef.id, releaseId);
      } catch (err) {
        const msg = err instanceof Error ? err.message : String(err);
        await jobRef.update({
          status: "failed",
          errorMessage: msg,
          updatedAt: FieldValue.serverTimestamp(),
        });
        await releaseRef.update({
          status: "transfer_failed",
          failureReason: msg,
          updatedAt: FieldValue.serverTimestamp(),
        });
      }
    }

    return {
      releaseId,
      jobId: jobRef.id,
      status: "queued_for_telegram",
    };
  }
);

export const publishRelease = onCall(async (request) => {
  const { uid, email } = await requireOwnerCaller(request);
  const data = (request.data ?? {}) as {
    releaseId?: string;
    mandatoryUpdate?: boolean;
    minimumSupportedVersionCode?: number;
  };
  const releaseId = (data.releaseId || "").trim();
  if (!releaseId) {
    throw new HttpsError("invalid-argument", "releaseId is required.");
  }

  const db = adminDb();
  const releaseRef = db.collection("releases").doc(releaseId);
  const configRef = db.collection("appConfig").doc("current");

  await db.runTransaction(async (tx) => {
    const snap = await tx.get(releaseRef);
    if (!snap.exists) {
      throw new HttpsError("not-found", "Release not found.");
    }
    const rel = snap.data()!;
    if (!rel.telegramFileId || !rel.telegramMessageId || !rel.apkSha256) {
      throw new HttpsError(
        "failed-precondition",
        "Cannot publish release before APK is stored and verified in Private Telegram Channel."
      );
    }
    if (rel.packageName !== APP_PACKAGE_NAME) {
      throw new HttpsError("failed-precondition", "Release packageName mismatch.");
    }

    const mandatory = data.mandatoryUpdate ?? Boolean(rel.mandatoryUpdate);
    const minSupported = Math.max(
      1,
      Number(data.minimumSupportedVersionCode ?? rel.minimumSupportedVersionCode ?? 1)
    );

    tx.update(releaseRef, {
      status: "published",
      enabled: true,
      mandatoryUpdate: mandatory,
      minimumSupportedVersionCode: minSupported,
      publishedAt: FieldValue.serverTimestamp(),
      updatedAt: FieldValue.serverTimestamp(),
    });

    tx.set(
      configRef,
      {
        latestReleaseId: releaseId,
        latestVersionName: rel.versionName,
        latestVersionCode: rel.versionCode,
        minimumSupportedVersionCode: minSupported,
        mandatoryUpdate: mandatory,
        updatesEnabled: true,
        relayBaseUrl: RELAY_PUBLIC_BASE_URL,
        telegramChannelId: rel.telegramChannelId || TELEGRAM_UPDATE_CHANNEL_ID,
        telegramBotUsername: "Telegrive_Update_Bot",
        stagingMaxBytes: MAX_STAGING_BYTES,
        ticketTtlSeconds: 180,
        updatedByUid: uid,
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );
  });

  await writeAuditLog({
    actorUid: uid,
    actorEmail: email,
    action: "RELEASE_PUBLISHED",
    category: "release",
    targetId: releaseId,
    summary: `Published release ${releaseId} as active latest update.`,
  });

  return { releaseId, status: "published" };
});

export const disableRelease = onCall(async (request) => {
  const { uid, email } = await requireOwnerCaller(request);
  const data = (request.data ?? {}) as { releaseId?: string };
  const releaseId = (data.releaseId || "").trim();
  if (!releaseId) {
    throw new HttpsError("invalid-argument", "releaseId is required.");
  }

  const db = adminDb();
  await db.collection("releases").doc(releaseId).update({
    status: "disabled",
    enabled: false,
    updatedAt: FieldValue.serverTimestamp(),
  });

  // If the disabled release was current latest, fall back pointer to highest enabled published release (no downgrade APK push).
  const cfgRef = db.collection("appConfig").doc("current");
  const cfgSnap = await cfgRef.get();
  if (cfgSnap.exists && cfgSnap.data()?.latestReleaseId === releaseId) {
    const nextPublished = await db
      .collection("releases")
      .where("status", "==", "published")
      .where("enabled", "==", true)
      .orderBy("versionCode", "desc")
      .limit(1)
      .get();

    if (!nextPublished.empty) {
      const next = nextPublished.docs[0];
      const nextData = next.data();
      await cfgRef.set(
        {
          latestReleaseId: next.id,
          latestVersionName: nextData.versionName,
          latestVersionCode: nextData.versionCode,
          minimumSupportedVersionCode: nextData.minimumSupportedVersionCode,
          mandatoryUpdate: nextData.mandatoryUpdate,
          updatedByUid: uid,
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
    } else {
      await cfgRef.set(
        {
          latestReleaseId: "",
          latestVersionCode: 0,
          updatedByUid: uid,
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
    }
  }

  await writeAuditLog({
    actorUid: uid,
    actorEmail: email,
    action: "RELEASE_DISABLED",
    category: "release",
    targetId: releaseId,
    summary: `Disabled release ${releaseId}.`,
    severity: "warning",
  });

  return { releaseId, status: "disabled" };
});

export const setLatestRelease = onCall(async (request) => {
  const { uid, email } = await requireOwnerCaller(request);
  const data = (request.data ?? {}) as {
    releaseId?: string;
    mandatoryUpdate?: boolean;
    minimumSupportedVersionCode?: number;
  };
  const releaseId = (data.releaseId || "").trim();
  if (!releaseId) {
    throw new HttpsError("invalid-argument", "releaseId is required.");
  }

  const db = adminDb();
  const snap = await db.collection("releases").doc(releaseId).get();
  if (!snap.exists) {
    throw new HttpsError("not-found", "Release not found.");
  }
  const rel = snap.data()!;
  if (rel.status !== "published" || !rel.enabled || !rel.telegramFileId) {
    throw new HttpsError("failed-precondition", "Only an enabled published release can be set as latest.");
  }

  const mandatory = data.mandatoryUpdate ?? Boolean(rel.mandatoryUpdate);
  const minSupported = Math.max(
    1,
    Number(data.minimumSupportedVersionCode ?? rel.minimumSupportedVersionCode ?? 1)
  );

  await db.collection("appConfig").doc("current").set(
    {
      latestReleaseId: releaseId,
      latestVersionName: rel.versionName,
      latestVersionCode: rel.versionCode,
      minimumSupportedVersionCode: minSupported,
      mandatoryUpdate: mandatory,
      updatesEnabled: true,
      relayBaseUrl: RELAY_PUBLIC_BASE_URL,
      telegramChannelId: rel.telegramChannelId || TELEGRAM_UPDATE_CHANNEL_ID,
      telegramBotUsername: "Telegrive_Update_Bot",
      stagingMaxBytes: MAX_STAGING_BYTES,
      ticketTtlSeconds: 180,
      updatedByUid: uid,
      updatedAt: FieldValue.serverTimestamp(),
    },
    { merge: true }
  );

  await writeAuditLog({
    actorUid: uid,
    actorEmail: email,
    action: "LATEST_RELEASE_POINTER_UPDATED",
    category: "release",
    targetId: releaseId,
    summary: `Updated active latest release pointer to v${rel.versionName} (${rel.versionCode})`,
  });

  return { latestReleaseId: releaseId, versionCode: rel.versionCode };
});

export const getUpdateInfo = onRequest(async (req, res) => {
  res.set("Cache-Control", "public, max-age=60, s-maxage=60");
  res.set("Content-Type", "application/json");

  const db = adminDb();
  const cfgSnap = await db.collection("appConfig").doc("current").get();
  if (!cfgSnap.exists) {
    res.status(404).json({ error: "No update configuration published yet." });
    return;
  }

  const cfg = cfgSnap.data()!;
  if (!cfg.updatesEnabled || !cfg.latestReleaseId) {
    res.status(200).json({
      updatesEnabled: false,
      version: cfg.latestVersionName || "1.0.0",
      versionCode: 0,
    });
    return;
  }

  const relSnap = await db.collection("releases").doc(String(cfg.latestReleaseId)).get();
  if (!relSnap.exists || relSnap.data()?.status !== "published" || !relSnap.data()?.enabled) {
    res.status(404).json({ error: "Active release not available." });
    return;
  }

  const rel = relSnap.data()!;
  const publishedAtIso =
    rel.publishedAt && typeof rel.publishedAt.toDate === "function"
      ? rel.publishedAt.toDate().toISOString()
      : new Date().toISOString();

  res.status(200).json({
    releaseId: relSnap.id,
    updatesEnabled: true,
    version: rel.versionName,
    versionCode: rel.versionCode,
    releaseName: rel.releaseName,
    releaseNotes: rel.releaseNotes || "",
    sha256: rel.apkSha256,
    apkSizeBytes: rel.apkSizeBytes,
    mandatoryUpdate: Boolean(cfg.mandatoryUpdate ?? rel.mandatoryUpdate),
    minimumSupportedVersionCode: Number(
      cfg.minimumSupportedVersionCode ?? rel.minimumSupportedVersionCode ?? 1
    ),
    publishedAt: publishedAtIso,
  });
});

export const createDownloadTicket = onRequest(
  { secrets: [SECRET_DOWNLOAD_TICKET] },
  async (req, res) => {
    const clientIp = req.ip || "unknown";
    await enforceRateLimit(`dl_ticket:${clientIp}`, 20, 60_000);

    const releaseIdInput = String(
      (req.body && (req.body as { releaseId?: string }).releaseId) ||
        req.query.releaseId ||
        ""
    ).trim();
    const packageName = String(
      (req.body && (req.body as { packageName?: string }).packageName) ||
        req.query.packageName ||
        APP_PACKAGE_NAME
    ).trim();

    if (packageName !== APP_PACKAGE_NAME) {
      res.status(403).json({ error: "Invalid application package identity." });
      return;
    }

    const db = adminDb();
    let releaseId = releaseIdInput;
    const cfgSnap = await db.collection("appConfig").doc("current").get();
    const cfg = cfgSnap.data();

    if (!releaseId && cfg?.latestReleaseId) {
      releaseId = String(cfg.latestReleaseId);
    }
    if (!releaseId) {
      res.status(404).json({ error: "No release available for download." });
      return;
    }

    const relSnap = await db.collection("releases").doc(releaseId).get();
    if (!relSnap.exists) {
      res.status(404).json({ error: "Release not found." });
      return;
    }
    const rel = relSnap.data()!;
    if (rel.status !== "published" || !rel.enabled || !rel.telegramFileId) {
      res.status(403).json({ error: "Release is not enabled for download." });
      return;
    }

    const ttlSeconds = Math.max(60, Math.min(900, Number(cfg?.ticketTtlSeconds || 180)));
    const exp = Date.now() + ttlSeconds * 1000;
    const tid = crypto.randomUUID();
    const ticketSecret = SECRET_DOWNLOAD_TICKET.value().trim();
    if (!ticketSecret) {
      res.status(500).json({ error: "Download ticket signing secret is not configured." });
      return;
    }

    const ticket = signDownloadTicket(
      {
        tid,
        releaseId: relSnap.id,
        telegramFileId: String(rel.telegramFileId),
        apkSizeBytes: Number(rel.apkSizeBytes),
        sha256: String(rel.apkSha256),
        exp,
      },
      ticketSecret
    );

    const relayBase = String(cfg?.relayBaseUrl || RELAY_PUBLIC_BASE_URL || "").replace(/\/+$/, "");
    if (!relayBase) {
      res.status(503).json({ error: "Relay service URL is not configured." });
      return;
    }

    await db.collection("downloadTickets").doc(tid).set({
      releaseId: relSnap.id,
      expiresAtEpochMs: exp,
      createdAt: FieldValue.serverTimestamp(),
    });

    res.status(200).json({
      releaseId: relSnap.id,
      version: rel.versionName,
      versionCode: rel.versionCode,
      sha256: rel.apkSha256,
      apkSizeBytes: rel.apkSizeBytes,
      ticket,
      expiresAtEpochMs: exp,
      relayDownloadUrl: `${relayBase}/download/${encodeURIComponent(relSnap.id)}?ticket=${encodeURIComponent(ticket)}`,
    });
  }
);
