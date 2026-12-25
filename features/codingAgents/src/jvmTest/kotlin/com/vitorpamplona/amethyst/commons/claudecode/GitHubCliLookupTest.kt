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
package com.vitorpamplona.amethyst.commons.claudecode

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Tests never find the developer's `gh`: the build turns the lookup off ([GitHubPullRequests.NO_GH_ENV]). */
class GitHubCliLookupTest {
    private fun dirWithGh(): File {
        val dir = Files.createTempDirectory("gh-path").toFile()
        val name = if (System.getProperty("os.name").orEmpty().startsWith("Windows")) "gh.exe" else "gh"
        File(dir, name).apply {
            writeText("#!/bin/sh\nexit 1\n")
            check(setExecutable(true)) { "could not make $this executable" }
        }
        return dir
    }

    @Test
    fun aGhOnThePathIsFound() {
        val dir = dirWithGh()
        try {
            assertEquals(dir, GitHubPullRequests.find(mapOf("PATH" to dir.path))?.parentFile)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun theSwitchHidesIt() {
        val dir = dirWithGh()
        try {
            assertNull(GitHubPullRequests.find(mapOf("PATH" to dir.path, GitHubPullRequests.NO_GH_ENV to "1")))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun theBuildTurnsItOffForTests() {
        // The live container tests keep the real login on purpose.
        if (System.getenv("AGENT_CONTAINER_LIVE") == "1") return
        assertEquals("1", System.getenv(GitHubPullRequests.NO_GH_ENV))
        assertNull(GitHubPullRequests.find())
    }
}
