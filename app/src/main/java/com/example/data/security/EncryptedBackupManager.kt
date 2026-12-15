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
import com.example.data.storage.StorageMutationLock
import com.example.scanner.ImageProcessor
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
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
    val formatVersion: Int = 2,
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
    val sourceDocumentUuid: String = "",
    val title: String,
    val oldFolderId: Long?,
    val createdAt: Long,
    val updatedAt: Long,
    val tagsCsv: String,
    val ocrLanguage: String = "auto",
    val docType: String,
    val isStarred: Boolean,
    val isLocked: Boolean,
    val hasPageNumbers: Boolean = false,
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

enum class BackupDuplicatePolicy {
    SKIP,
    REPLACE,
    KEEP_BOTH
}

data class BackupInspectionSummary(
    val totalDocuments: Int,
    val duplicateCount: Int,
    val duplicateTitles: List<String> = emptyList(),
    val lockedDocumentCount: Int = 0
)

sealed interface BackupInspectOutcome {
    data class Inspected(val summary: BackupInspectionSummary) : BackupInspectOutcome
    data object WrongPasswordOrCorrupt : BackupInspectOutcome
    data object Failed : BackupInspectOutcome
}

sealed interface BackupRestoreResult {
    data class Restored(
        val documentCount: Int,
        val folderCount: Int,
        val replacedCount: Int = 0,
        val skippedCount: Int = 0
    ) : BackupRestoreResult
    data object WrongPasswordOrCorrupt : BackupRestoreResult
    data object Failed : BackupRestoreResult
}

/**
 * Offline password-protected `.scankaro` archive backup & restore manager.
 *
 * Streaming V2 binary format (`SKBK2`):
 *   Header (42 bytes, bound as GCM AAD to every chunk):
 *     [5 bytes magic "SKBK2"]
 *     [1 byte kdfId: 1=PBKDF2-SHA256, 2=PBKDF2-SHA1]
 *     [4 bytes big-endian PBKDF2 iterations]
 *     [4 bytes big-endian plaintext chunk size]
 *     [16 bytes salt]
 *     [12 bytes base GCM IV]
 *   Body (sequence of chunks until final chunk flag = 1):
 *     [1 byte isFinal: 0 or 1]
 *     [4 bytes big-endian ciphertext length including 16-byte GCM tag]
 *     [ciphertext bytes]
 *   Each chunk uses deterministic nonce = baseIv XOR (chunkIndex || isFinal) and
 *   AAD = headerBytes || chunkIndex (4B) || isFinal (1B).
 *
 * Legacy V1 (`SKBK1`) archives remain readable during restore with strict kdfId and ZIP-bomb checks.
 */
