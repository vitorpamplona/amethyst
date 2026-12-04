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

import com.vitorpamplona.amethyst.commons.claudecode.PushScope
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.util.Base64
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GitHubProxyTest {
    private lateinit var work: File
    private lateinit var github: FakeGitHub
    private lateinit var proxy: GitHubProxy
    private val pushes = mutableListOf<ProxiedPush>()
    private val secret = "s3cret"
    private val scope = PushScope(urls = emptySet(), ownBranches = setOf("agent/demo"), protectedBranches = setOf("main", "master"))

    @BeforeTest
    fun setUp() {
        work = Files.createTempDirectory("proxy").toFile()
        github = FakeGitHub(File(work, "github").apply { mkdirs() })
        val app = github.repo("o", "app")
        github.repo("o", "other")
        proxy = GitHubProxy(token = { "tok" }, login = { "me" }, mirrorOf = { app }, upstream = github.url)
        proxy.grant(secret, GitHubProxy.Grant("demo", setOf("o/app"), scope) { synchronized(pushes) { pushes += it } })
    }

    @AfterTest
    fun tearDown() {
        proxy.stop()
        github.close()
        work.deleteRecursively()
    }

    private fun base() = "http://127.0.0.1:${proxy.port()}/$secret/github.com"

    @Test
    fun aCloneGoesThroughWithTheUsersToken() {
        FakeGitHub.git(work, "clone", "--quiet", "${base()}/o/app.git", File(work, "clone").path)
        assertTrue(File(work, "clone/README.md").isFile)
        val expected = "Basic " + Base64.getEncoder().encodeToString("x-access-token:tok".toByteArray())
        assertTrue(github.authorizations.isNotEmpty() && github.authorizations.all { it == expected })
    }

    @Test
    fun otherRepositoriesAndUnknownSecretsGetNothing() {
        val client = HttpClient.newHttpClient()

        fun status(url: String) = client.send(HttpRequest.newBuilder(URI.create(url)).build(), HttpResponse.BodyHandlers.ofString())

        val other = status("${base()}/o/other.git/info/refs?service=git-upload-pack")
        assertEquals(403, other.statusCode())
        assertTrue("not enabled for this workstream" in other.body())
        assertEquals(403, status("http://127.0.0.1:${proxy.port()}/wrong/github.com/o/app.git/info/refs?service=git-upload-pack").statusCode())
        // The user's own fork of a workstream repository is reachable (it 404s upstream here: no such repo).
        assertNotEquals(403, status("${base()}/me/app.git/info/refs?service=git-upload-pack").statusCode())
        assertTrue(github.authorizations.none { it == null })
    }

    @Test
    fun aRefusedPushTellsGitWhyInEachRef() {
        val zero = "0".repeat(40)
        val a = "a".repeat(40)
        val body =
            ReceivePackRequest.pkt("$zero $a refs/heads/main\u0000report-status side-band-64k\n") +
                ReceivePackRequest.pkt("$zero $a refs/heads/agent/demo\n") + "0000".toByteArray() + "PACK".toByteArray()
        val request = ReceivePackRequest.parse(body)
        assertEquals(listOf("refs/heads/main", "refs/heads/agent/demo"), request.updates.map { it.ref })
        assertTrue("side-band-64k" in request.capabilities)
        assertEquals("PACK", String(request.pack))
        val response = String(request.refusedResponse(mapOf("refs/heads/main" to "main: the default branch only moves by the user's hand")))
        assertTrue("ng refs/heads/main main: the default branch only moves by the user's hand" in response)
        assertTrue("ng refs/heads/agent/demo not pushed: another ref in this push was refused" in response)
    }

    /**
     * Pushes from a container, the way an agent does: `AGENT_CONTAINER_LIVE=1`. (Not from this
     * computer: an agent session's own push guard would refuse a test's push first.)
     */
    @Test
    fun pushesFromAContainerFollowTheRules() {
        if (System.getenv("AGENT_CONTAINER_LIVE") != "1") return
        val runtime = ContainerRuntime.find() ?: error("no docker")
        val info = runtime.info() ?: error("docker is not running")
        val image = AgentImage.ensure(runtime, AgentImage.Arch.native(info.architecture))
        // The container reaches the proxy on this computer; the proxy reaches the fake GitHub here too.
        val name = "amethyst-proxy-test-${System.nanoTime()}"
        assertTrue(runtime.create(ContainerSpec(name = name, image = image)).ok)
        try {
            val url = "http://host.docker.internal:${proxy.port()}/$secret/github.com"

            fun sh(script: String) = runtime.exec(name, listOf("sh", "-c", "cd /tmp && $script"), timeoutSeconds = 120)
            val setup =
                sh(
                    "git config --global url.$url/.insteadOf https://github.com/ && git config --global user.name a && git config --global user.email a@b " +
                        "&& git clone -q https://github.com/o/app.git app && cd app && git checkout -q -b agent/demo && echo x > x && git add x && git commit -qm x",
                )
            assertTrue(setup.ok, setup.output)

            val own = sh("cd app && git push -q origin agent/demo 2>&1")
            assertTrue(own.ok, own.output)
            assertEquals(github.head(File(github.root, "o/app.git"), "agent/demo"), sh("cd app && git rev-parse HEAD").output.trim())

            val main = sh("cd app && git push origin agent/demo:main 2>&1")
            assertTrue(!main.ok && "the default branch only moves by the user's hand" in main.output, main.output)
            val tag = sh("cd app && git tag v1 && git push origin v1 2>&1")
            assertTrue(!tag.ok && "publishing a tag is the user's to do" in tag.output, tag.output)
            val other = sh("cd app && git push origin agent/demo:topic 2>&1")
            assertTrue(!other.ok && "not this session's branch" in other.output, other.output)
            assertNull(github.head(File(github.root, "o/app.git"), "topic"))

            // A new claude/… branch, then rewriting it, which only moves forward.
            assertTrue(sh("cd app && git push -q origin agent/demo:claude/extra 2>&1").ok)
            val rewrite = sh("cd app && git commit -q --amend -m y && git push -f origin agent/demo:claude/extra 2>&1")
            assertTrue(!rewrite.ok && "only moves forward" in rewrite.output, rewrite.output)

            assertTrue(pushes.any { it.refusals.isEmpty() && it.updates.any { u -> u.ref == "refs/heads/agent/demo" } })
            assertTrue(pushes.any { "refs/heads/main" in it.refusals })
        } finally {
            runtime.remove(name)
        }
    }
}
