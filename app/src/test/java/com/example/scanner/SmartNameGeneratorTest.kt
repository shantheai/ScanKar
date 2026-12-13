package com.example.scanner

import com.example.data.model.DocumentType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class SmartNameGeneratorTest {

    @Test
    fun `suggestName formats generic table scan as Table_MonthYear`() {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            set(2026, Calendar.DECEMBER, 12, 10, 0, 0)
        }
        val name = SmartNameGenerator.suggestName(
            documentTitle = "Scan 12 Dec, 10:00",
            docType = DocumentType.TABLE,
            timestampMillis = cal.timeInMillis
        )
        assertEquals("Table_December2026", name)
    }

    @Test
    fun `suggestName preserves custom Hindi document titles safely`() {
        val name = SmartNameGenerator.suggestName(
            documentTitle = "बिजली बिल / दिसंबर*",
            docType = DocumentType.DOCUMENT
        )
        assertTrue(name.contains("बिजली_बिल"))
        assertTrue(!name.contains("/"))
        assertTrue(!name.contains("*"))
    }

    @Test
    fun `sanitizeFileNameWithExtension strips illegal characters while preserving extension`() {
        val safe = SmartNameGenerator.sanitizeFileNameWithExtension("Tax:2026/Report?.pdf")
        assertEquals("Tax_2026_Report.pdf", safe)
    }

    @Test
    fun `suggestNameFromOcr detects Indian ID and bill keywords with vendor and date`() {
        val aadhaar = SmartNameGenerator.suggestNameFromOcr(
            "Unique Identification Authority of India\nGovernment of India\nAadhaar\n1234 5678 9012"
        )
        assertTrue(aadhaar != null && aadhaar.contains("Aadhaar", ignoreCase = true))

        val bill = SmartNameGenerator.suggestNameFromOcr(
            "BESCOM Electricity Bill\nDate: 14/03/2026\nTotal Amount Rs 1450"
        )
        assertTrue(bill != null && bill.contains("Bill", ignoreCase = true))
        assertTrue(bill != null && bill.contains("2026"))

        val pan = SmartNameGenerator.suggestNameFromOcr(
            "INCOME TAX DEPARTMENT\nPermanent Account Number Card\nABCDE1234F"
        )
        assertTrue(pan != null && pan.contains("PAN", ignoreCase = true))
    }
}
