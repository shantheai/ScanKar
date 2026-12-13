package com.example.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ScanKarMigrationTest {

    private lateinit var context: Context
    private lateinit var dbName: String

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        dbName = "scankar_migration_test_${System.nanoTime()}.db"
    }

    @After
    fun tearDown() {
        context.deleteDatabase(dbName)
    }

    @Test
    fun `migrating from v1 through v5 preserves documents and enforces FTS4 rowid schema`() = runTest {
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        // Seed an exact v1 SQLite database before MIGRATION_1_2..4_5 run
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { sqlite ->
            sqlite.version = 1
            sqlite.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `folders` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `name` TEXT NOT NULL,
                    `presetKey` TEXT,
                    `createdAt` INTEGER NOT NULL
                )
                """.trimIndent()
            )
            sqlite.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_folders_name` ON `folders` (`name`)")
            sqlite.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `documents` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `title` TEXT NOT NULL,
                    `folderId` INTEGER,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    `tagsCsv` TEXT NOT NULL,
                    `pageCount` INTEGER NOT NULL,
                    `pdfPath` TEXT,
                    `pdfDirty` INTEGER NOT NULL,
                    `ocrLanguage` TEXT NOT NULL,
                    `thumbnailPath` TEXT,
                    FOREIGN KEY(`folderId`) REFERENCES `folders`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                )
                """.trimIndent()
            )
            sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_documents_folderId` ON `documents` (`folderId`)")
            sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_documents_updatedAt` ON `documents` (`updatedAt`)")
            sqlite.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `pages` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `documentId` INTEGER NOT NULL,
                    `pageOrder` INTEGER NOT NULL,
                    `imagePath` TEXT NOT NULL,
                    `rotationDegrees` INTEGER NOT NULL,
                    `extractedText` TEXT NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    FOREIGN KEY(`documentId`) REFERENCES `documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_pages_documentId_pageOrder` ON `pages` (`documentId`, `pageOrder`)")
            sqlite.execSQL(
                "CREATE VIRTUAL TABLE IF NOT EXISTS `document_fts` USING FTS4(`documentId` INTEGER NOT NULL, `title` TEXT NOT NULL, `tags` TEXT NOT NULL, `ocrText` TEXT NOT NULL)"
            )

            sqlite.execSQL(
                "INSERT INTO folders (id, name, presetKey, createdAt) VALUES (1, 'Bills', 'bills', 1000)"
            )
            sqlite.execSQL(
                """
                INSERT INTO documents (id, title, folderId, createdAt, updatedAt, tagsCsv, pageCount, pdfPath, pdfDirty, ocrLanguage, thumbnailPath)
                VALUES (10, 'Legacy Electricity Bill', 1, 1000, 2000, 'BESCOM', 1, NULL, 1, 'auto', NULL)
                """.trimIndent()
            )
            sqlite.execSQL(
                """
                INSERT INTO pages (id, documentId, pageOrder, imagePath, rotationDegrees, extractedText, updatedAt)
                VALUES (100, 10, 0, '/tmp/legacy.jpg', 0, 'LegacyMeterNumber7731', 2000)
                """.trimIndent()
            )
            sqlite.execSQL(
                "INSERT INTO document_fts(documentId, title, tags, ocrText) VALUES (10, 'Legacy Electricity Bill', 'BESCOM', 'LegacyMeterNumber7731')"
            )
        }

        // Open with Room running full migration chain 1 -> 2 -> 3 -> 4 -> 5
        val migratedDb = Room.databaseBuilder(context, ScanKarDatabase::class.java, dbName)
            .addMigrations(
                ScanKarDatabase.MIGRATION_1_2,
                ScanKarDatabase.MIGRATION_2_3,
                ScanKarDatabase.MIGRATION_3_4,
                ScanKarDatabase.MIGRATION_4_5
            )
            .addCallback(ScanKarDatabase.FTS_TRIGGER_CALLBACK)
            .allowMainThreadQueries()
            .build()

        try {
            val allDocs = migratedDb.documentDao().observeAllDocuments().first()
            assertEquals(1, allDocs.size)
            assertEquals("Legacy Electricity Bill", allDocs.first().document.title)
            assertEquals(false, allDocs.first().document.isLocked)

            // Searchable by OCR text after FTS4 v5 rebuild
            val ftsHits = migratedDb.documentDao().searchDocumentsWithFts("LegacyMeterNumber7731*", null).first()
            assertEquals(listOf(10L), ftsHits.map { it.document.id })

            // Numeric documentId "10" must NOT match because documentId was removed from indexed FTS columns
            val idHits = migratedDb.documentDao().searchDocumentsWithFts("10*", null).first()
            assertTrue(idHits.isEmpty())
        } finally {
            migratedDb.close()
        }
    }
}
