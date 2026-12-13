package com.example.data.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DevicePdfManagerTest {

    @Test
    fun isCandidatePdfFile_filtersExtensionsHiddenAndEmptyFiles() {
        assertTrue(DevicePdfManager.isCandidatePdfFile("invoice.pdf", 4096L))
        assertTrue(DevicePdfManager.isCandidatePdfFile("REPORT.PDF", 120L))
        assertFalse(DevicePdfManager.isCandidatePdfFile("empty.pdf", 0L))
        assertFalse(DevicePdfManager.isCandidatePdfFile(".hidden.pdf", 2048L))
        assertFalse(DevicePdfManager.isCandidatePdfFile("photo.jpg", 4096L))
    }

    @Test
    fun shouldSkipDirectory_skipsProtectedAndHiddenPaths() {
        assertTrue(DevicePdfManager.shouldSkipDirectory(".thumbnails", "/storage/emulated/0/.thumbnails"))
        assertTrue(DevicePdfManager.shouldSkipDirectory("data", "/storage/emulated/0/Android/data"))
        assertTrue(DevicePdfManager.shouldSkipDirectory("obb", "/storage/emulated/0/Android/obb/com.app"))
        assertFalse(DevicePdfManager.shouldSkipDirectory("Download", "/storage/emulated/0/Download"))
    }

    @Test
    fun classifySourceLabel_mapsCommonStorageFolders() {
        assertEquals("WhatsApp", DevicePdfManager.classifySourceLabel("/storage/emulated/0/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Documents/bill.pdf"))
        assertEquals("Downloads", DevicePdfManager.classifySourceLabel("/storage/emulated/0/Download/ticket.pdf"))
        assertEquals("Documents", DevicePdfManager.classifySourceLabel("/storage/emulated/0/Documents/notes.pdf"))
        assertEquals("Telegram", DevicePdfManager.classifySourceLabel("/storage/emulated/0/Telegram/Telegram Documents/book.pdf"))
        assertEquals("Device", DevicePdfManager.classifySourceLabel("/storage/emulated/0/Custom/file.pdf"))
    }

    @Test
    fun filterDevicePdfs_matchesByNameOrSourceLabel() {
        val items = listOf(
            DevicePdfItem("/Download/tax.pdf", "tax.pdf", "Downloads", 1024L, 100L),
            DevicePdfItem("/WhatsApp/resume.pdf", "resume.pdf", "WhatsApp", 2048L, 200L)
        )
        assertEquals(2, DevicePdfManager.filterDevicePdfs(items, "").size)
        assertEquals(1, DevicePdfManager.filterDevicePdfs(items, "tax").size)
        assertEquals(1, DevicePdfManager.filterDevicePdfs(items, "whatsapp").size)
        assertEquals(0, DevicePdfManager.filterDevicePdfs(items, "invoice").size)
    }

    @Test
    fun combineDisplayPath_doesNotDoubleAppendFileName() {
        assertEquals(
            "Download/invoice.pdf",
            DevicePdfManager.combineDisplayPath("Download/", "invoice.pdf")
        )
        assertEquals(
            "/storage/emulated/0/Download/invoice.pdf",
            DevicePdfManager.combineDisplayPath("/storage/emulated/0/Download/invoice.pdf", "invoice.pdf")
        )
        assertEquals(
            "invoice.pdf",
            DevicePdfManager.combineDisplayPath("", "invoice.pdf")
        )
    }
}
