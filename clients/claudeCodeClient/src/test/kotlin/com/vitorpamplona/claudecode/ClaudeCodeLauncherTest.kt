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
package com.vitorpamplona.claudecode

import com.vitorpamplona.agents.ContainerExec
import com.vitorpamplona.agents.PermissionMode
import com.vitorpamplona.claudecode.process.ClaudeCodeLauncher
import com.vitorpamplona.claudecode.process.ClaudeCodeOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ClaudeCodeLauncherTest {
    @Test
    fun argumentsAskTheHostForPermissions() {
        val args = ClaudeCodeLauncher().arguments(ClaudeCodeOptions(cwd = File("/work")))
        assertEquals(
            listOf(
                "--print",
                "--input-format",
                "stream-json",
                "--output-format",
                "stream-json",
                "--verbose",
                "--permission-prompt-tool",
                "stdio",
                "--include-partial-messages",
            ),
            args,
        )
    }

    @Test
    fun resumeForkModelAndMode() {
        val args =
            ClaudeCodeLauncher().arguments(
                ClaudeCodeOptions(
                    cwd = File("/work"),
                    resumeSessionId = "abc",
                    forkSession = true,
                    model = "sonnet",
                    permissionMode = PermissionMode.ACCEPT_EDITS,
                    includePartialMessages = false,
                ),
            )
        val tail = args.drop(8)
        assertEquals(listOf("--resume", "abc", "--fork-session", "--model", "sonnet", "--permission-mode", "acceptEdits"), tail)
    }

    @Test
    fun anUnsavedSessionAsksClaudeCodeToWriteNothing() {
        val unsaved = ClaudeCodeLauncher().arguments(ClaudeCodeOptions(cwd = File("/work"), resumeSessionId = "abc", forkSession = true, persistSession = false))
        assertTrue("--no-session-persistence" in unsaved)
        assertFalse("--no-session-persistence" in ClaudeCodeLauncher().arguments(ClaudeCodeOptions(cwd = File("/work"))))
    }

    @Test
    fun disallowedToolsGoInOneFlag() {
        val args = ClaudeCodeLauncher().arguments(ClaudeCodeOptions(cwd = File("/work"), disallowedTools = listOf("Bash(git push:*)", "Bash(ngit send:*)")))
        assertEquals(listOf("--disallowedTools", "Bash(git push:*),Bash(ngit send:*)"), args.takeLast(2))
    }

    @Test
    fun childPathGetsTheExecutablesFolder() {
        val launcher = ClaudeCodeLauncher(environment = mapOf("PATH" to "/usr/bin", "HOME" to "/home/u"))
        val env = launcher.childEnvironment(File("/opt/claude/bin/claude"))
        val path = env.getValue("PATH").split(File.pathSeparator)
        assertEquals("/usr/bin", path.first())
        assertTrue("/opt/claude/bin" in path)
        assertTrue("/home/u/.local/bin" in path)
    }

    @Test
    fun pathFirstFoldersLeadTheProcessPath() {
        val launcher = ClaudeCodeLauncher(environment = mapOf("PATH" to "/usr/bin:/opt/git/bin", "HOME" to "/home/u"))
        val env = launcher.processEnvironment(File("/opt/claude/bin/claude"), ClaudeCodeOptions(cwd = File("/work"), environment = mapOf("A" to "1"), pathFirst = listOf(File("/opt/git/bin"))))
        val path = env.getValue("PATH").split(File.pathSeparator)
        assertEquals(listOf("/opt/git/bin", "/usr/bin"), path.take(2))
        assertEquals(1, path.count { it == "/opt/git/bin" })
        assertEquals("1", env["A"])
    }

    @Test
    fun inAContainerTheImagesClaudeRunsWithTheContainersPaths() {
        val options =
            ClaudeCodeOptions(
                cwd = File("/workspace/amethyst"),
                addDirs = listOf(File("/workspace/quartz")),
                container = ContainerExec("docker", "amethyst-ws-demo"),
            )
        val command = ClaudeCodeLauncher().containerCommand(options)
        assertEquals("claude", command.first())
        val addDir = command.indexOf("--add-dir")
        assertEquals("/workspace/quartz", command[addDir + 1])
    }

    @Test
    fun aStartCancelledBeforeTheHandshakeEndsTheProcess() =
        runBlocking {
            // A `claude` that never answers `initialize`, and says its pid.
            val dir = createTempDirectory("silent-claude").toFile()
            val pidFile = File(dir, "pid")
            val script = File(dir, "claude")
            script.writeText("#!/bin/sh\necho $$ > '${pidFile.absolutePath}'\nexec sleep 600\n")
            assertTrue(script.setExecutable(true))
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val started = withTimeoutOrNull(2_000) { ClaudeCodeLauncher(executable = { script }).start(ClaudeCodeOptions(cwd = dir), scope) }
                assertNull(started)
                val process = ProcessHandle.of(pidFile.readText().trim().toLong())
                val deadline = System.currentTimeMillis() + 5_000
                while (process.map { it.isAlive }.orElse(false) && System.currentTimeMillis() < deadline) delay(50)
                assertFalse(process.map { it.isAlive }.orElse(false), "the silent claude is still running")
            } finally {
                scope.cancel()
                dir.deleteRecursively()
            }
        }
}
