package com.example.ui.common

import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.example.R
import com.example.data.local.entity.FolderEntity
import com.example.data.model.OcrLanguage
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@Composable
fun FolderEntity.localizedName(): String {
    return when (presetKey) {
        FolderEntity.PRESET_IDS -> stringResource(R.string.home_folder_preset_ids)
        FolderEntity.PRESET_BILLS -> stringResource(R.string.home_folder_preset_bills)
        FolderEntity.PRESET_NOTES -> stringResource(R.string.home_folder_preset_notes)
        FolderEntity.PRESET_RECEIPTS -> stringResource(R.string.home_folder_preset_receipts)
        else -> name
    }
}

@Composable
fun OcrLanguage.localizedLabel(): String {
    return when (this) {
        OcrLanguage.AUTO -> stringResource(R.string.ocr_lang_auto)
        OcrLanguage.ENGLISH -> stringResource(R.string.ocr_lang_english)
        OcrLanguage.HINDI -> stringResource(R.string.ocr_lang_hindi)
    }
}

fun formatRelativeDocumentTime(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
    if (timestampMs <= 0L) return ""
    val diffMs = nowMs - timestampMs
    return if (diffMs in 0L..SEVEN_DAYS_MS) {
        DateUtils.getRelativeTimeSpanString(
            timestampMs,
            nowMs,
            DateUtils.MINUTE_IN_MILLIS,
            DateUtils.FORMAT_ABBREV_RELATIVE
        ).toString()
    } else {
        DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.getDefault()).format(Date(timestampMs))
    }
}

private const val SEVEN_DAYS_MS = 7L * 24L * 60L * 60L * 1000L

fun formatByteSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.getDefault(), "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.getDefault(), "%.1f MB", mb)
    return String.format(Locale.getDefault(), "%.2f GB", mb / 1024.0)
}
