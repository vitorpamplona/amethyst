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
package com.vitorpamplona.amethyst.commons.media.actions

import com.vitorpamplona.amethyst.commons.model.VideoPostKind
import com.vitorpamplona.amethyst.commons.service.upload.FileHeader
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip68Picture.PictureEvent
import com.vitorpamplona.quartz.nip71Video.VideoNormalEvent
import com.vitorpamplona.quartz.nip71Video.VideoShortEvent
import com.vitorpamplona.quartz.nip94FileMetadata.FileMetadataEvent
import com.vitorpamplona.quartz.nip94FileMetadata.tags.DimensionTag
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The media posts the app's composer and `amy media post` both build, and the gallery entries made from them. */
class MediaPostTemplatesTest {
    private val hash = "a".repeat(64)

    private fun header(
        type: String,
        dim: DimensionTag? = null,
    ) = FileHeader(type, hash, 10, dim, null, null)

    @Test
    fun severalPicturesAreOnePostAndKeepTheirOwnAlt() {
        val template =
            MediaPostTemplates.pictures(
                linkedMapOf("https://x.example/1.png" to header("image/png"), "https://x.example/2.png" to header("image/png")),
                caption = "Trip #travel",
                contentWarningReason = null,
                altByUrl = mapOf("https://x.example/2.png" to "a hill"),
            )
        assertEquals(PictureEvent.KIND, template.kind)
        assertEquals("Trip #travel", template.content)
        val imetas = template.tags.filter { it[0] == "imeta" }
        assertEquals(2, imetas.size)
        assertEquals(listOf("alt Trip #travel", "alt a hill"), imetas.map { tag -> tag.first { it.startsWith("alt ") } })
        assertEquals(listOf("travel"), template.tags.filter { it[0] == "t" }.map { it[1] })
    }

    @Test
    fun aVideoIsShortOrNormalByItsShapeUnlessSaid() {
        fun kindOf(
            dim: DimensionTag?,
            kind: VideoPostKind = VideoPostKind.AUTO,
        ) = MediaPostTemplates.file("https://x.example/v.mp4", header("video/mp4", dim), null, null, videoKind = kind).kind

        assertEquals(VideoShortEvent.KIND, kindOf(DimensionTag(1080, 1920)))
        assertEquals(VideoNormalEvent.KIND, kindOf(DimensionTag(1920, 1080)))
        assertEquals(VideoShortEvent.KIND, kindOf(DimensionTag(1920, 1080), VideoPostKind.SHORT))
        // NIP-71 needs the size: without it the video is a file.
        assertEquals(FileMetadataEvent.KIND, kindOf(null))
        assertEquals(FileMetadataEvent.KIND, MediaPostTemplates.file("https://x.example/a.pdf", header("application/pdf"), null, null).kind)
    }

    @Test
    fun aGalleryEntryCarriesWhatThePostSaysOfTheFile() {
        val post =
            Event(
                "b".repeat(64),
                "c".repeat(64),
                1,
                1,
                arrayOf(arrayOf("imeta", "url https://x.example/1.png", "m image/png", "x $hash", "dim 10x20")),
                "look https://x.example/1.png and https://x.example/2.png",
                "0".repeat(128),
            )
        val described = assertNotNull(ProfileGalleryTemplates.mediaOf(post, "https://x.example/1.png"))
        val tags = ProfileGalleryTemplates.entryOf(post, described).tags
        assertEquals("https://x.example/1.png", tags.first { it[0] == "url" }[1])
        assertEquals(post.id, tags.first { it[0] == "e" }[1])
        assertEquals("image/png", tags.first { it[0] == "m" }[1])
        assertEquals("10x20", tags.first { it[0] == "dim" }[1])
        assertEquals(hash, tags.first { it[0] == "x" }[1])

        // A plain link in the text counts; one the post never shows does not.
        assertNotNull(ProfileGalleryTemplates.mediaOf(post, "https://x.example/2.png"))
        assertNull(ProfileGalleryTemplates.mediaOf(post, "https://x.example/3.png"))
    }

    @Test
    fun aFileSaysItsCaptionAndItsDescription() {
        val template = MediaPostTemplates.file("https://x.example/a.pdf", header("application/pdf"), alt = "a scan", contentWarningReason = null, content = "Read this")
        assertEquals("Read this", template.content)
        assertEquals("a scan", template.tags.first { it[0] == "alt" }[1])
        assertEquals("https://x.example/a.pdf", template.tags.first { it[0] == "url" }[1])
        assertEquals(hash, template.tags.first { it[0] == "x" }[1])
    }
}
