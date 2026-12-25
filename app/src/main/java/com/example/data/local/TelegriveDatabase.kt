package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        CloudFolderEntity::class,
        CloudFileEntity::class,
        PendingOperationEntity::class,
        BackupAlbumEntity::class,
        BackupHistoryEntity::class,
        PricingTierEntity::class,
        ShareLinkEntity::class,
        PartManifestEntity::class,
        PartRecordEntity::class
    ],
    version = 5,
    exportSchema = false
)
abstract class TelegriveDatabase : RoomDatabase() {
    abstract fun folderDao(): CloudFolderDao
    abstract fun fileDao(): CloudFileDao
    abstract fun pendingOpDao(): PendingOperationDao
    abstract fun backupDao(): BackupDao
    abstract fun pricingDao(): PricingTierDao
    abstract fun shareLinkDao(): ShareLinkDao
    abstract fun partManifestDao(): PartManifestDao

    companion object {
        @Volatile
        private var INSTANCE: TelegriveDatabase? = null

        /**
         * Preserved forward migration scaffold for commercial upgrades without losing local indexes.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE cloud_files ADD COLUMN isHiddenFromPhotos INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE cloud_files ADD COLUMN originalName TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "UPDATE cloud_files SET originalName = name WHERE originalName = ''"
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE cloud_files ADD COLUMN capturedAtMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE cloud_files ADD COLUMN addedAtMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE cloud_files ADD COLUMN uploadedAtMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE cloud_files SET capturedAtMs = createdAtMs WHERE capturedAtMs = 0")
                db.execSQL("UPDATE cloud_files SET addedAtMs = createdAtMs WHERE addedAtMs = 0")
                db.execSQL("UPDATE cloud_files SET uploadedAtMs = modifiedAtMs WHERE uploadedAtMs = 0 AND syncState = 'SYNCED'")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `share_links` (
                        `id` TEXT NOT NULL,
                        `token` TEXT NOT NULL,
                        `fileId` TEXT NOT NULL,
                        `fileName` TEXT NOT NULL,
                        `sizeBytes` INTEGER NOT NULL,
                        `mimeType` TEXT NOT NULL,
                        `botUsername` TEXT NOT NULL,
                        `webShareBaseUrl` TEXT NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        `expiresAtMs` INTEGER,
                        `passwordHash` TEXT NOT NULL,
                        `passwordSalt` TEXT NOT NULL,
                        `maxDownloads` INTEGER NOT NULL,
                        `downloadCount` INTEGER NOT NULL,
                        `viewOnly` INTEGER NOT NULL,
                        `isRevoked` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_share_links_fileId` ON `share_links` (`fileId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_share_links_token` ON `share_links` (`token`)")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE cloud_files ADD COLUMN partManifestId TEXT")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `part_manifests` (
                        `id` TEXT NOT NULL,
                        `fileId` TEXT NOT NULL,
                        `originalName` TEXT NOT NULL,
                        `mimeType` TEXT NOT NULL,
                        `totalSizeBytes` INTEGER NOT NULL,
                        `wholeFileSha256` TEXT NOT NULL,
                        `partSizeBytes` INTEGER NOT NULL,
                        `partCount` INTEGER NOT NULL,
                        `manifestTelegramMessageId` INTEGER,
                        `status` TEXT NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_part_manifests_fileId` ON `part_manifests` (`fileId`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `part_records` (
                        `manifestId` TEXT NOT NULL,
                        `partIndex` INTEGER NOT NULL,
                        `partFileName` TEXT NOT NULL,
                        `sizeBytes` INTEGER NOT NULL,
                        `sha256` TEXT NOT NULL,
                        `telegramMessageId` INTEGER,
                        `telegramRemoteFileId` TEXT,
                        `localTempPath` TEXT,
                        `status` TEXT NOT NULL,
                        `retryCount` INTEGER NOT NULL,
                        `lastError` TEXT,
                        PRIMARY KEY(`manifestId`, `partIndex`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_part_records_manifestId` ON `part_records` (`manifestId`)")
            }
        }

        fun getInstance(context: Context): TelegriveDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    TelegriveDatabase::class.java,
                    "telegrive_local_index.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
