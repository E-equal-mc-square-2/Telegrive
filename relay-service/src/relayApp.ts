import * as crypto from "node:crypto";
import * as fs from "node:fs";
import * as http from "node:http";
import * as path from "node:path";
import { Readable } from "node:stream";
import { pipeline } from "node:stream/promises";
import { initializeApp, getApps } from "firebase-admin/app";
import { FieldValue, getFirestore } from "firebase-admin/firestore";
import { getStorage } from "firebase-admin/storage";

export const MAX_APK_BYTES = 250 * 1024 * 1024; // 250 MB

export interface DownloadTicketClaims {
  tid: string;
  releaseId: string;
  telegramFileId: string;
  apkSizeBytes: number;
  sha256: string;
  exp: number;
}

export interface RelayConfig {
  port: number;
  cacheDir: string;
  maxCacheEntries: number;
  downloadTicketSecret: string;
  relayInternalSecret: string;
  botToken: string;
  telegramChannelId: string;
  localBotApiBaseUrl: string;
  firestoreDatabaseId: string;
}

export function verifyTicketToken(
  token: string,
  secret: string,
  expectedReleaseId: string,
  nowMs: number = Date.now()
): DownloadTicketClaims | null {
  if (!token || !secret) return null;
  const parts = token.split(".");
  if (parts.length !== 2) return null;
  const [encodedPayload, sig] = parts;
  const expectedSig = crypto.createHmac("sha256", secret).update(encodedPayload, "utf8").digest("base64url");
  const a = Buffer.from(sig, "utf8");
  const b = Buffer.from(expectedSig, "utf8");
  if (a.length !== b.length || !crypto.timingSafeEqual(a, b)) return null;

  try {
    const claims = JSON.parse(Buffer.from(encodedPayload, "base64url").toString("utf8")) as DownloadTicketClaims;
    if (claims.releaseId !== expectedReleaseId) return null;
    if (!claims.telegramFileId || claims.exp <= nowMs) return null;
    return claims;
  } catch {
    return null;
  }
}

export function parseHttpRange(
  rangeHeader: string | undefined,
  totalSize: number
): { start: number; end: number; isPartial: boolean } | "invalid" {
  if (!rangeHeader) {
    return { start: 0, end: Math.max(0, totalSize - 1), isPartial: false };
  }
  const match = /^bytes=(\d*)-(\d*)$/.exec(rangeHeader.trim());
  if (!match) return "invalid";
  const [, startStr, endStr] = match;
  let start = startStr ? parseInt(startStr, 10) : 0;
  let end = endStr ? parseInt(endStr, 10) : totalSize - 1;
  if (!startStr && endStr) {
    const suffixLen = parseInt(endStr, 10);
    start = Math.max(0, totalSize - suffixLen);
    end = totalSize - 1;
  }
  if (Number.isNaN(start) || Number.isNaN(end) || start > end || start >= totalSize || end >= totalSize) {
    return "invalid";
  }
  return { start, end, isPartial: true };
}

export async function verifyApkZipAndHash(
  filePath: string,
  expectedSha256?: string
): Promise<{ sizeBytes: number; sha256: string }> {
  const stat = await fs.promises.stat(filePath);
  if (stat.size <= 4 || stat.size > MAX_APK_BYTES) {
    throw new Error(`APK file size ${stat.size} out of valid bounds (1..${MAX_APK_BYTES}).`);
  }

  // Validate PK ZIP local file header magic bytes (50 4B 03 04)
  const fd = await fs.promises.open(filePath, "r");
  try {
    const header = Buffer.alloc(4);
    await fd.read(header, 0, 4, 0);
    if (header[0] !== 0x50 || header[1] !== 0x4b || header[2] !== 0x03 || header[3] !== 0x04) {
      throw new Error("Invalid APK archive: missing PK ZIP header.");
    }
  } finally {
    await fd.close();
  }

  const hash = crypto.createHash("sha256");
  await new Promise<void>((resolve, reject) => {
    const stream = fs.createReadStream(filePath, { highWaterMark: 256 * 1024 });
    stream.on("data", (chunk) => hash.update(chunk));
    stream.on("end", resolve);
    stream.on("error", reject);
  });
  const sha256 = hash.digest("hex").toLowerCase();
  if (expectedSha256 && expectedSha256.trim().length === 64 && sha256 !== expectedSha256.trim().toLowerCase()) {
    throw new Error(`APK SHA-256 mismatch (expected=${expectedSha256}, actual=${sha256}).`);
  }
  return { sizeBytes: stat.size, sha256 };
}

