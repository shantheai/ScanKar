package com.example.ocr

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import com.example.data.model.OcrBlockData
import com.example.data.model.OcrBox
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

data class RecognizedPageData(
    val fullText: String,
    val blocks: List<OcrBlockData> = emptyList(),
    val imageWidth: Int = 0,
    val imageHeight: Int = 0
)

/**
 * Abstraction over ML Kit's [TextRecognizer] so [OcrEngine] language-selection and structured
 * line-extraction logic are deterministic and testable on the JVM without Play Services runtime.
 */
interface TextRecognizerAdapter {
    suspend fun recognizePage(imagePath: String): RecognizedPageData
    fun close()
}

class MlKitTextRecognizerAdapter(
    private val context: Context,
    private val recognizer: TextRecognizer,
    private val emitConfidence: Boolean
) : TextRecognizerAdapter {

    override suspend fun recognizePage(imagePath: String): RecognizedPageData = withContext(Dispatchers.IO) {
        val file = File(imagePath)
        if (!file.exists()) return@withContext RecognizedPageData("")

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val width = bounds.outWidth.coerceAtLeast(0)
        val height = bounds.outHeight.coerceAtLeast(0)

        val inputImage = InputImage.fromFilePath(context, Uri.fromFile(file))
        val result = recognizer.process(inputImage).await()

        val blocks = mutableListOf<OcrBlockData>()
        var blockCounter = 0

        result.textBlocks.forEach { textBlock ->
            textBlock.lines.forEach { line ->
                val lineText = line.text.trim()
                if (lineText.isNotEmpty()) {
                    // Emit element-level boxes when a line contains wide horizontal gaps (tables),
                    // otherwise emit line-level block.
                    val elements = line.elements
                    val splitIntoCells = shouldSplitLineIntoCells(elements.mapNotNull { el ->
                        val b = el.boundingBox ?: return@mapNotNull null
                        el.text to b
                    })

                    if (splitIntoCells.size > 1) {
                        splitIntoCells.forEach { (cellText, cellBox) ->
                            val clean = cellText.trim()
                            if (clean.isNotEmpty()) {
                                blocks.add(
                                    OcrBlockData(
                                        id = "b_${blockCounter++}",
                                        text = clean,
                                        box = cellBox,
                                        confidence = if (emitConfidence) line.confidence else null
                                    )
                                )
                            }
                        }
                    } else {
                        val rect = line.boundingBox
                        blocks.add(
                            OcrBlockData(
                                id = "b_${blockCounter++}",
                                text = lineText,
                                box = rect?.let { OcrBox(it.left, it.top, it.right, it.bottom) },
                                confidence = if (emitConfidence) line.confidence else null
                            )
                        )
                    }
                }
            }
        }

        RecognizedPageData(
            fullText = result.text.trim(),
            blocks = blocks,
            imageWidth = width,
            imageHeight = height
        )
    }

    override fun close() {
        recognizer.close()
    }

    companion object {
        fun createLatin(@ApplicationContext context: Context): TextRecognizerAdapter =
            MlKitTextRecognizerAdapter(
                context = context,
                recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS),
                emitConfidence = true
            )

        fun createDevanagari(@ApplicationContext context: Context): TextRecognizerAdapter =
            MlKitTextRecognizerAdapter(
                context = context,
                recognizer = TextRecognition.getClient(
                    DevanagariTextRecognizerOptions.Builder().build()
                ),
                emitConfidence = false
            )

        private fun shouldSplitLineIntoCells(
            elements: List<Pair<String, android.graphics.Rect>>
        ): List<Pair<String, OcrBox>> {
            if (elements.size < 2) return emptyList()
            val sorted = elements.sortedBy { it.second.left }
            val avgHeight = sorted.map { it.second.height().coerceAtLeast(1) }.average().toFloat()
            val gapThreshold = (avgHeight * 1.45f).coerceAtLeast(24f)

            val groups = mutableListOf<MutableList<Pair<String, android.graphics.Rect>>>()
            var current = mutableListOf(sorted.first())
            for (i in 1 until sorted.size) {
                val prev = sorted[i - 1].second
                val next = sorted[i].second
                val gap = next.left - prev.right
                if (gap >= gapThreshold) {
                    groups.add(current)
                    current = mutableListOf(sorted[i])
                } else {
                    current.add(sorted[i])
                }
            }
            groups.add(current)
            if (groups.size <= 1) return emptyList()

            return groups.map { group ->
                val text = group.joinToString(" ") { it.first }
                val left = group.minOf { it.second.left }
                val top = group.minOf { it.second.top }
                val right = group.maxOf { it.second.right }
                val bottom = group.maxOf { it.second.bottom }
                text to OcrBox(left, top, right, bottom)
            }
        }
    }
}

sealed interface OcrResult {
    data class Success(
        val text: String,
        val resolvedLanguage: OcrLanguage,
        val blocks: List<OcrBlockData> = emptyList(),
        val imageWidth: Int = 0,
        val imageHeight: Int = 0
    ) : OcrResult

    data object Empty : OcrResult

    data class Error(val message: String) : OcrResult
}

/**
 * On-device bilingual OCR engine powered by bundled ML Kit Text Recognition v2
 * (Latin + Devanagari).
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
                    val data = latinRecognizer.recognizePage(imagePath)
                    val text = data.fullText.trim()
                    if (text.isEmpty()) OcrResult.Empty
                    else OcrResult.Success(
                        text = text,
                        resolvedLanguage = OcrLanguage.ENGLISH,
                        blocks = data.blocks,
                        imageWidth = data.imageWidth,
                        imageHeight = data.imageHeight
                    )
                }

                OcrLanguage.HINDI -> {
                    val data = devanagariRecognizer.recognizePage(imagePath)
                    val text = data.fullText.trim()
                    if (text.isEmpty()) OcrResult.Empty
                    else OcrResult.Success(
                        text = text,
                        resolvedLanguage = OcrLanguage.HINDI,
                        blocks = data.blocks,
                        imageWidth = data.imageWidth,
                        imageHeight = data.imageHeight
                    )
                }

                OcrLanguage.AUTO -> {
                    val latinData = latinRecognizer.recognizePage(imagePath)
                    val latinText = latinData.fullText.trim()
                    val shouldRetryDevanagari = latinText.isEmpty() || containsDevanagari(latinText)
                    if (!shouldRetryDevanagari) {
                        OcrResult.Success(
                            text = latinText,
                            resolvedLanguage = OcrLanguage.ENGLISH,
                            blocks = latinData.blocks,
                            imageWidth = latinData.imageWidth,
                            imageHeight = latinData.imageHeight
                        )
                    } else {
                        val devData = devanagariRecognizer.recognizePage(imagePath)
                        val devText = devData.fullText.trim()
                        when {
                            devText.isNotEmpty() -> OcrResult.Success(
                                text = devText,
                                resolvedLanguage = OcrLanguage.HINDI,
                                blocks = devData.blocks,
                                imageWidth = devData.imageWidth,
                                imageHeight = devData.imageHeight
                            )
                            latinText.isNotEmpty() -> OcrResult.Success(
                                text = latinText,
                                resolvedLanguage = OcrLanguage.ENGLISH,
                                blocks = latinData.blocks,
                                imageWidth = latinData.imageWidth,
                                imageHeight = latinData.imageHeight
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
