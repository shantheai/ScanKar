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

/**
 * Manages all scanned JPEGs, downsampled thumbnails, and PDFs inside app-private external
 * storage (getExternalFilesDir) so zero runtime storage permissions are ever required.
 */
@Singleton
class FileStorageManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private fun documentsRoot(): File {
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        return File(base, "documents").apply { mkdirs() }
    }

    fun createDocumentDirectory(): File {
        val dir = File(documentsRoot(), "doc_${UUID.randomUUID()}")
        dir.mkdirs()
        return dir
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

    /**
     * Best-effort deletion of temporary scanner URIs once copied into private storage.
     */
    fun deleteTempUri(uri: Uri) {
        try {
            if (uri.scheme == "file") {
                uri.path?.let { File(it).delete() }
            } else {
                context.contentResolver.delete(uri, null, null)
            }
        } catch (_: Exception) {
            // ML Kit scanner cache URIs may be read-only on some Play Services versions; safe to ignore.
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
}
