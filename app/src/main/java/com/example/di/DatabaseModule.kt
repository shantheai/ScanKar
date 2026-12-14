package com.example.di

import android.content.Context
import androidx.room.Room
import com.example.data.local.ScanKarDatabase
import com.example.data.local.dao.DocumentDao
import com.example.data.local.dao.FolderDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideScanKarDatabase(
        @ApplicationContext context: Context
    ): ScanKarDatabase {
        return Room.databaseBuilder(
            context,
            ScanKarDatabase::class.java,
            ScanKarDatabase.DATABASE_NAME
        )
            .addMigrations(
                ScanKarDatabase.MIGRATION_1_2,
                ScanKarDatabase.MIGRATION_2_3,
                ScanKarDatabase.MIGRATION_3_4,
                ScanKarDatabase.MIGRATION_4_5,
                ScanKarDatabase.MIGRATION_5_6
            )
            .addCallback(ScanKarDatabase.FTS_TRIGGER_CALLBACK)
            .build()
    }

    @Provides
    fun provideDocumentDao(database: ScanKarDatabase): DocumentDao = database.documentDao()

    @Provides
    fun provideFolderDao(database: ScanKarDatabase): FolderDao = database.folderDao()
}
