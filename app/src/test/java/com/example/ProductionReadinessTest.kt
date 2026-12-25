package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.OwnerPricingAiService
import com.example.data.local.CloudFileEntity
import com.example.data.local.PendingOperationEntity
import com.example.data.local.TelegriveDatabase
import com.example.data.remote.BackendFunctionsClient
import com.example.data.remote.SupabasePrices
import com.example.data.repository.CloudStorageRepository
import com.example.data.sync.SyncEngine
import com.example.domain.model.DefaultPricingCatalog
import com.example.domain.model.RemoteMetadataEnvelope
import com.example.domain.model.TelegriveConstants
import com.example.domain.telegram.RemoteChannelSnapshot
import com.example.domain.telegram.RemoteFileRecord
import com.example.security.PrivateSpaceCrypto
import com.example.util.SafeFilePaths
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ProductionReadinessTest {

    private lateinit var context: Context
    private lateinit var db: TelegriveDatabase
    private lateinit var crypto: PrivateSpaceCrypto
    private lateinit var fakeGateway: FakeTestTelegramGateway
    private lateinit var storageRepo: CloudStorageRepository
    private lateinit var syncEngine: SyncEngine
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, TelegriveDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        crypto = PrivateSpaceCrypto(context)
        fakeGateway = FakeTestTelegramGateway()
        storageRepo = CloudStorageRepository(
            context = context,
            folderDao = db.folderDao(),
            fileDao = db.fileDao(),
            pendingOpDao = db.pendingOpDao(),
            backupDao = db.backupDao(),
            telegramGateway = fakeGateway,
            privateCrypto = crypto
        )
        syncEngine = SyncEngine(
            context = context,
            fileDao = db.fileDao(),
            pendingOpDao = db.pendingOpDao(),
            telegramGateway = fakeGateway,
            privateCrypto = crypto
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun safeFilePaths_blocksTraversalAndInvalidCharacters() {
        val parent = File(context.filesDir, "safe_test_parent").apply { mkdirs() }
        val resolved = SafeFilePaths.resolveChildFile(parent, "../../etc/passwd\u0000:bad*name?.txt")
        assertTrue(resolved.canonicalPath.startsWith(parent.canonicalPath + File.separator))
        assertFalse(resolved.name.contains(".."))
        assertFalse(resolved.name.contains('/'))
        assertFalse(resolved.name.contains('\\'))
    }

    @Test
    fun pricingAi_discountSanityGuard_fixesAccidentalPriceIncrease() {
        val catalog = DefaultPricingCatalog.initialTiers.map {
            it.copy(promoDiscountPercent = 0, promoLabel = null)
        }
        val paidTier = catalog.first { it.id != "tier_free" && it.monthlyPriceMmk > 0L }
        val freeTier = catalog.first { it.id == "tier_free" }
        val inflatedPrice = (paidTier.monthlyPriceMmk * 1.25).toLong()

        val rawAiJson = """
            {
              "rationale": "Adjusted by 25%.",
              "tierAdjustments": [
                {
                  "tierId": "${paidTier.id}",
                  "monthlyPriceMmk": $inflatedPrice,
                  "promoDiscountPercent": 0,
                  "promoLabel": ""
                },
                {
                  "tierId": "${freeTier.id}",
                  "monthlyPriceMmk": 0,
                  "promoDiscountPercent": 0
                }
              ],
              "announcementTitle": "25% Off Sale",
              "announcementMessage": "Enjoy 25% off plans!",
              "announcementBadge": "25% OFF",
              "effectiveNote": "Now"
            }
        """.trimIndent()

        val service = OwnerPricingAiService()
        val proposal = service.parseProposalJson(
            rawJson = rawAiJson,
            currentTiers = catalog,
            ownerInstruction = "Give 25% off all paid plans"
        )

        val adjustedPaid = proposal.updatedTiers.first { it.id == paidTier.id }
        val adjustedFree = proposal.updatedTiers.first { it.id == freeTier.id }

        assertTrue(
            "Discount instruction must reduce price, was ${paidTier.effectiveMonthlyPriceMmk()} -> ${adjustedPaid.effectiveMonthlyPriceMmk()}",
            adjustedPaid.effectiveMonthlyPriceMmk() < paidTier.effectiveMonthlyPriceMmk()
        )
        assertEquals(25, adjustedPaid.promoDiscountPercent)
        assertEquals(paidTier.monthlyPriceMmk, adjustedPaid.monthlyPriceMmk)
        assertEquals(0L, adjustedFree.effectiveMonthlyPriceMmk())
    }

    @Test
    fun pricingAi_increaseInstruction_isNotForcedDownward() {
        assertFalse(OwnerPricingAiService.isDiscountInstruction("Increase prices by 20%"))
        assertTrue(OwnerPricingAiService.isDiscountInstruction("Give 25% off summer promo"))
        assertEquals(25, OwnerPricingAiService.extractRequestedDiscountPercent("Give 25% off summer promo"))
        assertNull(OwnerPricingAiService.extractRequestedDiscountPercent("Run a seasonal discount"))
    }

    @Test
    fun supabasePrices_planUpserts_matchesByNormalizedNameAndRealId() {
        val existing = listOf(
            SupabasePrices.PriceItem(id = 42L, name = "Pro Cloud 1 TB", price = 15000.0),
            SupabasePrices.PriceItem(id = 99L, name = "Cosmic Galaxy Plan", price = 120000.0)
        )
        val desired = listOf(
            "  pro cloud 1 tb  " to 11250.0,
            "Starter 100 GB" to 5000.0
        )

        val actions = SupabasePrices.planUpserts(existing, desired)
        assertEquals(2, actions.size)
        val first = actions[0] as SupabasePrices.UpsertAction.Update
        assertEquals(42L, first.id)
        assertEquals(11250.0, first.price, 0.001)
        val second = actions[1] as SupabasePrices.UpsertAction.Insert
        assertEquals("Starter 100 GB", second.name)
        assertEquals(5000.0, second.price, 0.001)
    }

    @Test
    fun supabasePrices_authHeadersAndEndpoint_followPublishableKeyRules() {
        assertEquals(
            "https://example.supabase.co/rest/v1/prices?select=id,product_name,price&order=id",
            SupabasePrices.buildFetchEndpoint("https://example.supabase.co/")
        )
        assertFalse(SupabasePrices.isJwtKey("sb_publishable_example_key"))
        assertTrue(SupabasePrices.isJwtKey("eyJhbGciOiJIUzI1NiJ9.payload.sig"))

        val pubHeaders = SupabasePrices.buildAuthHeaders("sb_publishable_example_key")
        assertEquals("sb_publishable_example_key", pubHeaders["apikey"])
        assertNull(pubHeaders["Authorization"])

        val jwtHeaders = SupabasePrices.buildAuthHeaders("eyJhbGciOiJIUzI1NiJ9.payload.sig")
        assertEquals("eyJhbGciOiJIUzI1NiJ9.payload.sig", jwtHeaders["apikey"])
        assertEquals("Bearer eyJhbGciOiJIUzI1NiJ9.payload.sig", jwtHeaders["Authorization"])
    }

    @Test
    fun backendFunctionsClient_rejectsMalformedUrlsCleanly() = runBlocking {
        val client = BackendFunctionsClient(auth = null, baseUrlProvider = { "not a valid url" })
        val callRes = client.callFunction("ping", buildJsonObject {}, requireAuth = false)
        assertTrue(callRes.isFailure)
        val postRes = client.postPublicJson("ping", buildJsonObject {})
        assertTrue(postRes.isFailure)
    }

    @Test
    fun clearLocalDownloadCache_preservesActivePendingUploadFiles() = runBlocking {
        val stagingDir = File(context.filesDir, "telegrive_staging").apply { mkdirs() }
        val downloadsDir = File(context.filesDir, "telegrive_downloads").apply { mkdirs() }
        val pendingFile = File(stagingDir, "pending_upload.bin").apply { writeText("keep-me") }
        val staleCacheFile = File(downloadsDir, "synced_cache.bin").apply { writeText("delete-me") }

        val now = System.currentTimeMillis()
        db.fileDao().upsert(
            CloudFileEntity(
                id = "fil_pending",
                folderId = TelegriveConstants.ROOT_FOLDER_ID,
                name = "pending_upload.bin",
                mimeType = "application/octet-stream",
                sizeBytes = pendingFile.length(),
                createdAtMs = now,
                modifiedAtMs = now,
                localCachedPath = pendingFile.absolutePath,
                isDownloadedOffline = true,
                syncState = "PENDING_UPLOAD"
            )
        )
        db.pendingOpDao().upsert(
            PendingOperationEntity(
                id = "op_pending",
                operationType = "UPLOAD",
                targetFileId = "fil_pending",
                displayName = "Upload pending_upload.bin",
                localPathOrUri = pendingFile.absolutePath,
                createdAtMs = now,
                updatedAtMs = now,
                status = "QUEUED"
            )
        )
        db.fileDao().upsert(
            CloudFileEntity(
                id = "fil_synced",
                folderId = TelegriveConstants.ROOT_FOLDER_ID,
                name = "synced_cache.bin",
                mimeType = "application/octet-stream",
                sizeBytes = staleCacheFile.length(),
                createdAtMs = now,
                modifiedAtMs = now,
                localCachedPath = staleCacheFile.absolutePath,
                isDownloadedOffline = true,
                syncState = "SYNCED"
            )
        )

        storageRepo.clearLocalDownloadCache()

        assertTrue("Pending staged upload file must not be deleted", pendingFile.exists())
        assertFalse("Synced cache file should be cleaned up", staleCacheFile.exists())
    }

    @Test
    fun reconcileRemoteSnapshot_preservesPendingLocalMetaEdits() = runBlocking {
        val now = System.currentTimeMillis()
        db.fileDao().upsert(
            CloudFileEntity(
                id = "fil_local_rename",
                folderId = TelegriveConstants.ROOT_FOLDER_ID,
                name = "New Local Name.pdf",
                mimeType = "application/pdf",
                sizeBytes = 1024L,
                createdAtMs = now - 5_000L,
                modifiedAtMs = now,
                telegramMessageId = 777L,
                telegramFileId = 77,
                syncState = "PENDING_META"
            )
        )

        fakeGateway.storedFiles.add(
            RemoteFileRecord(
                telegramMessageId = 777L,
                telegramFileId = 77,
                telegramRemoteFileId = "rem_77",
                fileName = "Old Remote Name.pdf",
                mimeType = "application/pdf",
                sizeBytes = 1024L,
                createdAtMs = now - 5_000L,
                captionEnvelope = RemoteMetadataEnvelope(
                    opId = "op_old",
                    entityType = "FILE",
                    timestampMs = now - 5_000L,
                    fileId = "fil_local_rename",
                    name = "Old Remote Name.pdf",
                    modifiedAtMs = now - 5_000L
                )
            )
        )

        storageRepo.reconcileRemoteSnapshot(channelId = -100123456L)

        val after = db.fileDao().getById("fil_local_rename")
        assertEquals("New Local Name.pdf", after?.name)
        assertEquals("PENDING_META", after?.syncState)
    }

    @Test
    fun copyFile_syncsWithoutOverwritingOriginalTelegramCaption() = runBlocking {
        val now = System.currentTimeMillis()
        db.fileDao().upsert(
            CloudFileEntity(
                id = "fil_orig",
                folderId = TelegriveConstants.ROOT_FOLDER_ID,
                name = "Contract.pdf",
                mimeType = "application/pdf",
                sizeBytes = 2048L,
                createdAtMs = now,
                modifiedAtMs = now,
                telegramMessageId = 555L,
                telegramFileId = 55,
                telegramRemoteFileId = "rem_55",
                syncState = "SYNCED"
            )
        )

        storageRepo.copyFile("fil_orig", TelegriveConstants.ROOT_FOLDER_ID)
        assertEquals(2, db.fileDao().countByTelegramMessageId(555L))

        val res = syncEngine.processQueue(
            channelId = -100999L,
            isPremiumUnlocked = true,
            wifiOnlyGlobal = false
        )
        assertTrue(res.isSuccess)
        assertTrue("Original message caption must not be overwritten by copy", fakeGateway.editedCaptionMessageIds.isEmpty())
        assertTrue("Copy metadata should be sent as a separate envelope", fakeGateway.storedEnvelopes.isNotEmpty())
    }
}
