package com.example.data.storage

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class DevicePdfItem(
    val filePath: String,
    val name: String,
    val sourceLabel: String,
    val sizeBytes: Long,
    val lastModified: Long
)

/**
 * Manages All Files Access permission checks and offline scanning of PDF files across device
 * storage (Downloads, Documents, WhatsApp Documents, Telegram Documents, and shared folders).
 */
@Singleton
class DevicePdfManager @Inject constructor(
    @ApplicationContext private val context: Context
) {

    fun hasFileAccess(): Boolean = hasAllFilesAccess(context)

    suspend fun scanDevicePdfs(maxResults: Int = MAX_SCAN_RESULTS): List<DevicePdfItem> =
        withContext(Dispatchers.IO) {
            if (!hasAllFilesAccess(context)) return@withContext emptyList()

            val seenCanonical = HashSet<String>()
            val results = mutableListOf<DevicePdfItem>()
            val extRoot = Environment.getExternalStorageDirectory()

            val candidateRoots = buildList {
                add(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS))
                add(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS))
                if (extRoot != null) {
                    add(File(extRoot, "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Documents"))
                    add(File(extRoot, "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Documents"))
                    add(File(extRoot, "WhatsApp/Media/WhatsApp Documents"))
                    add(File(extRoot, "Telegram/Telegram Documents"))
                    add(File(extRoot, "ScanKaro"))
                    add(extRoot)
                }
            }.filter { it != null && it.exists() && it.isDirectory }

            for (root in candidateRoots) {
                if (results.size >= maxResults) break
                val depthLimit = if (root == extRoot) 2 else MAX_SCAN_DEPTH
                walkDirectoryForPdfs(
                    dir = root,
                    currentDepth = 0,
                    maxDepth = depthLimit,
                    seenCanonical = seenCanonical,
                    out = results,
                    maxResults = maxResults
                )
            }

            results.sortByDescending { it.lastModified }
            results
        }

    private fun walkDirectoryForPdfs(
        dir: File,
        currentDepth: Int,
        maxDepth: Int,
        seenCanonical: MutableSet<String>,
        out: MutableList<DevicePdfItem>,
        maxResults: Int
    ) {
        if (currentDepth > maxDepth || out.size >= maxResults) return
        val dirName = dir.name
        if (currentDepth > 0 && shouldSkipDirectory(dirName, dir.absolutePath)) return

        val children = try {
            dir.listFiles()
        } catch (_: Exception) {
            null
        } ?: return

        for (child in children) {
            if (out.size >= maxResults) break
            if (child.isDirectory) {
                walkDirectoryForPdfs(
                    dir = child,
                    currentDepth = currentDepth + 1,
                    maxDepth = maxDepth,
                    seenCanonical = seenCanonical,
                    out = out,
                    maxResults = maxResults
                )
            } else if (child.isFile && isCandidatePdfFile(child.name, child.length())) {
                val canonical = try {
                    child.canonicalPath
                } catch (_: Exception) {
                    child.absolutePath
                }
                if (seenCanonical.add(canonical)) {
                    out.add(
                        DevicePdfItem(
                            filePath = child.absolutePath,
                            name = child.name,
                            sourceLabel = classifySourceLabel(child.absolutePath),
                            sizeBytes = child.length(),
                            lastModified = child.lastModified()
                        )
                    )
                }
            }
        }
    }

    companion object {
        private const val MAX_SCAN_DEPTH = 4
        private const val MAX_SCAN_RESULTS = 250

        fun hasAllFilesAccess(context: Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Environment.isExternalStorageManager()
            } else {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.READ_EXTERNAL_STORAGE
                ) == PackageManager.PERMISSION_GRANTED
            }
        }

        fun buildAllFilesAccessIntent(context: Context): Intent {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val appSpecific = Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                )
                if (appSpecific.resolveActivity(context.packageManager) != null) {
                    appSpecific
                } else {
                    Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                }
            } else {
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${context.packageName}")
                )
            }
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
                lower.contains("/download") -> "Downloads"
                lower.contains("/documents") -> "Documents"
                lower.contains("/scankaro") -> "ScanKaro"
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
