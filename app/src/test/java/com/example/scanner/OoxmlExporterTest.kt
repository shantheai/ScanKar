package com.example.scanner

import com.example.data.model.TableData
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipFile

class OoxmlExporterTest {

    private val exporter = OoxmlExporter()

    @Test
    fun `writeXlsx creates valid multi-sheet OOXML zip with UTF-8 Hindi and strict numeric cells`() {
        val outFile = File.createTempFile("scankaro_test_", ".xlsx")
        try {
            val table = TableData(
                headers = listOf("विवरण", "Qty", "Amount"),
                rows = listOf(
                    listOf("गेंहू", "2", "1,250"),
                    listOf("Sugar & Tea", "0.5", "-340.5"),
                    listOf("Code", "00123", "10F"),
                    listOf("Edge", "NaN", "Infinity"),
                    listOf("BadComma", "1,2,3", "Ctrl\u0000\u000BChar")
                ),
                templateUsed = "General"
            )

            val ok = exporter.writeXlsx(
                table = table,
                documentTitle = "Kirana Bill",
                metadata = mapOf("Folder" to "Bills"),
                outputFile = outFile
            )
            assertTrue(ok)
            assertTrue(outFile.length() > 100L)

            ZipFile(outFile).use { zip ->
                val entries = zip.entries().toList().map { it.name }.toSet()
                assertTrue("[Content_Types].xml" in entries)
                assertTrue("xl/workbook.xml" in entries)
                assertTrue("xl/worksheets/sheet1.xml" in entries)
                assertTrue("xl/worksheets/sheet2.xml" in entries)

                val sheet1Xml = zip.getInputStream(zip.getEntry("xl/worksheets/sheet1.xml"))
                    .bufferedReader(Charsets.UTF_8).readText()
                assertTrue(sheet1Xml.contains("विवरण"))
                assertTrue(sheet1Xml.contains("Sugar &amp; Tea"))
                assertTrue(sheet1Xml.contains("<v>1250.0</v>"))
                assertTrue(sheet1Xml.contains("<v>0.5</v>"))
                assertTrue(sheet1Xml.contains("<v>-340.5</v>"))
                // Leading-zero codes, NaN, Infinity, suffixed floats, and malformed commas stay inline strings
                assertTrue(sheet1Xml.contains("""<t xml:space="preserve">00123</t>"""))
                assertTrue(sheet1Xml.contains("""<t xml:space="preserve">10F</t>"""))
                assertTrue(sheet1Xml.contains("""<t xml:space="preserve">NaN</t>"""))
                assertTrue(sheet1Xml.contains("""<t xml:space="preserve">Infinity</t>"""))
                assertTrue(sheet1Xml.contains("""<t xml:space="preserve">1,2,3</t>"""))
                // Illegal XML 1.0 control characters are stripped
                assertTrue(sheet1Xml.contains("""<t xml:space="preserve">CtrlChar</t>"""))
                assertFalse(sheet1Xml.contains("\u0000"))
                assertFalse(sheet1Xml.contains("\u000B"))

                val sheet2Xml = zip.getInputStream(zip.getEntry("xl/worksheets/sheet2.xml"))
                    .bufferedReader(Charsets.UTF_8).readText()
                assertTrue(sheet2Xml.contains("Kirana Bill"))
                assertTrue(sheet2Xml.contains("ScanKaro"))
            }
        } finally {
            outFile.delete()
        }
    }

    @Test
    fun `writeDocx creates valid Word OOXML zip with paragraphs and table`() {
        val outFile = File.createTempFile("scankaro_test_", ".docx")
        try {
            val table = TableData(
                headers = listOf("Name", "Score"),
                rows = listOf(listOf("Asha", "95"))
            )
            val ok = exporter.writeDocx(
                title = "Exam Sheet",
                paragraphs = listOf("First line of notes", "हिंदी अनुच्छेद"),
                table = table,
                outputFile = outFile
            )
            assertTrue(ok)

            ZipFile(outFile).use { zip ->
                val docXml = zip.getInputStream(zip.getEntry("word/document.xml"))
                    .bufferedReader(Charsets.UTF_8).readText()
                assertTrue(docXml.contains("Exam Sheet"))
                assertTrue(docXml.contains("हिंदी अनुच्छेद"))
                assertTrue(docXml.contains("<w:tbl>"))
                assertTrue(docXml.contains("Asha"))
            }
        } finally {
            outFile.delete()
        }
    }
}
