import { FieldValue } from "firebase-admin/firestore";
import { onCall, onRequest, HttpsError } from "firebase-functions/v2/https";
import * as crypto from "node:crypto";
import {
  adminDb,
  APP_PACKAGE_NAME,
  MAX_APK_BYTES,
  OWNER_TELEGRAM_ID,
  RELAY_PUBLIC_BASE_URL,
  SECRET_BOT_TOKEN,
  SECRET_RELAY_INTERNAL,
  SECRET_TELEGRAM_WEBHOOK,
  TELEGRAM_BOT_API_BASE_URL,
  TELEGRAM_UPDATE_CHANNEL_ID,
} from "./config";
import { requireOwnerCaller, writeAuditLog } from "./audit";
import { dispatchRelayTransferJob } from "./releaseFunctions";

interface TelegramDocument {
  file_id: string;
  file_unique_id: string;
  file_name?: string;
  mime_type?: string;
  file_size?: number;
}

interface TelegramUpdatePayload {
  update_id: number;
  message?: {
    message_id: number;
    from?: { id: number; username?: string };
    chat?: { id: number; type: string };
    caption?: string;
    document?: TelegramDocument;
  };
}

function parseReleaseCaption(caption: string): {
  versionName: string;
  versionCode: number;
  releaseName?: string;
  releaseNotes: string;
  mandatoryUpdate: boolean;
  minimumSupportedVersionCode: number;
  channel: "production" | "beta";
} {
  const lines = caption.split("\n").map((l) => l.trim());
  let versionName = "1.0.0";
  let versionCode = 1;
  let releaseName: string | undefined;
  let mandatoryUpdate = false;
  let minimumSupportedVersionCode = 1;
  let channel: "production" | "beta" = "production";
  const notesLines: string[] = [];

  for (const line of lines) {
    const lower = line.toLowerCase();
    if (lower.startsWith("version:")) {
      versionName = line.slice("version:".length).trim();
    } else if (lower.startsWith("versioncode:") || lower.startsWith("code:")) {
      const raw = line.split(":")[1]?.trim() || "1";
      versionCode = Math.max(1, parseInt(raw, 10) || 1);
    } else if (lower.startsWith("name:")) {
      releaseName = line.slice("name:".length).trim();
    } else if (lower.startsWith("mandatory:")) {
      mandatoryUpdate = line.split(":")[1]?.trim().toLowerCase() === "true";
    } else if (lower.startsWith("mincode:")) {
      minimumSupportedVersionCode = Math.max(1, parseInt(line.split(":")[1]?.trim() || "1", 10) || 1);
    } else if (lower.startsWith("channel:")) {
      channel = line.split(":")[1]?.trim().toLowerCase() === "beta" ? "beta" : "production";
    } else if (line.length > 0) {
      notesLines.push(line);
    }
  }

  return {
    versionName,
    versionCode,
    releaseName,
    releaseNotes: notesLines.join("\n"),
    mandatoryUpdate,
    minimumSupportedVersionCode,
    channel,
  };
}

async function triggerRelayTelegramIngest(jobId: string, releaseId: string): Promise<void> {
  const relayBase = RELAY_PUBLIC_BASE_URL;
  const internalSecret = SECRET_RELAY_INTERNAL.value().trim();
  if (!relayBase || !internalSecret) {
    throw new Error("Relay service URL or internal secret not configured.");
  }
  const resp = await fetch(`${relayBase}/internal/ingest-telegram-apk`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "X-Relay-Internal-Secret": internalSecret,
    },
    body: JSON.stringify({ jobId, releaseId }),
  });
  if (!resp.ok) {
    const body = await resp.text();
    throw new Error(`Relay ingest error (${resp.status}): ${body}`);
  }
}

