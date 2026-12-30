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
package com.vitorpamplona.amethyst.desktop.napplet

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CefLocalPageSessionTest {
    private val dir: File = Files.createTempDirectory("preview root").toFile().canonicalFile

    @AfterTest
    fun tearDown() {
        dir.deleteRecursively()
    }

    @Test
    fun filesUnderTheFolderLoad() {
        val page = File(dir, "plans/proto type.html").apply { parentFile.mkdirs() }
        page.writeText("<html></html>")
        assertTrue(CefLocalPageSession.isInRoot(page.toURI().toString(), dir.path))
        assertTrue(CefLocalPageSession.isInRoot(page.toURI().toString() + "#section", dir.path))
        assertTrue(CefLocalPageSession.isInRoot(File(dir, "plans/style.css").toURI().toString(), dir.path))
    }

    @Test
    fun filesOutsideTheFolderDoNot() {
        assertFalse(CefLocalPageSession.isInRoot(File(dir, "../secrets.txt").toURI().toString(), dir.path))
        assertFalse(CefLocalPageSession.isInRoot("file:///etc/passwd", dir.path))
        // A sibling folder whose name starts with the root's.
        assertFalse(CefLocalPageSession.isInRoot(File(dir.path + "-other/a.html").toURI().toString(), dir.path))
        assertFalse(CefLocalPageSession.isInRoot("https://example.com/a.html", dir.path))
    }
}
