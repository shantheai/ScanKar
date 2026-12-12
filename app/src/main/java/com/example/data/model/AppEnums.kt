package com.example.data.model

enum class OcrLanguage(val storageKey: String) {
    ENGLISH("en"),
    HINDI("hi"),
    AUTO("auto");

    companion object {
        fun fromKey(key: String?): OcrLanguage =
            entries.firstOrNull { it.storageKey.equals(key, ignoreCase = true) } ?: ENGLISH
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
    ENGLISH("en"),
    HINDI("hi");

    companion object {
        fun fromTag(tag: String?): AppLanguage =
            entries.firstOrNull { it.tag.equals(tag, ignoreCase = true) } ?: ENGLISH
    }
}
