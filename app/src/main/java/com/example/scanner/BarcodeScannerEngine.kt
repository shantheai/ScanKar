package com.example.scanner

import android.content.Context
import android.net.Uri
import com.example.data.model.BarcodeDetection
import com.example.data.model.BarcodeKind
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

sealed interface BarcodeScanResult {
    data class Success(val detections: List<BarcodeDetection>) : BarcodeScanResult
    data class Error(val cause: Throwable? = null) : BarcodeScanResult
}

/**
 * 100% offline on-device QR and barcode detector powered by bundled ML Kit Barcode Scanning.
 * Supports explicit resource cleanup on memory pressure while lazily re-opening on next scan.
 */
@Singleton
class BarcodeScannerEngine @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val lock = Any()
    private var scannerInstance: BarcodeScanner? = null

    private fun getOrCreateScanner(): BarcodeScanner = synchronized(lock) {
        scannerInstance ?: BarcodeScanning.getClient().also { scannerInstance = it }
    }

    fun close() {
        synchronized(lock) {
            runCatching { scannerInstance?.close() }
            scannerInstance = null
        }
    }

    suspend fun scanImageFile(file: File): BarcodeScanResult = withContext(Dispatchers.IO) {
        if (!file.exists() || file.length() <= 0L) {
            return@withContext BarcodeScanResult.Error(IllegalArgumentException("Image file missing or empty"))
        }
        try {
            val image = InputImage.fromFilePath(context, Uri.fromFile(file))
            BarcodeScanResult.Success(scanInputImage(image))
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            BarcodeScanResult.Error(e)
        }
    }

    suspend fun scanUri(uri: Uri): BarcodeScanResult = withContext(Dispatchers.IO) {
        try {
            val image = InputImage.fromFilePath(context, uri)
            BarcodeScanResult.Success(scanInputImage(image))
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            BarcodeScanResult.Error(e)
        }
    }

    private suspend fun scanInputImage(image: InputImage): List<BarcodeDetection> {
        val results = getOrCreateScanner().process(image).await()
        return results.mapNotNull { barcode ->
            val raw = barcode.rawValue?.trim().orEmpty()
            val display = barcode.displayValue?.trim().orEmpty().ifBlank { raw }
            if (raw.isEmpty() && display.isEmpty()) return@mapNotNull null

            BarcodeDetection(
                rawValue = raw.ifBlank { display },
                displayValue = display,
                formatLabel = formatToLabel(barcode.format),
                kind = classifyBarcode(raw, barcode.valueType)
            )
        }.distinctBy { it.rawValue }
    }

    companion object {
        fun classifyBarcode(rawValue: String, mlKitValueType: Int): BarcodeKind {
            val lower = rawValue.trim().lowercase()
            return when {
                lower.startsWith("upi://") -> BarcodeKind.UPI
                mlKitValueType == Barcode.TYPE_URL ||
                    lower.startsWith("http://") ||
                    lower.startsWith("https://") -> BarcodeKind.URL
                mlKitValueType == Barcode.TYPE_PHONE ||
                    lower.startsWith("tel:") -> BarcodeKind.PHONE
                mlKitValueType == Barcode.TYPE_EMAIL ||
                    lower.startsWith("mailto:") -> BarcodeKind.EMAIL
                else -> BarcodeKind.TEXT
            }
        }

        private fun formatToLabel(format: Int): String = when (format) {
            Barcode.FORMAT_QR_CODE -> "QR Code"
            Barcode.FORMAT_EAN_13 -> "EAN-13"
            Barcode.FORMAT_EAN_8 -> "EAN-8"
            Barcode.FORMAT_UPC_A -> "UPC-A"
            Barcode.FORMAT_UPC_E -> "UPC-E"
            Barcode.FORMAT_CODE_128 -> "Code 128"
            Barcode.FORMAT_CODE_39 -> "Code 39"
            Barcode.FORMAT_PDF417 -> "PDF417"
            Barcode.FORMAT_DATA_MATRIX -> "Data Matrix"
            Barcode.FORMAT_AZTEC -> "Aztec"
            else -> "Barcode"
        }
    }
}
