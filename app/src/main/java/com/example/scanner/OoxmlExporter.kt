package com.example.scanner

import com.example.data.model.TableData
import kotlinx.coroutines.CancellationException
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pure Kotlin, zero-dependency OOXML writer producing valid Excel (.xlsx), Word (.docx),
 * and UTF-8 plain text (.txt) files completely offline.
 */
@Singleton
class OoxmlExporter @Inject constructor() {

    /**
     * Writes a genuine multi-sheet OOXML Excel (.xlsx) workbook:
     * - Sheet 1 ("Table"): extracted headers & rows with strict numeric/string typing and bold styled header row.
     * - Sheet 2 ("Info"): clean document metadata (title, rows, columns, optional template).
     */
    fun writeXlsx(
        table: TableData,
        documentTitle: String,
        metadata: Map<String, String>,
        outputFile: File
    ): Boolean {
        val norm = table.normalized()
        outputFile.parentFile?.mkdirs()
        val tempFile = File(outputFile.parentFile, "${outputFile.name}.${System.nanoTime()}.tmp")
        return try {
            ZipOutputStream(FileOutputStream(tempFile)).use { zip ->
                writeZipEntry(zip, "[Content_Types].xml", XLSX_CONTENT_TYPES)
                writeZipEntry(zip, "_rels/.rels", ROOT_RELS)
                writeZipEntry(zip, "xl/workbook.xml", XLSX_WORKBOOK)
                writeZipEntry(zip, "xl/_rels/workbook.xml.rels", XLSX_WORKBOOK_RELS)
                writeZipEntry(zip, "xl/styles.xml", XLSX_STYLES)
                writeZipEntry(zip, "xl/worksheets/sheet1.xml", buildDataSheetXml(norm))
                writeZipEntry(zip, "xl/worksheets/sheet2.xml", buildMetadataSheetXml(documentTitle, norm, metadata))
            }
            ImageProcessor.replaceFileAtomically(tempFile, outputFile)
        } catch (ce: CancellationException) {
            tempFile.delete()
            throw ce
        } catch (_: Exception) {
            tempFile.delete()
            false
        }
    }

    /**
     * Writes a genuine OOXML Word (.docx) document containing title, text paragraphs,
     * and an optional formatted Word table.
     */
    fun writeDocx(
        title: String,
        paragraphs: List<String>,
        table: TableData?,
        outputFile: File
    ): Boolean {
        outputFile.parentFile?.mkdirs()
        val tempFile = File(outputFile.parentFile, "${outputFile.name}.${System.nanoTime()}.tmp")
        return try {
            ZipOutputStream(FileOutputStream(tempFile)).use { zip ->
                writeZipEntry(zip, "[Content_Types].xml", DOCX_CONTENT_TYPES)
                writeZipEntry(zip, "_rels/.rels", DOCX_ROOT_RELS)
                writeZipEntry(zip, "docProps/core.xml", buildDocxCorePropsXml(title))
                writeZipEntry(zip, "docProps/app.xml", DOCX_APP_PROPS)
                writeZipEntry(zip, "word/document.xml", buildDocxDocumentXml(title, paragraphs, table))
            }
            ImageProcessor.replaceFileAtomically(tempFile, outputFile)
        } catch (ce: CancellationException) {
            tempFile.delete()
            throw ce
        } catch (_: Exception) {
            tempFile.delete()
            false
        }
    }

    fun writeTxt(
        title: String,
        plainText: String,
        table: TableData?,
        outputFile: File
    ): Boolean {
        outputFile.parentFile?.mkdirs()
        val tempFile = File(outputFile.parentFile, "${outputFile.name}.${System.nanoTime()}.tmp")
        return try {
            val content = buildString {
                appendLine(title.trim())
                appendLine()
                if (table != null && !table.isEmpty()) {
                    appendLine(table.toTabSeparatedText())
                    if (plainText.isNotBlank()) {
                        appendLine()
                        appendLine("---")
                        appendLine(plainText.trim())
                    }
                } else {
                    appendLine(plainText.trim())
                }
            }
            tempFile.writeText(content.trimEnd() + "\n", Charsets.UTF_8)
            ImageProcessor.replaceFileAtomically(tempFile, outputFile)
        } catch (ce: CancellationException) {
            tempFile.delete()
            throw ce
        } catch (_: Exception) {
            tempFile.delete()
            false
        }
    }

    private fun buildDataSheetXml(table: TableData): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sb.append("<sheetData>")

        // Header row (Row 1, style s="1" bold shaded)
        sb.append("""<row r="1">""")
        table.headers.forEachIndexed { colIdx, header ->
            val ref = "${columnLetter(colIdx)}1"
            sb.append("""<c r="$ref" t="inlineStr" s="1"><is><t xml:space="preserve">${escapeXml(header)}</t></is></c>""")
        }
        sb.append("</row>")

