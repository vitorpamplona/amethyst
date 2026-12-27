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
package com.vitorpamplona.amethyst.commons.nip34Git

import com.vitorpamplona.amethyst.commons.claudecode.GitWorkspace
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.nip34Git.authority.GitAuthority
import com.vitorpamplona.amethyst.commons.nip34Git.local.LocalPatches
import com.vitorpamplona.amethyst.commons.nip34Git.merge.GitMergeEngine
import com.vitorpamplona.amethyst.commons.nip34Git.merge.GitMergeTargets
import com.vitorpamplona.amethyst.commons.nip34Git.proposal.GitPatchSend
import com.vitorpamplona.amethyst.commons.nip34Git.proposal.GitProposalHost
import com.vitorpamplona.amethyst.commons.nip34Git.proposal.GitProposalResult
import com.vitorpamplona.amethyst.commons.nip34Git.proposal.GitProposalTarget
import com.vitorpamplona.amethyst.commons.nip34Git.proposal.GitProposals
import com.vitorpamplona.amethyst.commons.nip34Git.proposal.LocalPatch
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip34Git.git.GitPerson
import com.vitorpamplona.quartz.nip34Git.git.OkHttpGitTransport
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.nip34Git.patch.tags.Committer
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestUpdateEvent
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusClosedEvent
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Patch series as ngit sends them (https://github.com/DanConwayDev/ngit-cli, `send` and `git_events`). */
class GitPatchSendTest {
    private val maintainer = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000001".hexToByteArray()))
    private val me = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000002".hexToByteArray()))

    private class Host(
        override val signer: NostrSigner,
    ) : GitProposalHost {
        val published = mutableListOf<Event>()

        override fun author(): GitPerson = GitMergeEngine.committer("Me", "me@example.com")

        override suspend fun publish(
            event: Event,
            repositoryRelays: Set<NormalizedRelayUrl>,
            private: Boolean,
        ): Map<NormalizedRelayUrl, PublishResult> {
            published.add(event)
            return mapOf(RelayUrlNormalizer.normalize("wss://relay.example.com") to PublishResult(true, ""))
        }
    }

    private fun patch(
        i: Int,
        parent: String,
    ) = LocalPatch(
        commit = "c$i".padEnd(40, '0'),
        parent = parent,
        content = "From c$i Mon Sep 17 00:00:00 2001\nSubject: [PATCH $i/2] change $i\n\n---\n",
        summary = "change $i",
        message = "change $i\n\nbody $i",
        author = Committer("Ann", "ann@example.com", "1700000000", "-300"),
        committer = Committer("Bob", "bob@example.com", "1700000100", "60"),
        pgpSignature = "",
    )

    private fun setUp(): Triple<Host, GitProposals, GitProposalTarget> =
        runBlocking {
            val repo = maintainer.sign(GitRepositoryEvent.build(name = "demo", dTag = "demo", createdAt = 10))
            val address = Address(GitRepositoryEvent.KIND, repo.pubKey, "demo")
            val authority = GitAuthority.of(mapOf("demo" to mapOf(repo.pubKey to repo)))
            val host = Host(me)
            val proposals = GitProposals(host, OkHttpGitTransport { OkHttpClient() }, EventCache(), authority, null)
            Triple(host, proposals, GitProposalTarget(address, repo, null, listOf(repo), null, GitMergeTargets.of(listOf(repo))))
        }

    private fun Event.tagged(vararg tag: String) = tags.any { it.size >= tag.size && tag.indices.all { i -> it[i] == tag[i] } }

    @Test
    fun aNewProposalIsACoverLetterAndPatchesReplyingInOrder() =
        runBlocking {
            val (host, proposals, target) = setUp()
            val patches = listOf(patch(1, "p".padEnd(40, '0')), patch(2, "c1".padEnd(40, '0')))
            val result = proposals.sendPatches(target, patches, "Two changes", "Why", branchName = "pr/feat/two")
            assertIs<GitProposalResult.Published>(result)
            val (cover, first, second) = host.published
            assertEquals(cover, result.event)

            // The cover letter: the series root.
            assertEquals(GitPatchEvent.KIND, cover.kind)
            assertEquals("From ${patches.last().commit} Mon Sep 17 00:00:00 2001\nSubject: [PATCH 0/2] Two changes\n\nWhy", cover.content)
            assertTrue(cover.tagged("t", "cover-letter") && cover.tagged("t", "root"))
            assertTrue(cover.tagged("branch-name", "feat/two"))
            assertTrue(cover.tagged("p", target.announcement.pubKey))
            assertTrue(cover.tagged("a", target.repository.toValue()))

            // Each patch: under the cover letter, replying to the one before, with the commit's own tags.
            assertFalse(first.tagged("t", "root"))
            assertTrue(first.tagged("e", cover.id, "", "root") && first.tagged("e", cover.id, "", "reply"))
            assertTrue(second.tagged("e", cover.id, "", "root") && second.tagged("e", first.id, "", "reply"))
            assertFalse(first.tagged("branch-name"))
            assertTrue(first.tagged("commit", patches[0].commit) && first.tagged("parent-commit", patches[0].parent))
            assertTrue(first.tagged("r", patches[0].commit))
            assertTrue(first.tagged("description", "change 1\n\nbody 1"))
            assertTrue(first.tagged("author", "Ann", "ann@example.com", "1700000000", "-300"))
            assertTrue(first.tagged("committer", "Bob", "bob@example.com", "1700000100", "60"))
            assertTrue(first.tagged("commit-pgp-sig", ""))
            // No NIP-31 alt: deprecated, and nowhere in what we send.
            assertTrue(host.published.none { it.tagged("alt") })
            // One timestamp for the whole series.
            assertEquals(
                1,
                host.published
                    .map { it.createdAt }
                    .toSet()
                    .size,
            )
        }

    @Test
    fun aNewVersionStartsWithARootRevisionPatchReplyingToTheOriginal() =
        runBlocking {
            val (host, proposals, target) = setUp()
            val original = me.sign(GitPatchEvent.build("cover", EventHintBundle(target.announcement), "", root = true, createdAt = 4_000_000_000))
            val patches = listOf(patch(1, "p".padEnd(40, '0')), patch(2, "c1".padEnd(40, '0')))
            val result = proposals.sendPatches(target, patches, "", "", branchName = "feat/two", revisionOf = EventHintBundle(original))
            assertIs<GitProposalResult.Published>(result)
            val (first, second) = host.published
            assertEquals(2, host.published.size)
            assertTrue(first.tagged("t", "root") && first.tagged("t", "root-revision"))
            assertTrue(first.tagged("e", original.id, "", "reply"))
            assertTrue(first.tagged("branch-name", "feat/two"))
            assertTrue(second.tagged("e", first.id, "", "root") && second.tagged("e", first.id, "", "reply"))
            // After the original, whatever the clock says.
            assertTrue(first.createdAt > original.createdAt)
        }

    @Test
    fun theQuartzEventsWeSendCarryNoAlt() =
        runBlocking {
            val (_, _, target) = setUp()
            val repo = EventHintBundle(target.announcement)
            val root = me.sign(GitPatchEvent.build("cover", repo, "", root = true))
            val pr = me.sign(GitPullRequestEvent.build("d", repo, "", "c".repeat(40), listOf("https://x/r.git"), subject = "s", rootPatch = EventHintBundle(root)))
            val update = me.sign(GitPullRequestUpdateEvent.build(EventHintBundle(pr), repo, "", "c".repeat(40), listOf("https://x/r.git")))
            val closed = me.sign(GitStatusClosedEvent.build("", EventHintBundle(root)))
            listOf(root, pr, update, closed).forEach { assertFalse(it.tagged("alt"), "kind ${it.kind} has an alt tag") }
        }

    @Test
    fun ngitsRulesForPatchesAndBranchNames() {
        val small = patch(1, "p".padEnd(40, '0'))
        assertTrue(GitPatchSend.fitsAsPatches(listOf(small)))
        assertFalse(GitPatchSend.fitsAsPatches(emptyList()))
        val big = LocalPatch(small.commit, small.parent, "x".repeat(GitPatchSend.MAX_PATCH_BYTES + 1), "", "", null, null, "")
        assertFalse(GitPatchSend.fitsAsPatches(listOf(small, big)))
        val submodule = LocalPatch(small.commit, small.parent, "diff --git a/lib b/lib\nnew file mode 160000\nindex 0000000..abc\n", "", "", null, null, "")
        assertFalse(GitPatchSend.fitsAsPatches(listOf(submodule)))
        // The number in code is no submodule.
        val number = LocalPatch(small.commit, small.parent, "+val limit = 160000\n+    timeout 160000ms\n", "", "", null, null, "")
        assertTrue(GitPatchSend.fitsAsPatches(listOf(number)))
        assertFalse(GitPatchSend.fitsAsPatches(listOf(LocalPatch(small.commit, small.parent, "", "", "", null, null, ""))))
        assertFalse(GitPatchSend.fitsAsPatches(List(GitPatchSend.MAX_PATCHES + 1) { small }))
        assertEquals("feat/x", GitPatchSend.branchNameTag("pr/feat/x"))
        assertNull(GitPatchSend.branchNameTag("main"))
        assertEquals(60, GitPatchSend.branchNameTag("a".repeat(80))?.length)
    }

    @Test
    fun aCheckoutsCommitsAsNumberedPatches() =
        runBlocking {
            val dir = Files.createTempDirectory("patches").toFile()
            try {
                fun git(vararg args: String) = assertNotNull(GitWorkspace.git(dir, "-c", "user.name=Ann", "-c", "user.email=ann@example.com", "-c", "diff.noprefix=true", "-c", "commit.gpgsign=false", *args), args.joinToString(" "))
                git("init", "--quiet", "-b", "main")
                File(dir, "a.txt").writeText("one\n")
                git("add", ".")
                git("commit", "--quiet", "-m", "first")
                val base = git("rev-parse", "HEAD").trim()
                File(dir, "a.txt").writeText("one\ntwo\n")
                git("commit", "--quiet", "-am", "second\n\nwith a body")
                File(dir, "b.txt").writeText("three\n")
                git("add", ".")
                git("commit", "--quiet", "-m", "third")

                val patches = assertNotNull(LocalPatches.read(dir, base, numbered = true))
                assertEquals(listOf("second", "third"), patches.map { it.summary })
                assertTrue(patches[0].content.contains("Subject: [PATCH 1/2] second"), patches[0].content)
                assertTrue(patches[1].content.contains("Subject: [PATCH 2/2] third"))
                // a/ and b/, whatever the user's diff.noprefix says.
                assertTrue(patches[0].content.contains("--- a/a.txt\n+++ b/a.txt"), patches[0].content)
                assertEquals(base, patches[0].parent)
                assertEquals(patches[0].commit, patches[1].parent)
                assertEquals("second\n\nwith a body", patches[0].message)
                assertEquals("Ann", patches[0].author?.name)
                assertEquals("", patches[0].pgpSignature)
                assertTrue(assertNotNull(LocalPatches.read(dir, patches[0].commit, numbered = false)).single().content.contains("Subject: [PATCH] third"))
                // Unset, a series of more than one is numbered and a lone commit isn't.
                assertTrue(assertNotNull(LocalPatches.read(dir, base, numbered = null))[0].content.contains("[PATCH 1/2]"))
                assertTrue(assertNotNull(LocalPatches.read(dir, patches[0].commit, numbered = null)).single().content.contains("Subject: [PATCH] third"))
                // Each mail is its own commit's, whole.
                assertTrue(patches[1].content.startsWith("From ${patches[1].commit} ") && !patches[1].content.contains("second"))

                // A merge in the range has no single parent to send a patch against: no series.
                val third = git("rev-parse", "HEAD").trim()
                git("checkout", "--quiet", "-b", "side", base)
                File(dir, "c.txt").writeText("side\n")
                git("add", ".")
                git("commit", "--quiet", "-m", "side")
                git("checkout", "--quiet", "main")
                git("merge", "--quiet", "--no-edit", "side")
                assertNull(LocalPatches.read(dir, third, numbered = null))
            } finally {
                dir.deleteRecursively()
            }
        }

    @Test
    fun gitDatesAndSignaturesAreReadAsThePatchTagsWriteThem() {
        assertEquals("-300", LocalPatches.offsetMinutes("2026-11-30 16:40:00 -0500"))
        assertEquals("330", LocalPatches.offsetMinutes("2026-11-30 16:40:00 +0530"))
        assertEquals(
            "-----BEGIN PGP SIGNATURE-----\n\nabc\n-----END PGP SIGNATURE-----",
            LocalPatches.pgpSignature("tree t\nparent p\ngpgsig -----BEGIN PGP SIGNATURE-----\n \n abc\n -----END PGP SIGNATURE-----\nauthor A\n\nmsg"),
        )
        assertNull(LocalPatches.pgpSignature("tree t\nauthor A\n\nmsg"))
    }
}
