package com.example.ocr

import android.content.Context
import android.net.Uri
import com.example.data.model.OcrLanguage
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class LatinRecognizer

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class DevanagariRecognizer

/**
 * Abstraction over ML Kit's [TextRecognizer] so [OcrEngine] language-selection logic
 * is deterministic and testable on the JVM without Play Services runtime.
 */
interface TextRecognizerAdapter {
    suspend fun recognizeText(imagePath: String): String
    fun close()
}

class MlKitTextRecognizerAdapter(
    private val context: Context,
    private val recognizer: TextRecognizer
) : TextRecognizerAdapter {

    override suspend fun recognizeText(imagePath: String): String = withContext(Dispatchers.IO) {
        val file = File(imagePath)
        if (!file.exists()) return@withContext ""
        val inputImage = InputImage.fromFilePath(context, Uri.fromFile(file))
        val result = recognizer.process(inputImage).await()
        result.text.trim()
    }

    override fun close() {
        recognizer.close()
    }

    companion object {
        fun createLatin(@ApplicationContext context: Context): TextRecognizerAdapter =
            MlKitTextRecognizerAdapter(
                context = context,
                recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            )

        fun createDevanagari(@ApplicationContext context: Context): TextRecognizerAdapter =
            MlKitTextRecognizerAdapter(
                context = context,
                recognizer = TextRecognition.getClient(
                    DevanagariTextRecognizerOptions.Builder().build()
                )
            )
    }
}

sealed interface OcrResult {
    data class Success(
        val text: String,
        val resolvedLanguage: OcrLanguage
    ) : OcrResult

    data object Empty : OcrResult

    data class Error(val message: String) : OcrResult
}

/**
 * On-device bilingual OCR engine powered by bundled ML Kit Text Recognition v2
 * (Latin + Devanagari).
 *
 * Language selection behavior:
 * - [OcrLanguage.ENGLISH]: runs Latin recognizer only.
 * - [OcrLanguage.HINDI]: runs Devanagari recognizer only.
 * - [OcrLanguage.AUTO]: runs Latin first; if Devanagari characters are detected or Latin
 *   produces blank output (e.g., pure Hindi script), retries with Devanagari.
 */
@Singleton
class OcrEngine @Inject constructor(
    @LatinRecognizer private val latinRecognizer: TextRecognizerAdapter,
    @DevanagariRecognizer private val devanagariRecognizer: TextRecognizerAdapter
) {

    suspend fun recognize(
        imagePath: String,
        language: OcrLanguage
    ): OcrResult {
        return try {
            when (language) {
                OcrLanguage.ENGLISH -> {
                    val text = latinRecognizer.recognizeText(imagePath).trim()
                    if (text.isEmpty()) OcrResult.Empty
                    else OcrResult.Success(text = text, resolvedLanguage = OcrLanguage.ENGLISH)
                }

                OcrLanguage.HINDI -> {
                    val text = devanagariRecognizer.recognizeText(imagePath).trim()
                    if (text.isEmpty()) OcrResult.Empty
                    else OcrResult.Success(text = text, resolvedLanguage = OcrLanguage.HINDI)
                }

                OcrLanguage.AUTO -> {
                    val latinText = latinRecognizer.recognizeText(imagePath).trim()
                    val shouldRetryDevanagari = latinText.isEmpty() || containsDevanagari(latinText)
                    if (!shouldRetryDevanagari) {
                        OcrResult.Success(text = latinText, resolvedLanguage = OcrLanguage.ENGLISH)
                    } else {
                        val devanagariText = devanagariRecognizer.recognizeText(imagePath).trim()
                        when {
                            devanagariText.isNotEmpty() -> OcrResult.Success(
                                text = devanagariText,
                                resolvedLanguage = OcrLanguage.HINDI
                            )
                            latinText.isNotEmpty() -> OcrResult.Success(
                                text = latinText,
                                resolvedLanguage = OcrLanguage.ENGLISH
                            )
                            else -> OcrResult.Empty
                        }
                    }
                }
            }
        } catch (e: Exception) {
            OcrResult.Error(e.localizedMessage ?: "OCR failed")
        }
    }

    companion object {
        private val DEVANAGARI_RANGE = '\u0900'..'\u097F'

        fun containsDevanagari(text: String): Boolean =
            text.any { it in DEVANAGARI_RANGE }
    }
}