        // Data rows (Row 2+)
        table.rows.forEachIndexed { rowIdx, row ->
            val excelRow = rowIdx + 2
            sb.append("""<row r="$excelRow">""")
            row.forEachIndexed { colIdx, value ->
                val ref = "${columnLetter(colIdx)}$excelRow"
                val trimmed = value.trim()
                val numeric = parseStrictExcelNumber(trimmed)
                if (numeric != null) {
                    sb.append("""<c r="$ref"><v>$numeric</v></c>""")
                } else {
                    sb.append("""<c r="$ref" t="inlineStr"><is><t xml:space="preserve">${escapeXml(trimmed)}</t></is></c>""")
                }
            }
            sb.append("</row>")
        }

        sb.append("</sheetData></worksheet>")
        return sb.toString()
    }

    private fun buildMetadataSheetXml(
        title: String,
        table: TableData,
        metadata: Map<String, String>
    ): String {
        val rows = buildList {
            add("Field" to "Value")
            add("Document" to title)
            add("Rows" to table.rowCount.toString())
            add("Columns" to table.columnCount.toString())
            table.templateUsed?.takeIf { it.isNotBlank() }?.let { add("Template" to it) }
            metadata.forEach { (k, v) -> if (v.isNotBlank()) add(k to v) }
            add("Application" to "ScanKaro")
        }

        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
        rows.forEachIndexed { idx, (key, value) ->
            val r = idx + 1
            val styleAttr = if (idx == 0) """ s="1"""" else ""
            sb.append("""<row r="$r">""")
            sb.append("""<c r="A$r" t="inlineStr"$styleAttr><is><t xml:space="preserve">${escapeXml(key)}</t></is></c>""")
            sb.append("""<c r="B$r" t="inlineStr"$styleAttr><is><t xml:space="preserve">${escapeXml(value)}</t></is></c>""")
            sb.append("</row>")
        }
        sb.append("</sheetData></worksheet>")
        return sb.toString()
    }

    private fun buildDocxDocumentXml(
        title: String,
        paragraphs: List<String>,
        table: TableData?
    ): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>""")

        // Title paragraph
        sb.append("<w:p><w:r><w:rPr><w:b/><w:sz w:val=\"32\"/></w:rPr>")
        sb.append("<w:t xml:space=\"preserve\">${escapeXml(title.trim())}</w:t></w:r></w:p>")

        // Optional Table with explicit OOXML tblGrid and cell widths (dxa) for Word/LibreOffice fidelity
        if (table != null && !table.isEmpty()) {
            val norm = table.normalized()
            val colCount = norm.headers.size.coerceAtLeast(1)
            val totalTableWidthDxa = 9360 // 6.5 inches (Letter/A4 body width) in twentieths of a point
            val colWidthDxa = (totalTableWidthDxa / colCount).coerceAtLeast(720)

            sb.append("<w:tbl><w:tblPr>")
            sb.append("""<w:tblW w:w="$totalTableWidthDxa" w:type="dxa"/>""")
            sb.append("<w:tblBorders>")
            listOf("top", "left", "bottom", "right", "insideH", "insideV").forEach { side ->
                sb.append("""<w:$side w:val="single" w:sz="4" w:space="0" w:color="BFDBFE"/>""")
            }
            sb.append("</w:tblBorders></w:tblPr>")
            sb.append("<w:tblGrid>")
            repeat(colCount) {
                sb.append("""<w:gridCol w:w="$colWidthDxa"/>""")
            }
            sb.append("</w:tblGrid>")

            // Header row
            sb.append("<w:tr>")
            norm.headers.forEach { header ->
                sb.append("""<w:tc><w:tcPr><w:tcW w:w="$colWidthDxa" w:type="dxa"/></w:tcPr><w:p><w:r><w:rPr><w:b/></w:rPr>""")
                sb.append("<w:t xml:space=\"preserve\">${escapeXml(header)}</w:t></w:r></w:p></w:tc>")
            }
            sb.append("</w:tr>")

            // Data rows
            norm.rows.forEach { row ->
                sb.append("<w:tr>")
                row.forEach { cell ->
                    sb.append("""<w:tc><w:tcPr><w:tcW w:w="$colWidthDxa" w:type="dxa"/></w:tcPr><w:p><w:r>""")
                    sb.append("<w:t xml:space=\"preserve\">${escapeXml(cell)}</w:t></w:r></w:p></w:tc>")
                }
                sb.append("</w:tr>")
            }
            sb.append("</w:tbl>")
            sb.append("<w:p/>")
        }

        // Body text paragraphs
        paragraphs.filter { it.isNotBlank() }.forEach { line ->
            sb.append("<w:p><w:r><w:t xml:space=\"preserve\">${escapeXml(line)}</w:t></w:r></w:p>")
        }

        sb.append("<w:sectPr/></w:body></w:document>")
        return sb.toString()
    }

    private fun writeZipEntry(zip: ZipOutputStream, name: String, content: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    companion object {
        // Accepts "0", "-0.5", "0.25", "1234", "1,234.56", "+99.5" while rejecting
        // leading-zero IDs ("00123"), "NaN", "Infinity", "10F", "10D", and malformed commas ("1,2,3").
        private val STRICT_NUMBER_REGEX = Regex(
            """^[+-]?(?:0|[1-9]\d{0,2}(?:,\d{3})*|[1-9]\d*)(?:\.\d+)?$"""
        )

        internal fun parseStrictExcelNumber(raw: String): Double? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || !STRICT_NUMBER_REGEX.matches(trimmed)) return null
            val parsed = trimmed.replace(",", "").toDoubleOrNull() ?: return null
            return if (parsed.isFinite()) parsed else null
        }

        internal fun columnLetter(zeroBasedIndex: Int): String {
            var n = zeroBasedIndex + 1
            val sb = StringBuilder()
            while (n > 0) {
                val rem = (n - 1) % 26
                sb.append(('A'.code + rem).toChar())
                n = (n - 1) / 26
            }
            return sb.reverse().toString()
        }

        /**
         * Escapes XML special characters and strips all illegal XML 1.0 code points
         * (C0 controls except tab/CR/LF, 0xFFFE, 0xFFFF, and unpaired UTF-16 surrogates).
         */
        internal fun escapeXml(input: String): String {
            val sb = StringBuilder(input.length)
            var i = 0
            while (i < input.length) {
                val ch = input[i]
                when {
                    ch == '&' -> sb.append("&amp;")
                    ch == '<' -> sb.append("&lt;")
                    ch == '>' -> sb.append("&gt;")
                    ch == '"' -> sb.append("&quot;")
                    ch == '\'' -> sb.append("&apos;")
                    Character.isHighSurrogate(ch) -> {
                        if (i + 1 < input.length && Character.isLowSurrogate(input[i + 1])) {
                            sb.append(ch).append(input[i + 1])
                            i++
                        }
                    }
                    Character.isLowSurrogate(ch) -> {
                        // Drop unpaired low surrogate
                    }
                    else -> {
                        val code = ch.code
                        val isValidXml10 = code == 0x9 || code == 0xA || code == 0xD ||
                            (code in 0x20..0xD7FF) ||
                            (code in 0xE000..0xFFFD)
                        if (isValidXml10) sb.append(ch)
                    }
                }
                i++
            }
            return sb.toString()
        }

        private const val XLSX_CONTENT_TYPES = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
  <Override PartName="/xl/worksheets/sheet2.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
  <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
</Types>"""

        private const val ROOT_RELS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""

        private const val XLSX_WORKBOOK = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets>
    <sheet name="Table" sheetId="1" r:id="rId1"/>
    <sheet name="Info" sheetId="2" r:id="rId2"/>
  </sheets>
