package com.example.scanner

import android.content.Context
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Prints any locally generated ScanKaro PDF through the native Android Print Framework,
 * reporting the true page count, honoring requested [PageRange] selections via PDFBox,
 * and performing PDF stream writes asynchronously off the main thread with cancellation support.
 */
object DocumentPrintHelper {

    // BUG-16: Bounded, auto-expiring daemon executor avoids leaking a permanent static thread.
    private val printExecutor: ThreadPoolExecutor = ThreadPoolExecutor(
        1,
        1,
        30L,
        TimeUnit.SECONDS,
        LinkedBlockingQueue(16),
        ThreadFactory { runnable ->
            Thread(runnable, "ScanKaro-Print").apply { isDaemon = true }
        }
    ).apply {
        allowCoreThreadTimeOut(true)
    }

    fun printPdfFile(context: Context, pdfFile: File, jobTitle: String): Boolean {
        if (!pdfFile.exists() || pdfFile.length() == 0L) return false
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return false
        val safeTitle = SmartNameGenerator.sanitizeFileName(jobTitle)
        val adapter = LocalPdfPrintAdapter(pdfFile = pdfFile, documentName = "$safeTitle.pdf")
        return try {
            printManager.print("ScanKaro_$safeTitle", adapter, PrintAttributes.Builder().build())
            true
        } catch (_: Exception) {
            false
        }
    }

    internal fun readPdfPageCount(pdfFile: File): Int {
        if (!pdfFile.exists() || pdfFile.length() <= 0L) return PrintDocumentInfo.PAGE_COUNT_UNKNOWN
        return try {
            PDDocument.load(pdfFile, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
                doc.numberOfPages.takeIf { it > 0 } ?: PrintDocumentInfo.PAGE_COUNT_UNKNOWN
            }
        } catch (_: Exception) {
            PrintDocumentInfo.PAGE_COUNT_UNKNOWN
        }
    }

    internal fun resolveSelectedPageIndices(
        ranges: Array<out PageRange>,
        totalPages: Int
    ): List<Int> {
        if (totalPages <= 0) return emptyList()
        if (ranges.isEmpty()) return (0 until totalPages).toList()
        val selected = linkedSetOf<Int>()
        for (range in ranges) {
            if (range == PageRange.ALL_PAGES) {
                return (0 until totalPages).toList()
            }
            if (range.start >= totalPages || range.end < 0 || range.end < range.start) {
                continue
            }
            val start = range.start.coerceAtLeast(0)
            val end = range.end.coerceAtMost(totalPages - 1)
            for (idx in start..end) {
                selected.add(idx)
            }
        }
        return selected.sorted()
    }

    internal fun toContiguousPageRanges(indices: List<Int>): Array<PageRange> {
        if (indices.isEmpty()) return emptyArray()
        val ranges = mutableListOf<PageRange>()
        var rangeStart = indices.first()
        var prev = rangeStart
        for (i in 1 until indices.size) {
            val cur = indices[i]
            if (cur == prev + 1) {
                prev = cur
            } else {
                ranges.add(PageRange(rangeStart, prev))
                rangeStart = cur
                prev = cur
            }
        }
        ranges.add(PageRange(rangeStart, prev))
        return ranges.toTypedArray()
    }

    /**
     * Writes either the full PDF (fast zero-copy stream) or the exact requested [PageRange] subset
     * to [output], returning the written [PageRange] array or null if cancelled/empty.
     */
    internal fun writeSelectedPagesToStream(
        pdfFile: File,
        ranges: Array<out PageRange>,
        output: OutputStream,
        isCancelled: () -> Boolean = { false }
    ): Array<PageRange>? {
        val totalPages = readPdfPageCount(pdfFile)
        val selectedIndices = if (totalPages > 0) {
            resolveSelectedPageIndices(ranges, totalPages)
        } else {
            emptyList()
        }
        val writeAll = totalPages <= 0 ||
            (selectedIndices.size == totalPages && selectedIndices.firstOrNull() == 0 && selectedIndices.lastOrNull() == totalPages - 1)

        if (writeAll) {
            val buffer = ByteArray(16 * 1024)
            FileInputStream(pdfFile).use { input ->
                while (true) {
                    if (isCancelled()) return null
                    val read = input.read(buffer)
                    if (read == -1) break
                    output.write(buffer, 0, read)
                }
                output.flush()
            }
            return arrayOf(PageRange.ALL_PAGES)
        }

        if (selectedIndices.isEmpty()) return null
        PDDocument.load(pdfFile, MemoryUsageSetting.setupTempFileOnly()).use { sourceDoc ->
            PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { subsetDoc ->
                for (pageIndex in selectedIndices) {
                    if (isCancelled()) return null
                    if (pageIndex in 0 until sourceDoc.numberOfPages) {
                        subsetDoc.importPage(sourceDoc.getPage(pageIndex))
                    }
                }
                if (subsetDoc.numberOfPages == 0 || isCancelled()) return null
                subsetDoc.save(output)
                output.flush()
            }
        }
        return toContiguousPageRanges(selectedIndices)
    }

    private class LocalPdfPrintAdapter(
        private val pdfFile: File,
        private val documentName: String
    ) : PrintDocumentAdapter() {

        override fun onLayout(
            oldAttributes: PrintAttributes?,
            newAttributes: PrintAttributes,
            cancellationSignal: CancellationSignal?,
            callback: LayoutResultCallback,
            extras: Bundle?
        ) {
            if (cancellationSignal?.isCanceled == true) {
                callback.onLayoutCancelled()
                return
            }
            printExecutor.execute {
                if (cancellationSignal?.isCanceled == true) {
                    callback.onLayoutCancelled()
                    return@execute
                }
                val pageCount = readPdfPageCount(pdfFile)
                val info = PrintDocumentInfo.Builder(documentName)
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .setPageCount(pageCount)
                    .build()
                callback.onLayoutFinished(info, true)
            }
        }

        override fun onWrite(
            pages: Array<out PageRange>,
            destination: ParcelFileDescriptor,
            cancellationSignal: CancellationSignal?,
            callback: WriteResultCallback
        ) {
            if (cancellationSignal?.isCanceled == true) {
                callback.onWriteCancelled()
                return
            }
            printExecutor.execute {
                try {
                    val writtenRanges = FileOutputStream(destination.fileDescriptor).use { output ->
                        writeSelectedPagesToStream(
                            pdfFile = pdfFile,
                            ranges = pages,
                            output = output,
                            isCancelled = { cancellationSignal?.isCanceled == true }
                        )
                    }
                    when {
                        cancellationSignal?.isCanceled == true -> callback.onWriteCancelled()
                        writtenRanges == null || writtenRanges.isEmpty() -> callback.onWriteFailed("No pages selected")
                        else -> callback.onWriteFinished(writtenRanges)
                    }
                } catch (e: Exception) {
                    if (cancellationSignal?.isCanceled == true) {
                        callback.onWriteCancelled()
                    } else {
                        callback.onWriteFailed(e.message)
                    }
                }
            }
        }
    }
}
