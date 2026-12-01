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
package com.vitorpamplona.amethyst.commons.claudecode.containers

import com.vitorpamplona.agents.PermissionMode
import com.vitorpamplona.amethyst.commons.claudecode.AgentWorkspaces
import com.vitorpamplona.amethyst.commons.claudecode.ClaudeCodeService
import com.vitorpamplona.amethyst.commons.claudecode.GitWorkspace
import com.vitorpamplona.amethyst.commons.claudecode.fileUrl
import com.vitorpamplona.claudecode.ClaudeBackend
import com.vitorpamplona.claudecode.process.ClaudeCodeOptions
import com.vitorpamplona.claudecode.process.ClaudeCodeStarter
import com.vitorpamplona.claudecode.session.ClaudeSessionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A whole container workstream through the service, against the real runtime:
 * `AGENT_CONTAINER_LIVE=1`. A local bare repository stands in for GitHub.
 */
class ContainerWorkstreamTest {
    @Test
    fun aWorkstreamClonesIntoItsContainerAndItsChatStartsThere() {
        if (System.getenv("AGENT_CONTAINER_LIVE") != "1") return
        val config = Files.createTempDirectory("claude-config").toFile()
        val work = Files.createTempDirectory("work").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        var started: ClaudeCodeOptions? = null
        val agentsRoot = File(config, "agents")
        val containers = AgentContainers(agentsRoot, claudeConfigDir = config)
        val service =
            ClaudeCodeService(
                backends =
                    listOf(
                        ClaudeBackend(
                            ClaudeSessionStore(config),
                            ClaudeCodeStarter { options, _ ->
                                started = options
                                throw IOException("recorded")
                            },
                            findExecutable = { null },
                        ),
                    ),
                scope = scope,
                agentWorkspaces = AgentWorkspaces(agentsRoot),
                deviceTools = false,
                agentContainers = containers,
            )
        var workspaceDir: File? = null
        try {
            runBlocking {
                val chat = service.newWorkstream(listOf(remote(work, "demo")), "Boxed", inContainer = true)
                assertEquals(PermissionMode.BYPASS, chat.state.value.permissionMode)
                withTimeout(1_800_000) { while (chat.state.value.cloning != null) delay(100) }
                assertNull(chat.state.value.error, "${chat.state.value.error}")

                val ws = service.agentWorkspaces.list().single()
                workspaceDir = File(ws.dir)
                val container = assertNotNull(ws.container)
                assertEquals("amethyst-ws-boxed", container.name)
                // The clone is in the container's volume, not on this computer.
                val clone = File(ws.dir, "demo")
                assertFalse(File(clone, ".git").exists())
                // The app's git reads it there.
                val info = assertNotNull(GitWorkspace.inspect(clone))
                assertEquals("agent/boxed", info.branch)
                // Its git sends github.com to the app's proxy, which holds the credential.
                val urls = containers.runtime()!!.exec(container.name, listOf("git", "config", "--get-regexp", "^url\\."))
                assertTrue("host.docker.internal:${containers.github.port()}/" in urls.output && "insteadof https://github.com/" in urls.output, urls.output)
                // The history folder is linked where the session list reads.
                assertTrue(File(config, "projects/amethyst-container-boxed").isDirectory)

                chat.send("hello")
                withTimeout(120_000) { while (started == null) delay(50) }
                val options = assertNotNull(started)
                assertEquals("amethyst-ws-boxed", options.container?.container)
                assertEquals(ws.dir, options.cwd.path)
                assertEquals(listOf(clone.path), options.addDirs.map { it.path })
                assertEquals("true", options.environment["CLAUDE_CODE_REMOTE"])

                service.deleteWorkspace(ws)
                assertNull(containers.runtime()!!.state("amethyst-ws-boxed"))
            }
        } finally {
            scope.cancel()
            containers.runtime()?.let {
                it.remove("amethyst-ws-boxed")
                it.removeVolume("amethyst-ws-boxed")
            }
            workspaceDir?.let { ContainerFolders.unbind(it) }
            config.deleteRecursively()
            work.deleteRecursively()
        }
    }

    /** A bare "remote" with one commit on main, by file URL. */
    private fun remote(
        work: File,
        name: String,
    ): String {
        val remote = File(work, "$name.git")
        val seed = File(work, "$name-seed").apply { mkdirs() }
        git(work, "init", "--quiet", "--bare", "--initial-branch=main", remote.absolutePath)
        git(seed, "init", "--quiet", "--initial-branch=main")
        File(seed, "README.md").writeText("app\n")
        git(seed, "add", ".")
        git(seed, "-c", "user.name=t", "-c", "user.email=t@t", "commit", "--quiet", "-m", "init")
        git(remote, "fetch", "--quiet", seed.absolutePath, "main:main")
        return fileUrl(remote)
    }

    private fun git(
        dir: File,
        vararg args: String,
    ) {
        val p = ProcessBuilder(listOf("git") + args).directory(dir).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        check(p.waitFor() == 0) { out }
    }
}
