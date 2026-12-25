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
package com.vitorpamplona.agents

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class ContainerExecTest {
    private val exec =
        ContainerExec(
            docker = "/usr/local/bin/docker",
            container = "amethyst-ws-demo",
            user = "agent",
            environment = mapOf("CLAUDE_CODE_OAUTH_TOKEN" to "secret-token"),
            clientEnvironment = mapOf("PATH" to "/usr/bin", "HOME" to "/Users/me"),
        )

    @Test
    fun runsTheProgramInItsOwnSessionInTheContainersFolder() {
        val command = exec.command("/workspace/amethyst", mapOf("FOO" to "bar"), listOf("claude", "--print"), "run-1")
        assertEquals(
            listOf(
                "/usr/local/bin/docker",
                "exec",
                "-i",
                "-u",
                "agent",
                "-w",
                "/workspace/amethyst",
                "-e",
                "CLAUDE_CODE_OAUTH_TOKEN",
                "-e",
                "FOO",
                "amethyst-ws-demo",
                "setsid",
                "-w",
                "sh",
                "-c",
                "echo $$ > /tmp/amethyst-run-run-1; exec \"$@\"",
                "sh",
                "claude",
                "--print",
            ),
            command,
        )
    }

    @Test
    fun valuesGoInTheClientsEnvironmentNeverOnTheCommandLine() {
        val command = exec.command("/workspace", mapOf("FOO" to "bar"), listOf("claude"), "run-1")
        assertFalse(command.any { "secret-token" in it || "bar" == it })
        val env = exec.processEnvironment(mapOf("FOO" to "bar"))
        assertEquals("secret-token", env["CLAUDE_CODE_OAUTH_TOKEN"])
        assertEquals("bar", env["FOO"])
        assertEquals("/usr/bin", env["PATH"])
    }

    @Test
    fun theOptionsVariablesWinOverTheContainers() {
        val env = exec.processEnvironment(mapOf("CLAUDE_CODE_OAUTH_TOKEN" to "other"))
        assertEquals("other", env["CLAUDE_CODE_OAUTH_TOKEN"])
    }

    @Test
    fun cleanupEndsTheRunsSessionAsRoot() {
        assertEquals(
            listOf(
                "/usr/local/bin/docker",
                "exec",
                "-u",
                "0",
                "amethyst-ws-demo",
                "sh",
                "-c",
                "[ -f /tmp/amethyst-run-run-1 ] && pkill -KILL -s \"$(cat /tmp/amethyst-run-run-1)\"; rm -f /tmp/amethyst-run-run-1",
            ),
            exec.cleanupCommand("run-1"),
        )
    }

    /** Against a real runtime: `AGENT_CONTAINER_LIVE=1`, with `docker` on the PATH and `ubuntu:24.04` pullable. */
    @Test
    fun aRunCarriesItsPipeAndLeavesNothingBehind() {
        if (System.getenv("AGENT_CONTAINER_LIVE") != "1") return
        val name = "amethyst-exec-test-${System.nanoTime()}"
        docker("run", "-d", "--rm", "--init", "--name", name, "ubuntu:24.04", "sleep", "600")
        try {
            val live = ContainerExec("docker", name, clientEnvironment = System.getenv())
            runBlocking {
                // A child that ignores stdin, like a build the agent started, then an echo of stdin.
                val process = live.start("/tmp", mapOf("GREETING" to "hello"), listOf("sh", "-c", "sleep 300 & echo \"\$GREETING\"; cat"))
                val transport = ProcessTransport(process)
                val lines = Channel<String>(Channel.UNLIMITED)
                // Read the way a chat does, all along: a pipe read can't be cancelled, only ended by the process.
                val reader = launch(Dispatchers.IO) { transport.lines.collect { lines.send(it) } }
                try {
                    assertEquals("hello", withTimeout(30_000) { lines.receive() })
                    transport.write("echoed")
                    assertEquals("echoed", withTimeout(30_000) { lines.receive() })
                    assertEquals(2, sleeps(name), "the container's own sleep and the run's")
                } finally {
                    transport.kill()
                    reader.join()
                }
                // The cleanup runs once the client is gone.
                var left = sleeps(name)
                var tries = 0
                while (left > 1 && tries++ < 50) {
                    delay(200)
                    left = sleeps(name)
                }
                assertEquals(1, left, "only the container's own sleep should be left")
            }
        } finally {
            docker("rm", "-f", name)
        }
    }

    private fun sleeps(container: String) = docker("exec", container, "pgrep", "-x", "sleep").lines().count { it.isNotBlank() }

    private fun docker(vararg args: String): String {
        val process = ProcessBuilder(listOf("docker") + args).redirectErrorStream(true).start()
        val out = process.inputStream.bufferedReader().readText()
        process.waitFor(120, TimeUnit.SECONDS)
        return out
    }
}
