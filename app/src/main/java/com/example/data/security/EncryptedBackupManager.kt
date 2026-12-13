package com.example.data.security

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.example.data.local.ScanKarDatabase
import com.example.data.local.dao.DocumentDao
import com.example.data.local.dao.FolderDao
import com.example.data.local.entity.DocumentEntity
import com.example.data.local.entity.FolderEntity
import com.example.data.local.entity.PageEntity
import com.example.data.storage.FileStorageManager
import com.example.scanner.ImageProcessor
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.NoSuchAlgorithmException
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class BackupManifest(
    val formatVersion: Int = 1,
    val createdAt: Long,
    val folders: List<BackupFolder> = emptyList(),
    val documents: List<BackupDocument> = emptyList()
)

@Serializable
data class BackupFolder(
    val oldId: Long,
    val name: String,
    val presetKey: String? = null,
    val createdAt: Long
)

@Serializable
data class BackupDocument(
    val oldId: Long,
    val title: String,
    val oldFolderId: Long?,
    val createdAt: Long,
    val updatedAt: Long,
    val tagsCsv: String,
    val ocrLanguage: String = "auto",
    val docType: String,
    val isStarred: Boolean,
    val isLocked: Boolean,
    val tableJson: String?,
    val pages: List<BackupPage>
)

@Serializable
data class BackupPage(
    val pageOrder: Int,
    val archiveEntryPath: String,
    val rotationDegrees: Int = 0,
    val extractedText: String,
    val ocrBlocksJson: String,
    val imageWidth: Int,
    val imageHeight: Int
)

sealed interface BackupRestoreResult {
    data class Restored(val documentCount: Int, val folderCount: Int) : BackupRestoreResult
    data object WrongPasswordOrCorrupt : BackupRestoreResult
    data object Failed : BackupRestoreResult
}

/**
 * Offline password-protected `.scankaro` archive backup & restore manager.
 *
 * Binary format:
 *   [5 bytes magic "SKBK1"] [1 byte kdfId: 1=SHA256, 2=SHA1] [16 bytes salt] [12 bytes GCM IV] [AES-256-GCM ciphertext of ZIP]
 */
