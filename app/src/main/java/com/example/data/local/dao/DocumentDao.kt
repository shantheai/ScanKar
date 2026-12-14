package com.example.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.example.data.local.entity.DocumentEntity
import com.example.data.local.entity.DocumentFtsEntity
import com.example.data.local.entity.PageEntity
import com.example.data.local.model.DocumentWithDetails
import com.example.data.model.TableData
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json

private val SharedDaoJson = Json { ignoreUnknownKeys = true }

object FtsQuerySanitizer {
    /**
     * Converts a free-text user query into a safe FTS4 MATCH prefix expression by stripping
     * special FTS4 syntax operators (", *, -, :, ^, parentheses) and quoting each word token.
     * Returns null if no alphanumeric/Unicode word tokens remain.
     */
    fun buildFtsPrefixQuery(rawQuery: String): String? {
        val tokens = rawQuery
            .trim()
            .split(Regex("[\\s\\p{Punct}]+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .take(12)
        if (tokens.isEmpty()) return null
        return tokens.joinToString(separator = " ") { token ->
            val safe = token.replace("\"", "")
            "\"$safe\"*"
        }
    }

    /**
     * Escapes SQL LIKE wildcards (%, _, \) for use with `ESCAPE '\'`.
     */
    fun buildEscapedLikeQuery(rawQuery: String): String {
        val trimmed = rawQuery.trim()
        val escaped = trimmed
            .replace("\\", "\\\\")
            .replace("%", "\\%")
            .replace("_", "\\_")
        return "%$escaped%"
    }
}

@Dao
interface DocumentDao {

    @Transaction
    @Query("SELECT * FROM documents ORDER BY updatedAt DESC")
    fun observeAllDocuments(): Flow<List<DocumentWithDetails>>

    @Transaction
    @Query("SELECT * FROM documents ORDER BY updatedAt DESC LIMIT :limit")
    fun observeRecentDocuments(limit: Int): Flow<List<DocumentWithDetails>>

    @Transaction
    @Query(
        """
        SELECT * FROM documents
        WHERE (:folderId IS NULL OR folderId = :folderId)
          AND (:docType IS NULL OR docType = :docType)
          AND (:onlyStarred = 0 OR isStarred = 1)
          AND (:minUpdatedAt <= 0 OR updatedAt >= :minUpdatedAt)
        ORDER BY
          CASE WHEN :sortKey = 'NAME' THEN LOWER(title) END ASC,
          CASE WHEN :sortKey = 'PAGES' THEN pageCount END DESC,
          updatedAt DESC
        LIMIT :limit
        """
    )
    fun observeDocumentsWindow(
        folderId: Long?,
        docType: String?,
        onlyStarred: Int,
        minUpdatedAt: Long,
        sortKey: String,
        limit: Int
    ): Flow<List<DocumentWithDetails>>

    @Query(
        """
        SELECT COUNT(*) FROM documents
        WHERE (:folderId IS NULL OR folderId = :folderId)
          AND (:docType IS NULL OR docType = :docType)
          AND (:onlyStarred = 0 OR isStarred = 1)
          AND (:minUpdatedAt <= 0 OR updatedAt >= :minUpdatedAt)
        """
    )
    fun observeMatchingDocumentCount(
        folderId: Long?,
        docType: String?,
        onlyStarred: Int,
        minUpdatedAt: Long
    ): Flow<Int>

    @Transaction
    @Query("SELECT * FROM documents WHERE folderId = :folderId ORDER BY updatedAt DESC")
    fun observeDocumentsByFolder(folderId: Long): Flow<List<DocumentWithDetails>>

    @Transaction
    @Query("SELECT * FROM documents ORDER BY updatedAt DESC")
    suspend fun getAllDocumentsSnapshot(): List<DocumentWithDetails>

    @Query("SELECT COUNT(*) FROM documents")
    suspend fun getDocumentCount(): Int

    @Query("SELECT COUNT(*) FROM documents WHERE isLocked = 1")
    suspend fun getLockedDocumentCount(): Int

    @Query("SELECT * FROM documents WHERE sourceUuid = :sourceUuid LIMIT 1")
    suspend fun findBySourceUuid(sourceUuid: String): DocumentEntity?

    @Query("SELECT * FROM documents WHERE title = :title AND createdAt = :createdAt AND pageCount = :pageCount LIMIT 1")
    suspend fun findByLegacyFingerprint(title: String, createdAt: Long, pageCount: Int): DocumentEntity?

    @Transaction
    @Query(
        """
        SELECT * FROM documents
        WHERE id IN (
            SELECT rowid FROM document_fts WHERE document_fts MATCH :ftsQuery
        )
        AND (:folderId IS NULL OR folderId = :folderId)
        ORDER BY updatedAt DESC
        """
    )
    fun searchDocumentsWithFts(
        ftsQuery: String,
        folderId: Long?
    ): Flow<List<DocumentWithDetails>>

    @Transaction
    @Query(
        """
        SELECT * FROM documents
        WHERE id IN (
            SELECT rowid FROM document_fts
            WHERE title LIKE :likeQuery ESCAPE '\'
               OR tags LIKE :likeQuery ESCAPE '\'
               OR ocrText LIKE :likeQuery ESCAPE '\'
        )
        AND (:folderId IS NULL OR folderId = :folderId)
        ORDER BY updatedAt DESC
        """
    )
    fun searchDocumentsLikeOnly(
        likeQuery: String,
        folderId: Long?
    ): Flow<List<DocumentWithDetails>>

    @Transaction
    @Query("SELECT * FROM documents WHERE id = :documentId")
    fun observeDocumentById(documentId: Long): Flow<DocumentWithDetails?>

    @Transaction
    @Query("SELECT * FROM documents WHERE id = :documentId")
    suspend fun getDocumentWithDetails(documentId: Long): DocumentWithDetails?

    @Query("SELECT * FROM documents WHERE id = :documentId")
    suspend fun getDocumentById(documentId: Long): DocumentEntity?

    @Query("SELECT * FROM pages WHERE documentId = :documentId ORDER BY pageOrder ASC")
    suspend fun getPagesForDocument(documentId: Long): List<PageEntity>

    @Query("SELECT * FROM pages WHERE id = :pageId")
    suspend fun getPageById(pageId: Long): PageEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertDocument(document: DocumentEntity): Long

    @Update
    suspend fun updateDocument(document: DocumentEntity)

    @Query("UPDATE documents SET isStarred = :isStarred, updatedAt = :updatedAt WHERE id = :documentId")
    suspend fun setDocumentStarred(documentId: Long, isStarred: Boolean, updatedAt: Long)

    @Query("UPDATE documents SET isLocked = :isLocked, updatedAt = :updatedAt WHERE id = :documentId")
    suspend fun setDocumentLocked(documentId: Long, isLocked: Boolean, updatedAt: Long)

    @Query("UPDATE documents SET hasPageNumbers = :hasPageNumbers, updatedAt = :updatedAt WHERE id = :documentId")
    suspend fun setHasPageNumbers(documentId: Long, hasPageNumbers: Boolean, updatedAt: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPages(pages: List<PageEntity>): List<Long>

    @Update
    suspend fun updatePage(page: PageEntity)

    @Update
    suspend fun updatePages(pages: List<PageEntity>)

    @Query("DELETE FROM pages WHERE id = :pageId")
    suspend fun deletePageById(pageId: Long)

    @Query("DELETE FROM pages WHERE documentId = :documentId")
    suspend fun deletePagesForDocument(documentId: Long)

    @Query("DELETE FROM documents WHERE id = :documentId")
    suspend fun deleteDocumentById(documentId: Long)

    @Query("DELETE FROM documents WHERE id IN (:documentIds)")
    suspend fun deleteDocumentsByIds(documentIds: List<Long>)

    @Query("DELETE FROM documents")
    suspend fun deleteAllDocuments()

    @Query("UPDATE documents SET folderId = :folderId, updatedAt = :updatedAt WHERE id IN (:documentIds)")
    suspend fun moveDocumentsToFolder(
        documentIds: List<Long>,
        folderId: Long?,
        updatedAt: Long
    )

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFts(entry: DocumentFtsEntity)

    @Query("DELETE FROM document_fts WHERE rowid = :documentId")
    suspend fun deleteFtsForDocument(documentId: Long)

    @Query("DELETE FROM document_fts WHERE rowid IN (:documentIds)")
    suspend fun deleteFtsForDocuments(documentIds: List<Long>)

    @Query("DELETE FROM document_fts")
    suspend fun deleteAllFts()

    @Transaction
    suspend fun deleteDocumentAndFts(documentId: Long) {
        deleteFtsForDocument(documentId)
        deleteDocumentById(documentId)
    }

    @Transaction
    suspend fun deleteDocumentsAndFts(documentIds: List<Long>) {
        if (documentIds.isEmpty()) return
        deleteFtsForDocuments(documentIds)
        deleteDocumentsByIds(documentIds)
    }

    @Transaction
    suspend fun refreshFtsIndex(documentId: Long) {
        val doc = getDocumentById(documentId) ?: return
        // SEC-06: Locked documents remain searchable by title only; OCR & table text are excluded
        // from FTS so sensitive keywords inside locked documents cannot be probed without the PIN.
        val combinedText = if (doc.isLocked) {
            ""
        } else {
            val pages = getPagesForDocument(documentId)
            val pageText = pages.map { it.extractedText.trim() }
                .filter { it.isNotEmpty() }
                .joinToString(separator = "\n")
            val tableText = doc.tableJson?.let { raw ->
                try {
                    SharedDaoJson.decodeFromString<TableData>(raw).toPlainSearchText()
                } catch (_: Exception) {
                    ""
                }
            }.orEmpty()
            listOf(pageText, tableText)
                .filter { it.isNotBlank() }
                .joinToString(separator = "\n")
        }

        deleteFtsForDocument(documentId)
        insertFts(
            DocumentFtsEntity(
                documentId = documentId,
                title = doc.title,
                tags = if (doc.isLocked) "" else doc.tagsCsv,
                ocrText = combinedText
            )
        )
    }
}
