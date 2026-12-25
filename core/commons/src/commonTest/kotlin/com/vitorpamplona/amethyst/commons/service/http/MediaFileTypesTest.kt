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
package com.vitorpamplona.amethyst.commons.service.http

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MediaFileTypesTest {
    private val hash = "b1674191a88ec5cdd733e4240a81803105dc412d6c6708d53ab94fc248f4f553"

    private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    private fun ascii(
        text: String,
        padTo: Int = 0,
    ) = text.encodeToByteArray().copyOf(maxOf(padTo, text.length))

    @Test
    fun aBlossomHashGetsTheDeclaredTypesExtension() {
        assertEquals("$hash.jpg", MediaFileTypes.fileNameFor("https://blossom.example/$hash", "image/jpeg"))
        assertEquals("$hash.mp4", MediaFileTypes.fileNameFor("https://blossom.example/$hash", "video/mp4; codecs=avc1"))
    }

    @Test
    fun theCiphertextsExtensionIsReplaced() {
        assertEquals("$hash.png", MediaFileTypes.fileNameFor("https://blossom.example/$hash.bin", "image/png"))
        assertEquals("$hash.pdf", MediaFileTypes.fileNameFor("https://blossom.example/$hash.jpg?x=1#frag", "application/pdf"))
    }

    @Test
    fun aCiphertextExtensionIsDroppedWhenTheTypeIsUnknown() {
        assertEquals(hash, MediaFileTypes.fileNameFor("https://blossom.example/$hash.bin", null))
        assertEquals(hash, MediaFileTypes.fileNameFor("https://blossom.example/$hash.enc", "application/octet-stream"))
    }

    @Test
    fun aRealExtensionStaysWhenTheTypeHasNoneOfItsOwn() {
        assertEquals("notes.odt", MediaFileTypes.fileNameFor("https://x.example/notes.odt", "application/vnd.oasis.opendocument.text"))
    }

    @Test
    fun aBlossomUriAndAnEmptyPathStillGetAName() {
        assertEquals("$hash.webp", MediaFileTypes.fileNameFor("blossom:$hash.bin?xs=cdn.example", "image/webp"))
        assertEquals("media.gif", MediaFileTypes.fileNameFor("https://x.example/", "image/gif", fallbackBase = "media"))
    }

    @Test
    fun uninformativeTypesAreIgnored() {
        assertNull(MediaFileTypes.clean("application/octet-stream"))
        assertNull(MediaFileTypes.clean(" "))
        assertEquals("image/png", MediaFileTypes.clean("IMAGE/PNG; charset=binary"))
    }

    @Test
    fun theDeclaredTypeWinsOverTheBytes() {
        assertEquals("image/heic", MediaFileTypes.resolve("image/heic", bytes(0xFF, 0xD8, 0xFF, 0xE0)))
        assertEquals("image/jpeg", MediaFileTypes.resolve("application/octet-stream", bytes(0xFF, 0xD8, 0xFF, 0xE0)))
        assertEquals("image/jpeg", MediaFileTypes.resolve(null, bytes(0xFF, 0xD8, 0xFF, 0xE0)))
    }

    @Test
    fun sniffsCommonFormats() {
        assertEquals("image/png", MediaFileTypes.sniff(bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0)))
        assertEquals("image/gif", MediaFileTypes.sniff(ascii("GIF89a")))
        assertEquals("image/webp", MediaFileTypes.sniff(ascii("RIFF\u0000\u0000\u0000\u0000WEBPVP8 ")))
        assertEquals("audio/wav", MediaFileTypes.sniff(ascii("RIFF\u0000\u0000\u0000\u0000WAVEfmt ")))
        assertEquals("video/mp4", MediaFileTypes.sniff(ascii("\u0000\u0000\u0000\u0018ftypisom")))
        assertEquals("video/quicktime", MediaFileTypes.sniff(ascii("\u0000\u0000\u0000\u0014ftypqt  ")))
        assertEquals("image/heic", MediaFileTypes.sniff(ascii("\u0000\u0000\u0000\u0018ftypheic")))
        assertEquals("image/avif", MediaFileTypes.sniff(ascii("\u0000\u0000\u0000\u001Cftypavif")))
        assertEquals("audio/mp4", MediaFileTypes.sniff(ascii("\u0000\u0000\u0000\u0020ftypM4A ")))
        assertEquals("application/pdf", MediaFileTypes.sniff(ascii("%PDF-1.7\n")))
        assertEquals("audio/opus", MediaFileTypes.sniff(ascii("OggS", 28) + ascii("OpusHead")))
        assertEquals("audio/mpeg", MediaFileTypes.sniff(ascii("ID3\u0004")))
        assertEquals("application/zip", MediaFileTypes.sniff(bytes(0x50, 0x4B, 0x03, 0x04)))
        assertEquals("image/svg+xml", MediaFileTypes.sniff(ascii("<?xml version=\"1.0\"?><svg xmlns")))
    }

    @Test
    fun ciphertextSniffsAsNothing() {
        assertNull(MediaFileTypes.sniff(bytes(0x13, 0x9A, 0x22, 0x7C, 0x00, 0x51, 0xE4, 0x08)))
        assertNull(MediaFileTypes.sniff(ByteArray(0)))
    }

    @Test
    fun extensionsOfTheTypesASaveMeets() {
        assertEquals("jpg", MediaFileTypes.extensionFor("image/jpeg"))
        assertEquals("mov", MediaFileTypes.extensionFor("video/quicktime"))
        assertEquals("m4a", MediaFileTypes.extensionFor("audio/mp4"))
        assertNull(MediaFileTypes.extensionFor("application/x-unknown"))
    }
}
