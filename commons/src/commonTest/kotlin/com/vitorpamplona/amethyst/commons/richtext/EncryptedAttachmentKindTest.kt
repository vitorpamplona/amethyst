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
package com.vitorpamplona.amethyst.commons.richtext

import kotlin.test.Test
import kotlin.test.assertEquals

class EncryptedAttachmentKindTest {
    private val blob = "https://blossom.example/3f1c0a9e2b7d4c5f8a6e1d0b9c8a7f6e5d4c3b2a1f0e9d8c7b6a5f4e3d2c1b0a"

    @Test
    fun aWhiteNoiseContactIsAFileNotAVideo() {
        // White Noise sends a contact as an encrypted vCard: `m text/vcard` on a Blossom URL with
        // no extension. It used to fall through the image-or-else-video split into the player.
        assertEquals(EncryptedAttachmentKind.FILE, encryptedAttachmentKind("text/vcard", blob))
    }

    @Test
    fun documentsAndArchivesAreFiles() {
        assertEquals(EncryptedAttachmentKind.FILE, encryptedAttachmentKind("application/pdf", blob))
        assertEquals(EncryptedAttachmentKind.FILE, encryptedAttachmentKind("application/zip", blob))
        assertEquals(EncryptedAttachmentKind.FILE, encryptedAttachmentKind("text/plain", "$blob.txt"))
    }

    @Test
    fun declaredMediaKeepsItsViewer() {
        assertEquals(EncryptedAttachmentKind.IMAGE, encryptedAttachmentKind("image/jpeg", blob))
        assertEquals(EncryptedAttachmentKind.VIDEO, encryptedAttachmentKind("video/mp4", blob))
        assertEquals(EncryptedAttachmentKind.AUDIO, encryptedAttachmentKind("audio/ogg", blob))
        assertEquals(EncryptedAttachmentKind.VIDEO, encryptedAttachmentKind("application/vnd.apple.mpegurl", blob))
    }

    @Test
    fun anUndeclaredTypeFallsBackToTheExtension() {
        assertEquals(EncryptedAttachmentKind.IMAGE, encryptedAttachmentKind(null, "$blob.png"))
        assertEquals(EncryptedAttachmentKind.VIDEO, encryptedAttachmentKind("", "$blob.mp4"))
        assertEquals(EncryptedAttachmentKind.AUDIO, encryptedAttachmentKind(null, "$blob.mp3"))
        assertEquals(EncryptedAttachmentKind.FILE, encryptedAttachmentKind(null, blob))
    }

    @Test
    fun anImageExtensionWinsOverAnOddDeclaredType() {
        // The MIP-04 renderer always treated an image URL as an image whatever `m` said.
        assertEquals(EncryptedAttachmentKind.IMAGE, encryptedAttachmentKind("application/octet-stream", "$blob.webp"))
    }
}