@Singleton
class EncryptedBackupManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: ScanKarDatabase,
    private val documentDao: DocumentDao,
    private val folderDao: FolderDao,
    private val fileStorageManager: FileStorageManager,
    private val imageProcessor: ImageProcessor,
    private val storageMutationLock: StorageMutationLock = StorageMutationLock()
) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }

    suspend fun createEncryptedBackup(
        password: String,
        outputFile: File
    ): Boolean = withContext(Dispatchers.IO) {
        if (password.length < MIN_PASSWORD_LENGTH) return@withContext false
        outputFile.parentFile?.mkdirs()
        val scratchBase = fileStorageManager.exportsCacheDir()
        val tempZip = File(scratchBase, "backup_zip_${System.nanoTime()}.zip.tmp")
        val tempEnc = File(outputFile.parentFile ?: scratchBase, "${outputFile.name}.${System.nanoTime()}.tmp")
        try {
            val folders = folderDao.getAllFoldersSnapshot()
            val docs = documentDao.getAllDocumentsSnapshot()
            val backupDocs = mutableListOf<BackupDocument>()

            // Stage 1: Stream ZIP directly to disk (constant memory regardless of library size)
            ZipOutputStream(BufferedOutputStream(FileOutputStream(tempZip), STREAM_BUFFER_BYTES)).use { zip ->
                docs.forEach { d ->
                    val backupPages = mutableListOf<BackupPage>()
                    d.orderedPages.forEachIndexed { idx, page ->
                        val srcFile = File(page.imagePath)
                        if (srcFile.exists() && srcFile.length() > 0L) {
                            val entryName = "pages/doc_${d.document.id}_p${idx + 1}.jpg"
                            zip.putNextEntry(ZipEntry(entryName))
                            FileInputStream(srcFile).use { input ->
                                input.copyTo(zip, STREAM_BUFFER_BYTES)
                            }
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
                                sourceDocumentUuid = d.document.sourceUuid,
                                title = d.document.title,
                                oldFolderId = d.document.folderId,
                                createdAt = d.document.createdAt,
                                updatedAt = d.document.updatedAt,
                                tagsCsv = d.document.tagsCsv,
                                ocrLanguage = d.document.ocrLanguage,
                                docType = d.document.docType,
                                isStarred = d.document.isStarred,
                                isLocked = d.document.isLocked,
                                hasPageNumbers = d.document.hasPageNumbers,
                                tableJson = d.document.tableJson,
                                pages = backupPages
                            )
                        )
                    }
                }

                val manifest = BackupManifest(
                    formatVersion = 2,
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

            // Stage 2: Chunked AES-256-GCM streaming encryption with authenticated header AAD
            val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
            val baseIv = ByteArray(IV_BYTES).also { SecureRandom().nextBytes(it) }
            val (kdfId, key) = deriveAesKey(
                password = password,
                salt = salt,
                iterations = KDF_ITERATIONS_V2,
                requestedKdfId = null
            )

            val headerBytes = buildV2Header(
                kdfId = kdfId,
                iterations = KDF_ITERATIONS_V2,
                chunkSize = CHUNK_SIZE_BYTES,
                salt = salt,
                baseIv = baseIv
            )

            DataOutputStream(BufferedOutputStream(FileOutputStream(tempEnc), STREAM_BUFFER_BYTES)).use { out ->
                out.write(headerBytes)
                BufferedInputStream(FileInputStream(tempZip), STREAM_BUFFER_BYTES).use { input ->
                    val currentBuf = ByteArray(CHUNK_SIZE_BYTES)
                    val nextBuf = ByteArray(CHUNK_SIZE_BYTES)
                    var currentLen = readFullChunk(input, currentBuf)
                    var chunkIndex = 0
                    while (true) {
                        val nextLen = if (currentLen > 0) readFullChunk(input, nextBuf) else 0
                        val isFinal = nextLen == 0
                        val plainLen = currentLen.coerceAtLeast(0)
                        val nonce = deriveChunkNonce(baseIv, chunkIndex, isFinal)
                        val aad = buildChunkAad(headerBytes, chunkIndex, isFinal)

                        val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
                        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, nonce))
                        cipher.updateAAD(aad)
                        val encryptedChunk = cipher.doFinal(currentBuf, 0, plainLen)

                        out.writeByte(if (isFinal) 1 else 0)
                        out.writeInt(encryptedChunk.size)
                        out.write(encryptedChunk)

                        if (isFinal) break
                        System.arraycopy(nextBuf, 0, currentBuf, 0, nextLen)
                        currentLen = nextLen
                        chunkIndex++
                    }
                }
                out.flush()
            }

            ImageProcessor.replaceFileAtomically(tempEnc, outputFile)
        } catch (_: OutOfMemoryError) {
            false
        } catch (_: Exception) {
            false
        } finally {
            runCatching { tempZip.delete() }
            runCatching { if (tempEnc.exists()) tempEnc.delete() }
        }
    }

    suspend fun inspectEncryptedBackupFromUri(
        sourceUri: Uri,
        password: String
    ): BackupInspectOutcome = withContext(Dispatchers.IO) {
        val tempArchive = File(fileStorageManager.exportsCacheDir(), "inspect_${System.nanoTime()}.scankaro")
        return@withContext try {
            if (!fileStorageManager.copyUriToFile(sourceUri, tempArchive)) {
                BackupInspectOutcome.Failed
            } else {
                inspectEncryptedBackup(tempArchive, password)
            }
        } finally {
            runCatching { tempArchive.delete() }
        }
    }

    suspend fun inspectEncryptedBackup(
        archiveFile: File,
        password: String
    ): BackupInspectOutcome = withContext(Dispatchers.IO) {
        if (!archiveFile.exists() || password.isBlank()) return@withContext BackupInspectOutcome.Failed
        val scratchBase = fileStorageManager.exportsCacheDir()
        val tempZip = File(scratchBase, "inspect_zip_${System.nanoTime()}.zip.tmp")
        val stagingDir = File(scratchBase, "inspect_stage_${System.nanoTime()}").apply { mkdirs() }
        try {
            if (!decryptArchiveToTempZip(archiveFile, password, tempZip)) {
                return@withContext BackupInspectOutcome.WrongPasswordOrCorrupt
            }
            val extractedFiles = unpackZipSafely(tempZip, stagingDir)
                ?: return@withContext BackupInspectOutcome.WrongPasswordOrCorrupt
            val manifestFile = extractedFiles[MANIFEST_ENTRY]
                ?: return@withContext BackupInspectOutcome.WrongPasswordOrCorrupt
            val manifest = try {
                json.decodeFromString<BackupManifest>(manifestFile.readText(Charsets.UTF_8))
            } catch (_: Exception) {
                return@withContext BackupInspectOutcome.WrongPasswordOrCorrupt
            }

            val duplicateTitles = mutableListOf<String>()
            var lockedCount = 0
            manifest.documents.forEach { bd ->
                if (bd.isLocked) lockedCount++
                if (findExistingDuplicate(bd) != null) {
                    duplicateTitles.add(bd.title)
                }
            }
            BackupInspectOutcome.Inspected(
                BackupInspectionSummary(
                    totalDocuments = manifest.documents.size,
                    duplicateCount = duplicateTitles.size,
                    duplicateTitles = duplicateTitles,
                    lockedDocumentCount = lockedCount
                )
            )
        } catch (_: OutOfMemoryError) {
            BackupInspectOutcome.Failed
        } catch (_: Exception) {
            BackupInspectOutcome.Failed
        } finally {
            runCatching { tempZip.delete() }
            runCatching { stagingDir.deleteRecursively() }
        }
    }

    suspend fun restoreEncryptedBackupFromUri(
        sourceUri: Uri,
        password: String,
        duplicatePolicy: BackupDuplicatePolicy = BackupDuplicatePolicy.SKIP
    ): BackupRestoreResult = withContext(Dispatchers.IO) {
        val tempArchive = File(fileStorageManager.exportsCacheDir(), "restore_${System.nanoTime()}.scankaro")
        return@withContext try {
            if (!fileStorageManager.copyUriToFile(sourceUri, tempArchive)) {
                BackupRestoreResult.Failed
            } else {
                restoreEncryptedBackup(tempArchive, password, duplicatePolicy)
            }
        } finally {
            runCatching { tempArchive.delete() }
        }
    }

    suspend fun restoreEncryptedBackup(
        archiveFile: File,
        password: String,
        duplicatePolicy: BackupDuplicatePolicy = BackupDuplicatePolicy.SKIP
    ): BackupRestoreResult = withContext(Dispatchers.IO) {
        if (!archiveFile.exists() || password.isBlank()) return@withContext BackupRestoreResult.Failed
        val scratchBase = fileStorageManager.exportsCacheDir()
        val tempZip = File(scratchBase, "restore_zip_${System.nanoTime()}.zip.tmp")
        val stagingDir = File(scratchBase, "restore_stage_${System.nanoTime()}").apply { mkdirs() }
        try {
            val decryptedOk = decryptArchiveToTempZip(archiveFile, password, tempZip)
            if (!decryptedOk) {
                return@withContext BackupRestoreResult.WrongPasswordOrCorrupt
            }

            // Stream-unpack ZIP to stagingDir with strict allowlist, duplicate rejection, and ZIP-bomb caps
            val extractedFiles = unpackZipSafely(tempZip, stagingDir)
                ?: return@withContext BackupRestoreResult.WrongPasswordOrCorrupt

            val manifestFile = extractedFiles[MANIFEST_ENTRY]
                ?: return@withContext BackupRestoreResult.WrongPasswordOrCorrupt
            val manifest = try {
                json.decodeFromString<BackupManifest>(manifestFile.readText(Charsets.UTF_8))
            } catch (_: Exception) {
                return@withContext BackupRestoreResult.WrongPasswordOrCorrupt
            }

            storageMutationLock.withLock {
                var restoredFolders = 0
                var restoredDocs = 0
                var replacedDocs = 0
                var skippedDocs = 0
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

                // Restore documents by streaming staged page files into app-private document directories
                manifest.documents.forEach { bd ->
                    val existingDuplicate = findExistingDuplicate(bd)
                    if (existingDuplicate != null && duplicatePolicy == BackupDuplicatePolicy.SKIP) {
                        skippedDocs++
                        return@forEach
                    }

                    val docDir = fileStorageManager.createDocumentDirectory()
                    val restoredPages = mutableListOf<PageEntity>()
                    var docThumbPath: String? = null
                    bd.pages.sortedBy { it.pageOrder }.forEachIndexed { idx, bp ->
                        val stagedPage = extractedFiles[bp.archiveEntryPath] ?: return@forEachIndexed
                        if (!stagedPage.exists() || stagedPage.length() == 0L) return@forEachIndexed
                        val pageFile = File(docDir, "page_${idx + 1}.jpg")
                        val tmpPage = File(docDir, "page_${idx + 1}.tmp")
                        FileInputStream(stagedPage).use { input ->
                            FileOutputStream(tmpPage).use { output ->
                                input.copyTo(output, STREAM_BUFFER_BYTES)
                            }
                        }
                        if (ImageProcessor.replaceFileAtomically(tmpPage, pageFile)) {
                            if (idx == 0) {
                                val thumbFile = File(docDir, "thumb_${System.currentTimeMillis()}.jpg")
                                if (imageProcessor.createDownsampledThumbnail(pageFile, thumbFile)) {
                                    docThumbPath = thumbFile.absolutePath
                                }
                            }
                            val dims = ImageProcessor.readImageDimensions(pageFile)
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

                    if (restoredPages.isEmpty()) {
                        docDir.deleteRecursively()
                        return@forEach
                    }

                    if (existingDuplicate != null && duplicatePolicy == BackupDuplicatePolicy.REPLACE) {
                        val oldDetails = documentDao.getDocumentWithDetails(existingDuplicate.id)
                        val oldPaths = buildList {
                            add(oldDetails?.document?.thumbnailPath)
                            add(oldDetails?.document?.pdfPath)
                            oldDetails?.pages?.forEach { add(it.imagePath) }
                        }
                        val resolvedUuid = bd.sourceDocumentUuid.ifBlank { existingDuplicate.sourceUuid }
                        database.withTransaction {
                            documentDao.deletePagesForDocument(existingDuplicate.id)
                            documentDao.updateDocument(
                                existingDuplicate.copy(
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
                                    hasPageNumbers = bd.hasPageNumbers,
                                    tableJson = bd.tableJson,
                                    sourceUuid = resolvedUuid,
                                    createdAt = bd.createdAt,
                                    updatedAt = bd.updatedAt
                                )
                            )
                            documentDao.insertPages(restoredPages.map { it.copy(documentId = existingDuplicate.id) })
                            documentDao.refreshFtsIndex(existingDuplicate.id)
                        }
                        fileStorageManager.deleteDocumentFiles(oldPaths)
                        replacedDocs++
                    } else {
                        val resolvedUuid = when {
                            existingDuplicate != null -> UUID.randomUUID().toString()
                            bd.sourceDocumentUuid.isNotBlank() -> bd.sourceDocumentUuid
                            else -> UUID.randomUUID().toString()
                        }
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
                                    hasPageNumbers = bd.hasPageNumbers,
                                    tableJson = bd.tableJson,
                                    sourceUuid = resolvedUuid,
                                    createdAt = bd.createdAt,
                                    updatedAt = bd.updatedAt
                                )
                            )
                            documentDao.insertPages(restoredPages.map { it.copy(documentId = docId) })
                            documentDao.refreshFtsIndex(docId)
                        }
                        restoredDocs++
                    }
                }

                BackupRestoreResult.Restored(
                    documentCount = restoredDocs,
                    folderCount = restoredFolders,
                    replacedCount = replacedDocs,
                    skippedCount = skippedDocs
                )
            }
        } catch (_: OutOfMemoryError) {
            BackupRestoreResult.Failed
        } catch (_: Exception) {
            BackupRestoreResult.Failed
        } finally {
            runCatching { tempZip.delete() }
            runCatching { stagingDir.deleteRecursively() }
        }
    }

    private suspend fun findExistingDuplicate(bd: BackupDocument): DocumentEntity? {
        if (bd.sourceDocumentUuid.isNotBlank()) {
            documentDao.findBySourceUuid(bd.sourceDocumentUuid)?.let { return it }
        }
        return documentDao.findByLegacyFingerprint(
            title = bd.title,
            createdAt = bd.createdAt,
            pageCount = bd.pages.size
        )
    }

    private fun decryptArchiveToTempZip(
        archiveFile: File,
        password: String,
        targetZip: File
    ): Boolean {
        val fileLen = archiveFile.length()
        if (fileLen <= MAGIC_HEADER_V1.size + 1 + SALT_BYTES + IV_BYTES) return false
        val magic = ByteArray(5)
        FileInputStream(archiveFile).use { input ->
            if (input.read(magic) != 5) return false
        }
        return when {
            magic.contentEquals(MAGIC_HEADER_V2) -> decryptV2Stream(archiveFile, password, targetZip)
            magic.contentEquals(MAGIC_HEADER_V1) -> decryptLegacyV1(archiveFile, password, targetZip)
            else -> false
        }
    }

    private fun decryptV2Stream(
        archiveFile: File,
        password: String,
        targetZip: File
    ): Boolean {
        return try {
            DataInputStream(BufferedInputStream(FileInputStream(archiveFile), STREAM_BUFFER_BYTES)).use { dis ->
                val headerBytes = ByteArray(V2_HEADER_BYTES)
                dis.readFully(headerBytes)
                val buf = ByteBuffer.wrap(headerBytes)
                val magic = ByteArray(5)
                buf.get(magic)
                if (!magic.contentEquals(MAGIC_HEADER_V2)) return false
                val kdfId = buf.get()
                if (kdfId != KDF_PBKDF2_SHA256 && kdfId != KDF_PBKDF2_SHA1) return false
                val iterations = buf.int
                val chunkSize = buf.int
                if (iterations !in MIN_ALLOWED_KDF_ITERATIONS..MAX_ALLOWED_KDF_ITERATIONS) return false
                if (chunkSize !in 4_096..MAX_CHUNK_SIZE_BYTES) return false
                val salt = ByteArray(SALT_BYTES)
                buf.get(salt)
                val baseIv = ByteArray(IV_BYTES)
                buf.get(baseIv)

                val (_, key) = deriveAesKey(
                    password = password,
                    salt = salt,
                    iterations = iterations,
                    requestedKdfId = kdfId
                )

                var chunkIndex = 0
                var sawFinal = false
                BufferedOutputStream(FileOutputStream(targetZip), STREAM_BUFFER_BYTES).use { out ->
                    while (!sawFinal) {
                        val isFinalByte = dis.readByte().toInt()
                        if (isFinalByte != 0 && isFinalByte != 1) return false
                        val isFinal = isFinalByte == 1
                        val cipherLen = dis.readInt()
                        val maxAllowedCipherLen = chunkSize + GCM_TAG_BYTES
                        if (cipherLen < GCM_TAG_BYTES || cipherLen > maxAllowedCipherLen) return false

                        val cipherChunk = ByteArray(cipherLen)
                        dis.readFully(cipherChunk)

                        val nonce = deriveChunkNonce(baseIv, chunkIndex, isFinal)
                        val aad = buildChunkAad(headerBytes, chunkIndex, isFinal)

                        val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
                        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, nonce))
                        cipher.updateAAD(aad)
                        val plainChunk = cipher.doFinal(cipherChunk)
                        if (plainChunk.isNotEmpty()) {
                            out.write(plainChunk)
                        }
                        chunkIndex++
                        sawFinal = isFinal
                    }
                    // Reject any unexpected trailing bytes after the authenticated final chunk
                    if (dis.read() != -1) return false
                    out.flush()
                }
                true
            }
        } catch (_: AEADBadTagException) {
            false
        } catch (_: EOFException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    /**
     * NEW-04: Streams legacy SKBK1 decryption via chunked Cipher.update/doFinal with a strict
     * 32 MB size cap instead of loading the entire raw archive + slices into RAM with readBytes().
     */
    private fun decryptLegacyV1(
        archiveFile: File,
        password: String,
        targetZip: File
    ): Boolean {
        val fileLen = archiveFile.length()
        val headerLen = MAGIC_HEADER_V1.size + 1 + SALT_BYTES + IV_BYTES
        if (fileLen <= headerLen + GCM_TAG_BYTES || fileLen > MAX_LEGACY_V1_ARCHIVE_BYTES) {
            return false
        }
        return try {
            DataInputStream(BufferedInputStream(FileInputStream(archiveFile), STREAM_BUFFER_BYTES)).use { dis ->
                val magic = ByteArray(MAGIC_HEADER_V1.size)
                dis.readFully(magic)
                if (!magic.contentEquals(MAGIC_HEADER_V1)) return false
                val kdfId = dis.readByte()
                if (kdfId != KDF_PBKDF2_SHA256 && kdfId != KDF_PBKDF2_SHA1) return false

                val salt = ByteArray(SALT_BYTES)
                dis.readFully(salt)
                val iv = ByteArray(IV_BYTES)
                dis.readFully(iv)

                val (_, key) = deriveAesKey(
                    password = password,
                    salt = salt,
                    iterations = KDF_ITERATIONS_V1,
                    requestedKdfId = kdfId
                )
                val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))

                BufferedOutputStream(FileOutputStream(targetZip), STREAM_BUFFER_BYTES).use { out ->
                    val inBuf = ByteArray(CHUNK_SIZE_BYTES)
                    while (true) {
                        val read = dis.read(inBuf)
                        if (read == -1) break
                        val updated = cipher.update(inBuf, 0, read)
                        if (updated != null && updated.isNotEmpty()) {
                            out.write(updated)
                        }
                    }
                    val finalBytes = cipher.doFinal()
                    if (finalBytes != null && finalBytes.isNotEmpty()) {
                        out.write(finalBytes)
                    }
                    out.flush()
                }
            }
            true
        } catch (_: AEADBadTagException) {
            runCatching { targetZip.delete() }
            false
        } catch (_: Exception) {
            runCatching { targetZip.delete() }
            false
        }
    }

    /**
     * Safely unpacks [zipFile] into [stagingDir] enforcing:
     * - Strict entry-name allowlist (prevents Zip-Slip and unexpected files)
     * - Duplicate entry rejection
     * - Maximum entry count, per-entry uncompressed size cap, and total uncompressed size cap (ZIP-bomb defense)
     */
    private fun unpackZipSafely(zipFile: File, stagingDir: File): Map<String, File>? {
        val result = linkedMapOf<String, File>()
        val seenNames = hashSetOf<String>()
        val stagingCanonical = stagingDir.canonicalPath + File.separator
        var totalBytes = 0L
        var entryCount = 0
        val copyBuf = ByteArray(STREAM_BUFFER_BYTES)

        return try {
            ZipInputStream(BufferedInputStream(FileInputStream(zipFile), STREAM_BUFFER_BYTES)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val name = entry.name
                    if (entry.isDirectory || !isAllowedArchiveEntry(name)) {
                        return null
                    }
                    if (!seenNames.add(name)) {
                        // Reject duplicate archive entries
                        return null
                    }
                    entryCount++
                    if (entryCount > MAX_ZIP_ENTRIES) return null

                    val outFile = File(stagingDir, name)
                    if (!outFile.canonicalPath.startsWith(stagingCanonical)) {
                        return null
                    }
                    outFile.parentFile?.mkdirs()

                    var entryBytes = 0L
                    BufferedOutputStream(FileOutputStream(outFile), STREAM_BUFFER_BYTES).use { out ->
                        while (true) {
                            val read = zis.read(copyBuf)
                            if (read <= 0) break
                            entryBytes += read
                            totalBytes += read
                            if (entryBytes > MAX_SINGLE_ENTRY_BYTES || totalBytes > MAX_TOTAL_UNCOMPRESSED_BYTES) {
                                return null
                            }
                            out.write(copyBuf, 0, read)
                        }
                        out.flush()
                    }
                    result[name] = outFile
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
            if (result.isEmpty()) null else result
        } catch (_: Exception) {
            null
        }
    }

    private fun isAllowedArchiveEntry(name: String): Boolean {
        if (name.isBlank() || name.contains("..") || name.startsWith("/") || name.contains('\\')) {
            return false
        }
        return name == MANIFEST_ENTRY || ALLOWED_PAGE_ENTRY_REGEX.matches(name)
    }

    private fun deriveAesKey(
        password: String,
        salt: ByteArray,
        iterations: Int,
        requestedKdfId: Byte?
    ): Pair<Byte, SecretKeySpec> {
        val algoPair: Pair<Byte, SecretKeyFactory> = when (requestedKdfId) {
            null -> try {
                KDF_PBKDF2_SHA256 to SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            } catch (_: NoSuchAlgorithmException) {
                KDF_PBKDF2_SHA1 to SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1")
            }
            KDF_PBKDF2_SHA256 -> KDF_PBKDF2_SHA256 to SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            KDF_PBKDF2_SHA1 -> KDF_PBKDF2_SHA1 to SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1")
            else -> throw IllegalArgumentException("Unsupported backup KDF ID: $requestedKdfId")
        }
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, 256)
        return try {
            val bytes = algoPair.second.generateSecret(spec).encoded
            algoPair.first to SecretKeySpec(bytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private fun buildV2Header(
        kdfId: Byte,
        iterations: Int,
        chunkSize: Int,
        salt: ByteArray,
        baseIv: ByteArray
    ): ByteArray {
        val buf = ByteBuffer.allocate(V2_HEADER_BYTES)
        buf.put(MAGIC_HEADER_V2)
        buf.put(kdfId)
        buf.putInt(iterations)
        buf.putInt(chunkSize)
        buf.put(salt)
        buf.put(baseIv)
        return buf.array()
    }

    private fun deriveChunkNonce(baseIv: ByteArray, chunkIndex: Int, isFinal: Boolean): ByteArray {
        val nonce = baseIv.copyOf()
        // XOR 4-byte chunkIndex into bytes 7..10 and final flag into byte 11
        nonce[7] = (nonce[7].toInt() xor ((chunkIndex ushr 24) and 0xFF)).toByte()
        nonce[8] = (nonce[8].toInt() xor ((chunkIndex ushr 16) and 0xFF)).toByte()
        nonce[9] = (nonce[9].toInt() xor ((chunkIndex ushr 8) and 0xFF)).toByte()
        nonce[10] = (nonce[10].toInt() xor (chunkIndex and 0xFF)).toByte()
        if (isFinal) {
            nonce[11] = (nonce[11].toInt() xor 0x01).toByte()
        }
        return nonce
    }

    private fun buildChunkAad(headerBytes: ByteArray, chunkIndex: Int, isFinal: Boolean): ByteArray {
        val buf = ByteBuffer.allocate(headerBytes.size + 5)
        buf.put(headerBytes)
        buf.putInt(chunkIndex)
        buf.put(if (isFinal) 1.toByte() else 0.toByte())
        return buf.array()
    }

    private fun readFullChunk(input: BufferedInputStream, buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val r = input.read(buffer, total, buffer.size - total)
            if (r == -1) break
            total += r
        }
        return total
    }

    companion object {
        const val MIN_PASSWORD_LENGTH = 8
        const val BACKUP_EXTENSION = ".scankaro"
        private val MAGIC_HEADER_V1 = "SKBK1".toByteArray(Charsets.US_ASCII)
        private val MAGIC_HEADER_V2 = "SKBK2".toByteArray(Charsets.US_ASCII)
        private const val MANIFEST_ENTRY = "manifest.json"
        private val ALLOWED_PAGE_ENTRY_REGEX = Regex("""^pages/(?:doc_)?\d+_p?\d+\.(?:jpg|jpeg|png)$""")
        private const val SALT_BYTES = 16
        private const val IV_BYTES = 12
        private const val V2_HEADER_BYTES = 5 + 1 + 4 + 4 + SALT_BYTES + IV_BYTES
        private const val CHUNK_SIZE_BYTES = 64 * 1024
        private const val MAX_CHUNK_SIZE_BYTES = 1024 * 1024
        private const val STREAM_BUFFER_BYTES = 16 * 1024
        private const val GCM_TAG_BITS = 128
        private const val GCM_TAG_BYTES = 16
        private const val KDF_ITERATIONS_V1 = 150_000
        private const val KDF_ITERATIONS_V2 = 310_000
        private const val MIN_ALLOWED_KDF_ITERATIONS = 100_000
        private const val MAX_ALLOWED_KDF_ITERATIONS = 1_000_000
        private const val KDF_PBKDF2_SHA256: Byte = 1
        private const val KDF_PBKDF2_SHA1: Byte = 2
        private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val MAX_ZIP_ENTRIES = 2_000
        private const val MAX_SINGLE_ENTRY_BYTES = 25L * 1024L * 1024L
        private const val MAX_TOTAL_UNCOMPRESSED_BYTES = 250L * 1024L * 1024L
        internal const val MAX_LEGACY_V1_ARCHIVE_BYTES = 32L * 1024L * 1024L
    }
}
