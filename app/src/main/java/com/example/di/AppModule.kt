package com.example.di

import android.content.Context
import com.example.ocr.DevanagariRecognizer
import com.example.ocr.LatinRecognizer
import com.example.ocr.MlKitTextRecognizerAdapter
import com.example.ocr.TextRecognizerAdapter
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object OcrModule {

    @Provides
    @Singleton
    @LatinRecognizer
    fun provideLatinRecognizer(
        @ApplicationContext context: Context
    ): TextRecognizerAdapter = MlKitTextRecognizerAdapter.createLatin(context)

    @Provides
    @Singleton
    @DevanagariRecognizer
    fun provideDevanagariRecognizer(
        @ApplicationContext context: Context
    ): TextRecognizerAdapter = MlKitTextRecognizerAdapter.createDevanagari(context)
}
