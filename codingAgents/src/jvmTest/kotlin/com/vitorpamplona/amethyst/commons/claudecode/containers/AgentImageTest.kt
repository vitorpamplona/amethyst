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

import com.vitorpamplona.agents.start
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class AgentImageTest {
    @Test
    fun theAppShipsTheBuildContext() {
        val hash = AgentImage.contentHash()
        assertEquals(12, hash.length)
        assertTrue(AgentImage.tag(AgentImage.Arch.ARM64, hash).startsWith("amethyst-agent:$hash-arm64"))
    }

    @Test
    fun anyChangeToTheContextIsANewImage() {
        val a = AgentImage.contentHash(mapOf("Dockerfile" to "FROM a".toByteArray(), "check-tools" to "x".toByteArray()))
        val b = AgentImage.contentHash(mapOf("Dockerfile" to "FROM b".toByteArray(), "check-tools" to "x".toByteArray()))
        assertNotEquals(a, b)
    }

    @Test
    fun anExistingImageIsNotBuiltAgain() {
        val docker = RecordingDocker { args -> DockerResult(if (args[0] == "image") 0 else 1, "sha256:abc") }
        val runtime = ContainerRuntime("docker", emptyMap(), docker)
        val tag = AgentImage.ensure(runtime, AgentImage.Arch.AMD64)
        assertTrue(tag.endsWith("-amd64"))
        assertTrue(docker.calls.none { it.first() == "build" })
    }

    @Test
    fun aMissingImageIsBuiltForItsPlatform() {
        val docker = RecordingDocker { args -> DockerResult(if (args[0] == "image") 1 else 0, "") }
        val runtime = ContainerRuntime("docker", emptyMap(), docker)
        AgentImage.ensure(runtime, AgentImage.Arch.ARM64)
        val build = docker.calls.single { it.first() == "build" }
        assertEquals("linux/arm64", build[build.indexOf("--platform") + 1])
        assertEquals("amethyst.image=base", build[build.indexOf("--label") + 1])
    }

    @Test
    fun nativeArchitectureFollowsTheRuntime() {
        assertEquals(AgentImage.Arch.ARM64, AgentImage.Arch.native("aarch64"))
        assertEquals(AgentImage.Arch.AMD64, AgentImage.Arch.native("x86_64"))
    }

    /** Builds (or finds) the real image and runs the agents in it: `AGENT_CONTAINER_LIVE=1`. */
    @Test
    fun theImageRunsBothAgents() {
        if (System.getenv("AGENT_CONTAINER_LIVE") != "1") return
        val runtime = ContainerRuntime.find() ?: error("no docker")
        val info = runtime.info() ?: error("docker is not running")
        val tag = AgentImage.ensure(runtime, AgentImage.Arch.native(info.architecture))
        val name = "amethyst-image-test-${System.nanoTime()}"
        assertTrue(runtime.create(ContainerSpec(name = name, image = tag)).ok)
        try {
            assertEquals("running", runtime.state(name))
            val exec = runtime.execTarget(name)
            for (program in listOf(listOf("claude", "--version"), listOf("codex", "--version"))) {
                val process = exec.start("/workspace", emptyMap(), program)
                val out = process.inputStream.bufferedReader().readText()
                assertEquals(0, process.waitFor(), "$program: $out")
                assertTrue(out.isNotBlank(), "$program printed nothing")
            }
            val tools = runtime.exec(name, listOf("check-tools"))
            assertTrue(tools.ok, tools.output)
            assertTrue("not installed" !in tools.output, tools.output)
        } finally {
            runtime.remove(name)
        }
    }
}
