package com.example.ocr

import com.example.data.model.OcrBlockData
import com.example.data.model.OcrBox
import com.example.data.model.OcrLanguage
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrEngineTest {

    private class FakeTextRecognizerAdapter(
        private val response: String = "",
        private val blocks: List<OcrBlockData> = emptyList(),
        private val error: Throwable? = null
    ) : TextRecognizerAdapter {
        var callCount: Int = 0
            private set

        override suspend fun recognizePage(imagePath: String): RecognizedPageData {
            callCount++
            error?.let { throw it }
            return RecognizedPageData(fullText = response, blocks = blocks, imageWidth = 1000, imageHeight = 1400)
        }

        override fun close() = Unit
    }

    @Test
    fun `english mode uses latin recognizer only and preserves blocks`() = runTest {
        val sampleBlock = OcrBlockData("b0", "Electricity Bill Rs. 1250", OcrBox(10, 20, 400, 60), 0.94f)
        val latin = FakeTextRecognizerAdapter(response = "Electricity Bill Rs. 1250", blocks = listOf(sampleBlock))
        val devanagari = FakeTextRecognizerAdapter(response = "बिजली का बिल")
        val engine = OcrEngine(latin, devanagari)

        val result = engine.recognize("page1.jpg", OcrLanguage.ENGLISH)

        assertTrue(result is OcrResult.Success)
        val ok = result as OcrResult.Success
        assertEquals("Electricity Bill Rs. 1250", ok.text)
        assertEquals(OcrLanguage.ENGLISH, ok.resolvedLanguage)
        assertEquals(1, ok.blocks.size)
        assertEquals(1, latin.callCount)
        assertEquals(0, devanagari.callCount)
    }

    @Test
    fun `hindi mode uses devanagari recognizer only`() = runTest {
        val latin = FakeTextRecognizerAdapter(response = "Ignored")
        val devanagari = FakeTextRecognizerAdapter(response = "आधार पहचान पत्र")
        val engine = OcrEngine(latin, devanagari)

        val result = engine.recognize("page1.jpg", OcrLanguage.HINDI)

        assertTrue(result is OcrResult.Success)
        val ok = result as OcrResult.Success
        assertEquals("आधार पहचान पत्र", ok.text)
        assertEquals(OcrLanguage.HINDI, ok.resolvedLanguage)
        assertEquals(0, latin.callCount)
        assertEquals(1, devanagari.callCount)
    }

    @Test
    fun `auto mode keeps latin output when only english characters are detected`() = runTest {
        val latin = FakeTextRecognizerAdapter(response = "Invoice #4821 Total INR 850")
        val devanagari = FakeTextRecognizerAdapter(response = "चालान")
        val engine = OcrEngine(latin, devanagari)

        val result = engine.recognize("page1.jpg", OcrLanguage.AUTO) as OcrResult.Success

        assertEquals("Invoice #4821 Total INR 850", result.text)
        assertEquals(OcrLanguage.ENGLISH, result.resolvedLanguage)
        assertEquals(1, latin.callCount)
        assertEquals(0, devanagari.callCount)
    }

    @Test
    fun `auto mode retries with devanagari when devanagari script is detected in latin pass`() = runTest {
        val latin = FakeTextRecognizerAdapter(response = "Name: रमेश")
        val devanagari = FakeTextRecognizerAdapter(response = "नाम: रमेश कुमार")
        val engine = OcrEngine(latin, devanagari)

        val result = engine.recognize("page1.jpg", OcrLanguage.AUTO) as OcrResult.Success

        assertEquals("नाम: रमेश कुमार", result.text)
        assertEquals(OcrLanguage.HINDI, result.resolvedLanguage)
        assertEquals(1, latin.callCount)
        assertEquals(1, devanagari.callCount)
    }

    @Test
    fun `auto mode retries with devanagari when latin pass returns empty`() = runTest {
        val latin = FakeTextRecognizerAdapter(response = "   ")
        val devanagari = FakeTextRecognizerAdapter(response = "हिंदी नोट्स अध्याय 1")
        val engine = OcrEngine(latin, devanagari)

        val result = engine.recognize("page1.jpg", OcrLanguage.AUTO) as OcrResult.Success

        assertEquals("हिंदी नोट्स अध्याय 1", result.text)
        assertEquals(OcrLanguage.HINDI, result.resolvedLanguage)
        assertEquals(1, latin.callCount)
        assertEquals(1, devanagari.callCount)
    }

    @Test
    fun `auto mode retries with devanagari when latin pass produces low-quality garbled symbols`() = runTest {
        val latin = FakeTextRecognizerAdapter(
            response = "|| -- __ /// ===",
            blocks = listOf(OcrBlockData("b0", "|| -- __ /// ===", confidence = 0.42f))
        )
        val devanagari = FakeTextRecognizerAdapter(response = "भारत सरकार पहचान पत्र")
        val engine = OcrEngine(latin, devanagari)

        val result = engine.recognize("hindi_scan.jpg", OcrLanguage.AUTO) as OcrResult.Success

        assertEquals("भारत सरकार पहचान पत्र", result.text)
        assertEquals(OcrLanguage.HINDI, result.resolvedLanguage)
        assertEquals(1, latin.callCount)
        assertEquals(1, devanagari.callCount)
    }

    @Test
    fun `auto mode retries with devanagari when latin confidence is low`() = runTest {
        val latin = FakeTextRecognizerAdapter(
            response = "Tttllii rrnn aa",
            blocks = listOf(OcrBlockData("b0", "Tttllii rrnn aa", confidence = 0.52f))
        )
        val devanagari = FakeTextRecognizerAdapter(response = "मासिक वेतन विवरण")
        val engine = OcrEngine(latin, devanagari)

        val result = engine.recognize("hindi_table.jpg", OcrLanguage.AUTO) as OcrResult.Success

        assertEquals("मासिक वेतन विवरण", result.text)
        assertEquals(OcrLanguage.HINDI, result.resolvedLanguage)
        assertEquals(1, latin.callCount)
        assertEquals(1, devanagari.callCount)
    }

    @Test
    fun `empty page returns OcrResult Empty`() = runTest {
        val latin = FakeTextRecognizerAdapter(response = "")
        val devanagari = FakeTextRecognizerAdapter(response = "  \n ")
        val engine = OcrEngine(latin, devanagari)

        assertEquals(OcrResult.Empty, engine.recognize("blank.jpg", OcrLanguage.AUTO))
        assertEquals(OcrResult.Empty, engine.recognize("blank.jpg", OcrLanguage.ENGLISH))
        assertEquals(OcrResult.Empty, engine.recognize("blank.jpg", OcrLanguage.HINDI))
    }

    @Test
    fun `recognizer exception returns OcrResult Error`() = runTest {
        val latin = FakeTextRecognizerAdapter(error = IllegalStateException("Decode failure"))
        val devanagari = FakeTextRecognizerAdapter()
        val engine = OcrEngine(latin, devanagari)

        val result = engine.recognize("corrupt.jpg", OcrLanguage.ENGLISH)

        assertTrue(result is OcrResult.Error)
        assertEquals("Decode failure", (result as OcrResult.Error).message)
    }
}