</workbook>"""

        private const val XLSX_WORKBOOK_RELS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet2.xml"/>
  <Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>"""

        private const val XLSX_STYLES = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <fonts count="2">
    <font><sz val="11"/><name val="Calibri"/></font>
    <font><b/><sz val="11"/><color rgb="FF0F172A"/><name val="Calibri"/></font>
  </fonts>
  <fills count="3">
    <fill><patternFill patternType="none"/></fill>
    <fill><patternFill patternType="gray125"/></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFEFF6FF"/></patternFill></fill>
  </fills>
  <borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>
  <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
  <cellXfs count="2">
    <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
    <xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1"/>
  </cellXfs>
</styleSheet>"""

        private fun buildDocxCorePropsXml(title: String): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties" xmlns:dc="http://purl.org/dc/elements/1.1/">
  <dc:title>${escapeXml(title.trim())}</dc:title>
  <dc:creator>ScanKaro</dc:creator>
</cp:coreProperties>"""

        private const val DOCX_APP_PROPS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Properties xmlns="http://schemas.openxmlformats.org/officeDocument/2006/extended-properties">
  <Application>ScanKaro</Application>
</Properties>"""

        private const val DOCX_CONTENT_TYPES = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
  <Override PartName="/docProps/core.xml" ContentType="application/vnd.openxmlformats-package.core-properties+xml"/>
  <Override PartName="/docProps/app.xml" ContentType="application/vnd.openxmlformats-officedocument.extended-properties+xml"/>
</Types>"""

        private const val DOCX_ROOT_RELS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties" Target="docProps/core.xml"/>
  <Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/extended-properties" Target="docProps/app.xml"/>
</Relationships>"""
    }
}
