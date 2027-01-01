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
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NostrCheckoutsTest {
    private val tmp = Files.createTempDirectory("nostr-checkouts").toFile()
    private val pubKey = "a".repeat(64)

    @AfterTest
    fun tearDown() {
        tmp.deleteRecursively()
    }

    private fun git(
        dir: File,
        vararg args: String,
    ) {
        val process = ProcessBuilder(listOf("git") + args).directory(dir).redirectErrorStream(true).start()
        val out = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "git ${args.joinToString(" ")}: $out" }
    }

    private fun checkout(name: String): File {
        val dir = File(tmp, name)
        check(dir.mkdirs())
        git(dir, "init", "--quiet", "-b", "main")
        git(dir, "-c", "user.name=t", "-c", "user.email=t@t", "commit", "--quiet", "--allow-empty", "-m", "first")
        return dir
    }

    @Test
    fun aNostrRemotesCheckoutIsAWorkstreamOfOne() {
        val dir = checkout("app")
        git(dir, "remote", "add", "origin", "nostr://npub1x/relay.ngit.dev/app")
        git(dir, "update-ref", "refs/remotes/origin/main", "HEAD")
        git(dir, "checkout", "--quiet", "-b", "fix")
        git(dir, "config", "branch.fix.${GitWorkspace.KEY_REPO}", "30617:$pubKey:app")
        val sub = File(dir, "src").also { check(it.mkdirs()) }
        assertTrue(NostrCheckouts.mayBe(sub))
        val ws = assertNotNull(NostrCheckouts.workspace(sub))
        assertTrue(ws.id.startsWith(NostrCheckouts.ID_PREFIX))
        val repo = ws.repos.single()
        assertEquals("app", repo.name)
        assertEquals("fix", repo.branch)
        assertEquals("main", repo.baseBranch)
        assertEquals("app", repo.nostr?.identifier)
        assertFalse(repo.onGitHub)
        assertEquals(dir.canonicalFile, File(ws.dir, repo.name).canonicalFile)
        assertTrue(ws.pullRequests.isEmpty())
        val brief = NostrCheckouts.brief(ws)
        assertTrue(brief.contains("the Nostr repository app (NIP-34), not on GitHub"), brief)
        assertTrue(brief.contains("never send one with ngit, amy or gh"), brief)
    }

    @Test
    fun theBranchsLinkedProposalIsItsOpenOne() {
        val dir = checkout("app")
        git(dir, "remote", "add", "origin", "https://github.com/o/app.git")
        git(dir, "config", "branch.main.${GitWorkspace.KEY_REPO}", "30617:$pubKey:app")
        val id = "e".repeat(64)
        git(dir, "config", "branch.main.${GitWorkspace.KEY_PROPOSAL}", id)
        val ws = assertNotNull(NostrCheckouts.workspace(dir))
        assertEquals(NostrProposalPublisher.urlOf(id), ws.pullRequests.getValue("app").url)
        // On both GitHub and Nostr: the agent is told to say which.
        assertTrue(NostrCheckouts.brief(ws).contains("via \"nostr\""))
    }

    @Test
    fun theBranchsGitHubPullRequestIsItsOpenOne() {
        // A checkout on both: the GitHub pull request it opened is remembered, so the next publish updates it.
        val dir = checkout("app")
        git(dir, "remote", "add", "origin", "https://github.com/o/app.git")
        git(dir, "config", "branch.main.${GitWorkspace.KEY_REPO}", "30617:$pubKey:app")
        git(dir, "config", "branch.main.${GitWorkspace.KEY_GITHUB_PR}", "https://github.com/o/app/pull/9")
        val ws = assertNotNull(NostrCheckouts.workspace(dir))
        assertEquals("https://github.com/o/app/pull/9", ws.pullRequests.getValue("app").url)
        assertTrue(NostrCheckouts.brief(ws).contains("its branch's pull request: https://github.com/o/app/pull/9"))
    }

    @Test
    fun aPlainCheckoutIsNot() {
        val dir = checkout("plain")
        git(dir, "remote", "add", "origin", "https://github.com/o/plain.git")
        assertFalse(NostrCheckouts.mayBe(dir))
        assertNull(NostrCheckouts.workspace(dir))
        assertFalse(NostrCheckouts.mayBe(File(tmp, "nowhere")))
    }
}