export async function pruneCacheDir(cacheDir: string, maxEntries: number): Promise<void> {
  const entries = await fs.promises.readdir(cacheDir, { withFileTypes: true });
  const files = await Promise.all(
    entries
      .filter((e) => e.isFile() && e.name.endsWith(".apk"))
      .map(async (e) => {
        const full = path.join(cacheDir, e.name);
        const st = await fs.promises.stat(full);
        return { full, mtimeMs: st.mtimeMs };
      })
  );
  if (files.length <= maxEntries) return;
  files.sort((a, b) => a.mtimeMs - b.mtimeMs);
  const toDelete = files.slice(0, files.length - maxEntries);
  await Promise.all(toDelete.map((f) => fs.promises.unlink(f.full).catch(() => undefined)));
}

async function fetchTelegramFileToDisk(
  config: RelayConfig,
  fileId: string,
  destinationPath: string
): Promise<void> {
  const infoRes = await fetch(
    `${config.localBotApiBaseUrl}/bot${config.botToken}/getFile?file_id=${encodeURIComponent(fileId)}`
  );
  const infoJson = (await infoRes.json()) as {
    ok: boolean;
    result?: { file_path?: string };
    description?: string;
  };
  if (!infoJson.ok || !infoJson.result?.file_path) {
    throw new Error(`Telegram getFile failed: ${infoJson.description || infoRes.status}`);
  }

  const tgPath = infoJson.result.file_path;
  // In Local Bot API Server mode, file_path is often an absolute local path inside shared volume; otherwise download via HTTP
  if (tgPath.startsWith("/") && fs.existsSync(tgPath)) {
    await pipeline(fs.createReadStream(tgPath), fs.createWriteStream(destinationPath));
    return;
  }

  const dlRes = await fetch(
    `${config.localBotApiBaseUrl}/file/bot${config.botToken}/${tgPath.replace(/^\/+/, "")}`
  );
  if (!dlRes.ok || !dlRes.body) {
    throw new Error(`Failed streaming APK from Local Bot API Server (HTTP ${dlRes.status}).`);
  }
  await pipeline(
    Readable.fromWeb(dlRes.body as unknown as import("node:stream/web").ReadableStream),
    fs.createWriteStream(destinationPath)
  );
}

async function uploadApkToTelegramWithRetry(
  config: RelayConfig,
  localApkPath: string,
  fileName: string,
  caption: string
): Promise<{ messageId: number; fileId: string; fileUniqueId: string }> {
  const maxAttempts = 3;
  let lastError: unknown;

  for (let attempt = 1; attempt <= maxAttempts; attempt++) {
    try {
      const form = new FormData();
      form.append("chat_id", config.telegramChannelId);
      form.append("caption", caption.slice(0, 1000));
      const blob = await fs.openAsBlob(localApkPath, {
        type: "application/vnd.android.package-archive",
      });
      form.append("document", blob, fileName);

      const res = await fetch(`${config.localBotApiBaseUrl}/bot${config.botToken}/sendDocument`, {
        method: "POST",
        body: form,
      });
      const json = (await res.json()) as {
        ok: boolean;
        parameters?: { retry_after?: number };
        result?: {
          message_id: number;
          document?: { file_id: string; file_unique_id: string };
        };
        description?: string;
      };

      if (json.ok && json.result?.document) {
        return {
          messageId: json.result.message_id,
          fileId: json.result.document.file_id,
          fileUniqueId: json.result.document.file_unique_id,
        };
      }

      if (json.parameters?.retry_after) {
        const waitMs = Math.min(30_000, json.parameters.retry_after * 1000);
        await new Promise((r) => setTimeout(r, waitMs));
      }
      lastError = new Error(json.description || `Telegram sendDocument HTTP ${res.status}`);
    } catch (err) {
      lastError = err;
      await new Promise((r) => setTimeout(r, attempt * 1500));
    }
  }
  throw lastError instanceof Error ? lastError : new Error(String(lastError));
}

