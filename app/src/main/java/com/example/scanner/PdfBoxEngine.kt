package com.example.scanner

import android.graphics.Bitmap
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import java.io.ByteArrayOutputStream
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class TargetSizePdfResult(
    val outputFile: File,
    val finalBytes: Long,
    val targetKb: Int,
    val metTarget: Boolean,
    val finalQuality: Int,
    val finalMaxPx: Int
)

sealed interface PdfUnlockResult {
    data class Unlocked(val outputFile: File, val pageCount: Int) : PdfUnlockResult
    data object WrongPassword : PdfUnlockResult
    data object NotEncrypted : PdfUnlockResult
    data object Failed : PdfUnlockResult
}

/**
 * Lossless vector PDF engine powered by PdfBox-Android:
 * - Lossless vector Merge, Split/Extract/Remove/Reorder, and Rotate (no re-rasterization)
 * - True AES-256 PDF password encryption and Unlock PDF decryption
 * - Binary-search Target-KB PDF compressor for Indian government portals (100KB/200KB/500KB/1MB)
 */
@Singleton
class PdfBoxEngine @Inject constructor(
    private val imageProcessor: ImageProcessor
) {

    fun mergePdfsLossless(inputFiles: List<File>, outputFile: File): Boolean {
        val valid = inputFiles.filter { it.exists() && it.length() > 0L }
        if (valid.size < 2) return false
        outputFile.parentFile?.mkdirs()
        val temp = File(outputFile.parentFile, "${outputFile.name}.${System.nanoTime()}.tmp")
        return try {
            val merger = PDFMergerUtility()
            valid.forEach { merger.addSource(it) }
            merger.destinationFileName = temp.absolutePath
            merger.mergeDocuments(null)
            ImageProcessor.replaceFileAtomically(temp, outputFile)
        } catch (_: Exception) {
            temp.delete()
            false
        }
    }

    /**
     * Extracts/reorders/splits the given 1-based [oneBasedPageIndices] losslessly without
     * rasterizing vector text or graphics.
     */
    fun extractPagesLossless(
        inputFile: File,
        oneBasedPageIndices: List<Int>,
        outputFile: File
    ): Boolean {
        if (!inputFile.exists() || oneBasedPageIndices.isEmpty()) return false
        outputFile.parentFile?.mkdirs()
        val temp = File(outputFile.parentFile, "${outputFile.name}.${System.nanoTime()}.tmp")
        return try {
            PDDocument.load(inputFile).use { source ->
                val total = source.numberOfPages
                val validIndices = oneBasedPageIndices.filter { it in 1..total }
                if (validIndices.isEmpty()) return false
                PDDocument().use { target ->
                    validIndices.forEach { oneBased ->
                        val srcPage = source.getPage(oneBased - 1)
                        target.importPage(srcPage)
                    }
                    target.save(temp)
                }
            }
            ImageProcessor.replaceFileAtomically(temp, outputFile)
        } catch (_: Exception) {
            temp.delete()
            false
        }
    }

    /**
     * Rotates pages in [inputFile] losslessly via PDF page rotation metadata (0/90/180/270).
     */
    fun rotatePdfLossless(
        inputFile: File,
        degrees: Int,
        outputFile: File,
        oneBasedPagesToRotate: Set<Int>? = null
    ): Boolean {
        if (!inputFile.exists()) return false
        val delta = ((degrees % 360) + 360) % 360
        outputFile.parentFile?.mkdirs()
        val temp = File(outputFile.parentFile, "${outputFile.name}.${System.nanoTime()}.tmp")
        return try {
            PDDocument.load(inputFile).use { doc ->
                val total = doc.numberOfPages
                for (idx in 0 until total) {
                    if (oneBasedPagesToRotate == null || (idx + 1) in oneBasedPagesToRotate) {
                        val page = doc.getPage(idx)
                        page.rotation = (page.rotation + delta) % 360
                    }
                }
                doc.save(temp)
            }
            ImageProcessor.replaceFileAtomically(temp, outputFile)
        } catch (_: Exception) {
            temp.delete()
            false
        }
    }

    /**
     * Protects [inputFile] with genuine AES-256 PDF standard security encryption so the exported
     * PDF requires [userPassword] in any PDF reader outside ScanKaro.
     */
    fun encryptPdfAes256(
        inputFile: File,
        outputFile: File,
        userPassword: String,
        ownerPassword: String = userPassword
    ): Boolean {
        if (!inputFile.exists() || userPassword.isBlank()) return false
        outputFile.parentFile?.mkdirs()
        val temp = File(outputFile.parentFile, "${outputFile.name}.${System.nanoTime()}.tmp")
        return try {
            PDDocument.load(inputFile).use { doc ->
                val accessPermission = AccessPermission().apply {
                    setCanPrint(true)
                    setCanExtractContent(true)
                    setCanModify(false)
                }
                val policy = StandardProtectionPolicy(ownerPassword, userPassword, accessPermission).apply {
                    encryptionKeyLength = 256
                    isPreferAES = true
                }
                doc.protect(policy)
                doc.save(temp)
            }
            ImageProcessor.replaceFileAtomically(temp, outputFile)
        } catch (_: Exception) {
            temp.delete()
            false
        }
    }

    /**
     * Decrypts a password-protected PDF using [password] and saves an unlocked copy to [outputFile].
     */
    fun unlockPdf(
        inputFile: File,
        outputFile: File,
        password: String
    ): PdfUnlockResult {
        if (!inputFile.exists()) return PdfUnlockResult.Failed
        outputFile.parentFile?.mkdirs()
        val temp = File(outputFile.parentFile, "${outputFile.name}.${System.nanoTime()}.tmp")
        return try {
            PDDocument.load(inputFile, password).use { doc ->
                if (!doc.isEncrypted) {
                    temp.delete()
                    return PdfUnlockResult.NotEncrypted
                }
                val count = doc.numberOfPages
                doc.isAllSecurityToBeRemoved = true
                doc.save(temp)
                if (ImageProcessor.replaceFileAtomically(temp, outputFile)) {
                    PdfUnlockResult.Unlocked(outputFile = outputFile, pageCount = count)
                } else {
                    PdfUnlockResult.Failed
                }
            }
        } catch (_: InvalidPasswordException) {
            temp.delete()
            PdfUnlockResult.WrongPassword
        } catch (_: Exception) {
            temp.delete()
            PdfUnlockResult.Failed
        }
    }

    fun isPdfEncrypted(inputFile: File): Boolean {
        if (!inputFile.exists()) return false
        return try {
            PDDocument.load(inputFile).use { it.isEncrypted }
        } catch (_: InvalidPasswordException) {
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Binary-search Target-KB PDF compressor tailored for government portals (SSC, UPSC, DigiLocker,
     * Passport Seva: 100 KB / 200 KB / 500 KB / 1 MB).
     * Searches across (maxDimensionPx, jpegQuality) tiers to produce the highest visual quality
     * PDF whose final byte size is <= [targetKb] * 1024 bytes.
     */
    fun compressImagesToTargetKbPdf(
        imageFiles: List<File>,
        outputPdfFile: File,
        targetKb: Int
    ): TargetSizePdfResult? {
        val valid = imageFiles.filter { it.exists() && it.length() > 0L }
        if (valid.isEmpty() || targetKb < 20) return null
        val targetBytes = targetKb.toLong() * 1024L

        // Ordered from sharpest resolution down to compact portal-safe resolution
        val resolutionTiers = listOf(1800, 1400, 1100, 850, 650, 480)
        var bestFile: File? = null
        var bestBytes = Long.MAX_VALUE
        var bestQuality = 30
        var bestMaxPx = resolutionTiers.last()

        val scratchDir = File(outputPdfFile.parentFile ?: valid.first().parentFile, ".target_kb_${System.nanoTime()}")
            .apply { mkdirs() }

        try {
            for (maxPx in resolutionTiers) {
                var lowQ = 18
                var highQ = 92
                var tierBestFile: File? = null
                var tierBestBytes = Long.MAX_VALUE
                var tierBestQ = lowQ

                // Quick check at minimum quality for this resolution tier
                val minCandidate = File(scratchDir, "cand_${maxPx}_$lowQ.pdf")
                if (!writeJpegBackedPdf(valid, minCandidate, maxPx, lowQ)) continue
                val minBytes = minCandidate.length()
                if (minBytes < bestBytes) {
                    bestFile?.delete()
                    bestFile = minCandidate
                    bestBytes = minBytes
                    bestQuality = lowQ
                    bestMaxPx = maxPx
                } else {
                    minCandidate.delete()
                }

                if (minBytes > targetBytes) {
                    // Even minimum quality at this resolution exceeds target; step down resolution
                    continue
                }

                // Target is achievable at this resolution tier! Binary search for highest quality <= targetBytes.
                tierBestFile = bestFile
                tierBestBytes = minBytes
                tierBestQ = lowQ
                lowQ += 1

                while (lowQ <= highQ) {
                    val midQ = (lowQ + highQ) / 2
                    val cand = File(scratchDir, "cand_${maxPx}_$midQ.pdf")
                    if (writeJpegBackedPdf(valid, cand, maxPx, midQ)) {
                        val size = cand.length()
                        if (size <= targetBytes) {
                            if (tierBestFile != null && tierBestFile !== bestFile) {
                                tierBestFile.delete()
                            }
                            tierBestFile = cand
                            tierBestBytes = size
                            tierBestQ = midQ
                            lowQ = midQ + 1
                        } else {
                            cand.delete()
                            highQ = midQ - 1
                        }
                    } else {
                        cand.delete()
                        highQ = midQ - 1
                    }
                }

                if (tierBestFile != null && tierBestBytes <= targetBytes) {
                    if (ImageProcessor.replaceFileAtomically(tierBestFile, outputPdfFile)) {
                        return TargetSizePdfResult(
                            outputFile = outputPdfFile,
                            finalBytes = outputPdfFile.length(),
                            targetKb = targetKb,
                            metTarget = outputPdfFile.length() <= targetBytes,
                            finalQuality = tierBestQ,
                            finalMaxPx = maxPx
                        )
                    }
                }
            }

            // Fallback: write smallest achieved candidate even if page count makes exact target impossible
            val fallback = bestFile ?: return null
            return if (ImageProcessor.replaceFileAtomically(fallback, outputPdfFile)) {
                TargetSizePdfResult(
                    outputFile = outputPdfFile,
                    finalBytes = outputPdfFile.length(),
                    targetKb = targetKb,
                    metTarget = outputPdfFile.length() <= targetBytes,
                    finalQuality = bestQuality,
                    finalMaxPx = bestMaxPx
                )
            } else {
                null
            }
        } finally {
            scratchDir.deleteRecursively()
        }
    }

    private fun writeJpegBackedPdf(
        imageFiles: List<File>,
        outputPdf: File,
        maxPx: Int,
        jpegQuality: Int
    ): Boolean {
        return try {
            PDDocument().use { doc ->
                imageFiles.forEach { file ->
                    val bmp = imageProcessor.decodeSampledBitmap(
                        file = file,
                        reqWidth = maxPx,
                        reqHeight = maxPx,
                        preferredConfig = Bitmap.Config.RGB_565
                    ) ?: return@forEach
                    try {
                        val isLandscape = bmp.width > bmp.height
                        val rect = if (isLandscape) {
                            PDRectangle(PDRectangle.A4.height, PDRectangle.A4.width)
                        } else {
                            PDRectangle.A4
                        }
                        val baos = ByteArrayOutputStream()
                        bmp.compress(Bitmap.CompressFormat.JPEG, jpegQuality.coerceIn(12, 95), baos)
                        val pdImage = JPEGFactory.createFromByteArray(doc, baos.toByteArray())

                        val page = PDPage(rect)
                        doc.addPage(page)

                        val scale = minOf(rect.width / bmp.width.toFloat(), rect.height / bmp.height.toFloat())
                        val drawW = bmp.width * scale
                        val drawH = bmp.height * scale
                        val x = (rect.width - drawW) / 2f
                        val y = (rect.height - drawH) / 2f

                        PDPageContentStream(doc, page).use { cs ->
                            cs.drawImage(pdImage, x, y, drawW, drawH)
                        }
                    } finally {
                        bmp.recycle()
                    }
                }
                if (doc.numberOfPages == 0) return false
                doc.save(outputPdf)
            }
            outputPdf.exists() && outputPdf.length() > 0L
        } catch (_: OutOfMemoryError) {
            outputPdf.delete()
            false
        } catch (_: Exception) {
            outputPdf.delete()
            false
        }
    }
}
