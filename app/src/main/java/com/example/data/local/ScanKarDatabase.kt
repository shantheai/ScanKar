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
    version = 6,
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
                DELETE FROM document_fts WHERE rowid = OLD.id;
            END
        """

        val FTS_TRIGGER_CALLBACK = object : Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                super.onCreate(db)
                db.execSQL(SQL_CREATE_FTS_DELETE_TRIGGER)
            }

            override fun onOpen(db: SupportSQLiteDatabase) {
                super.onOpen(db)
                db.execSQL("DROP TRIGGER IF EXISTS trg_documents_after_delete_fts")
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
                db.execSQL("DELETE FROM document_fts WHERE documentId NOT IN (SELECT id FROM documents)")
                db.execSQL(
                    """
                    CREATE TRIGGER IF NOT EXISTS trg_documents_after_delete_fts
                    AFTER DELETE ON documents
                    BEGIN
                        DELETE FROM document_fts WHERE documentId = OLD.id;
                    END
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TRIGGER IF EXISTS trg_documents_after_delete_fts")
                db.execSQL("DROP TABLE IF EXISTS document_fts")
                db.execSQL(
                    "CREATE VIRTUAL TABLE IF NOT EXISTS `document_fts` USING FTS4(`title` TEXT NOT NULL, `tags` TEXT NOT NULL, `ocrText` TEXT NOT NULL)"
                )
                db.execSQL(
                    """
                    INSERT INTO document_fts(rowid, title, tags, ocrText)
                    SELECT
                        d.id,
                        d.title,
                        CASE WHEN d.isLocked = 1 THEN '' ELSE d.tagsCsv END,
                        CASE WHEN d.isLocked = 1 THEN '' ELSE TRIM(
                            COALESCE(
                                (SELECT GROUP_CONCAT(p.extractedText, char(10)) FROM pages p WHERE p.documentId = d.id),
                                ''
                            ) || char(10) || COALESCE(d.tableJson, '')
                        ) END
                    FROM documents d
                    """.trimIndent()
                )
                db.execSQL(SQL_CREATE_FTS_DELETE_TRIGGER)
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE documents ADD COLUMN sourceUuid TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE documents ADD COLUMN hasPageNumbers INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE documents SET sourceUuid = 'legacy-' || id || '-' || createdAt WHERE sourceUuid = ''")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_documents_sourceUuid ON documents(sourceUuid)")
            }
        }
    }
}
