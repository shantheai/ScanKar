package com.example.data.local.entity

import androidx.room.Entity
import androidx.room.Fts4

@Fts4
@Entity(tableName = "document_fts")
data class DocumentFtsEntity(
    val documentId: Long,
    val title: String,
    val tags: String,
    val ocrText: String
)
