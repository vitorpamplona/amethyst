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
import okhttp3.OkHttpClient
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class StringPreviewSourcesTest {
    @Test
    fun aFolderGivesItsFilesAndNothingOutsideIt() =
        runTest {
            val dir = Files.createTempDirectory("string-previews").toFile()
            val inside = dir.resolve("catalog").apply { check(mkdirs()) }
            inside.resolve("abc.png").writeBytes(byteArrayOf(1, 2))
            dir.resolve("secret.txt").writeText("no")
            val source = StringPreviewSources.folder(inside)
            assertContentEquals(byteArrayOf(1, 2), source.read("abc.png"))
            assertNull(source.read("missing.png"))
            assertNull(source.read("../secret.txt"))
            assertNull(source.read(".."))
            dir.deleteRecursively()
        }

    @Test
    fun withNoLocationThereIsNoCatalog() {
        assertSame(StringPreviewSource.None, StringPreviewSources.of({ OkHttpClient() }, location = null))
    }
}
