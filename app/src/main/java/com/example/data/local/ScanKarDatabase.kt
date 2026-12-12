package com.example.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import com.example.data.local.dao.DocumentDao
import com.example.data.local.dao.FolderDao
import com.example.data.local.entity.DocumentEntity
import com.example.data.local.entity.DocumentFtsEntity
import com.example.data.local.entity.FolderEntity
import com.example.data.local.entity.PageEntity

@Database(
    entities = [
        FolderEntity::class,
        DocumentEntity::class,
        PageEntity::class,
        DocumentFtsEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class ScanKarDatabase : RoomDatabase() {
    abstract fun documentDao(): DocumentDao
    abstract fun folderDao(): FolderDao

    companion object {
        const val DATABASE_NAME = "scankar_offline.db"
    }
}
