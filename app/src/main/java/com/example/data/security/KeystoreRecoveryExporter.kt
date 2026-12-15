package com.example.data.security

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.example.data.local.dao.DocumentDao
import com.example.scanner.SmartNameGenerator
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

sealed interface RecoveryExportResult {
    data class Exported(val documentCount: Int, val pageFileCount: Int) : RecoveryExportResult
    data object Empty : RecoveryExportResult
    data object Failed : RecoveryExportResult
}

@Serializable
data class RecoveryManifest(
    val exportedAt: Long,
    val documentCount: Int,
    val documents: List<RecoveryDocumentEntry>
)

@Serializable
data class RecoveryDocumentEntry(
    val documentId: Long,
    val title: String,
    val folderName: String?,
    val tagsCsv: String,
    val docType: String,
    val isLocked: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
    val pages: List<RecoveryPageEntry>
)

@Serializable
data class RecoveryPageEntry(
    val pageOrder: Int,
    val fileName: String,
    val extractedText: String
)

/**
 * SEC-01: Exports all stored ScanKaro documents and page files to a user-chosen SAF directory
 * (or local directory in tests) when Android Keystore decryption fails, ensuring users never
 * face permanent data loss before resetting their corrupted App Lock state.
 */
@Singleton
class KeystoreRecoveryExporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val documentDao: DocumentDao
) {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    suspend fun exportToTreeUri(treeUri: Uri): RecoveryExportResult = withContext(Dispatchers.IO) {
        try {
            val docs = documentDao.getAllDocumentsSnapshot()
            if (docs.isEmpty()) return@withContext RecoveryExportResult.Empty

            val resolver = context.contentResolver
            val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ENGLISH).format(Date())
            val recoveryFolderUri = DocumentsContract.createDocument(
                resolver,
                parentDocUri,
                DocumentsContract.Document.MIME_TYPE_DIR,
                "ScanKaro_Recovery_$stamp"
            ) ?: return@withContext RecoveryExportResult.Failed

            var exportedPages = 0
            val manifestDocs = mutableListOf<RecoveryDocumentEntry>()

            for (item in docs) {
                val safeTitle = SmartNameGenerator.sanitizeFileName(item.document.title).take(40)
                val pageEntries = mutableListOf<RecoveryPageEntry>()
                item.orderedPages.forEachIndexed { idx, page ->
                    val srcFile = File(page.imagePath)
                    if (srcFile.exists() && srcFile.length() > 0L) {
                        val fileName = "${safeTitle}_doc${item.document.id}_p${idx + 1}.jpg"
                        val docFileUri = DocumentsContract.createDocument(
                            resolver,
                            recoveryFolderUri,
                            "image/jpeg",
                            fileName
                        )
                        if (docFileUri != null) {
                            resolver.openOutputStream(docFileUri)?.use { out ->
                                FileInputStream(srcFile).use { input ->
                                    input.copyTo(out, BUFFER_BYTES)
                                }
                            }
                            exportedPages++
                            pageEntries.add(
                                RecoveryPageEntry(
                                    pageOrder = idx,
                                    fileName = fileName,
                                    extractedText = page.extractedText
                                )
                            )
                        }
                    }
                }
                manifestDocs.add(
                    RecoveryDocumentEntry(
                        documentId = item.document.id,
                        title = item.document.title,
                        folderName = item.folder?.name,
                        tagsCsv = item.document.tagsCsv,
                        docType = item.document.docType,
                        isLocked = item.document.isLocked,
                        createdAt = item.document.createdAt,
                        updatedAt = item.document.updatedAt,
                        pages = pageEntries
                    )
                )
            }

            val manifest = RecoveryManifest(
                exportedAt = System.currentTimeMillis(),
                documentCount = manifestDocs.size,
                documents = manifestDocs
            )
            val manifestUri = DocumentsContract.createDocument(
                resolver,
                recoveryFolderUri,
                "application/json",
                MANIFEST_FILE_NAME
            )
            if (manifestUri != null) {
                resolver.openOutputStream(manifestUri)?.use { out ->
                    out.write(json.encodeToString(manifest).toByteArray(Charsets.UTF_8))
                }
            }

            RecoveryExportResult.Exported(
                documentCount = manifestDocs.size,
                pageFileCount = exportedPages
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            RecoveryExportResult.Failed
        }
    }

    /**
     * Directory-backed export path used for direct local verification and unit tests.
     */
    suspend fun exportToDirectory(targetDir: File): RecoveryExportResult = withContext(Dispatchers.IO) {
        try {
            val docs = documentDao.getAllDocumentsSnapshot()
            if (docs.isEmpty()) return@withContext RecoveryExportResult.Empty
            if (!targetDir.exists() && !targetDir.mkdirs()) {
                return@withContext RecoveryExportResult.Failed
            }

            var exportedPages = 0
            val manifestDocs = mutableListOf<RecoveryDocumentEntry>()
            for (item in docs) {
                val safeTitle = SmartNameGenerator.sanitizeFileName(item.document.title).take(40)
                val pageEntries = mutableListOf<RecoveryPageEntry>()
                item.orderedPages.forEachIndexed { idx, page ->
                    val srcFile = File(page.imagePath)
                    if (srcFile.exists() && srcFile.length() > 0L) {
                        val fileName = "${safeTitle}_doc${item.document.id}_p${idx + 1}.jpg"
                        val destFile = File(targetDir, fileName)
                        FileInputStream(srcFile).use { input ->
                            FileOutputStream(destFile).use { out ->
                                input.copyTo(out, BUFFER_BYTES)
                            }
                        }
                        exportedPages++
                        pageEntries.add(
                            RecoveryPageEntry(
                                pageOrder = idx,
                                fileName = fileName,
                                extractedText = page.extractedText
                            )
                        )
                    }
                }
                manifestDocs.add(
                    RecoveryDocumentEntry(
                        documentId = item.document.id,
                        title = item.document.title,
                        folderName = item.folder?.name,
                        tagsCsv = item.document.tagsCsv,
                        docType = item.document.docType,
                        isLocked = item.document.isLocked,
                        createdAt = item.document.createdAt,
                        updatedAt = item.document.updatedAt,
                        pages = pageEntries
                    )
                )
            }

            val manifest = RecoveryManifest(
                exportedAt = System.currentTimeMillis(),
                documentCount = manifestDocs.size,
                documents = manifestDocs
            )
            File(targetDir, MANIFEST_FILE_NAME).writeText(
                json.encodeToString(manifest),
                Charsets.UTF_8
            )

            RecoveryExportResult.Exported(
                documentCount = manifestDocs.size,
                pageFileCount = exportedPages
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            RecoveryExportResult.Failed
        }
    }

    companion object {
        const val MANIFEST_FILE_NAME = "scankaro_recovery_manifest.json"
        private const val BUFFER_BYTES = 16 * 1024
    }
}
