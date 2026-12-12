package com.example.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.example.R
import com.example.data.local.entity.FolderEntity
import com.example.data.model.OcrLanguage
import java.text.SimpleDateFormat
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
        OcrLanguage.ENGLISH -> stringResource(R.string.ocr_lang_english)
        OcrLanguage.HINDI -> stringResource(R.string.ocr_lang_hindi)
        OcrLanguage.AUTO -> stringResource(R.string.ocr_lang_auto)
    }
}

fun formatDocumentDate(timestampMs: Long): String {
    val formatter = SimpleDateFormat("dd MMM yyyy", Locale.getDefault())
    return formatter.format(Date(timestampMs))
}
