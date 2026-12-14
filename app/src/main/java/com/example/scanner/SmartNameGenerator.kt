package com.example.scanner

import com.example.data.model.DocumentType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Offline OCR-aware Smart Name Generator.
 * Inspects OCR text (English & Hindi/Devanagari) for official document types (Aadhaar, PAN, Passport,
 * Driving License, Invoices, Bills, Receipts, Marksheets, Certificates), reference numbers,
 * dates, and prominent headers before falling back to DocType_MonthYear.
 */
object SmartNameGenerator {

    private val INVOICE_NO_REGEX = Regex(
        """(?i)(?:inv(?:oice)?|bill|receipt|order|ref)[ \t]*(?:no\.?|number|#|:)[ \t]*([A-Z0-9/-]*\d[A-Z0-9/-]{1,13})"""
    )
    private val DATE_REGEX = Regex(
        """\b(\d{1,2}[-/.]\d{1,2}[-/.](?:19|20)\d{2}|(?:19|20)\d{2}[-/.]\d{1,2}[-/.]\d{1,2})\b"""
    )
    private val PAN_PATTERN = Regex("""\b[A-Z]{5}[0-9]{4}[A-Z]\b""")
    private val AADHAAR_PATTERN = Regex("""\b\d{4}\s+\d{4}\s+\d{4}\b""")

    // Unicode-aware token boundaries (ASCII \b fails on Devanagari / non-ASCII scripts!)
    private fun unicodeWordPattern(alternation: String): Regex =
        Regex("""(?iu)(?:^|[^\p{L}\p{N}])(?:$alternation)(?:$|[^\p{L}\p{N}])""")

    private val DOC_PATTERNS: List<Pair<Regex, String>> = listOf(
        unicodeWordPattern("""aadhaar|aadhar|uidai|unique identification|आधार""") to "Aadhaar_Card",
        unicodeWordPattern("""income tax department|permanent account number|पैन""") to "PAN_Card",
        unicodeWordPattern("""passport|republic of india[^\n]{0,40}passport|पासपोर्ट""") to "Passport",
        unicodeWordPattern("""driving licen[cs]e|union of india[^\n]{0,40}driving""") to "Driving_License",
        unicodeWordPattern("""election commission|voter(?:\s+id|\s+card)?|epic\s*(?:no\.?|number|id|#|:)""") to "Voter_ID",
        unicodeWordPattern("""tax invoice|gstin|gst invoice|बीजक""") to "Tax_Invoice",
        unicodeWordPattern("""electricity bill|power supply|water bill|broadband bill|बिजली बिल""") to "Utility_Bill",
        unicodeWordPattern("""invoice|bill to|amount due""") to "Invoice",
        unicodeWordPattern("""receipt|payment received|रसीद""") to "Receipt",
        unicodeWordPattern("""marksheet|marks statement|grade card|board of secondary|cbse|icse""") to "Marksheet",
        unicodeWordPattern("""certificate|certify that|प्रमाण पत्र""") to "Certificate",
        Regex("""(?iu)(?:^|[^\p{L}\p{N}])(?:prescription|rx|hospital|clinic|diagnostic)(?:$|[^\p{L}\p{N}])|(?:^|[^\p{L}\p{N}])dr\.(?:\s|$)""") to "Medical_Record",
        unicodeWordPattern("""bank statement|account summary|ifsc|passbook""") to "Bank_Statement",
        unicodeWordPattern("""rent agreement|lease agreement|contract|affidavit""") to "Agreement"
    )

    fun suggestName(
        documentTitle: String?,
        docType: DocumentType,
        folderName: String? = null,
        timestampMillis: Long = System.currentTimeMillis(),
        ocrText: String = ""
    ): String {
        val trimmedTitle = documentTitle?.trim().orEmpty()
        val isGenericTitle = trimmedTitle.isBlank() ||
            trimmedTitle.startsWith("Scan ", ignoreCase = true) ||
            trimmedTitle.startsWith("ScanKaro ", ignoreCase = true) ||
            trimmedTitle.startsWith("स्कैन ", ignoreCase = true)

        if (!isGenericTitle) {
            return sanitizeFileName(trimmedTitle)
        }

        if (ocrText.isNotBlank()) {
            val fromOcr = suggestNameFromOcr(
                ocrText = ocrText,
                docType = docType,
                timestampMillis = timestampMillis
            )
            if (fromOcr != null) return fromOcr
        }

        val monthYear = SimpleDateFormat("MMMMyyyy", Locale.ENGLISH).format(Date(timestampMillis))
        val prefix = when {
            docType == DocumentType.TABLE -> "Table"
            docType == DocumentType.ID_CARD -> "ID_Card"
            folderName?.equals("Bills", ignoreCase = true) == true -> "Bill"
            folderName?.equals("Receipts", ignoreCase = true) == true -> "Receipt"
            folderName?.equals("Notes", ignoreCase = true) == true -> "Notes"
            folderName?.equals("IDs", ignoreCase = true) == true -> "ID_Doc"
            docType == DocumentType.TEXT -> "Notes"
            else -> "Document"
        }
        return sanitizeFileName("${prefix}_$monthYear")
    }