export const telegramWebhook = onRequest(
  { secrets: [SECRET_TELEGRAM_WEBHOOK, SECRET_RELAY_INTERNAL] },
  async (req, res) => {
    if (req.method !== "POST") {
      res.status(405).json({ error: "Method Not Allowed" });
      return;
    }

    const expectedSecret = SECRET_TELEGRAM_WEBHOOK.value().trim();
    const providedSecret = String(req.headers["x-telegram-bot-api-secret-token"] || "").trim();
    if (!expectedSecret || !providedSecret) {
      res.status(401).json({ error: "Missing webhook secret." });
      return;
    }
    const a = Buffer.from(expectedSecret, "utf8");
    const b = Buffer.from(providedSecret, "utf8");
    if (a.length !== b.length || !crypto.timingSafeEqual(a, b)) {
      res.status(403).json({ error: "Invalid Telegram webhook secret." });
      return;
    }

    const update = req.body as TelegramUpdatePayload;
    const msg = update?.message;
    const senderId = Number(msg?.from?.id || 0);

    // Strict sender verification: ignore or reject non-owner Telegram IDs
    if (!OWNER_TELEGRAM_ID || senderId !== OWNER_TELEGRAM_ID) {
      await writeAuditLog({
        actorUid: `telegram:${senderId}`,
        actorEmail: msg?.from?.username ? `@${msg.from.username}` : "unauthorized_telegram",
        action: "TELEGRAM_WEBHOOK_UNAUTHORIZED_SENDER",
        category: "security",
        targetId: String(update?.update_id || 0),
        summary: `Rejected APK webhook message from unauthorized Telegram user ${senderId}.`,
        severity: "warning",
      });
      res.status(200).json({ ok: true, ignored: true });
      return;
    }

    const doc = msg?.document;
    if (!doc) {
      res.status(200).json({ ok: true, message: "No document attached." });
      return;
    }

    const fileName = doc.file_name || "Telegrive.apk";
    const fileSize = Number(doc.file_size || 0);
    if (!fileName.toLowerCase().endsWith(".apk")) {
      res.status(200).json({ ok: true, rejected: "Not an .apk file." });
      return;
    }
    if (fileSize <= 0 || fileSize > MAX_APK_BYTES) {
      res.status(200).json({ ok: true, rejected: "APK exceeds 250 MB maximum size." });
      return;
    }

    const db = adminDb();
    const idempotencyKey = `tg_${update.update_id}_${doc.file_unique_id}`;
    const existing = await db
      .collection("releases")
      .where("idempotencyKey", "==", idempotencyKey)
      .limit(1)
      .get();
    if (!existing.empty) {
      res.status(200).json({ ok: true, duplicate: true, releaseId: existing.docs[0].id });
      return;
    }

    const meta = parseReleaseCaption(msg?.caption || "");
    const releaseRef = db.collection("releases").doc();
    const jobRef = db.collection("releaseJobs").doc();

    await db.runTransaction(async (tx) => {
      tx.set(releaseRef, {
        versionName: meta.versionName,
        versionCode: meta.versionCode,
        releaseName: meta.releaseName || `Telegrive v${meta.versionName}`,
        releaseNotes: meta.releaseNotes,
        channel: meta.channel,
        status: "validating",
        sourceType: "telegram_bot",
        apkFileName: fileName,
        apkSizeBytes: fileSize,
        apkSha256: "",
        packageName: APP_PACKAGE_NAME,
        mandatoryUpdate: meta.mandatoryUpdate,
        minimumSupportedVersionCode: meta.minimumSupportedVersionCode,
        enabled: false,
        telegramChannelId: TELEGRAM_UPDATE_CHANNEL_ID,
        telegramMessageId: msg!.message_id,
        telegramFileId: doc.file_id,
        telegramFileUniqueId: doc.file_unique_id,
        idempotencyKey,
        createdByUid: `telegram:${senderId}`,
        createdAt: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      });

      tx.set(jobRef, {
        releaseId: releaseRef.id,
        sourceType: "telegram_bot",
        status: "queued",
        attemptCount: 1,
        idempotencyKey: `${idempotencyKey}_job`,
        telegramMessageId: msg!.message_id,
        telegramFileId: doc.file_id,
        createdByUid: `telegram:${senderId}`,
        createdAt: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      });
    });

    await writeAuditLog({
      actorUid: `telegram:${senderId}`,
      actorEmail: msg?.from?.username ? `@${msg.from.username}` : `tg:${senderId}`,
      action: "TELEGRAM_APK_RECEIVED",
      category: "telegram",
      targetId: releaseRef.id,
      summary: `Accepted forwarded APK ${fileName} (${fileSize} bytes) from verified owner.`,
    });

    if (RELAY_PUBLIC_BASE_URL && SECRET_RELAY_INTERNAL.value().trim()) {
      try {
        await triggerRelayTelegramIngest(jobRef.id, releaseRef.id);
      } catch (err) {
        const errMsg = err instanceof Error ? err.message : String(err);
        await jobRef.update({ status: "failed", errorMessage: errMsg, updatedAt: FieldValue.serverTimestamp() });
        await releaseRef.update({
          status: "validation_failed",
          failureReason: errMsg,
          updatedAt: FieldValue.serverTimestamp(),
        });
      }
    }

    res.status(200).json({ ok: true, releaseId: releaseRef.id, jobId: jobRef.id });
  }
);

export const processTelegramApk = onCall(
  { secrets: [SECRET_RELAY_INTERNAL] },
  async (request) => {
    const { uid, email } = await requireOwnerCaller(request);
    const data = (request.data ?? {}) as { releaseId?: string; jobId?: string };
    const releaseId = (data.releaseId || "").trim();
    if (!releaseId) {
      throw new HttpsError("invalid-argument", "releaseId is required.");
    }

    const db = adminDb();
    let jobId = (data.jobId || "").trim();
    if (!jobId) {
      const jobRef = db.collection("releaseJobs").doc();
      jobId = jobRef.id;
      await jobRef.set({
        releaseId,
        sourceType: "telegram_bot",
        status: "queued",
        attemptCount: 1,
        idempotencyKey: `${releaseId}_${Date.now()}`,
        createdByUid: uid,
        createdAt: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      });
    }

    await triggerRelayTelegramIngest(jobId, releaseId);
    await writeAuditLog({
      actorUid: uid,
      actorEmail: email,
      action: "TELEGRAM_APK_REPROCESSED",
      category: "telegram",
      targetId: releaseId,
      summary: `Triggered Telegram APK ingestion job ${jobId}.`,
    });
    return { releaseId, jobId, triggered: true };
  }
);

