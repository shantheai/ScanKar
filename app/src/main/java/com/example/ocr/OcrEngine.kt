package com.example.ocr

import android.content.Context
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.net.Uri
import com.example.data.model.OcrBlockData
import com.example.data.model.OcrBox
import com.example.data.model.OcrLanguage
import com.example.data.model.OcrWordData
import com.example.scanner.ImageProcessor
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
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
    private val recognizerFactory: () -> TextRecognizer,
    private val emitConfidence: Boolean
) : TextRecognizerAdapter {

    private val lock = Any()
    private var recognizerInstance: TextRecognizer? = null

    private fun getOrCreateRecognizer(): TextRecognizer = synchronized(lock) {
        recognizerInstance ?: recognizerFactory().also { recognizerInstance = it }
    }

    override suspend fun recognizePage(imagePath: String): RecognizedPageData = withContext(Dispatchers.IO) {
        val file = File(imagePath)
        if (!file.exists()) return@withContext RecognizedPageData("")

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val rawWidth = bounds.outWidth.coerceAtLeast(0)
        val rawHeight = bounds.outHeight.coerceAtLeast(0)
        val orientation = try {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
        val swaps = ImageProcessor.swapsWidthAndHeight(orientation)
        val width = if (swaps) rawHeight else rawWidth
        val height = if (swaps) rawWidth else rawHeight

        val inputImage = InputImage.fromFilePath(context, Uri.fromFile(file))
        val result = getOrCreateRecognizer().process(inputImage).await()

        val blocks = mutableListOf<OcrBlockData>()
        var blockCounter = 0

        result.textBlocks.forEach { textBlock ->
            textBlock.lines.forEach { line ->
                val lineText = line.text.trim()
                if (lineText.isNotEmpty()) {
                    val elements = line.elements
                    val wordItems = elements.mapNotNull { el ->
                        val b = el.boundingBox ?: return@mapNotNull null
                        val t = el.text.trim()
                        if (t.isEmpty()) return@mapNotNull null
                        OcrWordData(t, OcrBox(b.left, b.top, b.right, b.bottom))
                    }
                    val splitIntoCells = shouldSplitLineIntoCells(elements.mapNotNull { el ->
                        val b = el.boundingBox ?: return@mapNotNull null
                        el.text to b
                    })

                    if (splitIntoCells.size > 1) {
                        splitIntoCells.forEach { (cellText, cellBox) ->
                            val clean = cellText.trim()
                            if (clean.isNotEmpty()) {
                                val cellWords = wordItems.filter { w ->
                                    w.box.centerX >= cellBox.left - 2 && w.box.centerX <= cellBox.right + 2
                                }
                                blocks.add(
                                    OcrBlockData(
                                        id = "b_${blockCounter++}",
                                        text = clean,
                                        box = cellBox,
                                        confidence = if (emitConfidence) line.confidence else null,
                                        words = cellWords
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
                                confidence = if (emitConfidence) line.confidence else null,
                                words = wordItems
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
        synchronized(lock) {
            runCatching { recognizerInstance?.close() }
            recognizerInstance = null
        }
    }

    companion object {
        fun createLatin(@ApplicationContext context: Context): TextRecognizerAdapter =
            MlKitTextRecognizerAdapter(
                context = context,
                recognizerFactory = { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) },
                emitConfidence = true
            )

        fun createDevanagari(@ApplicationContext context: Context): TextRecognizerAdapter =
            MlKitTextRecognizerAdapter(
                context = context,
                recognizerFactory = {
                    TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
                },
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
 * (Latin + Devanagari), with intelligent Auto-mode fallback when Hindi script causes
 * low-confidence or fragmented Latin output.
 */
@Singleton
class OcrEngine @Inject constructor(
    @LatinRecognizer private val latinRecognizer: TextRecognizerAdapter,
    @DevanagariRecognizer private val devanagariRecognizer: TextRecognizerAdapter
) {

    fun close() {
        runCatching { latinRecognizer.close() }
        runCatching { devanagariRecognizer.close() }
    }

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
                    val shouldRetryDevanagari = latinText.isEmpty() ||
                        containsDevanagari(latinText) ||
                        looksLowQualityForAutoLatin(latinText, latinData.blocks)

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
                        val pickDevanagari = when {
                            devText.isEmpty() -> false
                            latinText.isEmpty() -> true
                            containsDevanagari(devText) -> true
                            else -> devText.length > latinText.length * 1.2
                        }
                        when {
                            pickDevanagari -> OcrResult.Success(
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
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            OcrResult.Error(e.localizedMessage ?: "OCR failed")
        }
    }

    companion object {
        private val DEVANAGARI_RANGE = '\u0900'..'\u097F'

        fun containsDevanagari(text: String): Boolean =
            text.any { it in DEVANAGARI_RANGE }

        /**
         * Detects when Latin ML Kit likely misread a Devanagari page as noisy punctuation,
         * very short fragments, or low-confidence blocks so AUTO mode falls back to Devanagari.
         */
        internal fun looksLowQualityForAutoLatin(
            text: String,
            blocks: List<OcrBlockData>
        ): Boolean {
            val nonWs = text.filter { !it.isWhitespace() }
            if (nonWs.isEmpty()) return true
            val alnumCount = nonWs.count { it.isLetterOrDigit() }
            if (alnumCount < 8) return true
            val alnumRatio = alnumCount.toFloat() / nonWs.length.toFloat()
            if (alnumRatio < 0.55f) return true
            val confidences = blocks.mapNotNull { it.confidence }
            if (confidences.isNotEmpty() && confidences.average() < 0.70) return true
            return false
        }
    }
}
