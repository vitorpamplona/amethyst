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
package com.vitorpamplona.amethyst.commons.service.upload

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class MetadataOutcomeTest {
    private fun file(vararg bytes: Int) = File.createTempFile("outcome", ".bin").apply { deleteOnExit() }.also { it.writeBytes(ByteArray(bytes.size) { i -> bytes[i].toByte() }) }

    @Test
    fun itSaysWhatWasDoneToTheFile() {
        // SOI, an APP0 with two bytes of payload, EOI: a JPEG with no EXIF segment.
        val plain = file(0xFF, 0xD8, 0xFF, 0xE0, 0x00, 0x04, 0x00, 0x00, 0xFF, 0xD9)
        val png = file(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        assertEquals(MetadataOutcome.STRIPPED, MetadataOutcome.of(plain, file(1), stripExif = true))
        assertEquals(MetadataOutcome.KEPT, MetadataOutcome.of(plain, plain, stripExif = false))
        assertEquals(MetadataOutcome.NOT_SUPPORTED, MetadataOutcome.of(png, png, stripExif = true))
        assertEquals(MetadataOutcome.NONE_FOUND, MetadataOutcome.of(plain, plain, stripExif = true))
    }
}
