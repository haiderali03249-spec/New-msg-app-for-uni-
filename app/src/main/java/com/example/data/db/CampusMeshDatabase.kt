package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        LocalIdentityEntity::class,
        ContactEntity::class,
        ConversationEntity::class,
        MessageEntity::class,
        AttachmentEntity::class,
        RelayPacketEntity::class,
        SeenPacketEntity::class,
        DeliveryReceiptEntity::class,
        BackupRecordEntity::class,
        OwnerUpdateLogEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class CampusMeshDatabase : RoomDatabase() {
    abstract fun localIdentityDao(): LocalIdentityDao
    abstract fun contactDao(): ContactDao
    abstract fun conversationDao(): ConversationDao
    abstract fun messageDao(): MessageDao
    abstract fun attachmentDao(): AttachmentDao
    abstract fun relayDao(): RelayDao
    abstract fun recordsDao(): RecordsDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE conversations ADD COLUMN wallpaperDimAlpha REAL NOT NULL DEFAULT 0.25"
                )
            }
        }

        fun create(context: Context): CampusMeshDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                CampusMeshDatabase::class.java,
                "campus_mesh.db"
            )
                .addMigrations(MIGRATION_1_2)
                .build()
        }
    }
}
