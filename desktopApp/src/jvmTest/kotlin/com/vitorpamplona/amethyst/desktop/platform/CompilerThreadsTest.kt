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
package com.vitorpamplona.amethyst.desktop.platform

import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.assertEquals

class CompilerThreadsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun task(
        id: Int,
        name: String,
    ) = File(folder.newFolder(id.toString()), "comm").writeText("$name\n")

    @Test
    fun `every optimizing thread but the first one gives way`() {
        task(998, "java")
        task(1003, "C2 CompilerThre")
        task(999, "C2 CompilerThre")
        task(1001, "C2 CompilerThre")
        task(1000, "C1 CompilerThre")
        task(1002, "AWT-EventQueue-")
        folder.newFolder("1004") // ended between the listing and the read

        assertEquals(listOf(1001, 1003), CompilerThreads.extraThreads(folder.root))
    }

    @Test
    fun `a single optimizing thread keeps its priority`() {
        task(999, "C2 CompilerThre")

        assertEquals(emptyList(), CompilerThreads.extraThreads(folder.root))
    }

    @Test
    fun `no threads to see is nothing to do`() {
        assertEquals(emptyList(), CompilerThreads.extraThreads(File(folder.root, "missing")))
    }
}
