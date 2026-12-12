package com.example.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "folders",
    indices = [Index(value = ["name"], unique = true)]
)
data class FolderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val presetKey: String? = null,
    val createdAt: Long = System.currentTimeMillis()
) {
    companion object {
        const val PRESET_IDS = "ids"
        const val PRESET_BILLS = "bills"
        const val PRESET_NOTES = "notes"
        const val PRESET_RECEIPTS = "receipts"

        fun defaultPresets(now: Long = System.currentTimeMillis()): List<FolderEntity> = listOf(
            FolderEntity(name = "IDs", presetKey = PRESET_IDS, createdAt = now),
            FolderEntity(name = "Bills", presetKey = PRESET_BILLS, createdAt = now + 1),
            FolderEntity(name = "Notes", presetKey = PRESET_NOTES, createdAt = now + 2),
            FolderEntity(name = "Receipts", presetKey = PRESET_RECEIPTS, createdAt = now + 3)
        )
    }
}