function getRelayAdminDb(config: RelayConfig) {
  const app = getApps()[0] ?? initializeApp();
  return {
    db: getFirestore(app, config.firestoreDatabaseId),
    storage: getStorage(app),
  };
}

export function createRelayServer(config: RelayConfig): http.Server {
  fs.mkdirSync(config.cacheDir, { recursive: true });

  return http.createServer(async (req, res) => {
    try {
      const urlObj = new URL(req.url || "/", `http://${req.headers.host || "localhost"}`);

      if (req.method === "GET" && urlObj.pathname === "/health") {
        res.writeHead(200, { "Content-Type": "application/json" });
        res.end(JSON.stringify({ ok: true, service: "telegrive-apk-relay" }));
        return;
      }

      // Public ticket-gated APK download with HTTP Range resume support
      if (req.method === "GET" && urlObj.pathname.startsWith("/download/")) {
        const releaseId = decodeURIComponent(urlObj.pathname.slice("/download/".length)).replace(
          /[^a-zA-Z0-9_\-]/g,
          ""
        );
        const ticket = urlObj.searchParams.get("ticket") || "";
        const claims = verifyTicketToken(ticket, config.downloadTicketSecret, releaseId);
        if (!claims) {
          res.writeHead(403, { "Content-Type": "application/json" });
          res.end(JSON.stringify({ error: "Invalid or expired download ticket." }));
          return;
        }

        const cachedApk = path.join(config.cacheDir, `${releaseId}.apk`);
        if (!fs.existsSync(cachedApk)) {
          const tempPath = `${cachedApk}.tmp.${crypto.randomUUID()}`;
          await fetchTelegramFileToDisk(config, claims.telegramFileId, tempPath);
          await verifyApkZipAndHash(tempPath, claims.sha256);
          await fs.promises.rename(tempPath, cachedApk);
          await pruneCacheDir(config.cacheDir, config.maxCacheEntries);
        }

        const stat = await fs.promises.stat(cachedApk);
        const totalSize = stat.size;
        const parsedRange = parseHttpRange(req.headers.range, totalSize);
        if (parsedRange === "invalid") {
          res.writeHead(416, { "Content-Range": `bytes */${totalSize}` });
          res.end();
          return;
        }

        const { start, end, isPartial } = parsedRange;
        const contentLength = end - start + 1;
        res.writeHead(isPartial ? 206 : 200, {
          "Content-Type": "application/vnd.android.package-archive",
          "Accept-Ranges": "bytes",
          "Content-Length": String(contentLength),
          ...(isPartial ? { "Content-Range": `bytes ${start}-${end}/${totalSize}` } : {}),
          "Content-Disposition": `attachment; filename="Telegrive-${releaseId}.apk"`,
          "Cache-Control": "private, max-age=60",
        });

        await pipeline(fs.createReadStream(cachedApk, { start, end }), res);
        return;
      }

      // Internal Cloud Functions -> Relay transfer endpoints
      if (req.method === "POST" && urlObj.pathname.startsWith("/internal/")) {
        const provided = String(req.headers["x-relay-internal-secret"] || "");
        const a = Buffer.from(provided, "utf8");
        const b = Buffer.from(config.relayInternalSecret, "utf8");
        if (!config.relayInternalSecret || a.length !== b.length || !crypto.timingSafeEqual(a, b)) {
          res.writeHead(403, { "Content-Type": "application/json" });
          res.end(JSON.stringify({ error: "Forbidden" }));
          return;
        }

        const chunks: Buffer[] = [];
        for await (const ch of req) chunks.push(ch as Buffer);
        const body = JSON.parse(Buffer.concat(chunks).toString("utf8")) as {
          jobId: string;
          releaseId: string;
        };

        const { db, storage } = getRelayAdminDb(config);
        const releaseRef = db.collection("releases").doc(body.releaseId);
        const jobRef = db.collection("releaseJobs").doc(body.jobId);
        const releaseSnap = await releaseRef.get();
        if (!releaseSnap.exists) {
          res.writeHead(404, { "Content-Type": "application/json" });
          res.end(JSON.stringify({ error: "Release not found" }));
          return;
        }
        const rel = releaseSnap.data()!;
        const localTarget = path.join(config.cacheDir, `${body.releaseId}.apk`);
        const tempTarget = `${localTarget}.stage.${crypto.randomUUID()}`;

        if (urlObj.pathname === "/internal/transfer-staging-to-telegram") {
          await jobRef.update({ status: "downloading_staging", updatedAt: FieldValue.serverTimestamp() });
          const stagedFile = storage.bucket().file(String(rel.stagingStoragePath));
          await pipeline(stagedFile.createReadStream(), fs.createWriteStream(tempTarget));

          await jobRef.update({ status: "validating_apk", updatedAt: FieldValue.serverTimestamp() });
          const verified = await verifyApkZipAndHash(tempTarget, String(rel.apkSha256));

          await jobRef.update({ status: "uploading_telegram", updatedAt: FieldValue.serverTimestamp() });
          const tgResult = await uploadApkToTelegramWithRetry(
            config,
            tempTarget,
            String(rel.apkFileName),
            `Telegrive v${rel.versionName} (${rel.versionCode})\nSHA256: ${verified.sha256}`
          );

          await fs.promises.rename(tempTarget, localTarget);
          await pruneCacheDir(config.cacheDir, config.maxCacheEntries);
          await stagedFile.delete({ ignoreNotFound: true });

          await db.runTransaction(async (tx) => {
            tx.update(releaseRef, {
              status: "published",
              enabled: true,
              apkSizeBytes: verified.sizeBytes,
              apkSha256: verified.sha256,
              telegramChannelId: config.telegramChannelId,
              telegramMessageId: tgResult.messageId,
              telegramFileId: tgResult.fileId,
              telegramFileUniqueId: tgResult.fileUniqueId,
              stagingStoragePath: FieldValue.delete(),
              publishedAt: FieldValue.serverTimestamp(),
              updatedAt: FieldValue.serverTimestamp(),
            });
            tx.update(jobRef, {
              status: "completed",
              telegramMessageId: tgResult.messageId,
              telegramFileId: tgResult.fileId,
              updatedAt: FieldValue.serverTimestamp(),
            });
          });

          res.writeHead(200, { "Content-Type": "application/json" });
          res.end(JSON.stringify({ ok: true, releaseId: body.releaseId, ...tgResult }));
          return;
        }

        if (urlObj.pathname === "/internal/ingest-telegram-apk") {
          await jobRef.update({ status: "validating_apk", updatedAt: FieldValue.serverTimestamp() });
          await fetchTelegramFileToDisk(config, String(rel.telegramFileId), tempTarget);
          const verified = await verifyApkZipAndHash(tempTarget);
          await fs.promises.rename(tempTarget, localTarget);
          await pruneCacheDir(config.cacheDir, config.maxCacheEntries);

          await db.runTransaction(async (tx) => {
            tx.update(releaseRef, {
              status: "published",
              enabled: true,
              apkSizeBytes: verified.sizeBytes,
              apkSha256: verified.sha256,
              publishedAt: FieldValue.serverTimestamp(),
              updatedAt: FieldValue.serverTimestamp(),
            });
            tx.update(jobRef, {
              status: "completed",
              updatedAt: FieldValue.serverTimestamp(),
            });
          });

          res.writeHead(200, { "Content-Type": "application/json" });
          res.end(JSON.stringify({ ok: true, releaseId: body.releaseId, sha256: verified.sha256 }));
          return;
        }
      }

      res.writeHead(404, { "Content-Type": "application/json" });
      res.end(JSON.stringify({ error: "Not found" }));
    } catch (err) {
      console.error("Relay error:", err);
      if (!res.headersSent) {
        res.writeHead(500, { "Content-Type": "application/json" });
        res.end(JSON.stringify({ error: err instanceof Error ? err.message : "Internal relay error" }));
      }
    }
  });
}
