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
import kotlin.test.assertEquals

class PasteKindTest {
    private fun kind(
        mediaFiles: Boolean = false,
        otherFiles: Boolean = false,
        picture: Boolean = false,
        text: String? = null,
    ) = pasteKind(mediaFiles, otherFiles, picture, text)

    @Test
    fun aScreenshotIsAPicture() = assertEquals(PasteKind.PICTURE, kind(picture = true))

    @Test
    fun plainTextIsText() = assertEquals(PasteKind.TEXT, kind(text = "hello"))

    @Test
    fun anAddressAloneIsText() = assertEquals(PasteKind.TEXT, kind(text = "https://example.com/a.png"))

    @Test
    fun anEmptyClipboardIsLeftToTheField() = assertEquals(PasteKind.TEXT, kind())

    @Test
    fun wordsWinOverTheirRendering() {
        assertEquals(PasteKind.TEXT, kind(picture = true, text = "A1\tB1\nA2\tB2"))
        assertEquals(PasteKind.TEXT, kind(picture = true, text = "word"))
        assertEquals(PasteKind.TEXT, kind(picture = true, text = "see https://example.com"))
    }

    @Test
    fun aPictureWinsOverItsOwnAddress() {
        assertEquals(PasteKind.PICTURE, kind(picture = true, text = "https://example.com/cat.png\n"))
        assertEquals(PasteKind.PICTURE, kind(picture = true, text = "file:///home/me/cat.png"))
        assertEquals(PasteKind.PICTURE, kind(picture = true, text = " \n"))
    }

    @Test
    fun copiedMediaFilesWinOverTheirNamesAndIcon() = assertEquals(PasteKind.MEDIA_FILES, kind(mediaFiles = true, otherFiles = true, picture = true, text = "/home/me/cat.png"))

    @Test
    fun otherFilesNeverPasteTheirIcon() {
        assertEquals(PasteKind.TEXT, kind(otherFiles = true, picture = true))
        assertEquals(PasteKind.TEXT, kind(otherFiles = true, picture = true, text = "notes.pdf"))
    }
}
