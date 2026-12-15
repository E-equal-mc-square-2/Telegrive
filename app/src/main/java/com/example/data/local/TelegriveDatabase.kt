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
        PricingTierEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class TelegriveDatabase : RoomDatabase() {
    abstract fun folderDao(): CloudFolderDao
    abstract fun fileDao(): CloudFileDao
    abstract fun pendingOpDao(): PendingOperationDao
    abstract fun backupDao(): BackupDao
    abstract fun pricingDao(): PricingTierDao

    companion object {
        @Volatile
        private var INSTANCE: TelegriveDatabase? = null

        /**
         * Preserved forward migration scaffold for commercial upgrades without losing local indexes.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Future schema additions go here while preserving local customer metadata.
            }
        }

        fun getInstance(context: Context): TelegriveDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    TelegriveDatabase::class.java,
                    "telegrive_local_index.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
