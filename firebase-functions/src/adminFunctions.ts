import { FieldValue } from "firebase-admin/firestore";
import { onCall } from "firebase-functions/v2/https";
import {
  adminDb,
  MAX_STAGING_BYTES,
  RELAY_PUBLIC_BASE_URL,
  SECRET_BOT_TOKEN,
  SECRET_DOWNLOAD_TICKET,
  SECRET_ED25519_PRIVATE_KEY,
  SECRET_RELAY_INTERNAL,
  SECRET_TELEGRAM_WEBHOOK,
  TELEGRAM_BOT_API_BASE_URL,
  TELEGRAM_UPDATE_CHANNEL_ID,
} from "./config";
import { requireOwnerCaller, writeAuditLog } from "./audit";

export const getDashboardStats = onCall(async (request) => {
  await requireOwnerCaller(request);
  const db = adminDb();
  const nowMs = Date.now();
  const threeDaysMs = 3 * 24 * 60 * 60 * 1000;

  const [licensesSnap, customersSnap, releasesSnap, jobsSnap, cfgSnap] = await Promise.all([
    db.collection("licenses").limit(500).get(),
    db.collection("customers").limit(500).get(),
    db.collection("releases").orderBy("versionCode", "desc").limit(20).get(),
    db.collection("releaseJobs").orderBy("updatedAt", "desc").limit(50).get(),
    db.collection("appConfig").doc("current").get(),
  ]);

  let activeLicenses = 0;
  let unusedLicenses = 0;
  let expiringSoonLicenses = 0;
  let expiredLicenses = 0;
  let revokedLicenses = 0;
  let paidRevenueMmk = 0;

  for (const doc of licensesSnap.docs) {
    const d = doc.data();
    const exp = Number(d.expiresAtEpochMs || 0);
    if (d.status === "unused" || d.status === "generated") unusedLicenses++;
    else if (d.status === "revoked" || d.status === "locked") revokedLicenses++;
    else if (d.status === "expired" || (d.status === "active" && exp > 0 && exp <= nowMs)) {
      expiredLicenses++;
    } else if (d.status === "active") {
      activeLicenses++;
      if (exp > nowMs && exp - nowMs <= threeDaysMs) expiringSoonLicenses++;
    }
    if (d.paymentStatus === "paid") {
      paidRevenueMmk += Number(d.paymentAmountMmk || 0);
    }
  }

  let failedJobs = 0;
  let pendingJobs = 0;
  for (const doc of jobsSnap.docs) {
    const s = doc.data().status;
    if (s === "failed") failedJobs++;
    else if (s !== "completed") pendingJobs++;
  }

  const cfg = cfgSnap.data();
  return {
    activeLicenses,
    unusedLicenses,
    expiringSoonLicenses,
    expiredLicenses,
    revokedLicenses,
    totalCustomers: customersSnap.size,
    paidRevenueMmk,
    latestVersionName: cfg?.latestVersionName || releasesSnap.docs[0]?.data()?.versionName || "1.0.0",
    latestVersionCode: Number(cfg?.latestVersionCode || 0),
    updatesEnabled: Boolean(cfg?.updatesEnabled ?? false),
    failedTelegramJobs: failedJobs,
    pendingTelegramJobs: pendingJobs,
    totalReleases: releasesSnap.size,
  };
});

