package com.example

import android.app.Application
import com.example.data.local.TelegriveDatabase
import com.example.data.preferences.TelegrivePreferences
import com.example.data.repository.CloudStorageRepository
import com.example.data.repository.LicenseRepository
import com.example.data.repository.PricingRepository
import com.example.data.sync.PhotoBackupManager
import com.example.data.sync.SyncEngine
import com.example.data.telegram.TdLibTelegramGateway
import com.example.domain.telegram.TelegramGateway
import com.example.security.PrivateSpaceCrypto
import com.example.security.SecureVaultStorage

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

    override fun onCreate() {
        super.onCreate()
        database = TelegriveDatabase.getInstance(this)
        preferences = TelegrivePreferences(this)
        vaultStorage = SecureVaultStorage(this)
        privateSpaceCrypto = PrivateSpaceCrypto(this)
        telegramGateway = TdLibTelegramGateway(this)
        licenseRepository = LicenseRepository(vaultStorage)
        pricingRepository = PricingRepository(database.pricingDao())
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
}
