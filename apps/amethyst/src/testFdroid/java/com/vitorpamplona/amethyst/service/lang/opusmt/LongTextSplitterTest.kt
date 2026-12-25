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
package com.vitorpamplona.amethyst.service.lang.opusmt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.zip.GZIPInputStream

class LongTextSplitterTest {
    private val words = { s: String -> s.split(Regex("\\s+")).count { it.isNotEmpty() } + 1 }

    @Test
    fun `short text stays whole`() {
        assertEquals(listOf("hola a todos"), LongTextSplitter(10, words).split("hola a todos"))
    }

    @Test
    fun `a 450-word run-on with no punctuation is translated in full`() {
        val text = (1..450).joinToString(" ") { "palabra$it" }
        val seen = mutableListOf<String>()
        val splitter = LongTextSplitter(240, words)
        val out =
            splitter.translate(text) {
                seen.add(it)
                it.uppercase()
            }
        assertEquals(text.uppercase(), out)
        assertTrue(seen.size >= 2)
        seen.forEach { assertTrue(it, words(it) <= 240) }
        assertEquals(text, splitter.split(text).joinToString(""))
    }

    @Test
    fun `cuts at clause punctuation before spaces`() {
        val clause = (1..30).joinToString(" ") { "w$it" }
        val text = "$clause, $clause; $clause: $clause"
        val pieces = LongTextSplitter(70, words).split(text)
        assertEquals(text, pieces.joinToString(""))
        assertEquals(listOf("$clause, $clause; ", "$clause: $clause"), pieces)
    }

    @Test
    fun `text without spaces is cut between characters, never inside a placeholder`() {
        val chars = { s: String -> s.codePointCount(0, s.length) + 1 }
        val text = "比特币".repeat(40) + "{12}" + "区块😀".repeat(40)
        val pieces = LongTextSplitter(50, chars).split(text)
        assertEquals(text, pieces.joinToString(""))
        pieces.forEach { piece ->
            assertTrue(piece, chars(piece) <= 50)
            assertEquals(piece.count { it == '{' }, piece.count { it == '}' })
            assertTrue(piece, !Character.isHighSurrogate(piece.last()))
        }
        assertTrue(pieces.any { it.contains("{12}") })
    }

    @Test
    fun `a 421-token Spanish run-on fits the window with the real tokenizer`() {
        val loader = javaClass.classLoader!!
        val spm = GZIPInputStream(loader.getResourceAsStream("opusmt/es-en.source.spm.gz")!!).use { it.readBytes() }
        val vocab = loader.getResourceAsStream("opusmt/es-en.vocab.json")!!.use { String(it.readBytes(), Charsets.UTF_8) }
        val tokenizer = MarianTokenizer.parse(spm, vocab)
        val text = (1..60).joinToString(" y luego fuimos al ") { "parque número $it" }
        val total = tokenizer.encode(text).size
        assertTrue("$total tokens", total > 400)

        val max = MarianOnnxTranslator.MAX_INPUT_TOKENS - MarianOnnxTranslator.SAFETY_MARGIN
        val seen = mutableListOf<String>()
        val out =
            LongTextSplitter(max) { tokenizer.encode(it).size }.translate(text) {
                seen.add(it)
                "[$it]"
            }
        assertTrue(seen.size >= 2)
        seen.forEach { assertTrue(tokenizer.encode(it).size <= max) }
        assertEquals(text, seen.joinToString(" "))
        assertEquals(seen.joinToString(" ") { "[$it]" }, out)
    }
}
