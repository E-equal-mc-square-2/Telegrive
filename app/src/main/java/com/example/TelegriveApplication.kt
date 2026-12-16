package com.example

import android.app.Application
import com.example.data.local.TelegriveDatabase
import com.example.data.preferences.TelegrivePreferences
import com.example.data.remote.BackendFunctionsClient
import com.example.data.remote.OwnerRepository
import com.example.data.remote.initializeFirebaseAppCheckSafe
import com.example.data.repository.CloudStorageRepository
import com.example.data.repository.LicenseRepository
import com.example.data.repository.PricingRepository
import com.example.data.sync.PhotoBackupManager
import com.example.data.sync.SyncEngine
import com.example.data.telegram.TdLibTelegramGateway
import com.example.domain.telegram.TelegramGateway
import com.example.security.PrivateSpaceCrypto
import com.example.security.SecureVaultStorage
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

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
            initializeFirebaseAppCheckSafe(this)
            firebaseAuth = FirebaseAuth.getInstance(app)
            val databaseId = getString(R.string.firestore_database_id)
            firestoreDb = FirebaseFirestore.getInstance(app, databaseId)
        }

        cachedBackendBaseUrl = runCatching {
            runBlocking { preferences.state.first().backendBaseUrl }
        }.getOrDefault(cachedBackendBaseUrl)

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

        cloudStorageRepository = CloudStorageRepository(
            context = this,
            folderDao = database.folderDao(),
            fileDao = database.fileDao(),
            pendingOpDao = database.pendingOpDao(),
            backupDao = database.backupDao(),
            telegramGateway = telegramGateway,
            privateCrypto = privateSpaceCrypto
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
    }

    fun updateCachedBackendBaseUrl(url: String) {
        if (url.isNotBlank()) {
            cachedBackendBaseUrl = url.trim().trimEnd('/')
        }
    }
}