    /**
     * Derives an informative document title directly from offline OCR text using Indian & general
     * document templates, invoice/bill numbers, embedded dates, or clean top heading lines.
     */
    fun suggestNameFromOcr(
        ocrText: String,
        docType: DocumentType = DocumentType.DOCUMENT,
        timestampMillis: Long = System.currentTimeMillis()
    ): String? {
        val cleaned = ocrText.trim()
        if (cleaned.length < 4) return null

        val matchedCategory = DOC_PATTERNS.firstOrNull { (regex, _) -> regex.containsMatchIn(cleaned) }?.second
            ?: when {
                PAN_PATTERN.containsMatchIn(cleaned) -> "PAN_Card"
                AADHAAR_PATTERN.containsMatchIn(cleaned) -> "Aadhaar_Card"
                else -> null
            }

        val invoiceNo = INVOICE_NO_REGEX.find(cleaned)?.groupValues?.getOrNull(1)
            ?.replace('/', '-')
            ?.trim('-', '.', ' ')
            ?.take(14)

        val dateToken = DATE_REGEX.find(cleaned)?.groupValues?.getOrNull(1)
            ?.replace('/', '-')
            ?.replace('.', '-')

        val fallbackMonthYear = SimpleDateFormat("MMMMyyyy", Locale.ENGLISH).format(Date(timestampMillis))

        if (matchedCategory != null) {
            val suffix = when {
                !invoiceNo.isNullOrBlank() -> invoiceNo
                !dateToken.isNullOrBlank() -> dateToken
                else -> fallbackMonthYear
            }
            return sanitizeFileName("${matchedCategory}_$suffix")
        }

        // Fall back to the first clean, readable heading line from OCR
        val headerLine = cleaned.lines()
            .map { it.trim() }
            .firstOrNull { line ->
                line.length in 5..46 &&
                    line.count { it.isLetter() } >= 4 &&
                    !line.startsWith("http", ignoreCase = true)
            }
        if (headerLine != null) {
            val base = headerLine.split(Regex("\\s+")).take(5).joinToString("_")
            return sanitizeFileName(if (!dateToken.isNullOrBlank()) "${base}_$dateToken" else base)
        }

        return null
    }

    fun sanitizeFileName(raw: String): String {
        val cleaned = raw.trim()
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .replace(Regex("\\s+"), "_")
            .replace(Regex("_+"), "_")
            .trim('_', '.')
        val truncated = truncateByCodePoints(cleaned, 64).trim('_', '.')
        return truncated.ifBlank { "ScanKaro_Document" }
    }

    internal fun truncateByCodePoints(input: String, maxCodePoints: Int): String {
        if (maxCodePoints <= 0 || input.isEmpty()) return ""
        val sb = StringBuilder(minOf(input.length, maxCodePoints * 2))
        var i = 0
        var count = 0
        while (i < input.length && count < maxCodePoints) {
            val cp = input.codePointAt(i)
            sb.appendCodePoint(cp)
            i += Character.charCount(cp)
            count++
        }
        return sb.toString()
    }

    fun sanitizeFileNameWithExtension(rawWithExt: String): String {
        val dotIndex = rawWithExt.lastIndexOf('.')
        if (dotIndex <= 0 || dotIndex >= rawWithExt.length - 1) {
            return sanitizeFileName(rawWithExt)
        }
        val base = sanitizeFileName(rawWithExt.substring(0, dotIndex))
        val ext = rawWithExt.substring(dotIndex + 1)
            .filter { it.isLetterOrDigit() }
            .lowercase()
            .take(8)
        return if (ext.isBlank()) base else "$base.$ext"
    }
}
