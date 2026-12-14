package com.example.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.data.model.DocumentType
import com.example.data.model.OcrLanguage

import java.util.UUID

@Entity(
    tableName = "documents",
    foreignKeys = [
        ForeignKey(
            entity = FolderEntity::class,
            parentColumns = ["id"],
            childColumns = ["folderId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["folderId"]),
        Index(value = ["updatedAt"]),
        Index(value = ["isStarred"]),
        Index(value = ["docType"]),
        Index(value = ["isLocked"]),
        Index(value = ["sourceUuid"])
    ]
)
data class DocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val folderId: Long? = null,
    val tagsCsv: String = "",
    val pageCount: Int = 0,
    val thumbnailPath: String? = null,
    val pdfPath: String? = null,
    val pdfDirty: Boolean = false,
    val ocrLanguage: String = OcrLanguage.AUTO.storageKey,
    val docType: String = DocumentType.DOCUMENT.storageKey,
    val isStarred: Boolean = false,
    val isLocked: Boolean = false,
    val tableJson: String? = null,
    val sourceUuid: String = UUID.randomUUID().toString(),
    val hasPageNumbers: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun tagList(): List<String> =
        tagsCsv.split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

    fun parsedDocType(): DocumentType = DocumentType.fromKey(docType)
}
