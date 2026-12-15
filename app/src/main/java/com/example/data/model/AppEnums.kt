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
    DARK("dark"),
    LIGHT("light"),
    SYSTEM("system");

    companion object {
        fun fromKey(key: String?): AppThemeMode =
            entries.firstOrNull { it.storageKey.equals(key, ignoreCase = true) } ?: DARK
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

enum class FilesViewMode(val storageKey: String) {
    LIST("list"),
    GRID("grid");

    companion object {
        fun fromKey(key: String?): FilesViewMode =
            entries.firstOrNull { it.storageKey.equals(key, ignoreCase = true) } ?: LIST
    }
}

enum class ExportFormat {
    PDF,
    EXCEL,
    WORD,
    PPTX,
    TXT
}

enum class PdfQuality(val storageKey: String, val maxRenderPx: Int) {
    STANDARD(storageKey = "standard", maxRenderPx = 2000),
    HIGH(storageKey = "high", maxRenderPx = 3000);

    companion object {
        fun fromKey(key: String?): PdfQuality =
            entries.firstOrNull { it.storageKey.equals(key, ignoreCase = true) } ?: STANDARD
    }
}

enum class PdfPageSizeMode(val storageKey: String) {
    FIT_IMAGE("fit_image"),
    A4("a4");

    companion object {
        fun fromKey(key: String?): PdfPageSizeMode =
            entries.firstOrNull { it.storageKey.equals(key, ignoreCase = true) } ?: FIT_IMAGE
    }
}

enum class CompressionLevel(val jpegQuality: Int, val maxDimensionPx: Int) {
    HIGH_COMPRESSION(jpegQuality = 52, maxDimensionPx = 1400),
    BALANCED(jpegQuality = 72, maxDimensionPx = 1800),
    LIGHT_COMPRESSION(jpegQuality = 86, maxDimensionPx = 2200)
}

enum class TargetPdfSizePreset(val targetKb: Int) {
    KB_100(100),
    KB_200(200),
    KB_500(500),
    MB_1(1024)
}

enum class AppLockGracePeriod(val storageKey: String, val durationMs: Long) {
    IMMEDIATE("immediate", 0L),
    SECONDS_30("30s", 30_000L),
    MINUTE_1("1m", 60_000L),
    MINUTES_5("5m", 300_000L);

    companion object {
        fun fromKey(key: String?): AppLockGracePeriod =
            entries.firstOrNull { it.storageKey.equals(key, ignoreCase = true) } ?: IMMEDIATE
    }
}

enum class IdPhotoFormat(val aspectWidth: Float, val aspectHeight: Float, val columns: Int, val rows: Int) {
    PASSPORT_35X45(aspectWidth = 35f, aspectHeight = 45f, columns = 4, rows = 2),
    STAMP_25X30(aspectWidth = 25f, aspectHeight = 30f, columns = 5, rows = 3)
}

enum class PageEditMode {
    SIGN,
    WATERMARK,
    SMART_ERASE,
    ERASE_MARKS,
    RESTORE_PHOTO
}

enum class ToolCategory {
    SCAN,
    IMPORT,
    CONVERT,
    EDIT,
    UTILITIES
}

enum class PageNumberPosition {
    BOTTOM_CENTER,
    BOTTOM_RIGHT,
    TOP_RIGHT
}

enum class PageNumberStyle {
    SIMPLE,
    PAGE_PREFIX,
    OF_TOTAL
}

enum class IdCardSubType(val aspectRatio: Float) {
    GENERAL(1.586f),       // ISO/IEC 7810 ID-1 (Aadhaar / PAN / Voter Card)
    DRIVER_LICENSE(1.586f), // Smart DL card
    PASSPORT(1.42f)        // ICAO TD3 passport page / spread
}

enum class ScanStudioMode {
    TO_WORD,
    TO_EXCEL,
    SINGLE,
    BATCH,
    MEGA_SCAN,
    ID_CARDS,
    QUESTION_SET,
    EXTRACT_TEXT,
    BOOK,
    WHITEBOARD,
    SLIDES,
    RESTORE_PHOTO,
    TIMESTAMP,
    SCAN_CODE
}

enum class ScanKaroToolId {
    // Scan
    SMART_SCAN,
    ID_CARDS,
    EXTRACT_TEXT,
    ID_PHOTO_MAKER,
    BOOK_SPLIT,
    SLIDES,
    WHITEBOARD,
    QUESTION_SET,
    TIMESTAMP,
    MEGA_SCAN,
    // Import
    IMPORT_IMAGES,
    IMPORT_FILES,
    // Convert
    TO_WORD,
    TO_EXCEL,
    TO_PPT,
    PDF_TO_IMAGES,
    PDF_TO_LONG_IMAGE,
    IMAGES_TO_PDF,
    PDF_TO_TEXT,
    // Edit & Organize PDF
    SIGN,
    ADD_WATERMARK,
    SMART_ERASE,
    ERASE_MARKS,
    RESTORE_PHOTO,
    MERGE_FILES,
    SPLIT_PDF,
    EXTRACT_PDF_PAGES,
    REMOVE_PAGES,
    REORDER_PAGES,
    ROTATE_PDF,
    ADD_PAGE_NUMBERS,
    GRAYSCALE_PDF,
    LOCK_DOC,
    UNLOCK_PDF,
    COMPRESS,
    PDF_INFO,
    // Utilities
    PRINT,
    SCAN_CODE
}

