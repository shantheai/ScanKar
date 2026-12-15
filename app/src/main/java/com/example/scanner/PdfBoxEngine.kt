package com.example.scanner

import android.graphics.Bitmap
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import kotlinx.coroutines.CancellationException
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.SecureRandom
import javax.inject.Inject
import javax.inject.Singleton

enum class PdfProtectionType {
    NONE,
    PERMISSION_ONLY,
    USER_PASSWORD
}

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
 * - Disk-backed temp-file memory settings on all load/merge operations (OOM resilient)
 * - Lossless vector Merge, Split/Extract/Remove/Reorder, and Rotate (no re-rasterization)
 * - True AES-256 PDF password encryption with distinct random owner password and Unlock PDF decryption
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
            merger.mergeDocuments(MemoryUsageSetting.setupTempFileOnly())
            ImageProcessor.replaceFileAtomically(temp, outputFile)
        } catch (ce: CancellationException) {
            temp.delete()
            throw ce
        } catch (_: OutOfMemoryError) {
            temp.delete()
            false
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
            PDDocument.load(inputFile, MemoryUsageSetting.setupTempFileOnly()).use { source ->
                val total = source.numberOfPages
                val validIndices = oneBasedPageIndices.filter { it in 1..total }
                if (validIndices.isEmpty()) return false
                PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { target ->
                    validIndices.forEach { oneBased ->
                        val srcPage = source.getPage(oneBased - 1)
                        target.importPage(srcPage)
                    }
                    target.save(temp)
                }
            }
            ImageProcessor.replaceFileAtomically(temp, outputFile)
        } catch (ce: CancellationException) {
            temp.delete()
            throw ce
        } catch (_: OutOfMemoryError) {
            temp.delete()
            false
        } catch (_: Exception) {
            temp.delete()
            false
        }
    }

    /**
     * Rotates pages in [inputFile] losslessly via PDF page rotation metadata (must be a multiple of 90°).
     */
    fun rotatePdfLossless(
        inputFile: File,
        degrees: Int,
        outputFile: File,
        oneBasedPagesToRotate: Set<Int>? = null
    ): Boolean {
        if (!inputFile.exists()) return false
        if (degrees % 90 != 0) return false
        val delta = ((degrees % 360) + 360) % 360
        outputFile.parentFile?.mkdirs()
        val temp = File(outputFile.parentFile, "${outputFile.name}.${System.nanoTime()}.tmp")
        return try {
            PDDocument.load(inputFile, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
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
        } catch (ce: CancellationException) {
            temp.delete()
            throw ce
        } catch (_: OutOfMemoryError) {
            temp.delete()
            false
        } catch (_: Exception) {
            temp.delete()
            false
        }
    }

    /**
     * Protects [inputFile] with genuine AES-256 PDF standard security encryption so the exported
     * PDF requires [userPassword] in any PDF reader outside ScanKaro.
     * When [ownerPassword] is omitted or blank, a cryptographically random 32-byte owner secret is
     * generated so [AccessPermission.setCanModify] = false is enforced rather than bypassed by the
     * user password.
     */
    fun encryptPdfAes256(
        inputFile: File,
        outputFile: File,
        userPassword: String,
        ownerPassword: String? = null,
        allowContentExtraction: Boolean = true
    ): Boolean {
        if (!inputFile.exists() || userPassword.isBlank()) return false
        val effectiveOwnerPassword = if (!ownerPassword.isNullOrBlank()) {
            ownerPassword
        } else {
            generateRandomOwnerPassword()
        }
        outputFile.parentFile?.mkdirs()
        val temp = File(outputFile.parentFile, "${outputFile.name}.${System.nanoTime()}.tmp")
        return try {
            PDDocument.load(inputFile, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
                val accessPermission = AccessPermission().apply {
                    setCanPrint(true)
                    setCanExtractContent(allowContentExtraction)
                    setCanModify(false)
                }
                val policy = StandardProtectionPolicy(effectiveOwnerPassword, userPassword, accessPermission).apply {
                    encryptionKeyLength = 256
                    isPreferAES = true
                }
                doc.protect(policy)
                doc.save(temp)
            }
            ImageProcessor.replaceFileAtomically(temp, outputFile)
        } catch (ce: CancellationException) {
            temp.delete()
            throw ce
        } catch (_: OutOfMemoryError) {
            temp.delete()
            false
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
            PDDocument.load(inputFile, password, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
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
        } catch (ce: CancellationException) {
            temp.delete()
            throw ce
        } catch (_: InvalidPasswordException) {
            temp.delete()
            PdfUnlockResult.WrongPassword
        } catch (_: OutOfMemoryError) {
            temp.delete()
            PdfUnlockResult.Failed
        } catch (_: Exception) {
            temp.delete()
            PdfUnlockResult.Failed
        }
    }

    /**
     * SEC-04: Distinguishes unencrypted PDFs, owner/permission-only restricted PDFs (empty user
     * password), and user-password-protected PDFs so Unlock PDF can present accurate UI.
     */
    fun inspectPdfProtection(inputFile: File): PdfProtectionType {
        if (!inputFile.exists()) return PdfProtectionType.NONE
        return try {
            PDDocument.load(inputFile, "", MemoryUsageSetting.setupTempFileOnly()).use { doc ->
                if (doc.isEncrypted) PdfProtectionType.PERMISSION_ONLY else PdfProtectionType.NONE
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: InvalidPasswordException) {
            PdfProtectionType.USER_PASSWORD
        } catch (_: OutOfMemoryError) {
            PdfProtectionType.NONE
        } catch (_: Exception) {
            PdfProtectionType.NONE
        }
    }

    fun isPdfEncrypted(inputFile: File): Boolean =
        inspectPdfProtection(inputFile) != PdfProtectionType.NONE

    /**
     * Binary-search Target-KB PDF compressor tailored for government portals (SSC, UPSC, DigiLocker,
     * Passport Seva: 100 KB / 200 KB / 500 KB / 1 MB).
     * Searches across (maxDimensionPx, jpegQuality) tiers to produce the highest visual quality
     * PDF whose final byte size is <= [targetKb] * 1024 bytes.
     */
    fun compressImagesToTargetKbPdf(
        imageFiles: List<File>,
        outputPdfFile: File,
        targetKb: Int,
        checkCancelled: () -> Unit = {},
        onProgress: (tierIndex: Int, totalTiers: Int, pagesDone: Int, totalPages: Int) -> Unit = { _, _, _, _ -> }
    ): TargetSizePdfResult? {
        val valid = imageFiles.filter { it.exists() && it.length() > 0L }
        if (valid.isEmpty() || targetKb < 20) return null
        val targetBytes = targetKb.toLong() * 1024L

        // Ordered from sharpest resolution down to compact portal-safe resolution
        val resolutionTiers = listOf(1800, 1400, 1100, 850, 650, 480)
        val totalTiers = resolutionTiers.size
        var bestFallbackFile: File? = null
        var bestFallbackBytes = Long.MAX_VALUE
        var bestFallbackQuality = 18
        var bestFallbackMaxPx = resolutionTiers.last()

        val scratchDir = File(outputPdfFile.parentFile ?: valid.first().parentFile, ".target_kb_${System.nanoTime()}")
            .apply { mkdirs() }

        try {
            for ((tierIdx, maxPx) in resolutionTiers.withIndex()) {
                checkCancelled()
                val tierNum = tierIdx + 1
                var lowQ = 18
                var highQ = 92

                // Quick check at minimum quality for this resolution tier
                val minCandidate = File(scratchDir, "cand_${maxPx}_$lowQ.pdf")
                val minOk = writeJpegBackedPdf(valid, minCandidate, maxPx, lowQ, checkCancelled) { done, total ->
                    onProgress(tierNum, totalTiers, done, total)
                }
                if (!minOk) {
                    minCandidate.delete()
                    continue
                }
                val minBytes = minCandidate.length()

                if (minBytes > targetBytes) {
                    // Even minimum quality at this resolution exceeds target; track smallest fallback and step down
                    if (minBytes < bestFallbackBytes) {
                        bestFallbackFile?.delete()
                        bestFallbackFile = minCandidate
                        bestFallbackBytes = minBytes
                        bestFallbackQuality = lowQ
                        bestFallbackMaxPx = maxPx
                    } else {
                        minCandidate.delete()
                    }
                    continue
                }

                // Target is achievable at THIS resolution tier! Binary search for highest quality <= targetBytes.
                var tierBestFile: File = minCandidate
                var tierBestBytes = minBytes
                var tierBestQ = lowQ
                lowQ += 1

                while (lowQ <= highQ) {
                    checkCancelled()
                    val midQ = (lowQ + highQ) / 2
                    val cand = File(scratchDir, "cand_${maxPx}_$midQ.pdf")
                    val candOk = writeJpegBackedPdf(valid, cand, maxPx, midQ, checkCancelled) { done, total ->
                        onProgress(tierNum, totalTiers, done, total)
                    }
                    if (candOk) {
                        val size = cand.length()
                        if (size <= targetBytes) {
                            tierBestFile.delete()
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

                if (tierBestBytes <= targetBytes && ImageProcessor.replaceFileAtomically(tierBestFile, outputPdfFile)) {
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

            // Fallback: write smallest achieved candidate even if page count makes exact target impossible
            val fallback = bestFallbackFile ?: return null
            return if (ImageProcessor.replaceFileAtomically(fallback, outputPdfFile)) {
                TargetSizePdfResult(
                    outputFile = outputPdfFile,
                    finalBytes = outputPdfFile.length(),
                    targetKb = targetKb,
                    metTarget = outputPdfFile.length() <= targetBytes,
                    finalQuality = bestFallbackQuality,
                    finalMaxPx = bestFallbackMaxPx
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
        jpegQuality: Int,
        checkCancelled: () -> Unit,
        onPageDone: (pagesDone: Int, totalPages: Int) -> Unit = { _, _ -> }
    ): Boolean {
        return try {
            val total = imageFiles.size
            PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { doc ->
                imageFiles.forEachIndexed { idx, file ->
                    checkCancelled()
                    val bmp = imageProcessor.decodeSampledBitmap(
                        file = file,
                        reqWidth = maxPx,
                        reqHeight = maxPx,
                        preferredConfig = Bitmap.Config.RGB_565
                    ) ?: return false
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
                    onPageDone(idx + 1, total)
                }
                if (doc.numberOfPages != total) return false
                doc.save(outputPdf)
            }
            outputPdf.exists() && outputPdf.length() > 0L
        } catch (ce: CancellationException) {
            outputPdf.delete()
            throw ce
        } catch (_: OutOfMemoryError) {
            outputPdf.delete()
            false
        } catch (_: Exception) {
            outputPdf.delete()
            false
        }
    }

    private fun generateRandomOwnerPassword(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        val hex = StringBuilder(64)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            hex.append(HEX_CHARS[v ushr 4])
            hex.append(HEX_CHARS[v and 0x0F])
        }
        return hex.toString()
    }

    companion object {
        private val HEX_CHARS = "0123456789abcdef".toCharArray()
    }
}