export const processReleaseJob = onCall(
  { secrets: [SECRET_RELAY_INTERNAL] },
  async (request) => {
    const { uid, email } = await requireOwnerCaller(request);
    const data = (request.data ?? {}) as { jobId?: string };
    const jobId = (data.jobId || "").trim();
    if (!jobId) {
      throw new HttpsError("invalid-argument", "jobId is required.");
    }

    const db = adminDb();
    const jobRef = db.collection("releaseJobs").doc(jobId);
    const snap = await jobRef.get();
    if (!snap.exists) {
      throw new HttpsError("not-found", "Release job not found.");
    }
    const job = snap.data()!;
    const releaseId = String(job.releaseId);

    await jobRef.update({
      status: "queued",
      attemptCount: FieldValue.increment(1),
      errorMessage: FieldValue.delete(),
      updatedAt: FieldValue.serverTimestamp(),
    });

    if (job.sourceType === "telegram_bot") {
      await triggerRelayTelegramIngest(jobId, releaseId);
    } else {
      await dispatchRelayTransferJob(jobId, releaseId);
    }

    await writeAuditLog({
      actorUid: uid,
      actorEmail: email,
      action: "RELEASE_JOB_RETRIED",
      category: "telegram",
      targetId: jobId,
      summary: `Retried ${job.sourceType} job for release ${releaseId}.`,
    });

    return { jobId, releaseId, status: "queued" };
  }
);

export const checkTelegramConnection = onCall(
  { secrets: [SECRET_BOT_TOKEN] },
  async (request) => {
    const { uid, email } = await requireOwnerCaller(request);
    const token = SECRET_BOT_TOKEN.value().trim();
    if (!token) {
      return {
        connected: false,
        botUsername: "",
        localBotApiMode: !TELEGRAM_BOT_API_BASE_URL.includes("api.telegram.org"),
        botApiBaseUrl: TELEGRAM_BOT_API_BASE_URL,
        channelId: TELEGRAM_UPDATE_CHANNEL_ID,
        channelReachable: false,
        error: "BOT_TOKEN secret not configured.",
      };
    }

    let botUsername = "";
    let connected = false;
    let channelReachable = false;
    let channelTitle = "";
    let errorMsg = "";

    try {
      const meRes = await fetch(`${TELEGRAM_BOT_API_BASE_URL}/bot${token}/getMe`);
      const meJson = (await meRes.json()) as { ok: boolean; result?: { username?: string }; description?: string };
      if (meJson.ok) {
        connected = true;
        botUsername = meJson.result?.username || "";
      } else {
        errorMsg = meJson.description || "getMe failed";
      }

      if (connected && TELEGRAM_UPDATE_CHANNEL_ID) {
        const chatRes = await fetch(
          `${TELEGRAM_BOT_API_BASE_URL}/bot${token}/getChat?chat_id=${encodeURIComponent(TELEGRAM_UPDATE_CHANNEL_ID)}`
        );
        const chatJson = (await chatRes.json()) as {
          ok: boolean;
          result?: { title?: string };
          description?: string;
        };
        if (chatJson.ok) {
          channelReachable = true;
          channelTitle = chatJson.result?.title || TELEGRAM_UPDATE_CHANNEL_ID;
        } else {
          errorMsg = chatJson.description || "Channel check failed";
        }
      }
    } catch (err) {
      errorMsg = err instanceof Error ? err.message : String(err);
    }

    await writeAuditLog({
      actorUid: uid,
      actorEmail: email,
      action: "TELEGRAM_CONNECTION_CHECK",
      category: "telegram",
      targetId: TELEGRAM_UPDATE_CHANNEL_ID || "bot",
      summary: connected
        ? `Telegram Bot @${botUsername} connected (channel reachable=${channelReachable}).`
        : `Telegram check failed: ${errorMsg}`,
      severity: connected ? "info" : "warning",
    });

    return {
      connected,
      botUsername,
      localBotApiMode: !TELEGRAM_BOT_API_BASE_URL.includes("api.telegram.org"),
      botApiBaseUrl: TELEGRAM_BOT_API_BASE_URL,
      channelId: TELEGRAM_UPDATE_CHANNEL_ID,
      channelTitle,
      channelReachable,
      error: errorMsg || null,
    };
  }
);
