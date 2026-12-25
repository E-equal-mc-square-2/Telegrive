const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const DATABASE_ID = "ai-studio-android-telegriv-84be94b5-0669-49bd-b713-c70cf1db2e26";
const OWNER_UID = "owner_kyaw_001";
const ALICE_UID = "customer_alice_123";
const BOB_UID = "customer_bob_456";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

function ownerDb() {
  return testEnv
    .authenticatedContext(OWNER_UID, {
      email: "kyawzayarwinafoolishman@gmail.com",
      email_verified: true,
      owner: true,
    })
    .firestore(DATABASE_ID);
}

async function seedOwnerAdminDoc() {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore(DATABASE_ID);
    const now = new Date(Date.now() - 5000);
    await db.collection("admins").doc(OWNER_UID).set({
      uid: OWNER_UID,
      email: "kyawzayarwinafoolishman@gmail.com",
      role: "owner",
      active: true,
      createdAt: now,
    });
  });
}

test("Unauthenticated client cannot read or write any collection", async () => {
  const db = testEnv.unauthenticatedContext().firestore(DATABASE_ID);
  await assertFails(db.collection("appConfig").doc("current").get());
  await assertFails(db.collection("releases").get());
  await assertFails(db.collection("licenses").get());
  await assertFails(db.collection("customers").doc(ALICE_UID).get());
  await assertFails(db.collection("auditLogs").get());
  await assertFails(
    db.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      email: "alice@example.com",
      displayName: "Alice",
      role: "user",
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Authenticated user profile creation works and blocks role self-escalation and shadow fields", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, { email_verified: true }).firestore(DATABASE_ID);
  const now = new Date(Date.now() - 5000);

  // Valid create
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      email: "alice@example.com",
      displayName: "Alice",
      role: "user",
      installationId: "inst-abc-123",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Partial update of allowed fields succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Alice M.",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Escalating own role to owner fails
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      role: "owner",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Ghost field / shadow update fails
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: BOB_UID,
      email: "bob@example.com",
      displayName: "Bob",
      role: "owner",
      isVerified: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Cross-user read fails
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore(DATABASE_ID);
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
});

test("Non-owner customer cannot read releases, licenses, releaseJobs, auditLogs, or other customers", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore(DATABASE_ID);
    const now = new Date(Date.now() - 10000);
    await db.collection("customers").doc(ALICE_UID).set({
      userId: ALICE_UID,
      telegramUserId: 123456,
      telegramUsername: "alice_tg",
      displayName: "Alice",
      email: "alice@example.com",
      activePlanName: "Vanta Pulse (50 GB)",
      licenseStatus: "active",
      paymentStatus: "paid",
      totalPaidMmk: 3500,
      notes: "",
      createdAt: now,
      updatedAt: now,
    });
    await db.collection("customers").doc(BOB_UID).set({
      userId: BOB_UID,
      telegramUserId: 654321,
      telegramUsername: "bob_tg",
      displayName: "Bob",
      email: "bob@example.com",
      activePlanName: "Kiddo",
      licenseStatus: "unlicensed",
      paymentStatus: "pending",
      totalPaidMmk: 0,
      notes: "",
      createdAt: now,
      updatedAt: now,
    });
    await db.collection("licenses").doc("lic_001").set({
      keyHash: "a".repeat(64),
      keyPrefix: "TG-PREM-AAAA-BBBB",
      planId: "tier_50gb",
      planName: "Vanta Pulse (50 GB)",
      planType: "MONTHLY",
      quotaBytes: 53687091200,
      durationDays: 30,
      fixedExpiresAtEpochMs: 0,
      status: "unused",
      boundTelegramUserId: 0,
      paymentStatus: "pending",
      paymentAmountMmk: 3500,
      note: "",
      createdByUid: OWNER_UID,
      createdAt: now,
      expiresAtEpochMs: 0,
      updatedAt: now,
    });
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID, { email_verified: true }).firestore(DATABASE_ID);
  // Customer can read own customer doc
  await assertSucceeds(aliceDb.collection("customers").doc(ALICE_UID).get());
  // Cannot read another customer or list collection
  await assertFails(aliceDb.collection("customers").doc(BOB_UID).get());
  await assertFails(aliceDb.collection("customers").get());
  // Cannot write customers or read licenses/releases/auditLogs/releaseJobs
  await assertFails(aliceDb.collection("customers").doc(ALICE_UID).update({ paymentStatus: "paid" }));
  await assertFails(aliceDb.collection("licenses").doc("lic_001").get());
  await assertFails(aliceDb.collection("licenses").get());
  await assertFails(aliceDb.collection("releases").get());
  await assertFails(aliceDb.collection("releaseJobs").get());
  await assertFails(aliceDb.collection("auditLogs").get());
  await assertFails(aliceDb.collection("downloadTickets").doc("t1").get());
});

test("Verified email spoofing without admin record or custom claim is rejected", async () => {
  const spoofDb = testEnv
    .authenticatedContext("attacker_uid", {
      email: "kyawzayarwinafoolishman@gmail.com",
      email_verified: false,
      owner: true,
    })
    .firestore(DATABASE_ID);
  await assertFails(spoofDb.collection("releases").get());
  await assertFails(spoofDb.collection("licenses").get());
});

