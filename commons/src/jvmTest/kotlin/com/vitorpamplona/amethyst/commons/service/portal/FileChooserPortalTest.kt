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
package com.vitorpamplona.amethyst.commons.service.portal

import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FileChooserPortalTest {
    @Test
    fun theRequestPathIsTheSenderAndTheToken() {
        assertEquals(
            "/org/freedesktop/portal/desktop/request/1_42/amethyst_ab12",
            FileChooserPortal.requestPath(":1.42", "amethyst_ab12"),
        )
    }

    @Test
    fun aFilterOffersEachExtensionInBothCasesAndItsMimeTypes() {
        val filter = FileChooserPortal.toStruct(FileFilter("Images", listOf("png", ".JPG", " "), listOf("image/webp")))
        assertEquals("Images", filter.name)
        assertEquals(
            listOf(0 to "*.png", 0 to "*.PNG", 0 to "*.jpg", 0 to "*.JPG", 1 to "image/webp"),
            filter.patterns.map { it.kind.toInt() to it.pattern },
        )
    }

    /** dbus-java checks a Variant against its signature: the filters must marshal as `a(sa(us))`. */
    @Test
    fun theFiltersAreTheSignatureThePortalReads() {
        val filters = listOf(FileChooserPortal.toStruct(FileFilter("Images", listOf("png"))))
        assertEquals("a(sa(us))", Variant(filters, "a(sa(us))").sig)
        assertEquals("(sa(us))", Variant(filters.first(), "(sa(us))").sig)
    }

    @Test
    fun aChosenAnswerIsItsFileUris() {
        val results = mapOf<String, Variant<*>>("uris" to Variant(listOf("file:///run/user/1000/doc/ab12/My%20Photo.png", "https://example.com/x"), "as"))
        assertEquals(listOf(File("/run/user/1000/doc/ab12/My Photo.png")), FileChooserPortal.filesOf(0, results))
    }

    @Test
    fun aCancelledOrFailedAnswerIsNoFile() {
        val results = mapOf<String, Variant<*>>("uris" to Variant(listOf("file:///tmp/a"), "as"))
        assertTrue(FileChooserPortal.filesOf(1, results).isEmpty())
        assertTrue(FileChooserPortal.filesOf(2, results).isEmpty())
        assertTrue(FileChooserPortal.filesOf(0, emptyMap()).isEmpty())
    }

    @Test
    fun onlyFileUrisAreFiles() {
        assertNull(FileChooserPortal.fileOf("not a uri at all"))
        assertNull(FileChooserPortal.fileOf("https://example.com/a.png"))
        assertEquals(File("/tmp/a b"), FileChooserPortal.fileOf("file:///tmp/a%20b"))
    }

    @Test
    fun aFolderIsSentAsNulTerminatedBytes() {
        assertContentEquals(byteArrayOf('/'.code.toByte(), 'a'.code.toByte(), 0), FileChooserPortal.nulTerminated("/a"))
        assertEquals(
            UInt32(0),
            FileChooserPortal
                .toStruct(FileFilter("x", listOf("a")))
                .patterns
                .first()
                .kind,
        )
    }
}
