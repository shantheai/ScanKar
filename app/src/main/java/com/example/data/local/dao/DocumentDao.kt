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

@Dao
interface DocumentDao {

    @Transaction
    @Query("SELECT * FROM documents ORDER BY updatedAt DESC")
    fun observeAllDocuments(): Flow<List<DocumentWithDetails>>

    @Transaction
    @Query("SELECT * FROM documents WHERE folderId = :folderId ORDER BY updatedAt DESC")
    fun observeDocumentsByFolder(folderId: Long): Flow<List<DocumentWithDetails>>

    @Transaction
    @Query("SELECT * FROM documents ORDER BY updatedAt DESC")
    suspend fun getAllDocumentsSnapshot(): List<DocumentWithDetails>

    @Query("SELECT COUNT(*) FROM documents")
    suspend fun getDocumentCount(): Int

    @Transaction
    @Query(
        """
        SELECT * FROM documents
        WHERE id IN (
            SELECT documentId FROM document_fts WHERE document_fts MATCH :ftsQuery
            UNION
            SELECT documentId FROM document_fts
            WHERE title LIKE :likeQuery OR tags LIKE :likeQuery OR ocrText LIKE :likeQuery
        )
        AND (:folderId IS NULL OR folderId = :folderId)
        ORDER BY updatedAt DESC
        """
    )
    fun searchDocumentsWithFts(
        ftsQuery: String,
        likeQuery: String,
        folderId: Long?
    ): Flow<List<DocumentWithDetails>>

    @Transaction
    @Query(
        """
        SELECT * FROM documents
        WHERE id IN (
            SELECT documentId FROM document_fts
            WHERE title LIKE :likeQuery OR tags LIKE :likeQuery OR ocrText LIKE :likeQuery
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

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDocument(document: DocumentEntity): Long

    @Update
    suspend fun updateDocument(document: DocumentEntity)

    @Query("UPDATE documents SET isStarred = :isStarred, updatedAt = :updatedAt WHERE id = :documentId")
    suspend fun setDocumentStarred(documentId: Long, isStarred: Boolean, updatedAt: Long)

    @Query("UPDATE documents SET isLocked = :isLocked, updatedAt = :updatedAt WHERE id = :documentId")
    suspend fun setDocumentLocked(documentId: Long, isLocked: Boolean, updatedAt: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPages(pages: List<PageEntity>): List<Long>

    @Update
    suspend fun updatePage(page: PageEntity)

    @Update
    suspend fun updatePages(pages: List<PageEntity>)

    @Query("DELETE FROM pages WHERE id = :pageId")
    suspend fun deletePageById(pageId: Long)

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

    @Query("DELETE FROM document_fts WHERE documentId = :documentId")
    suspend fun deleteFtsForDocument(documentId: Long)

    @Query("DELETE FROM document_fts WHERE documentId IN (:documentIds)")
    suspend fun deleteFtsForDocuments(documentIds: List<Long>)

    @Query("DELETE FROM document_fts")
    suspend fun deleteAllFts()

    @Transaction
    suspend fun refreshFtsIndex(documentId: Long) {
        val doc = getDocumentById(documentId) ?: return
        val pages = getPagesForDocument(documentId)
        val pageText = pages.map { it.extractedText.trim() }
            .filter { it.isNotEmpty() }
            .joinToString(separator = "\n")
        val tableText = doc.tableJson?.let { raw ->
            try {
                Json { ignoreUnknownKeys = true }.decodeFromString<TableData>(raw).toPlainSearchText()
            } catch (_: Exception) {
                ""
            }
        }.orEmpty()

        val combinedText = listOf(pageText, tableText)
            .filter { it.isNotBlank() }
            .joinToString(separator = "\n")

        deleteFtsForDocument(documentId)
        insertFts(
            DocumentFtsEntity(
                documentId = documentId,
                title = doc.title,
                tags = doc.tagsCsv,
                ocrText = combinedText
            )
        )
    }
}
