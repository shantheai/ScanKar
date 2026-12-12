package com.example.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "pages",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["documentId", "pageOrder"])]
)
data class PageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val documentId: Long,
    val pageOrder: Int,
    val imagePath: String,
    val rotationDegrees: Int = 0,
    val extractedText: String = "",
    val ocrBlocksJson: String = "",
    val imageWidth: Int = 0,
    val imageHeight: Int = 0,
    val updatedAt: Long = System.currentTimeMillis()
)
