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

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The catalog's manifest as the generator writes it, and reading a key's preview through a source. */
class StringPreviewsTest {
    private val catalog =
        StringPreviewCatalog(
            previews = mapOf("CardKt.CardPreview" to StringPreviewCatalog.Preview("abc.png", 840, 600), "ListKt.ListPreview" to StringPreviewCatalog.Preview("def.png", 840, 900)),
            keys =
                mapOf(
                    "refresh" to listOf(StringPreviewPlace("ListKt.ListPreview"), StringPreviewPlace("CardKt.CardPreview", listOf(1, 2, 3, 4))),
                    "only_listed" to listOf(StringPreviewPlace("Gone.Preview", listOf(0, 0, 1, 1))),
                ),
        )

    @Test
    fun theManifestReadsBackAsWritten() {
        val again = StringPreviewCatalog.parse(catalog.toJson())
        assertEquals(setOf("CardKt.CardPreview", "ListKt.ListPreview"), again.previews.keys)
        assertEquals("abc.png", again.previews.getValue("CardKt.CardPreview").image)
        // A placed label comes before one the generator found no box for.
        assertEquals(listOf(listOf(1, 2, 3, 4), null), again.placesOf("refresh").map { it.box })
        assertEquals(emptyList(), again.placesOf("nowhere"))
    }

    @Test
    fun aKeysPreviewComesWithItsPicture() =
        runTest {
            val files = mapOf(StringPreviewCatalog.MANIFEST to catalog.toJson().encodeToByteArray(), "abc.png" to byteArrayOf(9))
            val reads = mutableListOf<String>()
            val previews =
                StringPreviews { name ->
                    reads += name
                    files[name]
                }
            val shown = previews.of("refresh")!!
            assertEquals("CardKt.CardPreview", shown.preview)
            assertContentEquals(byteArrayOf(9), shown.png)
            assertEquals(listOf(1, 2, 3, 4), shown.box)
            // A key on a preview the catalog has no picture of, or on none, has no preview.
            assertNull(previews.of("only_listed"))
            assertNull(previews.of("nowhere"))
            // The manifest is read once, and a picture asked for again comes from memory.
            previews.of("refresh")
            assertEquals(1, reads.count { it == StringPreviewCatalog.MANIFEST })
            assertEquals(1, reads.count { it == "abc.png" })
        }

    @Test
    fun noCatalogIsNoPreview() =
        runTest {
            assertNull(StringPreviews(StringPreviewSource.None).of("refresh"))
            assertNull(StringPreviews { "not json".encodeToByteArray() }.of("refresh"))
        }
}
