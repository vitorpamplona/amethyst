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
package com.vitorpamplona.amethyst.desktop.app

import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StartupArchiveStampJarsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val trained = 946_728_000_000L

    private fun jar(name: String): File = folder.newFile(name).apply { setLastModified(1_700_000_000_000L) }

    @Test
    fun aNormalStartTouchesNothing() {
        val jar = jar("a.jar")
        assertNull(StartupArchive.stampJars(arrayOf("nostr:npub1abc"), listOf(jar)))
        assertEquals(1_700_000_000_000L, jar.lastModified())
    }

    @Test
    fun everyJarGetsTheTrainedTime() {
        val jars = listOf(jar("a.jar"), jar("b.jar"))
        assertEquals(0, StartupArchive.stampJars(arrayOf("--stamp-jars=$trained"), jars))
        assertEquals(listOf(trained, trained), jars.map { it.lastModified() })
    }

    @Test
    fun aBadTimeOrAMissingJarIsReported() {
        val jar = jar("a.jar")
        assertEquals(1, StartupArchive.stampJars(arrayOf("--stamp-jars=yesterday"), listOf(jar)))
        assertEquals(1_700_000_000_000L, jar.lastModified())
        assertEquals(1, StartupArchive.stampJars(arrayOf("--stamp-jars=$trained"), listOf(jar, File(folder.root, "gone.jar"))))
        assertEquals(1, StartupArchive.stampJars(arrayOf("--stamp-jars=$trained"), emptyList()))
    }
}