@Singleton
class EncryptedBackupManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: ScanKarDatabase,
    private val documentDao: DocumentDao,
    private val folderDao: FolderDao,
    private val fileStorageManager: FileStorageManager,
    private val imageProcessor: ImageProcessor
) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }

    suspend fun createEncryptedBackup(
        password: String,
        outputFile: File
    ): Boolean = withContext(Dispatchers.IO) {
        if (password.length < MIN_PASSWORD_LENGTH) return@withContext false
        try {
            val folders = folderDao.getAllFoldersSnapshot()
            val docs = documentDao.getAllDocumentsSnapshot()

            val zipBuffer = ByteArrayOutputStream()
            val backupDocs = mutableListOf<BackupDocument>()

            ZipOutputStream(zipBuffer).use { zip ->
                docs.forEach { d ->
                    val backupPages = mutableListOf<BackupPage>()
                    d.orderedPages.forEachIndexed { idx, page ->
                        val srcFile = File(page.imagePath)
                        if (srcFile.exists() && srcFile.length() > 0L) {
                            val entryName = "pages/doc_${d.document.id}_p${idx + 1}.jpg"
                            zip.putNextEntry(ZipEntry(entryName))
                            FileInputStream(srcFile).use { input -> input.copyTo(zip) }
                            zip.closeEntry()
                            backupPages.add(
                                BackupPage(
                                    pageOrder = idx,
                                    archiveEntryPath = entryName,
                                    rotationDegrees = page.rotationDegrees,
                                    extractedText = page.extractedText,
                                    ocrBlocksJson = page.ocrBlocksJson,
                                    imageWidth = page.imageWidth,
                                    imageHeight = page.imageHeight
                                )
                            )
                        }
                    }
                    if (backupPages.isNotEmpty()) {
                        backupDocs.add(
                            BackupDocument(
                                oldId = d.document.id,
                                title = d.document.title,
                                oldFolderId = d.document.folderId,
                                createdAt = d.document.createdAt,
                                updatedAt = d.document.updatedAt,
                                tagsCsv = d.document.tagsCsv,
                                ocrLanguage = d.document.ocrLanguage,
                                docType = d.document.docType,
                                isStarred = d.document.isStarred,
                                isLocked = d.document.isLocked,
                                tableJson = d.document.tableJson,
                                pages = backupPages
                            )
                        )
                    }
                }

                val manifest = BackupManifest(
                    createdAt = System.currentTimeMillis(),
                    folders = folders.map {
                        BackupFolder(
                            oldId = it.id,
                            name = it.name,
                            presetKey = it.presetKey,
                            createdAt = it.createdAt
                        )
                    },
                    documents = backupDocs
                )
                zip.putNextEntry(ZipEntry(MANIFEST_ENTRY))
                zip.write(json.encodeToString(manifest).toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }

            val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
            val iv = ByteArray(IV_BYTES).also { SecureRandom().nextBytes(it) }
            val (kdfId, key) = deriveAesKey(password, salt, requestedKdfId = null)

            val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            val encrypted = cipher.doFinal(zipBuffer.toByteArray())

            outputFile.parentFile?.mkdirs()
            val temp = File(outputFile.parentFile, "${outputFile.name}.${System.nanoTime()}.tmp")
            FileOutputStream(temp).use { out ->
                out.write(MAGIC_HEADER)
                out.write(kdfId.toInt())
                out.write(salt)
                out.write(iv)
                out.write(encrypted)
                out.flush()
            }
            ImageProcessor.replaceFileAtomically(temp, outputFile)
        } catch (_: Exception) {
            false
        }
    }

    suspend fun restoreEncryptedBackupFromUri(
        sourceUri: Uri,
        password: String
    ): BackupRestoreResult = withContext(Dispatchers.IO) {
        val tempArchive = File(fileStorageManager.exportsCacheDir(), "restore_${System.nanoTime()}.scankaro")
        return@withContext try {
            if (!fileStorageManager.copyUriToFile(sourceUri, tempArchive)) {
                BackupRestoreResult.Failed
            } else {
                restoreEncryptedBackup(tempArchive, password)
            }
        } finally {
            tempArchive.delete()
        }
    }

    suspend fun restoreEncryptedBackup(
        archiveFile: File,
        password: String
    ): BackupRestoreResult = withContext(Dispatchers.IO) {
        if (!archiveFile.exists() || password.isBlank()) return@withContext BackupRestoreResult.Failed
        val raw = try {
            archiveFile.readBytes()
        } catch (_: Exception) {
            return@withContext BackupRestoreResult.Failed
        }
        val headerLen = MAGIC_HEADER.size + 1 + SALT_BYTES + IV_BYTES
        if (raw.size <= headerLen) return@withContext BackupRestoreResult.WrongPasswordOrCorrupt
        for (i in MAGIC_HEADER.indices) {
            if (raw[i] != MAGIC_HEADER[i]) return@withContext BackupRestoreResult.WrongPasswordOrCorrupt
        }
        val kdfId = raw[MAGIC_HEADER.size]
        val saltStart = MAGIC_HEADER.size + 1
        val ivStart = saltStart + SALT_BYTES
        val cipherStart = ivStart + IV_BYTES
        val salt = raw.copyOfRange(saltStart, ivStart)
        val iv = raw.copyOfRange(ivStart, cipherStart)
        val cipherBytes = raw.copyOfRange(cipherStart, raw.size)

        val zipBytes = try {
            val (_, key) = deriveAesKey(password, salt, requestedKdfId = kdfId)
            val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.doFinal(cipherBytes)
        } catch (_: AEADBadTagException) {
            return@withContext BackupRestoreResult.WrongPasswordOrCorrupt
        } catch (_: Exception) {
            return@withContext BackupRestoreResult.WrongPasswordOrCorrupt
        }

        val entries = mutableMapOf<String, ByteArray>()
        try {
            ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val name = entry.name
                    // Zip-slip guard: reject absolute paths or traversal segments
                    if (!entry.isDirectory && !name.contains("..") && !name.startsWith("/")) {
                        entries[name] = zis.readBytes()
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        } catch (_: Exception) {
            return@withContext BackupRestoreResult.WrongPasswordOrCorrupt
        }

        val manifestBytes = entries[MANIFEST_ENTRY] ?: return@withContext BackupRestoreResult.WrongPasswordOrCorrupt
        val manifest = try {
            json.decodeFromString<BackupManifest>(manifestBytes.toString(Charsets.UTF_8))
        } catch (_: Exception) {
            return@withContext BackupRestoreResult.WrongPasswordOrCorrupt
        }

        return@withContext try {
            var restoredFolders = 0
            var restoredDocs = 0
            val folderIdMap = mutableMapOf<Long, Long>()

            // Restore folders (reuse existing by case-insensitive name)
            val existingFolders = folderDao.getAllFoldersSnapshot().associateBy { it.name.lowercase() }
            manifest.folders.forEach { bf ->
                val existing = existingFolders[bf.name.lowercase()]
                if (existing != null) {
                    folderIdMap[bf.oldId] = existing.id
                } else {
                    val newId = folderDao.insert(
                        FolderEntity(
                            name = bf.name,
                            presetKey = bf.presetKey,
                            createdAt = bf.createdAt
                        )
                    )
                    if (newId > 0L) {
                        folderIdMap[bf.oldId] = newId
                        restoredFolders++
                    }
                }
            }

            // Restore documents and write page images atomically into app-private storage
            manifest.documents.forEach { bd ->
                val docDir = fileStorageManager.createDocumentDirectory()
                val restoredPages = mutableListOf<PageEntity>()
                var docThumbPath: String? = null
                bd.pages.sortedBy { it.pageOrder }.forEachIndexed { idx, bp ->
                    val imgBytes = entries[bp.archiveEntryPath] ?: return@forEachIndexed
                    val pageFile = File(docDir, "page_${idx + 1}.jpg")
                    val tmpPage = File(docDir, "page_${idx + 1}.tmp")
                    tmpPage.writeBytes(imgBytes)
                    if (ImageProcessor.replaceFileAtomically(tmpPage, pageFile)) {
                        if (idx == 0) {
                            val thumbFile = File(docDir, "thumb_${System.currentTimeMillis()}.jpg")
                            if (imageProcessor.createDownsampledThumbnail(pageFile, thumbFile)) {
                                docThumbPath = thumbFile.absolutePath
                            }
                        }
                        val dims = imageProcessor.readImageDimensions(pageFile)
                        restoredPages.add(
                            PageEntity(
                                documentId = 0L,
                                pageOrder = idx,
                                imagePath = pageFile.absolutePath,
                                rotationDegrees = bp.rotationDegrees,
                                extractedText = bp.extractedText,
                                ocrBlocksJson = bp.ocrBlocksJson,
                                imageWidth = if (bp.imageWidth > 0) bp.imageWidth else dims.first,
                                imageHeight = if (bp.imageHeight > 0) bp.imageHeight else dims.second,
                                updatedAt = bd.updatedAt
                            )
                        )
                    }
                }
                if (restoredPages.isNotEmpty()) {
                    database.withTransaction {
                        val docId = documentDao.insertDocument(
                            DocumentEntity(
                                title = bd.title,
                                folderId = bd.oldFolderId?.let { folderIdMap[it] },
                                tagsCsv = bd.tagsCsv,
                                pageCount = restoredPages.size,
                                thumbnailPath = docThumbPath,
                                pdfPath = null,
                                pdfDirty = true,
                                ocrLanguage = bd.ocrLanguage,
                                docType = bd.docType,
                                isStarred = bd.isStarred,
                                isLocked = bd.isLocked,
                                tableJson = bd.tableJson,
                                createdAt = bd.createdAt,
                                updatedAt = bd.updatedAt
                            )
                        )
                        documentDao.insertPages(restoredPages.map { it.copy(documentId = docId) })
                        documentDao.refreshFtsIndex(docId)
                    }
                    restoredDocs++
                } else {
                    docDir.deleteRecursively()
                }
            }

            BackupRestoreResult.Restored(documentCount = restoredDocs, folderCount = restoredFolders)
        } catch (_: Exception) {
            BackupRestoreResult.Failed
        }
    }

    private fun deriveAesKey(
        password: String,
        salt: ByteArray,
        requestedKdfId: Byte?
    ): Pair<Byte, SecretKeySpec> {
        val algoPair: Pair<Byte, SecretKeyFactory> = when (requestedKdfId) {
            KDF_PBKDF2_SHA1 -> KDF_PBKDF2_SHA1 to SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1")
            KDF_PBKDF2_SHA256 -> KDF_PBKDF2_SHA256 to SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            else -> try {
                KDF_PBKDF2_SHA256 to SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            } catch (_: NoSuchAlgorithmException) {
                KDF_PBKDF2_SHA1 to SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1")
            }
        }
        val spec = PBEKeySpec(password.toCharArray(), salt, KDF_ITERATIONS, 256)
        return try {
            val bytes = algoPair.second.generateSecret(spec).encoded
            algoPair.first to SecretKeySpec(bytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    companion object {
        const val MIN_PASSWORD_LENGTH = 6
        const val BACKUP_EXTENSION = ".scankaro"
        private val MAGIC_HEADER = "SKBK1".toByteArray(Charsets.US_ASCII)
        private const val MANIFEST_ENTRY = "manifest.json"
        private const val SALT_BYTES = 16
        private const val IV_BYTES = 12
        private const val GCM_TAG_BITS = 128
        private const val KDF_ITERATIONS = 150_000
        private const val KDF_PBKDF2_SHA256: Byte = 1
        private const val KDF_PBKDF2_SHA1: Byte = 2
        private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
