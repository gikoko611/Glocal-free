package com.gikoko.glocal.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [ConversationEntity::class, MessageEntity::class, ModelEntity::class, DownloadEntity::class, ModelProfileEntity::class],
    version = 2,
    exportSchema = false
)
abstract class GlocalDatabase : RoomDatabase() {
    abstract fun dao(): GlocalDao

    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE models ADD COLUMN architecture TEXT NOT NULL DEFAULT 'unknown'")
                db.execSQL("ALTER TABLE models ADD COLUMN quantization TEXT NOT NULL DEFAULT 'unknown'")
                db.execSQL("ALTER TABLE models ADD COLUMN contextLength INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE models ADD COLUMN ggufVersion INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE models ADD COLUMN tensorCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE models ADD COLUMN metadataCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE models ADD COLUMN sourceUrl TEXT")
                db.execSQL("ALTER TABLE models ADD COLUMN sha256 TEXT")
                db.execSQL("CREATE TABLE IF NOT EXISTS downloads (id TEXT NOT NULL, url TEXT NOT NULL, fileName TEXT NOT NULL, expectedSha256 TEXT, bytesDownloaded INTEGER NOT NULL, totalBytes INTEGER NOT NULL, status TEXT NOT NULL, error TEXT, localPath TEXT, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL, PRIMARY KEY(id))")
                db.execSQL("CREATE TABLE IF NOT EXISTS model_profiles (id TEXT NOT NULL, name TEXT NOT NULL, contextSize INTEGER NOT NULL, threads INTEGER NOT NULL, maxTokens INTEGER NOT NULL, temperature REAL NOT NULL, topK INTEGER NOT NULL, topP REAL NOT NULL, repeatPenalty REAL NOT NULL, PRIMARY KEY(id))")
            }
        }

        fun create(context: Context): GlocalDatabase = Room.databaseBuilder(context, GlocalDatabase::class.java, "glocal.db")
            .addMigrations(MIGRATION_1_2)
            .build()
    }
}
