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
package com.vitorpamplona.amethyst.commons.video.publish

import com.vitorpamplona.quartz.nip94FileMetadata.tags.DimensionTag
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class HlsVideoEventsTest {
    private fun publish(
        width: Int,
        height: Int,
    ) = HlsVideoPublish(
        renditions =
            listOf(
                HlsPublishedRendition(width, height, "https://b.example/720.m3u8", "a".repeat(64), 1000),
                HlsPublishedRendition(width / 2, height / 2, "https://b.example/360.m3u8", "b".repeat(64), 500),
            ),
        masterUrl = "https://b.example/master.m3u8",
        masterSha256 = "c".repeat(64),
        title = "Title",
        description = "Desc",
        dTag = "d1",
        createdAt = 1000,
        posterUrl = "https://b.example/poster.jpg",
    )

    @Test
    fun landscapeIsANormalVideoWithAMasterAndAnImetaPerRendition() {
        val built = HlsVideoEventBuilder.build(publish(1280, 720))
        val template = assertIs<HlsVideoEventTemplate.Horizontal>(built.template).template
        assertEquals(34235, template.kind)
        assertEquals("1280x720", built.masterDimension.toString())
        val imetas = template.tags.filter { it[0] == "imeta" }
        assertEquals(3, imetas.size)
        assertTrue(imetas[0].contains("url https://b.example/master.m3u8"))
        assertTrue(imetas.all { it.contains("m $HLS_PLAYLIST_MIME") && it.contains("image https://b.example/poster.jpg") })
        assertTrue(template.tags.any { it[0] == "d" && it[1] == "d1" })
    }

    @Test
    fun portraitIsAShortVideo() {
        val built = HlsVideoEventBuilder.build(publish(720, 1280))
        assertEquals(34236, assertIs<HlsVideoEventTemplate.Vertical>(built.template).template.kind)
    }

    @Test
    fun theSiblingNoteMirrorsTheMaster() {
        val note =
            HlsKind1SiblingBuilder.build("Title", "", "https://b.example/master.m3u8", "c".repeat(64), DimensionTag(1280, 720), null, null, null, 1000)
        assertEquals(1, note.kind)
        assertEquals("Title\n\nhttps://b.example/master.m3u8", note.content)
        assertTrue(note.tags.any { it[0] == "r" && it[1] == "https://b.example/master.m3u8" })
        assertTrue(note.tags.single { it[0] == "imeta" }.contains("dim 1280x720"))
    }
}
