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

import com.vitorpamplona.quartz.nip5aStaticWebsites.tags.PathTag
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Which manifest paths may become files: they are written by a stranger. */
class StaticSiteLayoutTest {
    private val hash = "ab".repeat(32)

    private fun layout(
        vararg paths: String,
        windows: Boolean = false,
    ) = StaticSiteDownloader.layout(paths.map { PathTag(it, hash) }, windows)

    private fun refused(
        vararg paths: String,
        windows: Boolean = false,
    ) {
        assertFailsWith<UnsafeSitePathException>("${paths.toList()} should be refused") { layout(*paths, windows = windows) }
    }

    @Test
    fun ordinaryPathsKeepTheirNames() {
        val files = layout("/index.html", "/a/b c.js", "no-slash.txt", "/.well-known/x", "/a%2e%2e/..x", "/a...")
        assertEquals(listOf("a%2e%2e", "..x"), files.first { it.webPath == "/a%2e%2e/..x" }.segments)
        assertEquals(6, files.size)
        assertEquals(1, layout("/index.html", "/index.html").size)
    }

    @Test
    fun nothingLeavesTheDirectory() {
        refused("/../x")
        refused("..")
        refused("/a/../../x")
        refused("/a/./b")
        refused("//etc/passwd")
        refused("/")
        refused("")
        refused("/a/")
        refused("/a//b")
        refused("/a\\..\\..\\b")
        refused("/C:/x")
        refused("c:x")
        refused("/a\u0000b")
        refused("/a\nb")
        refused("/" + "a".repeat(256))
        refused("/a".repeat(65))
        refused(("/" + "\u00e9".repeat(120)).repeat(18))
        assertEquals(1, layout("/a".repeat(64)).size)
        // One bad path refuses the site, not only itself.
        refused("/index.html", "/../x")
    }

    @Test
    fun noTwoFilesShareAPlaceOnAnyDisk() {
        refused("/README", "/readme")
        refused("/caf\u00e9", "/cafe\u0301")
        refused("/a", "/a/b")
        refused("/A/b", "/a")
        assertFailsWith<UnsafeSitePathException> { StaticSiteDownloader.layout(listOf(PathTag("/x", hash), PathTag("/x", "cd".repeat(32)))) }
    }

    @Test
    fun windowsNamesAreRefusedOnWindows() {
        for (path in listOf("/con", "/aux.txt", "/x/NUL", "/a?", "/ab:stream", "/a.", "/a ")) {
            refused(path, windows = true)
            assertEquals(1, layout(path).size)
        }
        assertEquals(1, layout("/console.log", windows = true).size)
    }
}
