package com.example

import android.app.Application
import com.example.data.local.TelegriveDatabase
import com.example.data.preferences.TelegrivePreferences
import com.example.data.preview.MediaPreviewManager
import com.example.data.remote.BackendFunctionsClient
import com.example.data.remote.OwnerRepository
import com.example.data.repository.CloudStorageRepository
import com.example.data.repository.LicenseRepository
import com.example.data.repository.PricingRepository
import com.example.data.sync.PhotoBackupManager
import com.example.data.sync.SyncEngine
import com.example.data.sync.TelegriveSyncWorker
import com.example.data.telegram.TdLibTelegramGateway
import com.example.domain.telegram.TelegramGateway
import com.example.security.PrivateSpaceCrypto
import com.example.security.SecureVaultStorage
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class TelegriveApplication : Application() {

    lateinit var database: TelegriveDatabase
        private set
    lateinit var preferences: TelegrivePreferences
        private set
    lateinit var vaultStorage: SecureVaultStorage
        private set
    lateinit var privateSpaceCrypto: PrivateSpaceCrypto
        private set
    lateinit var telegramGateway: TelegramGateway
        private set
    lateinit var licenseRepository: LicenseRepository
        private set
    lateinit var pricingRepository: PricingRepository
        private set
    lateinit var cloudStorageRepository: CloudStorageRepository
        private set
    lateinit var mediaPreviewManager: MediaPreviewManager
        private set
    lateinit var syncEngine: SyncEngine
        private set
    lateinit var photoBackupManager: PhotoBackupManager
        private set

    var firebaseAuth: FirebaseAuth? = null
        private set
    var firestoreDb: FirebaseFirestore? = null
        private set
    lateinit var backendFunctionsClient: BackendFunctionsClient
        private set
    lateinit var ownerRepository: OwnerRepository
        private set
    lateinit var charlotteDirectManager: com.example.data.charlotte.CharlotteDirectManager
        private set
    lateinit var shareLinkManager: com.example.data.share.ShareLinkManager
        private set
    lateinit var partFileEngine: com.example.data.parts.PartFileEngine
        private set
    lateinit var deVantaAiClient: com.example.data.devanta.DeVantaAiClient
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var cachedBackendBaseUrl: String =
        BuildConfig.TELEGRIVE_BACKEND_BASE_URL.ifBlank {
            "https://asia-southeast1-gen-lang-client-0505668027.cloudfunctions.net"
        }

    override fun onCreate() {
        super.onCreate()
        database = TelegriveDatabase.getInstance(this)
        preferences = TelegrivePreferences(this)
        vaultStorage = SecureVaultStorage(this)
        privateSpaceCrypto = PrivateSpaceCrypto(this)
        telegramGateway = TdLibTelegramGateway(this)
        licenseRepository = LicenseRepository(vaultStorage)
        pricingRepository = PricingRepository(database.pricingDao())

        runCatching {
            val app = FirebaseApp.initializeApp(this) ?: FirebaseApp.getInstance()
            firebaseAuth = FirebaseAuth.getInstance(app)
            val databaseId = getString(R.string.firestore_database_id)
            firestoreDb = FirebaseFirestore.getInstance(app, databaseId)
        }.onFailure { err ->
            Log.w("TelegriveApplication", "Firebase initialization skipped or unavailable", err)
        }

        appScope.launch {
            runCatching { preferences.state.first().backendBaseUrl }
                .onSuccess { storedUrl ->
                    if (storedUrl.isNotBlank()) {
                        cachedBackendBaseUrl = storedUrl.trim().trimEnd('/')
                    }
                }
                .onFailure { err ->
                    Log.w("TelegriveApplication", "Failed to load cached backend URL", err)
                }
        }

        backendFunctionsClient = BackendFunctionsClient(
            auth = firebaseAuth,
            baseUrlProvider = { cachedBackendBaseUrl }
        )

        ownerRepository = OwnerRepository(
            context = this,
            firestoreProvider = { firestoreDb },
            authProvider = { firebaseAuth },
            backendClient = backendFunctionsClient
        )

        mediaPreviewManager = MediaPreviewManager(this)
        cloudStorageRepository = CloudStorageRepository(
            context = this,
            folderDao = database.folderDao(),
            fileDao = database.fileDao(),
            pendingOpDao = database.pendingOpDao(),
            backupDao = database.backupDao(),
            telegramGateway = telegramGateway,
            privateCrypto = privateSpaceCrypto,
            previewManager = mediaPreviewManager
        )
        syncEngine = SyncEngine(
            context = this,
            fileDao = database.fileDao(),
            pendingOpDao = database.pendingOpDao(),
            telegramGateway = telegramGateway,
            privateCrypto = privateSpaceCrypto
        )
        photoBackupManager = PhotoBackupManager(
            context = this,
            backupDao = database.backupDao(),
            storageRepo = cloudStorageRepository,
            privateCrypto = privateSpaceCrypto
        )

        charlotteDirectManager = com.example.data.charlotte.CharlotteDirectManager(vaultStorage)
        shareLinkManager = com.example.data.share.ShareLinkManager(database.shareLinkDao())
        partFileEngine = com.example.data.parts.PartFileEngine(database.partManifestDao())
        deVantaAiClient = com.example.data.devanta.DeVantaAiClient()

        appScope.launch {
            runCatching {
                cloudStorageRepository.repairLegacyUuidFileNames()
            }.onFailure { err ->
                Log.w("TelegriveApplication", "Legacy filename recovery skipped", err)
            }
            runCatching {
                cloudStorageRepository.recomputeCapturedDatesAndResort()
            }.onFailure { err ->
                Log.w("TelegriveApplication", "Capture-date re-sort skipped", err)
            }
            runCatching {
                val prefs = preferences.state.first()
                if (prefs.autoBackupEnabled) {
                    TelegriveSyncWorker.schedulePeriodic(
                        context = this@TelegriveApplication,
                        wifiOnly = prefs.wifiOnlyBackup,
                        chargingOnly = prefs.chargingOnlyBackup
                    )
                }
            }.onFailure { err ->
                Log.w("TelegriveApplication", "Failed to schedule periodic auto backup", err)
            }
        }
    }

    fun updateCachedBackendBaseUrl(url: String) {
        if (url.isNotBlank()) {
            cachedBackendBaseUrl = url.trim().trimEnd('/')
        }
    }
}
