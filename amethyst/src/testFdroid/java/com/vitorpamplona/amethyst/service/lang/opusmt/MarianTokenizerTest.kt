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

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.util.zip.GZIPInputStream

/**
 * Checks the Kotlin tokenizer against Python `sentencepiece` 0.2 on the real OPUS-MT files. The
 * fixtures are each model's `source.spm` and `vocab.json` cut down to the pieces these strings
 * can reach (segmenting them with the cut-down model gives the same ids as the full one), and the
 * expected ids are `[vocab.get(p, unk) for p in sp.encode(text, out_type=str)] + [eos]`, the way
 * Hugging Face's `MarianTokenizer` builds them.
 */
class MarianTokenizerTest {
    private fun fixture(name: String): MarianTokenizer {
        val loader = javaClass.classLoader!!
        val spm = GZIPInputStream(loader.getResourceAsStream("opusmt/$name.source.spm.gz")!!).use { it.readBytes() }
        val vocab = loader.getResourceAsStream("opusmt/$name.vocab.json")!!.use { String(it.readBytes(), Charsets.UTF_8) }
        return MarianTokenizer.parse(spm, vocab)
    }

    private val esEn = fixture("es-en")
    private val zhEn = fixture("zh-en")

    private val esEnReference =
        listOf(
            "De \$45.309 a \$46.977" to longArrayOf(224, 25, 1326, 3753, 1900, 4442, 8, 25, 1326, 4179, 3120, 4176, 0),
            "⛏️ Bloque 981.205 · el titular del día" to longArrayOf(25, 1, 36873, 5776, 21651, 3827, 25, 4053, 14, 11018, 19, 434, 0),
            "Hola {0}, mira {1} ahora" to longArrayOf(2119, 25, 17081, 2707, 13677, 2, 5740, 25, 17081, 755, 13677, 444, 0),
            "Precio: 1.250,50 € (¡oferta!)" to longArrayOf(8069, 34, 8330, 2279, 2, 2279, 25, 852, 22, 3723, 2893, 14996, 55, 39, 0),
            "  espacios   múltiples\tY TABS  " to longArrayOf(6568, 5790, 171, 15586, 13462, 0),
            "ＡＢＣ１２３ ①② ﬁ" to longArrayOf(70, 12241, 3130, 485, 367, 4247, 0),
        )

    private val zhEnReference =
        listOf(
            "比特币价格达到 \$45,309，今天⛏️！" to longArrayOf(10607, 993, 16702, 4205, 1804, 7, 4174, 1883, 2, 366, 197, 2, 2847, 1, 48, 0),
            "区块 {0} 已确认。" to longArrayOf(7, 1381, 6953, 7, 25324, 10627, 5873, 1621, 9, 0),
            "ＡＢＣ１２３ 価格 ①②" to longArrayOf(7, 12594, 173, 16019, 7, 1, 2019, 7, 157, 0),
        )

    @Test
    fun `es-en ids match SentencePiece`() {
        esEnReference.forEach { (text, ids) -> assertArrayEquals(text, ids, esEn.encode(text)) }
    }

    @Test
    fun `zh-en ids match SentencePiece`() {
        zhEnReference.forEach { (text, ids) -> assertArrayEquals(text, ids, zhEn.encode(text)) }
    }

    @Test
    fun `numbers keep the segmentation Marian was trained on`() {
        // tokenizer.json's Unigram scores split this as "▁$4 | 5 | .3 | 09", which the model
        // rendered as "445,309"; source.spm gives "▁ | $ | 45 | .3 | 09".
        val sp = SentencePieceModel.parse(GZIPInputStream(javaClass.classLoader!!.getResourceAsStream("opusmt/es-en.source.spm.gz")!!).use { it.readBytes() })
        assertEquals(listOf("▁De", "▁", "$", "45", ".3", "09", "▁a", "▁", "$", "46", ".9", "77"), sp.encode("De $45.309 a $46.977"))
    }

    @Test
    fun `emoji and unknown characters become unk, not a comma`() {
        val ids = esEn.encode("⛏️ Bloque").toList()
        assertEquals(1, esEn.unk)
        assertEquals(1L, ids[1])
        assertEquals(2, esEn.specialPieceId(","))
        assertFalse(2L in ids)
    }

    @Test
    fun `normalizes like nmt_nfkc`() {
        val sp = SentencePieceModel.parse(GZIPInputStream(javaClass.classLoader!!.getResourceAsStream("opusmt/es-en.source.spm.gz")!!).use { it.readBytes() })
        assertEquals("▁espacios▁múltiples▁Y▁TABS", sp.normalize("  espacios   múltiples\tY TABS  "))
        assertEquals("▁ABC123▁12▁fi", sp.normalize("ＡＢＣ１２３ ①② ﬁ"))
        assertEquals("", sp.normalize("   "))
    }

    @Test
    fun `target token goes first as a single id`() {
        val plain = esEn.encode("Hola {0}, mira {1} ahora")
        val prefixed = esEn.encode("Hola {0}, mira {1} ahora", 77)
        assertEquals(77L, prefixed[0])
        assertArrayEquals(plain, prefixed.copyOfRange(1, prefixed.size))
    }

    @Test
    fun `decode drops specials and restores spaces`() {
        // ▁Hola ▁mira ▁ahora, between pad, unk and eos.
        assertEquals("Hola mira ahora", esEn.decode(listOf(esEn.pad, 2119, 5740, esEn.unk, 444, esEn.eos)))
        assertEquals(0, esEn.eos)
        assertEquals(65000, esEn.pad)
    }
}
