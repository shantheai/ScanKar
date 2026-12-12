package com.example.ocr

import com.example.data.model.OcrLanguage
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrEngineTest {

    private class FakeTextRecognizerAdapter(
        private val response: String = "",
        private val error: Throwable? = null
    ) : TextRecognizerAdapter {
        var callCount: Int = 0
            private set

        override suspend fun recognizeText(imagePath: String): String {
            callCount++
            error?.let { throw it }
            return response
        }

        override fun close() = Unit
    }

    @Test
    fun `english mode uses latin recognizer only`() = runTest {
        val latin = FakeTextRecognizerAdapter(response = "Electricity Bill Rs. 1250")
        val devanagari = FakeTextRecognizerAdapter(response = "बिजली का बिल")
        val engine = OcrEngine(latin, devanagari)

        val result = engine.recognize("page1.jpg", OcrLanguage.ENGLISH)

        assertEquals(
            OcrResult.Success("Electricity Bill Rs. 1250", OcrLanguage.ENGLISH),
            result
        )
        assertEquals(1, latin.callCount)
        assertEquals(0, devanagari.callCount)
    }

    @Test
    fun `hindi mode uses devanagari recognizer only`() = runTest {
        val latin = FakeTextRecognizerAdapter(response = "Ignored")
        val devanagari = FakeTextRecognizerAdapter(response = "आधार पहचान पत्र")
        val engine = OcrEngine(latin, devanagari)

        val result = engine.recognize("page1.jpg", OcrLanguage.HINDI)

        assertEquals(
            OcrResult.Success("आधार पहचान पत्र", OcrLanguage.HINDI),
            result
        )
        assertEquals(0, latin.callCount)
        assertEquals(1, devanagari.callCount)
    }

    @Test
    fun `auto mode keeps latin output when only english characters are detected`() = runTest {
        val latin = FakeTextRecognizerAdapter(response = "Invoice #4821 Total INR 850")
        val devanagari = FakeTextRecognizerAdapter(response = "चालान")
        val engine = OcrEngine(latin, devanagari)

        val result = engine.recognize("page1.jpg", OcrLanguage.AUTO)

        assertEquals(
            OcrResult.Success("Invoice #4821 Total INR 850", OcrLanguage.ENGLISH),
            result
        )
        assertEquals(1, latin.callCount)
        assertEquals(0, devanagari.callCount)
    }

    @Test
    fun `auto mode retries with devanagari when devanagari script is detected in latin pass`() = runTest {
        val latin = FakeTextRecognizerAdapter(response = "Name: रमेश")
        val devanagari = FakeTextRecognizerAdapter(response = "नाम: रमेश कुमार")
        val engine = OcrEngine(latin, devanagari)

        val result = engine.recognize("page1.jpg", OcrLanguage.AUTO)

        assertEquals(
            OcrResult.Success("नाम: रमेश कुमार", OcrLanguage.HINDI),
            result
        )
        assertEquals(1, latin.callCount)
        assertEquals(1, devanagari.callCount)
    }

    @Test
    fun `auto mode retries with devanagari when latin pass returns empty`() = runTest {
        val latin = FakeTextRecognizerAdapter(response = "   ")
        val devanagari = FakeTextRecognizerAdapter(response = "हिंदी नोट्स अध्याय 1")
        val engine = OcrEngine(latin, devanagari)

        val result = engine.recognize("page1.jpg", OcrLanguage.AUTO)

        assertEquals(
            OcrResult.Success("हिंदी नोट्स अध्याय 1", OcrLanguage.HINDI),
            result
        )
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