export const getSystemHealth = onCall(
  {
    secrets: [
      SECRET_BOT_TOKEN,
      SECRET_ED25519_PRIVATE_KEY,
      SECRET_DOWNLOAD_TICKET,
      SECRET_RELAY_INTERNAL,
      SECRET_TELEGRAM_WEBHOOK,
    ],
  },
  async (request) => {
    await requireOwnerCaller(request);
    const db = adminDb();
    const startMs = Date.now();
    await db.collection("appConfig").doc("current").get();
    const firestoreLatencyMs = Date.now() - startMs;

    let relayHealthy = false;
    let relayStatusText = "Not configured";
    if (RELAY_PUBLIC_BASE_URL) {
      try {
        const res = await fetch(`${RELAY_PUBLIC_BASE_URL}/health`);
        relayHealthy = res.ok;
        relayStatusText = res.ok ? "Healthy" : `HTTP ${res.status}`;
      } catch (err) {
        relayStatusText = err instanceof Error ? err.message : "Unreachable";
      }
    }

    return {
      firestoreLatencyMs,
      relayHealthy,
      relayStatusText,
      relayBaseUrl: RELAY_PUBLIC_BASE_URL,
      localBotApiUrl: TELEGRAM_BOT_API_BASE_URL,
      telegramChannelId: TELEGRAM_UPDATE_CHANNEL_ID,
      secretsConfigured: {
        botToken: SECRET_BOT_TOKEN.value().trim().length > 0,
        ed25519PrivateKey: SECRET_ED25519_PRIVATE_KEY.value().trim().length > 0,
        downloadTicketSecret: SECRET_DOWNLOAD_TICKET.value().trim().length > 0,
        relayInternalSecret: SECRET_RELAY_INTERNAL.value().trim().length > 0,
        telegramWebhookSecret: SECRET_TELEGRAM_WEBHOOK.value().trim().length > 0,
      },
    };
  }
);

export const getAuditLogs = onCall(async (request) => {
  await requireOwnerCaller(request);
  const data = (request.data ?? {}) as { category?: string; limit?: number };
  const limit = Math.max(1, Math.min(200, Number(data.limit || 60)));
  const db = adminDb();

  let q = db.collection("auditLogs").orderBy("createdAt", "desc").limit(limit);
  if (
    data.category &&
    ["auth", "release", "license", "customer", "telegram", "security", "system"].includes(data.category)
  ) {
    q = db
      .collection("auditLogs")
      .where("category", "==", data.category)
      .orderBy("createdAt", "desc")
      .limit(limit);
  }
  const snap = await q.get();
  return {
    logs: snap.docs.map((d) => ({ id: d.id, ...d.data() })),
  };
});

export const updateAppConfig = onCall(async (request) => {
  const { uid, email } = await requireOwnerCaller(request);
  const data = (request.data ?? {}) as {
    updatesEnabled?: boolean;
    mandatoryUpdate?: boolean;
    minimumSupportedVersionCode?: number;
    relayBaseUrl?: string;
    telegramChannelId?: string;
    telegramBotUsername?: string;
    ticketTtlSeconds?: number;
  };

  const db = adminDb();
  const cfgRef = db.collection("appConfig").doc("current");
  const snap = await cfgRef.get();
  const current = snap.data() || {};

  const next = {
    latestReleaseId: current.latestReleaseId || "",
    latestVersionName: current.latestVersionName || "1.0.0",
    latestVersionCode: Number(current.latestVersionCode || 0),
    minimumSupportedVersionCode: Math.max(
      1,
      Number(data.minimumSupportedVersionCode ?? current.minimumSupportedVersionCode ?? 1)
    ),
    mandatoryUpdate: Boolean(data.mandatoryUpdate ?? current.mandatoryUpdate ?? false),
    updatesEnabled: Boolean(data.updatesEnabled ?? current.updatesEnabled ?? true),
    relayBaseUrl: String(data.relayBaseUrl ?? current.relayBaseUrl ?? RELAY_PUBLIC_BASE_URL).slice(0, 500),
    telegramChannelId: String(
      data.telegramChannelId ?? current.telegramChannelId ?? TELEGRAM_UPDATE_CHANNEL_ID
    ).slice(0, 64),
    telegramBotUsername: String(
      data.telegramBotUsername ?? current.telegramBotUsername ?? "Telegrive_Update_Bot"
    ).slice(0, 64),
    stagingMaxBytes: MAX_STAGING_BYTES,
    ticketTtlSeconds: Math.max(30, Math.min(900, Number(data.ticketTtlSeconds ?? current.ticketTtlSeconds ?? 180))),
    updatedByUid: uid,
    updatedAt: FieldValue.serverTimestamp(),
  };

  await cfgRef.set(next, { merge: true });
  await writeAuditLog({
    actorUid: uid,
    actorEmail: email,
    action: "APP_CONFIG_UPDATED",
    category: "system",
    targetId: "current",
    summary: `Updated appConfig (updatesEnabled=${next.updatesEnabled}, minCode=${next.minimumSupportedVersionCode}, mandatory=${next.mandatoryUpdate}).`,
  });
  return { updated: true };
});
