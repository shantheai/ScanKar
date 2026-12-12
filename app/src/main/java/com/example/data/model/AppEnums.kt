package com.example.data.model

enum class OcrLanguage(val storageKey: String) {
    AUTO("auto"),
    ENGLISH("en"),
    HINDI("hi");

    companion object {
        fun fromKey(key: String?): OcrLanguage =
            entries.firstOrNull { it.storageKey.equals(key, ignoreCase = true) } ?: AUTO
    }
}

enum class AppThemeMode(val storageKey: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    companion object {
        fun fromKey(key: String?): AppThemeMode =
            entries.firstOrNull { it.storageKey.equals(key, ignoreCase = true) } ?: SYSTEM
    }
}

enum class AppLanguage(val tag: String) {
    SYSTEM("system"),
    ENGLISH("en"),
    HINDI("hi");

    companion object {
        fun fromTag(tag: String?): AppLanguage =
            entries.firstOrNull { it.tag.equals(tag, ignoreCase = true) } ?: SYSTEM
    }
}

enum class ScannerCleanupMode(val storageKey: String) {
    FULL("full"),
    BASE_WITH_FILTER("base_with_filter");

    companion object {
        fun fromKey(key: String?): ScannerCleanupMode =
            entries.firstOrNull { it.storageKey.equals(key, ignoreCase = true) } ?: FULL
    }
}

enum class DocumentType(val storageKey: String) {
    DOCUMENT("document"),
    TABLE("table"),
    TEXT("text"),
    ID_CARD("id_card");

    companion object {
        fun fromKey(key: String?): DocumentType =
            entries.firstOrNull { it.storageKey.equals(key, ignoreCase = true) } ?: DOCUMENT
    }
}

enum class LibraryFilter {
    ALL,
    TABLES,
    TEXT,
    STARRED,
    THIS_WEEK
}

enum class LibrarySort {
    RECENT,
    NAME,
    PAGES
}

enum class ExportFormat {
    PDF,
    EXCEL,
    WORD,
    TXT
}

enum class PdfQuality(val jpegQuality: Int, val scaleFactor: Float) {
    STANDARD(jpegQuality = 78, scaleFactor = 1.0f),
    HIGH(jpegQuality = 92, scaleFactor = 1.35f)
}
