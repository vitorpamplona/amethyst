/*
 * Copyright (c) 2025 Vitor Pamplona
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of
 * this software and associated documentation files (the "Software"), to deal in
 * the Software without restriction, including without limitation the rights to use,
 * copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the
 * Software, and to permit persons to whom the Software is furnished to do so,
 * subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
 * FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
 * COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN
 * AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package com.vitorpamplona.amethyst.commons.nip34Git.translations

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StringEscapingTest {
    private val compose = StringCatalog.COMPOSE
    private val android = StringCatalog.ANDROID

    @Test
    fun composeWritesQuotesBare() {
        assertEquals("Don't say \"no\"", StringEscaping.encode("Don't say \"no\"", compose))
        assertEquals("Don't say \"no\"", StringEscaping.decode("Don't say \"no\"", compose))
    }

    @Test
    fun androidEscapesQuotes() {
        assertEquals("Don\\'t say \\\"no\\\"", StringEscaping.encode("Don't say \"no\"", android))
        assertEquals("Don't say \"no\"", StringEscaping.decode("Don\\'t say \\\"no\\\"", android))
    }

    @Test
    fun xmlAndCdataResolve() {
        assertEquals("Hosts & Guests", StringEscaping.decode("Hosts &amp; Guests", compose))
        assertEquals("Block & Hide", StringEscaping.decode("<![CDATA[Block & Hide]]>", compose))
        assertEquals("a \u2014 b", StringEscaping.decode("a &#8212; b", compose))
        assertEquals("a < b & c", StringEscaping.decode(StringEscaping.encode("a < b & c", compose), compose))
    }

    @Test
    fun lineBreaksAndBackslashesRoundTrip() {
        val text = "Line one\nLine two\tand a \\ backslash"
        assertEquals("Line one\\nLine two\\tand a \\\\ backslash", StringEscaping.encode(text, compose))
        assertEquals(text, StringEscaping.decode(StringEscaping.encode(text, compose), compose))
        assertEquals(text, StringEscaping.decode(StringEscaping.encode(text, android), android))
    }

    @Test
    fun invisibleCharactersAreWrittenAsEscapes() {
        val text = "a\u200Bb\u202Ec"
        assertEquals("a\\u200Bb\\u202Ec", StringEscaping.encode(text, compose))
        assertEquals(text, StringEscaping.decode(StringEscaping.encode(text, compose), compose))
    }

    @Test
    fun androidKeepsEdgeSpacesInQuotes() {
        assertEquals("\"replying to \"", StringEscaping.encode("replying to ", android))
        assertEquals("replying to ", StringEscaping.decode("\"replying to \"", android))
        assertEquals("replying to", StringEscaping.decode("replying to ", android))
    }

    @Test
    fun composeKeepsAnAndroidEscapeLiteral() {
        // compose-resources shows the backslash: that is why the rules refuse it.
        assertEquals("Don\\'t", StringEscaping.decode("Don\\'t", compose))
    }

    @Test
    fun localesParse() {
        assertEquals(StringLocale("pt"), StringLocale.parse("pt"))
        assertEquals(StringLocale("pt", "BR"), StringLocale.parse("pt-BR"))
        assertEquals(StringLocale("pt", "BR"), StringLocale.parse("pt_BR"))
        assertEquals(StringLocale("pt", "BR"), StringLocale.parse("values-pt-rBR"))
        assertEquals(StringLocale("zh", "TW"), StringLocale.parse("zh-Hant-TW"))
        // Traditional Chinese with no region is values-zh-rTW, never Simplified values-zh.
        assertEquals(StringLocale("zh", "TW"), StringLocale.parse("zh-Hant"))
        assertEquals(StringLocale("zh", "HK"), StringLocale.parse("zh-Hant-HK"))
        assertEquals(StringLocale("zh"), StringLocale.parse("zh-Hans"))
        assertEquals(StringLocale("in"), StringLocale.parse("id"))
        assertEquals("values-zh-rTW", StringLocale.parse("zh-TW")!!.folder)
        assertNull(StringLocale.parse("portuguese"))
        assertNull(StringLocale.parse(""))
        assertEquals(false, StringLocale.parse("zh-rTW")!!.isRegional)
        assertEquals(true, StringLocale.parse("es-rES")!!.isRegional)
        assertEquals("values", StringLocale.parse("en-GB")!!.baseFolder)
    }
}
