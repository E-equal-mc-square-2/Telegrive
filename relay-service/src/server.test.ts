import { test } from "node:test";
import * as assert from "node:assert/strict";
import * as crypto from "node:crypto";
import * as fs from "node:fs";
import * as os from "node:os";
import * as path from "node:path";
import { AddressInfo } from "node:net";
import { createRelayServer, verifyApkZipAndHash } from "./relayApp";

function createSignedTicket(payload: object, secret: string): string {
  const b64 = Buffer.from(JSON.stringify(payload), "utf8").toString("base64url");
  const sig = crypto.createHmac("sha256", secret).update(b64, "utf8").digest("base64url");
  return `${b64}.${sig}`;
}

test("Relay enforces ticket validity, releaseId binding, and streams HTTP Range 206 Partial Content", async () => {
  const tmpDir = await fs.promises.mkdtemp(path.join(os.tmpdir(), "telegrive-relay-test-"));
  const releaseId = "rel_test_101";
  const sampleApkPath = path.join(tmpDir, `${releaseId}.apk`);
  // PK ZIP magic + deterministic payload bytes
  const payload = Buffer.concat([Buffer.from([0x50, 0x4b, 0x03, 0x04]), Buffer.from("TELEGRIVE_APK_PAYLOAD_BYTES_0123456789")]);
  await fs.promises.writeFile(sampleApkPath, payload);

  const sha = crypto.createHash("sha256").update(payload).digest("hex");
  const secret = "test-hmac-secret";

  const server = createRelayServer({
    port: 0,
    cacheDir: tmpDir,
    maxCacheEntries: 5,
    downloadTicketSecret: secret,
    relayInternalSecret: "internal-secret",
    botToken: "",
    telegramChannelId: "",
    localBotApiBaseUrl: "http://127.0.0.1:8081",
    firestoreDatabaseId: "test-db",
  });

  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
  const { port } = server.address() as AddressInfo;
  const baseUrl = `http://127.0.0.1:${port}`;

  try {
    // 1. Tampered/missing ticket fails 403
    const badRes = await fetch(`${baseUrl}/download/${releaseId}?ticket=bad.token`);
    assert.equal(badRes.status, 403);

    // 2. Mismatched releaseId ticket fails 403
    const wrongRelTicket = createSignedTicket(
      {
        tid: "t1",
        releaseId: "other_release",
        telegramFileId: "tg1",
        apkSizeBytes: payload.length,
        sha256: sha,
        exp: Date.now() + 60_000,
      },
      secret
    );
    const mismatchRes = await fetch(`${baseUrl}/download/${releaseId}?ticket=${encodeURIComponent(wrongRelTicket)}`);
    assert.equal(mismatchRes.status, 403);

    // 3. Valid ticket streams full APK 200 OK
    const validTicket = createSignedTicket(
      {
        tid: "t2",
        releaseId,
        telegramFileId: "tg1",
        apkSizeBytes: payload.length,
        sha256: sha,
        exp: Date.now() + 60_000,
      },
      secret
    );
    const fullRes = await fetch(`${baseUrl}/download/${releaseId}?ticket=${encodeURIComponent(validTicket)}`);
    assert.equal(fullRes.status, 200);
    assert.equal(fullRes.headers.get("accept-ranges"), "bytes");
    const fullBytes = Buffer.from(await fullRes.arrayBuffer());
    assert.equal(Buffer.compare(fullBytes, payload), 0);

    // 4. Valid ticket + Range header streams 206 Partial Content
    const partialRes = await fetch(`${baseUrl}/download/${releaseId}?ticket=${encodeURIComponent(validTicket)}`, {
      headers: { Range: "bytes=4-12" },
    });
    assert.equal(partialRes.status, 206);
    assert.equal(partialRes.headers.get("content-range"), `bytes 4-12/${payload.length}`);
    const sliceBytes = Buffer.from(await partialRes.arrayBuffer());
    assert.equal(sliceBytes.toString("utf8"), "TELEGRIVE");

    // 5. APK verification helper validates PK magic + SHA-256
    const verified = await verifyApkZipAndHash(sampleApkPath, sha);
    assert.equal(verified.sizeBytes, payload.length);
  } finally {
    server.close();
    await fs.promises.rm(tmpDir, { recursive: true, force: true });
  }
});
