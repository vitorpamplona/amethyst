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

class MarianTokenizerTest {
    // A tiny Unigram vocabulary in the tokenizer.json layout the OPUS-MT ONNX exports use.
    private val json =
        """
        {
          "added_tokens": [
            {"id": 0, "content": "</s>", "special": true},
            {"id": 1, "content": "<unk>", "special": true},
            {"id": 9, "content": "<pad>", "special": true}
          ],
          "model": {
            "type": "Unigram",
            "unk_id": 1,
            "vocab": [
              ["</s>", 0.0], ["<unk>", 0.0], ["▁hola", -1.0], ["▁ho", -3.0], ["la", -3.0],
              ["▁", -2.0], ["a", -4.0], [">>pt<<", 0.0], ["!", -2.5], ["<pad>", 0.0]
            ]
          }
        }
        """.trimIndent()

    private val tokenizer = MarianTokenizer.parse(json)

    @Test
    fun `prefers the highest scoring segmentation and appends eos`() {
        assertArrayEquals(longArrayOf(2, 0), tokenizer.encode("hola"))
    }

    @Test
    fun `unknown characters become one fused unk`() {
        assertArrayEquals(longArrayOf(2, 8, 5, 1, 0), tokenizer.encode("hola! ñññ"))
    }

    @Test
    fun `target token goes first as a single id`() {
        assertArrayEquals(longArrayOf(7, 2, 0), tokenizer.encode("hola", tokenizer.specialPieceId(">>pt<<")))
    }

    @Test
    fun `decode drops specials and restores spaces`() {
        assertEquals("hola hola!", tokenizer.decode(listOf(9, 2, 2, 8, 0)))
        assertEquals(0, tokenizer.eos)
        assertEquals(9, tokenizer.pad)
    }

    @Test
    fun `unk comes from added_tokens, not the export's unk_id`() {
        // Same layout as the OPUS-MT exports: unk_id points at ",", the real <unk> is id 1.
        val export =
            MarianTokenizer.parse(
                """
                {
                  "added_tokens": [
                    {"id": 0, "content": "</s>", "special": true},
                    {"id": 1, "content": "<unk>", "special": true},
                    {"id": 4, "content": "<pad>", "special": true}
                  ],
                  "model": {
                    "type": "Unigram",
                    "unk_id": 2,
                    "vocab": [["</s>", 0.0], ["<unk>", 0.0], [",", -1.0], ["▁hola", -1.0], ["<pad>", 0.0]]
                  }
                }
                """.trimIndent(),
            )
        val ids = export.encode("⛏️ hola ⛏️").toList()
        assertEquals(listOf(1L, 3L, 1L, 0L), ids)
        assertFalse(2L in ids)
    }
}
