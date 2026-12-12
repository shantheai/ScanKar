package com.example.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.local.dao.DocumentDao
import com.example.data.local.dao.FolderDao
import com.example.data.local.entity.DocumentEntity
import com.example.data.local.entity.DocumentFtsEntity
import com.example.data.local.entity.FolderEntity
import com.example.data.local.entity.PageEntity

@Database(
    entities = [
        FolderEntity::class,
        DocumentEntity::class,
        PageEntity::class,
        DocumentFtsEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class ScanKarDatabase : RoomDatabase() {
    abstract fun documentDao(): DocumentDao
    abstract fun folderDao(): FolderDao

    companion object {
        const val DATABASE_NAME = "scankaro_offline.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE documents ADD COLUMN docType TEXT NOT NULL DEFAULT 'document'")
                db.execSQL("ALTER TABLE documents ADD COLUMN isStarred INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE documents ADD COLUMN tableJson TEXT")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_documents_isStarred ON documents(isStarred)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_documents_docType ON documents(docType)")

                db.execSQL("ALTER TABLE pages ADD COLUMN ocrBlocksJson TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE pages ADD COLUMN imageWidth INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE pages ADD COLUMN imageHeight INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE documents ADD COLUMN isLocked INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_documents_isLocked ON documents(isLocked)")
            }
        }
    }
}
