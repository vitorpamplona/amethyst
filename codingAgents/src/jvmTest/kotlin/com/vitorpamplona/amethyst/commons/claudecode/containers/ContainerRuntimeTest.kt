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

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Answers each `docker` command from a table and remembers what was asked. */
class RecordingDocker(
    private val answers: (List<String>) -> DockerResult = { DockerResult(0, "") },
) : DockerRunner {
    val calls = mutableListOf<List<String>>()

    override fun run(
        args: List<String>,
        input: String?,
        timeoutSeconds: Long,
        onLine: ((String) -> Unit)?,
    ): DockerResult {
        calls += args
        return answers(args)
    }
}

class ContainerRuntimeTest {
    private fun runtime(docker: RecordingDocker) = ContainerRuntime("/usr/local/bin/docker", mapOf("PATH" to "/usr/bin"), docker)

    @Test
    fun infoReadsTheDaemonsFacts() {
        val docker =
            RecordingDocker {
                DockerResult(0, """{"ServerVersion":"29.6.2","OperatingSystem":"Docker Desktop","Architecture":"aarch64","NCPU":12,"MemTotal":50427666432}""")
            }
        val info = assertNotNull(runtime(docker).info())
        assertEquals(RuntimeInfo("29.6.2", "Docker Desktop", "aarch64", 12, 50427666432), info)
        assertEquals(listOf("info", "--format", "{{json .}}"), docker.calls.single())
    }

    @Test
    fun noInfoWhenTheDaemonDoesNotAnswer() {
        val docker = RecordingDocker { DockerResult(1, "Cannot connect to the Docker daemon at unix:///var/run/docker.sock") }
        assertNull(runtime(docker).info())
    }

    @Test
    fun aContainerRunsWithAnInitItsMountsAndLimits() {
        // The runtime hands Docker the host's absolute path: on Windows that gains a drive and backslashes.
        val claudeDir = File("/Users/me/.amethyst/agents/meta/demo/claude")
        val args =
            runtime(RecordingDocker()).runArguments(
                ContainerSpec(
                    name = "amethyst-ws-demo",
                    image = "amethyst-agent:abc",
                    labels = mapOf("amethyst.workstream" to "demo"),
                    binds = listOf(BindMount(claudeDir, "/root/.claude")),
                    volumes = listOf(VolumeMount("amethyst-ws-demo", "/workspace"), VolumeMount("amethyst-gradle-ro", "/caches/gradle-ro", readOnly = true)),
                    environment = mapOf("CLAUDE_CODE_REMOTE" to "true"),
                    network = "amethyst-agents",
                    cpus = 4.0,
                    memoryBytes = 16L shl 30,
                    platform = "linux/arm64",
                ),
            )
        assertEquals(
            listOf(
                "run",
                "-d",
                "--init",
                "--name",
                "amethyst-ws-demo",
                "--label",
                "amethyst.workstream=demo",
                "--mount",
                "type=bind,source=${claudeDir.absolutePath},target=/root/.claude",
                "--mount",
                "type=volume,source=amethyst-ws-demo,target=/workspace",
                "--mount",
                "type=volume,source=amethyst-gradle-ro,target=/caches/gradle-ro,readonly",
                "-e",
                "CLAUDE_CODE_REMOTE=true",
                "--network",
                "amethyst-agents",
                "--cpus",
                "4.0",
                "--memory",
                "17179869184b",
                "--platform",
                "linux/arm64",
                "amethyst-agent:abc",
                "sleep",
                "infinity",
            ),
            args,
        )
    }

    @Test
    fun aRelativeBindSourceReachesDockerAsAnAbsolutePath() {
        val args =
            runtime(RecordingDocker()).runArguments(
                ContainerSpec(
                    name = "amethyst-ws-demo",
                    image = "amethyst-agent:abc",
                    binds = listOf(BindMount(File("agents/claude"), "/root/.claude")),
                ),
            )
        val source = args.single { it.startsWith("type=bind,") }.substringAfter("source=").substringBefore(",target=")
        assertTrue(File(source).isAbsolute, source)
        assertEquals(File("agents/claude").absoluteFile, File(source))
    }

    @Test
    fun listsContainersByLabel() {
        val docker =
            RecordingDocker {
                DockerResult(
                    0,
                    """
                    {"Names":"amethyst-ws-a","Image":"amethyst-agent:1","State":"running","Labels":"amethyst.workstream=a,amethyst.env=default"}
                    {"Names":"amethyst-ws-b","Image":"amethyst-agent:1","State":"exited","Labels":"amethyst.workstream=b"}
                    """.trimIndent(),
                )
            }
        val list = runtime(docker).list("amethyst.workstream")
        assertEquals(listOf("amethyst-ws-a", "amethyst-ws-b"), list.map { it.name })
        assertEquals(mapOf("amethyst.workstream" to "a", "amethyst.env" to "default"), list.first().labels)
        assertEquals("exited", list.last().state)
        assertEquals(listOf("ps", "-a", "--filter", "label=amethyst.workstream", "--format", "{{json .}}"), docker.calls.single())
    }

    @Test
    fun aNetworkIsCreatedOnlyWhenMissing() {
        val present = RecordingDocker { DockerResult(0, "[]") }
        runtime(present).ensureNetwork("amethyst-agents", internal = true)
        assertEquals(1, present.calls.size)

        val missing = RecordingDocker { args -> DockerResult(if (args[1] == "inspect") 1 else 0, "") }
        runtime(missing).ensureNetwork("amethyst-agents", internal = true)
        assertEquals(listOf("network", "create", "--internal", "amethyst-agents"), missing.calls.last())
    }

    @Test
    fun execPassesInputOnlyWhenThereIsSome() {
        val docker = RecordingDocker()
        val runtime = runtime(docker)
        runtime.exec("c", listOf("git", "status"), workDir = "/workspace/a")
        runtime.exec("c", listOf("sh"), input = "echo hi")
        assertEquals(listOf("exec", "-w", "/workspace/a", "c", "git", "status"), docker.calls[0])
        assertEquals(listOf("exec", "-i", "c", "sh"), docker.calls[1])
    }

    @Test
    fun findsDockerOutsideTheAppsPath() {
        val dir = Files.createTempDirectory("docker-bin").toFile()
        val docker = File(dir, "docker").apply { writeText("#!/bin/sh\n") }
        assertTrue(docker.setExecutable(true))
        val found = assertNotNull(ContainerRuntime.find(mapOf("PATH" to dir.path, "HOME" to "/nowhere")))
        assertEquals(docker.absolutePath, found.docker)
        assertEquals(dir.path, found.clientEnvironment["PATH"]!!.split(File.pathSeparator).first())
    }
}
