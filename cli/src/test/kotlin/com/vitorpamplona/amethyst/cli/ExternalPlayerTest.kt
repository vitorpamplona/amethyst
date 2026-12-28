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
package com.vitorpamplona.amethyst.cli

import com.vitorpamplona.amethyst.cli.commands.ExternalPlayer
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** `podcast play`: a player of the user's, started without a shell. */
class ExternalPlayerTest {
    private val dir = Files.createTempDirectory("amy-player-test").toFile()

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private fun script(body: String): String =
        File(dir, "tool.sh").run {
            writeText("#!/bin/sh\n$body\n")
            assertTrue(setExecutable(true))
            path
        }

    @Test
    fun thePlayerGetsTheUrlAsOneArgument() {
        val seen = File(dir, "seen")
        val player = ExternalPlayer.find("${script("for a in \"\$@\"; do echo \"\$a\" >> '$seen'; done; exit 5")} --volume 50")!!
        val url = "https://a.example/$(touch x);b.mp3"
        assertEquals(5, ExternalPlayer.play(player, url))
        assertEquals(listOf("--volume", "50", url), seen.readLines())
    }

    @Test
    fun aPlayerIsLookedUpOnThePath() {
        assertNull(ExternalPlayer.find(null, path = dir.path))
        assertFailsWith<BadArgs> { ExternalPlayer.find("no-such-player-here", path = dir.path) }
        File(dir, "vlc").apply { writeText("") }.setExecutable(true).also { assertTrue(it) }
        assertEquals("vlc", ExternalPlayer.find(null, path = "/nowhere${File.pathSeparator}${dir.path}")?.name)
    }
}
