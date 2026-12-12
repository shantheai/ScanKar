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
 * app-private storage (getExternalFilesDir / cacheDir) so zero runtime storage permissions are required.
 */
@Singleton
class FileStorageManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    fun documentsRoot(): File {
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        return File(base, "documents").apply { mkdirs() }
    }

    fun exportsCacheDir(): File {
        return File(context.cacheDir, "exports").apply { mkdirs() }
    }

    fun createDocumentDirectory(): File {
        val dir = File(documentsRoot(), "doc_${UUID.randomUUID()}")
        dir.mkdirs()
        return dir
    }

    fun createExportTempFile(fileName: String): File {
        val safeName = fileName.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "ScanKaro_Export" }
        return File(exportsCacheDir(), safeName)
    }

    fun copyUriToFile(sourceUri: Uri, targetFile: File): Boolean {
        return try {
            targetFile.parentFile?.mkdirs()
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(targetFile).use { output ->
                    input.copyTo(output)
                }
            } != null
        } catch (_: Exception) {
            false
        }
    }

    fun deleteTempUri(uri: Uri) {
        try {
            if (uri.scheme == "file") {
                uri.path?.let { File(it).delete() }
            } else {
                context.contentResolver.delete(uri, null, null)
            }
        } catch (_: Exception) {
            // ML Kit scanner cache URIs may be read-only on some Play Services versions.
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
            File(path).delete()
        } catch (_: Exception) {
            // Ignore cleanup failure
        }
    }

    fun deleteDocumentFiles(paths: List<String?>) {
        val parentDirs = mutableSetOf<File>()
        paths.filterNotNull().filter { it.isNotBlank() }.forEach { path ->
            val file = File(path)
            file.parentFile?.let { parentDirs.add(it) }
            try {
                file.delete()
            } catch (_: Exception) {
                // Ignore
            }
        }
        val rootCanonical = try {
            documentsRoot().canonicalPath
        } catch (_: Exception) {
            documentsRoot().absolutePath
        }
        parentDirs.forEach { dir ->
            try {
                val dirCanonical = dir.canonicalPath
                if (dirCanonical.startsWith(rootCanonical) && dirCanonical != rootCanonical) {
                    dir.deleteRecursively()
                }
            } catch (_: Exception) {
                // Ignore
            }
        }
    }

    fun computeStorageStats(): StorageStats {
        val docsBytes = directorySizeBytes(documentsRoot())
        val internalCacheBytes = directorySizeBytes(context.cacheDir)
        val externalCacheBytes = context.externalCacheDir?.let { directorySizeBytes(it) } ?: 0L
        return StorageStats(
            documentsBytes = docsBytes,
            cacheBytes = internalCacheBytes + externalCacheBytes
        )
    }

    /**
     * Deletes temporary files inside cacheDir and externalCacheDir and returns actual bytes freed.
     */
    fun clearCache(): Long {
        val before = computeStorageStats().cacheBytes
        deleteChildrenQuietly(context.cacheDir)
        context.externalCacheDir?.let { deleteChildrenQuietly(it) }
        val after = computeStorageStats().cacheBytes
        return (before - after).coerceAtLeast(0L)
    }

    /**
     * Deletes all document directories and any orphaned files under documentsRoot().
     */
    fun clearAllDocumentFiles(): Long {
        val before = directorySizeBytes(documentsRoot())
        deleteChildrenQuietly(documentsRoot())
        val after = directorySizeBytes(documentsRoot())
        return (before - after).coerceAtLeast(0L)
    }

    /**
     * Removes any orphan directories inside documentsRoot() not referenced by any known path.
     */
    fun pruneOrphanDirectories(referencedPaths: Set<String>): Int {
        val root = documentsRoot()
        val referencedDirs = referencedPaths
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
        root.listFiles()?.forEach { child ->
            val canonical = try {
                child.canonicalPath
            } catch (_: Exception) {
                child.absolutePath
            }
            if (child.isDirectory && canonical !in referencedDirs) {
                if (child.deleteRecursively()) removed++
            } else if (child.isFile && canonical !in referencedPaths) {
                if (child.delete()) removed++
            }
        }
        return removed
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
}
