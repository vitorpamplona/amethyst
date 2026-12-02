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

import com.vitorpamplona.amethyst.commons.claudecode.GitWorkspace
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ContainerFoldersTest {
    @Test
    fun foldersUnderABoundRootBelongToItsContainer() {
        val runtime = ContainerRuntime("docker", emptyMap(), RecordingDocker())
        val root = File("/tmp/agents/workstreams/demo")
        ContainerFolders.bind(root, runtime, "amethyst-ws-demo")
        try {
            assertEquals("amethyst-ws-demo", ContainerFolders.of(File(root, "amethyst"))?.container)
            assertEquals("amethyst-ws-demo", ContainerFolders.of(root)?.container)
            assertNull(ContainerFolders.of(File("/tmp/agents/workstreams/demo2")))
            assertNull(ContainerFolders.of(File("/tmp/agents/workstreams")))
        } finally {
            ContainerFolders.unbind(root)
        }
        assertNull(ContainerFolders.of(File(root, "amethyst")))
    }

    @Test
    fun onlyGitFollowsTheFiles() {
        assertTrue(ContainerFolders.isGit(listOf("git", "status")))
        assertTrue(ContainerFolders.isGit(listOf("/usr/bin/git", "status")))
        assertEquals(false, ContainerFolders.isGit(listOf("gh", "pr", "view")))
    }

    /** The app's git screens reading a clone that lives only in a container: `AGENT_CONTAINER_LIVE=1`. */
    @Test
    fun theAppsGitReadsAContainersClone() {
        if (System.getenv("AGENT_CONTAINER_LIVE") != "1") return
        val runtime = ContainerRuntime.find() ?: error("no docker")
        val info = runtime.info() ?: error("docker is not running")
        val image = AgentImage.ensure(runtime, AgentImage.Arch.native(info.architecture))
        val root = Files.createTempDirectory("ws").toFile()
        val name = "amethyst-folders-test-${System.nanoTime()}"
        assertTrue(runtime.createVolume(name).ok)
        try {
            assertTrue(runtime.create(ContainerSpec(name = name, image = image, volumes = listOf(VolumeMount(name, root.path)))).ok)
            val repo = File(root, "demo").path
            val setup =
                runtime.exec(
                    name,
                    listOf(
                        "sh",
                        "-c",
                        "git init -q -b main $repo && cd $repo && git -c user.name=a -c user.email=a@b commit -q --allow-empty -m first " +
                            "&& git checkout -q -b agent/demo && echo hi > a.txt && git add a.txt && git -c user.name=a -c user.email=a@b commit -q -m second",
                    ),
                )
            assertTrue(setup.ok, setup.output)
            // Nothing of the clone is on this computer.
            assertTrue(File(repo, ".git").exists().not())

            ContainerFolders.bind(root, runtime, name)
            val work = assertNotNull(runBlocking { GitWorkspace.inspect(File(repo)) })
            assertEquals("agent/demo", work.branch)
            assertEquals(repo, work.root)
        } finally {
            ContainerFolders.unbind(root)
            runtime.remove(name)
            runtime.removeVolume(name)
            root.deleteRecursively()
        }
    }
}
