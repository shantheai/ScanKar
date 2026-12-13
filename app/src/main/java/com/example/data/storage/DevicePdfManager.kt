package com.example.data.storage

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

data class DevicePdfItem(
    val filePath: String,
    val name: String,
    val sourceLabel: String,
    val sizeBytes: Long,
    val lastModified: Long,
    val contentUri: Uri? = null
)

/**
 * Play-policy-compliant offline PDF discovery backed by MediaStore.Files (sorted by
 * DATE_MODIFIED DESC) and Android's Storage Access Framework (OpenDocument) without requiring
 * MANAGE_EXTERNAL_STORAGE.
 */
@Singleton
class DevicePdfManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    /**
     * MediaStore + SAF are always available without requiring broad MANAGE_EXTERNAL_STORAGE.
     * On Android 11+ (API 30+), MediaStore only lists PDFs owned by ScanKaro or public downloads;
     * users can access WhatsApp, Telegram, or any device folder via Android's Storage Access Framework.
     */
    fun hasFileAccess(): Boolean = true

    fun isScopedStorageRestricted(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    suspend fun scanDevicePdfs(maxResults: Int = MAX_SCAN_RESULTS): List<DevicePdfItem> =
        withContext(Dispatchers.IO) {
            val results = mutableListOf<DevicePdfItem>()
            val seenKeys = HashSet<String>()
            val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
            } else {
                MediaStore.Files.getContentUri("external")
            }

            val projection = buildList {
                add(MediaStore.Files.FileColumns._ID)
                add(MediaStore.Files.FileColumns.DISPLAY_NAME)
                add(MediaStore.Files.FileColumns.SIZE)
                add(MediaStore.Files.FileColumns.DATE_MODIFIED)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    add(MediaStore.Files.FileColumns.RELATIVE_PATH)
                } else {
                    @Suppress("DEPRECATION")
                    add(MediaStore.Files.FileColumns.DATA)
                }
            }.toTypedArray()

            val selection = "${MediaStore.Files.FileColumns.MIME_TYPE} = ? OR LOWER(${MediaStore.Files.FileColumns.DISPLAY_NAME}) LIKE ?"
            val selectionArgs = arrayOf("application/pdf", "%.pdf")
            val sortOrder = "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"

            try {
                context.contentResolver.query(
                    collection,
                    projection,
                    selection,
                    selectionArgs,
                    sortOrder
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndex(MediaStore.Files.FileColumns._ID)
                    val nameCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
                    val sizeCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.SIZE)
                    val modifiedCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATE_MODIFIED)
                    val pathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        cursor.getColumnIndex(MediaStore.Files.FileColumns.RELATIVE_PATH)
                    } else {
                        @Suppress("DEPRECATION")
                        cursor.getColumnIndex(MediaStore.Files.FileColumns.DATA)
                    }

                    while (cursor.moveToNext() && results.size < maxResults) {
                        currentCoroutineContext().ensureActive()
                        if (idCol < 0 || nameCol < 0) continue

                        val id = cursor.getLong(idCol)
                        val name = cursor.getString(nameCol)?.trim().orEmpty()
                        val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                        val modifiedSec = if (modifiedCol >= 0) cursor.getLong(modifiedCol) else 0L
                        val relOrFullPath = if (pathCol >= 0) cursor.getString(pathCol).orEmpty() else ""

                        if (!isCandidatePdfFile(name, size)) continue
                        val uri = ContentUris.withAppendedId(collection, id)
                        val combinedPath = combineDisplayPath(relOrFullPath, name)
                        val dedupKey = "${combinedPath.lowercase()}/$size"
                        if (!seenKeys.add(dedupKey)) continue

                        results.add(
                            DevicePdfItem(
                                filePath = combinedPath,
                                name = name,
                                sourceLabel = classifySourceLabel(combinedPath),
                                sizeBytes = size,
                                lastModified = modifiedSec * 1000L,
                                contentUri = uri
                            )
                        )
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // Gracefully return any items found; user can always pick any file via SAF OpenDocument.
            }

            results
        }

    companion object {
        private const val MAX_SCAN_RESULTS = 250

        fun hasAllFilesAccess(context: Context): Boolean {
            // Play-policy-compliant: never uses MANAGE_EXTERNAL_STORAGE.
            // On Android 10+ (API 29+), scoped storage limits MediaStore to app-owned/public files;
            // on API 23-28, report whether READ_EXTERNAL_STORAGE is currently granted (if declared).
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return false
            return context.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        }

        fun combineDisplayPath(relOrFullPath: String, name: String): String {
            val cleanedPath = relOrFullPath.trim().replace('\\', '/').trimEnd('/')
            val cleanedName = name.trim()
            if (cleanedPath.isEmpty()) return cleanedName
            if (cleanedName.isEmpty()) return cleanedPath
            // On API < 29, MediaStore.Files.FileColumns.DATA already includes the filename.
            return if (cleanedPath.equals(cleanedName, ignoreCase = true) ||
                cleanedPath.endsWith("/$cleanedName", ignoreCase = true)
            ) {
                cleanedPath
            } else {
                "$cleanedPath/$cleanedName"
            }
        }

        fun isScopedStorageRestricted(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

        fun buildAllFilesAccessIntent(context: Context): Intent {
            return Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")
            )
        }

        fun isCandidatePdfFile(name: String, sizeBytes: Long): Boolean {
            if (sizeBytes <= 0L) return false
            if (name.startsWith(".")) return false
            return name.endsWith(".pdf", ignoreCase = true)
        }

        fun shouldSkipDirectory(dirName: String, fullPath: String): Boolean {
            if (dirName.startsWith(".")) return true
            val normalized = fullPath.replace('\\', '/').lowercase()
            if (normalized.contains("/android/data/") || normalized.endsWith("/android/data")) return true
            if (normalized.contains("/android/obb/") || normalized.endsWith("/android/obb")) return true
            if (dirName.equals("cache", ignoreCase = true) || dirName.equals("thumbnails", ignoreCase = true)) {
                return true
            }
            return false
        }

        fun classifySourceLabel(path: String): String {
            val lower = path.replace('\\', '/').lowercase()
            return when {
                lower.contains("whatsapp") -> "WhatsApp"
                lower.contains("telegram") -> "Telegram"
                lower.contains("download") -> "Downloads"
                lower.contains("documents") -> "Documents"
                lower.contains("scankaro") -> "ScanKaro"
                else -> "Device"
            }
        }

        fun filterDevicePdfs(items: List<DevicePdfItem>, query: String): List<DevicePdfItem> {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return items
            return items.filter { item ->
                item.name.contains(trimmed, ignoreCase = true) ||
                    item.sourceLabel.contains(trimmed, ignoreCase = true)
            }
        }
    }
}
