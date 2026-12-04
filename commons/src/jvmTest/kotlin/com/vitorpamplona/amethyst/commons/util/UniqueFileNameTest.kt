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
package com.vitorpamplona.amethyst.commons.util

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * Saving media on Android 9 and older wrote `Pictures/Amethyst/<name>` straight over any file
 * with that name: a note naming its file like one the user saved earlier replaced it.
 */
class UniqueFileNameTest {
    private val dir = Files.createTempDirectory("unique").toFile().apply { deleteOnExit() }

    @Test
    fun aFreeNameIsKept() {
        assertEquals("cat.jpg", uniqueFileIn(dir, "cat.jpg").name)
    }

    @Test
    fun anExistingFileIsNeverReused() {
        dir.resolve("cat.jpg").writeText("mine")
        val first = uniqueFileIn(dir, "cat.jpg")
        assertEquals("cat (1).jpg", first.name)
        first.writeText("second")
        assertEquals("cat (2).jpg", uniqueFileIn(dir, "cat.jpg").name)
        assertEquals("mine", dir.resolve("cat.jpg").readText())
    }

    @Test
    fun pathStepsAndEmptyNamesFallBack() {
        assertEquals("download", uniqueFileIn(dir, "..").name)
        assertEquals("download", uniqueFileIn(dir, "").name)
        assertEquals("x.png", uniqueFileIn(dir, "../../x.png").name)
        assertFalse(uniqueFileIn(dir, "..").exists())
    }
}
