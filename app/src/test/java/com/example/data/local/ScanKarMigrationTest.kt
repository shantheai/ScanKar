package com.example.data.local

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * DATA-03: Verifies Room schema migrations 1 -> 2 -> 3 -> 4 -> 5 -> 6 using committed
 * schema JSON snapshots (app/schemas/com.example.data.local.ScanKarDatabase/1..6.json)
 * and AndroidX Room's MigrationTestHelper.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ScanKarMigrationTest {

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        ScanKarDatabase::class.java
    )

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
    fun `migrating from v1 through v6 via MigrationTestHelper preserves data backfills sourceUuid and enforces FTS4`() = runTest {
        // 1. Create v1 schema from committed 1.json and seed realistic legacy data
        helper.createDatabase(dbName, 1).use { db ->
            db.execSQL(
                "INSERT INTO folders (id, name, presetKey, createdAt) VALUES (1, 'Bills', 'bills', 1000)"
            )
            db.execSQL(
                """
                INSERT INTO documents (id, title, folderId, createdAt, updatedAt, tagsCsv, pageCount, pdfPath, pdfDirty, ocrLanguage, thumbnailPath)
                VALUES (10, 'Legacy Electricity Bill', 1, 1000, 2000, 'BESCOM', 1, NULL, 1, 'auto', NULL)
                """.trimIndent()
            )
            db.execSQL(
                """
                INSERT INTO pages (id, documentId, pageOrder, imagePath, rotationDegrees, extractedText, updatedAt)
                VALUES (100, 10, 0, '/tmp/legacy.jpg', 0, 'LegacyMeterNumber7731', 2000)
                """.trimIndent()
            )
            db.execSQL(
                "INSERT INTO document_fts(documentId, title, tags, ocrText) VALUES (10, 'Legacy Electricity Bill', 'BESCOM', 'LegacyMeterNumber7731')"
            )
        }

        // 2. Run and validate full migration chain 1 -> 6 against committed 6.json schema
        helper.runMigrationsAndValidate(
            dbName,
            6,
            true,
            ScanKarDatabase.MIGRATION_1_2,
            ScanKarDatabase.MIGRATION_2_3,
            ScanKarDatabase.MIGRATION_3_4,
            ScanKarDatabase.MIGRATION_4_5,
            ScanKarDatabase.MIGRATION_5_6
        ).close()

        // 3. Open via Room DAO layer and assert preserved fields, v6 backfills, and FTS4 semantics
        val migratedDb = Room.databaseBuilder(context, ScanKarDatabase::class.java, dbName)
            .addMigrations(
                ScanKarDatabase.MIGRATION_1_2,
                ScanKarDatabase.MIGRATION_2_3,
                ScanKarDatabase.MIGRATION_3_4,
                ScanKarDatabase.MIGRATION_4_5,
                ScanKarDatabase.MIGRATION_5_6
            )
            .addCallback(ScanKarDatabase.FTS_TRIGGER_CALLBACK)
            .allowMainThreadQueries()
            .build()

        try {
            val allDocs = migratedDb.documentDao().observeAllDocuments().first()
            assertEquals(1, allDocs.size)
            val doc = allDocs.first().document
            assertEquals("Legacy Electricity Bill", doc.title)
            assertFalse(doc.isLocked)
            assertFalse(doc.hasPageNumbers)
            assertEquals("legacy-10-1000", doc.sourceUuid)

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

    @Test
    fun `migrating step by step validates every schema snapshot 1 through 6`() {
        helper.createDatabase(dbName, 1).close()
        helper.runMigrationsAndValidate(dbName, 2, true, ScanKarDatabase.MIGRATION_1_2).close()
        helper.runMigrationsAndValidate(dbName, 3, true, ScanKarDatabase.MIGRATION_2_3).close()
        helper.runMigrationsAndValidate(dbName, 4, true, ScanKarDatabase.MIGRATION_3_4).close()
        helper.runMigrationsAndValidate(dbName, 5, true, ScanKarDatabase.MIGRATION_4_5).close()
        helper.runMigrationsAndValidate(dbName, 6, true, ScanKarDatabase.MIGRATION_5_6).close()
    }
}
