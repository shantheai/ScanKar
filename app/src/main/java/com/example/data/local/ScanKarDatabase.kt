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
    version = 4,
    exportSchema = true
)
abstract class ScanKarDatabase : RoomDatabase() {
    abstract fun documentDao(): DocumentDao
    abstract fun folderDao(): FolderDao

    companion object {
        const val DATABASE_NAME = "scankaro_offline.db"

        private const val SQL_CREATE_FTS_DELETE_TRIGGER = """
            CREATE TRIGGER IF NOT EXISTS trg_documents_after_delete_fts
            AFTER DELETE ON documents
            BEGIN
                DELETE FROM document_fts WHERE documentId = OLD.id;
            END
        """

        val FTS_TRIGGER_CALLBACK = object : Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                super.onCreate(db)
                db.execSQL(SQL_CREATE_FTS_DELETE_TRIGGER)
            }

            override fun onOpen(db: SupportSQLiteDatabase) {
                super.onOpen(db)
                db.execSQL(SQL_CREATE_FTS_DELETE_TRIGGER)
            }
        }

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

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Clean any orphaned FTS entries whose parent document was already deleted
                db.execSQL("DELETE FROM document_fts WHERE documentId NOT IN (SELECT id FROM documents)")
                db.execSQL(SQL_CREATE_FTS_DELETE_TRIGGER)
            }
        }
    }
}
