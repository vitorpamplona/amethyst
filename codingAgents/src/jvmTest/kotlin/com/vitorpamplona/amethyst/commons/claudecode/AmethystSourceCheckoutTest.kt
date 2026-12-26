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

import com.vitorpamplona.agents.AgentStartOptions
import com.vitorpamplona.claudecode.ClaudeBackend
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AmethystSourceCheckoutTest {
    private val root = Files.createTempDirectory("checkout").toFile()

    private fun amethystAt(dir: File) =
        dir.also {
            File(it, "commons/src").mkdirs()
            File(it, "commonsUI/src").mkdirs()
            File(it, "desktopApp").mkdirs()
            File(it, "AGENTS.md").writeText("x")
            File(it, "settings.gradle.kts").writeText("x")
        }

    private fun quartzAt(dir: File) =
        dir.also {
            File(it, "quartz/src/commonMain").mkdirs()
            File(it, "AGENTS.md").writeText("x")
        }

    @Test
    fun foundFromTheFolderTheAppRunsInWithQuartzBesideIt() {
        val amethyst = amethystAt(File(root, "amethyst"))
        val quartz = quartzAt(File(root, "quartz"))
        val found = AmethystSourceCheckout.find(property = { if (it == "user.dir") File(amethyst, "desktopApp").path else null }, env = { null })!!
        assertEquals(amethyst.canonicalFile, found.amethyst.canonicalFile)
        assertEquals(quartz.canonicalFile, found.quartz?.canonicalFile)
    }

    @Test
    fun aPackagedAppFindsNone() {
        assertNull(AmethystSourceCheckout.find(property = { if (it == "user.dir") root.path else null }, env = { null }))
    }

    @Test
    fun aNamedFolderWinsAndMustBeACheckout() {
        val amethyst = amethystAt(File(root, "elsewhere/amethyst"))
        assertEquals(amethyst.canonicalFile, AmethystSourceCheckout.find(property = { null }, env = { if (it == "AMETHYST_SOURCE_DIR") amethyst.path else null })!!.amethyst.canonicalFile)
        assertNull(AmethystSourceCheckout.find(property = { if (it == "amethyst.sourceDir") root.path else null }, env = { null }))
    }

    @Test
    fun claudeCodeGetsReadToolsOnlyUnderTheReadableFolders() {
        val folder = File(root, "amethyst")
        val options = ClaudeBackend.claudeOptions(AgentStartOptions(cwd = root, onlyHostTools = true, readableFolders = listOf(folder), preApprovedTools = listOf("mcp__x__y")))
        assertEquals(listOf("Read", "Grep", "Glob"), options.tools)
        // Claude Code's absolute-path form: `//` and forward slashes, a Windows drive as `/c/…` (ReadRuleTest).
        val path = folder.absolutePath.replace('\\', '/').replace(Regex("^([A-Za-z]):")) { "/" + it.groupValues[1].lowercase() }
        assertEquals(listOf("mcp__x__y", "Read(/$path/**)"), options.allowedTools)
        // Without readable folders the assistant keeps no built-in tool at all.
        assertEquals(emptyList(), ClaudeBackend.claudeOptions(AgentStartOptions(cwd = root, onlyHostTools = true)).tools)
        assertTrue(options.addDirs.isEmpty(), "a checkout's CLAUDE.md and skills must not load into the assistant")
    }
}
