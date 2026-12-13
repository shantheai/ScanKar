package com.example.data.local.dao

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FtsQuerySanitizerTest {

    @Test
    fun `buildFtsPrefixQuery strips special FTS4 operators and quotes tokens`() {
        assertEquals(
            "\"invoice\"* \"2026\"*",
            FtsQuerySanitizer.buildFtsPrefixQuery("invoice 2026")
        )
        assertEquals(
            "\"GST\"* \"Bill\"*",
            FtsQuerySanitizer.buildFtsPrefixQuery("\"GST\" - (Bill)*:^")
        )
        assertEquals(
            "\"आधार\"* \"कार्ड\"*",
            FtsQuerySanitizer.buildFtsPrefixQuery("आधार, कार्ड!")
        )
    }

    @Test
    fun `buildFtsPrefixQuery returns null for blank or punctuation-only input`() {
        assertNull(FtsQuerySanitizer.buildFtsPrefixQuery("   "))
        assertNull(FtsQuerySanitizer.buildFtsPrefixQuery("\"*():^-"))
    }

    @Test
    fun `buildEscapedLikeQuery escapes SQL LIKE wildcards and backslash`() {
        assertEquals(
            "%100\\%\\_GST\\\\bill%",
            FtsQuerySanitizer.buildEscapedLikeQuery("100%_GST\\bill")
        )
    }
}
