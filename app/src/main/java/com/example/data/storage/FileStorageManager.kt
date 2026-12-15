package com.example.data.storage

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class StorageStats(
    val documentsBytes: Long,
    val cacheBytes: Long
) {
    val totalBytes: Long get() = documentsBytes + cacheBytes
}

/**
 * Manages all scanned JPEGs, downsampled thumbnails, PDFs, and temporary export files inside
 * strictly app-private internal storage (context.filesDir / cacheDir) with canonical path
 * confinement and atomic writes.
 */
@Singleton
class FileStorageManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    fun documentsRoot(): File {
        return File(context.filesDir, "documents").apply { mkdirs() }
    }

    private fun legacyExternalDocumentsRoot(): File? {
        val ext = context.getExternalFilesDir(null) ?: return null
        val dir = File(ext, "documents")
        return dir.takeIf { it.exists() }
    }

    fun exportsCacheDir(): File {
        return File(context.cacheDir, "exports").apply { mkdirs() }
    }

    fun savedSignaturesDir(): File {
        return File(context.filesDir, "signatures").apply { mkdirs() }
    }

    private fun allowedStorageRoots(): List<String> = buildList {
        add(documentsRoot())
        add(exportsCacheDir())
        add(savedSignaturesDir())
        add(context.cacheDir)
        context.externalCacheDir?.let { add(it) }
        legacyExternalDocumentsRoot()?.let { add(it) }
    }.mapNotNull { root ->
        try {
            root.canonicalPath
        } catch (_: Exception) {
            null
        }
    }

    internal fun isConfinedToAppStorage(file: File): Boolean {
        return try {
            val targetCanonical = file.canonicalPath
            allowedStorageRoots().any { rootCanonical ->
                targetCanonical.startsWith(rootCanonical + File.separator)
            }
        } catch (_: Exception) {
            false
        }
    }

    fun createDocumentDirectory(): File {
        val dir = File(documentsRoot(), "doc_${UUID.randomUUID()}")
        dir.mkdirs()
        return dir
    }

    fun createExportTempFile(fileName: String): File {
        val root = exportsCacheDir()
        val sanitized = sanitizeExportFileName(fileName)
        val candidate = File(root, sanitized)
        val rootCanonical = root.canonicalPath
        val candidateCanonical = candidate.canonicalPath
        if (!candidateCanonical.startsWith(rootCanonical + File.separator)) {
            return File(root, "ScanKaro_Export_${System.currentTimeMillis()}")
        }
        return candidate
    }

    fun copyUriToFile(sourceUri: Uri, targetFile: File): Boolean {
        val parent = targetFile.parentFile ?: return false
        parent.mkdirs()
        val tempFile = File(parent, "${targetFile.name}.${UUID.randomUUID()}.tmp")
        return try {
            val copied = context.contentResolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(tempFile).use { output ->
                    input.copyTo(output)
                    output.fd.sync()
                }
                true
            } ?: false
            if (!copied || !tempFile.exists() || tempFile.length() <= 0L) {
                tempFile.delete()
                return false
            }
            if (!tempFile.renameTo(targetFile)) {
                tempFile.delete()
                return false
            }
            true
        } catch (_: Exception) {
            runCatching { tempFile.delete() }
            false
        }
    }

    /**
     * Safely deletes only app-private temporary cache files referenced by `file://` URIs.
     * Never calls `ContentResolver.delete()` on `content://` URIs so user-picked gallery photos
     * or SAF documents on legacy Android versions (API 23-29) can never be deleted (SEC-02).
     */
    fun deleteTempUri(uri: Uri) {
        if (uri.scheme != "file") return
        val path = uri.path ?: return
        try {
            val file = File(path)
            if (isConfinedToCacheOrScannerTemp(file)) {
                file.delete()
            }
        } catch (_: Exception) {
            // Best-effort cleanup of local temporary files only.
        }
    }

    private fun isConfinedToCacheOrScannerTemp(file: File): Boolean {
        return try {
            val target = file.canonicalFile
            val allowedRoots = listOfNotNull(
                context.cacheDir?.canonicalFile,
                context.externalCacheDir?.canonicalFile
            )
            allowedRoots.any { root ->
                target.path == root.path || target.path.startsWith(root.path + File.separator)
            }
        } catch (_: Exception) {
            false
        }
    }

    fun getFileProviderUri(file: File): Uri {
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
    }

    fun deleteFileQuietly(path: String?) {
        if (path.isNullOrBlank()) return
        try {
            val file = File(path)
            if (isConfinedToAppStorage(file)) {
                file.delete()
            }
        } catch (_: Exception) {
            // Ignore cleanup failure
        }
    }

    fun deleteDocumentFiles(paths: List<String?>) {
        val parentDirs = mutableSetOf<File>()
        paths.filterNotNull().filter { it.isNotBlank() }.forEach { path ->
            val file = File(path)
            if (!isConfinedToAppStorage(file)) return@forEach
            file.parentFile?.let { parentDirs.add(it) }
            try {
                file.delete()
            } catch (_: Exception) {
                // Ignore
            }
        }
        val allowedRoots = buildList {
            add(documentsRoot())
            legacyExternalDocumentsRoot()?.let { add(it) }
        }.mapNotNull { root ->
            try {
                root.canonicalPath
            } catch (_: Exception) {
                null
            }
        }

        parentDirs.forEach { dir ->
            try {
                val dirCanonical = dir.canonicalPath
                val isStrictlyInsideRoot = allowedRoots.any { rootCanonical ->
                    dirCanonical.startsWith(rootCanonical + File.separator)
                }
                if (isStrictlyInsideRoot) {
                    dir.deleteRecursively()
                }
            } catch (_: Exception) {
                // Ignore
            }
        }
    }

    fun computeStorageStats(): StorageStats {
        val internalDocsBytes = directorySizeBytes(documentsRoot())
        val legacyDocsBytes = legacyExternalDocumentsRoot()?.let { directorySizeBytes(it) } ?: 0L
        val internalCacheBytes = directorySizeBytes(context.cacheDir)
        val externalCacheBytes = context.externalCacheDir?.let { directorySizeBytes(it) } ?: 0L
        return StorageStats(
            documentsBytes = internalDocsBytes + legacyDocsBytes,
            cacheBytes = internalCacheBytes + externalCacheBytes
        )
    }

    fun clearCache(): Long {
        val before = computeStorageStats().cacheBytes
        deleteChildrenQuietly(context.cacheDir)
        context.externalCacheDir?.let { deleteChildrenQuietly(it) }
        val after = computeStorageStats().cacheBytes
        return (before - after).coerceAtLeast(0L)
    }

    fun clearAllDocumentFiles(): Long {
        val before = computeStorageStats().documentsBytes
        deleteChildrenQuietly(documentsRoot())
        legacyExternalDocumentsRoot()?.let { deleteChildrenQuietly(it) }
        val after = computeStorageStats().documentsBytes
        return (before - after).coerceAtLeast(0L)
    }

    fun pruneOrphanDirectories(
        referencedPaths: Set<String>,
        minAgeMs: Long = DEFAULT_ORPHAN_GRACE_MS,
        nowMs: Long = System.currentTimeMillis()
    ): Int {
        val canonicalReferencedFiles = referencedPaths
            .filter { it.isNotBlank() }
            .mapNotNull { path ->
                try {
                    File(path).canonicalPath
                } catch (_: Exception) {
                    null
                }
            }
            .toSet()

        val canonicalReferencedDirs = referencedPaths
            .filter { it.isNotBlank() }
            .mapNotNull { path ->
                try {
                    File(path).parentFile?.canonicalPath
                } catch (_: Exception) {
                    null
                }
            }
            .toSet()

        var removed = 0
        val roots = buildList {
            add(documentsRoot())
            legacyExternalDocumentsRoot()?.let { add(it) }
        }
        roots.forEach { root ->
            root.listFiles()?.forEach { child ->
                val canonical = try {
                    child.canonicalPath
                } catch (_: Exception) {
                    return@forEach
                }
                if (child.isDirectory) {
                    if (canonical !in canonicalReferencedDirs) {
                        val newestMtime = newestModifiedTime(child)
                        if (minAgeMs <= 0L || (nowMs - newestMtime) >= minAgeMs) {
                            if (child.deleteRecursively()) removed++
                        }
                    } else {
                        // DATA-04: Also sweep unreferenced files inside active document directories
                        // (e.g., stale cached doc_*.pdf, old thumb_*.jpg, crashed *.staged_*.tmp,
                        // or orphaned page JPEGs) that have aged past the grace window.
                        removed += pruneUnreferencedNestedFiles(
                            dir = child,
                            canonicalReferencedFiles = canonicalReferencedFiles,
                            minAgeMs = minAgeMs,
                            nowMs = nowMs
                        )
                    }
                } else if (child.isFile && canonical !in canonicalReferencedFiles) {
                    if (minAgeMs <= 0L || (nowMs - child.lastModified()) >= minAgeMs) {
                        if (child.delete()) removed++
                    }
                }
            }
        }
        return removed
    }

    private fun pruneUnreferencedNestedFiles(
        dir: File,
        canonicalReferencedFiles: Set<String>,
        minAgeMs: Long,
        nowMs: Long
    ): Int {
        var removed = 0
        dir.listFiles()?.forEach { entry ->
            val canonical = try {
                entry.canonicalPath
            } catch (_: Exception) {
                return@forEach
            }
            if (entry.isDirectory) {
                removed += pruneUnreferencedNestedFiles(
                    dir = entry,
                    canonicalReferencedFiles = canonicalReferencedFiles,
                    minAgeMs = minAgeMs,
                    nowMs = nowMs
                )
                if (entry.listFiles().isNullOrEmpty() &&
                    (minAgeMs <= 0L || (nowMs - entry.lastModified()) >= minAgeMs)
                ) {
                    if (entry.delete()) removed++
                }
            } else if (entry.isFile && canonical !in canonicalReferencedFiles) {
                if (minAgeMs <= 0L || (nowMs - entry.lastModified()) >= minAgeMs) {
                    if (entry.delete()) removed++
                }
            }
        }
        return removed
    }

    private fun newestModifiedTime(target: File): Long {
        var newest = target.lastModified()
        if (target.isDirectory) {
            target.listFiles()?.forEach { nested ->
                val nestedMtime = newestModifiedTime(nested)
                if (nestedMtime > newest) newest = nestedMtime
            }
        }
        return newest
    }

    private fun deleteChildrenQuietly(dir: File) {
        dir.listFiles()?.forEach { child ->
            try {
                child.deleteRecursively()
            } catch (_: Exception) {
                // Ignore locked files
            }
        }
    }

    private fun directorySizeBytes(file: File?): Long {
        if (file == null || !file.exists()) return 0L
        if (file.isFile) return file.length()
        return file.listFiles()?.sumOf { directorySizeBytes(it) } ?: 0L
    }

    companion object {
        const val DEFAULT_ORPHAN_GRACE_MS = 10L * 60L * 1000L

        internal fun sanitizeExportFileName(fileName: String): String {
            val baseOnly = fileName
                .replace('\\', '/')
                .substringAfterLast('/')
                .replace("..", "_")
                .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
                .trim(' ', '.')
            return baseOnly.ifBlank { "ScanKaro_Export" }
        }
    }
}
