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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpusMtCatalogTest {
    @Test
    fun `direct pairs use one model`() {
        assertEquals(listOf("Xenova/opus-mt-es-en"), OpusMtCatalog.route("es", "en")!!.map { it.repo })
        assertEquals(listOf("Xenova/opus-mt-en-de"), OpusMtCatalog.route("en", "de")!!.map { it.repo })
        assertEquals(listOf("Xenova/opus-mt-fr-de"), OpusMtCatalog.route("fr", "de")!!.map { it.repo })
    }

    @Test
    fun `other pairs pivot through English`() {
        assertEquals(
            listOf("Xenova/opus-mt-ja-en", "Xenova/opus-mt-en-de"),
            OpusMtCatalog.route("ja", "de")!!.map { it.repo },
        )
    }

    @Test
    fun `multi-target models carry the target token`() {
        val pt = OpusMtCatalog.route("en", "pt-BR")!!.single()
        assertEquals("Xenova/opus-mt-en-ROMANCE", pt.repo)
        assertEquals(">>pt<<", pt.targetToken)
        assertEquals(">>cmn_Hans<<", OpusMtCatalog.route("en", "zh")!!.single().targetToken)
    }

    @Test
    fun `traditional Chinese targets use the cmn_Hant token`() {
        assertEquals(">>cmn_Hant<<", OpusMtCatalog.route("en", "zh-TW")!!.single().targetToken)
        assertEquals(">>cmn_Hant<<", OpusMtCatalog.route("en", "zh-Hant")!!.single().targetToken)
        assertEquals(">>cmn_Hans<<", OpusMtCatalog.route("en", "zh-CN")!!.single().targetToken)
        assertEquals(">>cmn_Hans<<", OpusMtCatalog.route("en", "zh-Hans-TW")!!.single().targetToken)
        val pivot = OpusMtCatalog.route("es", "zh-HK")!!
        assertEquals(listOf("Xenova/opus-mt-es-en", "Xenova/opus-mt-en-zh"), pivot.map { it.repo })
        assertEquals(">>cmn_Hant<<", pivot.last().targetToken)
        assertNull(OpusMtCatalog.route("zh", "zh-TW"))
    }

    @Test
    fun `the device locale picks the Chinese script`() {
        assertEquals("zh-TW", OpusMtCatalog.targetTag("zh", "zh-TW"))
        assertEquals("zh", OpusMtCatalog.targetTag("zh", "en-US"))
        assertEquals("pt", OpusMtCatalog.targetTag("pt", "zh-TW"))
        assertEquals("zh-CN", OpusMtCatalog.targetTag("zh-CN", "zh-TW"))
    }

    @Test
    fun `uncovered or same-language pairs have no route`() {
        assertNull(OpusMtCatalog.route("en", "en"))
        assertNull(OpusMtCatalog.route("es", "es-MX"))
        assertNull(OpusMtCatalog.route("xx", "en"))
        assertNull(OpusMtCatalog.route("und", "en"))
    }

    @Test
    fun `legacy and regional codes normalize`() {
        assertEquals("he", OpusMtCatalog.normalize("iw"))
        assertEquals("id", OpusMtCatalog.normalize("in"))
        assertEquals("no", OpusMtCatalog.normalize("nb"))
        assertEquals("pt", OpusMtCatalog.normalize("pt_BR"))
        assertNull(OpusMtCatalog.normalize("und"))
    }

    @Test
    fun `only languages with a model can be translated from`() {
        listOf("en", "es", "pt", "ca", "no", "nb", "zh-TW", "ja").forEach { assertTrue(it, OpusMtCatalog.canTranslateFrom(it)) }
        listOf("sk", "hr", "bg", "he", "und", "xx").forEach { assertFalse(it, OpusMtCatalog.canTranslateFrom(it)) }
    }

    @Test
    fun `a language blocked mid-download is unwanted unless it is English or the target`() {
        assertTrue(OpusMtCatalog.isUnwanted("es", "en", setOf("es-MX")))
        assertFalse(OpusMtCatalog.isUnwanted("es", "en", setOf("fr")))
        assertFalse(OpusMtCatalog.isUnwanted("en", "es", setOf("en")))
        assertFalse(OpusMtCatalog.isUnwanted("pt", "pt-BR", setOf("pt")))
    }

    @Test
    fun `every routable model has pinned files`() {
        val models =
            OpusMtCatalog.languages
                .flatMap { s -> OpusMtCatalog.languages.mapNotNull { t -> OpusMtCatalog.route(s, t) } }
                .flatten()
                .map { it.repo }
                .toSet()
        assertEquals(68, models.size)
        assertEquals(models, OpusMtPins.byRepo.keys)
        OpusMtPins.byRepo.forEach { (repo, pin) ->
            assertTrue(repo, pin.commit.matches(Regex("[0-9a-f]{40}")))
            assertEquals(
                repo,
                listOf("source.spm", "vocab.json", "onnx/encoder_model_quantized.onnx", "onnx/decoder_model_merged_quantized.onnx"),
                pin.files.map { it.path },
            )
            pin.files.forEach { file ->
                assertTrue(repo, file.sha256.matches(Regex("[0-9a-f]{64}")))
                assertTrue(repo, file.size > 0)
            }
        }
    }
}
