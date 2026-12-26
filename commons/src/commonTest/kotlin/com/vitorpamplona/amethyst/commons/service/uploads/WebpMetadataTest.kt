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
package com.vitorpamplona.amethyst.commons.service.uploads

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class WebpMetadataTest {
    private fun chunk(
        name: String,
        data: ByteArray,
    ) = name.encodeToByteArray() + size(data.size) + data + ByteArray(data.size % 2)

    private fun size(value: Int) = ByteArray(4) { (value ushr (8 * it)).toByte() }

    private fun webp(vararg chunks: ByteArray): ByteArray {
        val body = "WEBP".encodeToByteArray() + chunks.fold(ByteArray(0)) { all, chunk -> all + chunk }
        return "RIFF".encodeToByteArray() + size(body.size) + body
    }

    private fun extended(flags: Int) = chunk("VP8X", byteArrayOf(flags.toByte(), 0, 0, 0, 9, 0, 0, 9, 0, 0))

    private val pixels = chunk("VP8 ", byteArrayOf(1, 2, 3))
    private val profile = chunk("ICCP", byteArrayOf(4, 5))

    @Test
    fun dropsTheMetadataAndItsFlags() {
        // 0x20: a colour profile; 0x02: an animation. Both stay.
        val picture = webp(extended(0x2e), profile, pixels, chunk("EXIF", ByteArray(7) { 9 }), chunk("XMP ", ByteArray(4)))
        assertContentEquals(webp(extended(0x22), profile, pixels), webpWithoutMetadata(picture))
    }

    @Test
    fun leavesOneWithoutMetadataAlone() {
        val picture = webp(pixels)
        assertSame(picture, webpWithoutMetadata(picture))
    }

    @Test
    fun acceptsALastChunkWithoutItsPadding() {
        val picture = webp(extended(0x08), chunk("EXIF", ByteArray(2)), pixels)
        assertContentEquals(webp(extended(0), pixels).dropLast(1).toByteArray().also { it[4] = (it.size - 8).toByte() }, webpWithoutMetadata(picture.dropLast(1).toByteArray()))
    }

    @Test
    fun refusesWhatItCannotFollow() {
        assertNull(webpWithoutMetadata(ByteArray(0)))
        assertNull(webpWithoutMetadata("RIFF1234WAVE".encodeToByteArray()))
        val picture = webp(extended(0x08), pixels, chunk("EXIF", ByteArray(20)))
        assertNull(webpWithoutMetadata(picture.copyOf(picture.size - 6)))
        assertNull(webpWithoutMetadata(webp(pixels) + "EX".encodeToByteArray()))
        assertNull(webpWithoutMetadata(webp("EXIF".encodeToByteArray() + byteArrayOf(-1, -1, -1, -1))))
    }
}
