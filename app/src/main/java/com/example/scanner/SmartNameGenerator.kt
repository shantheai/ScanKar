package com.example.scanner

import com.example.data.model.DocumentType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Produces human-readable, Hindi-safe filenames in the form DocType_MonthYear
 * without exposing raw internal scan IDs or unsafe filesystem characters.
 */
object SmartNameGenerator {

    fun suggestName(
        documentTitle: String?,
        docType: DocumentType,
        folderName: String? = null,
        timestampMillis: Long = System.currentTimeMillis()
    ): String {
        val trimmedTitle = documentTitle?.trim().orEmpty()
        // If user already gave a meaningful custom title (not the generic default "Scan ..."), honor it.
        val isGenericTitle = trimmedTitle.isBlank() ||
            trimmedTitle.startsWith("Scan ", ignoreCase = true) ||
            trimmedTitle.startsWith("स्कैन ", ignoreCase = true)

        if (!isGenericTitle) {
            return sanitizeFileName(trimmedTitle)
        }

        val monthYear = SimpleDateFormat("MMMMyyyy", Locale.ENGLISH).format(Date(timestampMillis))
        val prefix = when {
            docType == DocumentType.TABLE -> "Table"
            docType == DocumentType.ID_CARD -> "ID_Card"
            folderName?.equals("Bills", ignoreCase = true) == true -> "Bill"
            folderName?.equals("Receipts", ignoreCase = true) == true -> "Receipt"
            folderName?.equals("Notes", ignoreCase = true) == true -> "Notes"
            folderName?.equals("IDs", ignoreCase = true) == true -> "ID_Doc"
            docType == DocumentType.TEXT -> "Notes"
            else -> "Document"
        }
        return sanitizeFileName("${prefix}_$monthYear")
    }

    fun sanitizeFileName(raw: String): String {
        val cleaned = raw.trim()
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .replace(Regex("\\s+"), "_")
            .replace(Regex("_+"), "_")
            .trim('_', '.')
            .take(64)
        return cleaned.ifBlank { "ScanKaro_Document" }
    }

    fun sanitizeFileNameWithExtension(rawWithExt: String): String {
        val dotIndex = rawWithExt.lastIndexOf('.')
        if (dotIndex <= 0 || dotIndex >= rawWithExt.length - 1) {
            return sanitizeFileName(rawWithExt)
        }
        val base = sanitizeFileName(rawWithExt.substring(0, dotIndex))
        val ext = rawWithExt.substring(dotIndex + 1)
            .filter { it.isLetterOrDigit() }
            .lowercase()
            .take(8)
        return if (ext.isBlank()) base else "$base.$ext"
    }
}