test("Owner with admin doc & custom claims can read operational collections and create valid release drafts", async () => {
  await seedOwnerAdminDoc();
  const db = ownerDb();
  const now = new Date(Date.now() - 5000);

  await assertSucceeds(db.collection("admins").doc(OWNER_UID).get());
  await assertSucceeds(db.collection("releases").get());
  await assertSucceeds(db.collection("licenses").get());
  await assertSucceeds(db.collection("customers").get());
  await assertSucceeds(db.collection("releaseJobs").get());
  await assertSucceeds(db.collection("auditLogs").get());

  // Valid release create matching Kotlin model
  await assertSucceeds(
    db.collection("releases").doc("rel_2_0_0").set({
      versionName: "2.0.0",
      versionCode: 20000,
      releaseName: "Telegrive v2.0.0",
      releaseNotes: "Owner Control Center release",
      channel: "production",
      status: "draft",
      sourceType: "android_app",
      apkFileName: "Telegrive-v2.0.0.apk",
      apkSizeBytes: 52428800,
      apkSha256: "b".repeat(64),
      packageName: "com.kiloodrive.mm.app",
      mandatoryUpdate: false,
      minimumSupportedVersionCode: 1,
      enabled: false,
      idempotencyKey: "idem_rel_20000",
      createdByUid: OWNER_UID,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Oversized > 250 MB release rejected
  await assertFails(
    db.collection("releases").doc("rel_too_big").set({
      versionName: "2.0.1",
      versionCode: 20001,
      releaseName: "Too Big",
      releaseNotes: "",
      channel: "production",
      status: "draft",
      sourceType: "android_app",
      apkFileName: "huge.apk",
      apkSizeBytes: 300 * 1024 * 1024,
      apkSha256: "",
      packageName: "com.kiloodrive.mm.app",
      mandatoryUpdate: false,
      minimumSupportedVersionCode: 1,
      enabled: false,
      idempotencyKey: "idem_huge",
      createdByUid: OWNER_UID,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Wrong package name rejected
  await assertFails(
    db.collection("releases").doc("rel_bad_pkg").set({
      versionName: "2.0.2",
      versionCode: 20002,
      releaseName: "Wrong Package",
      releaseNotes: "",
      channel: "production",
      status: "draft",
      sourceType: "android_app",
      apkFileName: "bad.apk",
      apkSizeBytes: 1024,
      apkSha256: "",
      packageName: "com.evil.spoof",
      mandatoryUpdate: false,
      minimumSupportedVersionCode: 1,
      enabled: false,
      idempotencyKey: "idem_bad_pkg",
      createdByUid: OWNER_UID,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Future timestamp rejected
  await assertFails(
    db.collection("appConfig").doc("current").set({
      latestReleaseId: "rel_2_0_0",
      latestVersionName: "2.0.0",
      latestVersionCode: 20000,
      minimumSupportedVersionCode: 1,
      mandatoryUpdate: false,
      updatesEnabled: true,
      relayBaseUrl: "https://relay.telegrive.example",
      telegramChannelId: "-1001234567890",
      telegramBotUsername: "Telegrive_Update_Bot",
      stagingMaxBytes: 314572800,
      ticketTtlSeconds: 180,
      updatedByUid: OWNER_UID,
      updatedAt: new Date(Date.now() + 60000),
    })
  );
});

test("PricingCatalog allows Owner publish, signed-in customer get, and blocks unauthenticated, list, or tampered writes", async () => {
  await seedOwnerAdminDoc();
  const dbOwner = ownerDb();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, { email_verified: true }).firestore(DATABASE_ID);
  const anonDb = testEnv.unauthenticatedContext().firestore(DATABASE_ID);
  const now = new Date(Date.now() - 3000);

  const validCatalog = {
    catalogVersion: 1,
    tiers: [
      {
        id: "tier_500tb",
        label: "Cosmic Galaxy Plan (500 TB)",
        quotaBytes: 549755813888000,
        monthlyPriceMmk: 800000,
        yearlyDiscountPercent: 25,
        promoLabel: "Cosmic Flagship",
        promoDiscountPercent: 30,
        enabled: true,
      },
    ],
    announcementId: "ann_cosmic_500tb",
    announcementTitle: "Cosmic Galaxy 500 TB Plan & Price Drop",
    announcementMessage: "Our huge 500 TB plan is now live at an affordable MMK rate!",
    announcementBadge: "500 TB Launch",
    effectiveNote: "Effective immediately.",
    changedSummary: "500 TB: 560,000 MMK/mo",
    aiGenerated: true,
    publishedAtEpochMs: Date.now(),
    updatedByUid: OWNER_UID,
    updatedAt: now,
  };

  // Unauthenticated cannot read or write
  await assertFails(anonDb.collection("pricingCatalog").doc("current").get());
  await assertFails(anonDb.collection("pricingCatalog").doc("current").set(validCatalog));

  // Non-owner cannot create/update pricingCatalog
  await assertFails(
    aliceDb.collection("pricingCatalog").doc("current").set({
      ...validCatalog,
      updatedByUid: ALICE_UID,
    })
  );

  // Owner can publish valid catalog
  await assertSucceeds(dbOwner.collection("pricingCatalog").doc("current").set(validCatalog));

  // Signed-in customer can get pricingCatalog/current, but cannot list all docs
  await assertSucceeds(aliceDb.collection("pricingCatalog").doc("current").get());
  await assertFails(aliceDb.collection("pricingCatalog").get());

  // Tampered owner write with wrong updatedByUid, empty tiers, or ghost field fails
  await assertFails(
    dbOwner.collection("pricingCatalog").doc("current").set({
      ...validCatalog,
      updatedByUid: ALICE_UID,
    })
  );
  await assertFails(
    dbOwner.collection("pricingCatalog").doc("current").set({
      ...validCatalog,
      tiers: [],
    })
  );
  await assertFails(
    dbOwner.collection("pricingCatalog").doc("current").set({
      ...validCatalog,
      isEnabled: true,
    })
  );
});
