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

import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip34Git.state.GitRepositoryStateEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusAppliedEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** An agent's merge of a Nostr pull request, against a real GRASP server and real git. */
class NostrMergerTest : GraspRepositoryTest() {
    /** What the merger reported merged, for the workstream to record at once. */
    private val merged = mutableListOf<String>()

    private val tool =
        MergeToolServer(
            mergers = { listOf(GitHubMerger(gh = { null }), NostrMerger(onMerged = { merged.add(it) }) { sessionOf(signedIn) }) },
            confirm = { _, _, card ->
                cards.add(card)
                whileAsking()
            },
        )

    private suspend fun merge(method: String? = null) =
        tool.call(
            MergeToolServer.MERGE,
            JsonObject(
                buildMap {
                    put("pull_request", JsonPrimitive(proposalRef()))
                    method?.let { put("method", JsonPrimitive(it)) }
                },
            ),
        )

    @Test
    fun theUsersYesMovesTheBranchAndMarksItMerged() =
        runBlocking {
            openProposal()
            val done = merge()
            assertFalse(done.isError, done.text)
            assertEquals(listOf(proposal.id), merged)

            // A merge commit of the two, on the server, under a state the maintainer signed.
            assertEquals(listOf(mainTip, git(work, "rev-parse", "fix")), git(bare, "show", "-s", "--format=%P", "main").split(' '))
            assertEquals("b", git(bare, "show", "main:b.txt"))
            val state = engine.store.query<GitRepositoryStateEvent>(Filter(kinds = listOf(GitRepositoryStateEvent.KIND))).maxBy { it.createdAt }
            assertEquals(serverMain(), state.branches().single().commit)
            assertEquals(maintainer.pubKey, state.pubKey)
            withTimeout(10_000) {
                while (engine.store.query<GitStatusAppliedEvent>(Filter(kinds = listOf(GitStatusAppliedEvent.KIND), tags = mapOf("e" to listOf(proposal.id)))).isEmpty()) delay(50)
            }

            val lines = cards.single().lines
            assertTrue(phrase(CardKey.MERGE_INTO, verbatim("Add b"), verbatim("main"), verbatim(identifier)) in lines, "$lines")

            // Merged already: the second time the user is not even asked.
            val again = merge()
            assertTrue(again.isError)
            assertEquals(1, cards.size)
        }

    @Test
    fun withoutTheUsersYesNothingIsSigned() =
        runBlocking {
            openProposal()
            whileAsking = { false }
            assertTrue(merge().isError)
            assertEquals(1, cards.size)
            assertEquals(mainTip, serverMain())
            assertEquals(1, engine.store.query<GitRepositoryStateEvent>(Filter(kinds = listOf(GitRepositoryStateEvent.KIND))).size)
        }

    @Test
    fun aTipThatMovedWhileTheUserDecidedIsNotMerged() =
        runBlocking {
            openProposal()
            whileAsking = {
                val newer = commit("c.txt", "not what the user saw\n")
                val update =
                    publish(
                        contributor,
                        1619,
                        "",
                        arrayOf("E", proposal.id),
                        arrayOf("P", contributor.pubKey),
                        arrayOf("a", "30617:${maintainer.pubKey}:$identifier"),
                        arrayOf("c", newer),
                        arrayOf("clone", cloneUrl),
                        at = TimeUtils.now(),
                    )
                git(bare, "fetch", "--quiet", work.absolutePath, "fix:refs/nostr/${update.id}")
                true
            }
            val refused = merge()
            assertTrue(refused.isError, refused.text)
            assertContains(refused.text, "changed while")
            assertEquals(mainTip, serverMain())
        }

    @Test
    fun aMergeBySomeoneElseMeanwhileIsNotUndone() =
        runBlocking {
            openProposal()
            lateinit var theirs: String
            whileAsking = {
                git(work, "checkout", "--quiet", "main")
                theirs = commit("theirs.txt", "theirs\n")
                git(bare, "fetch", "--quiet", work.absolutePath, "main:main")
                publish(maintainer, 30618, "", arrayOf("d", identifier), arrayOf("refs/heads/main", theirs), arrayOf("HEAD", "ref: refs/heads/main"), at = TimeUtils.now())
                true
            }
            val refused = merge()
            assertTrue(refused.isError, refused.text)
            assertContains(refused.text, "changed while")
            assertEquals(theirs, serverMain())
        }

    @Test
    fun onlyAMaintainerIsAsked() =
        runBlocking {
            openProposal()
            signedIn = contributor
            val refused = merge()
            assertContains(refused.text, "not a maintainer")
            signedIn = maintainer
            assertContains(merge("squash").text, "GitHub's only")
            assertTrue(cards.isEmpty())
            assertEquals(mainTip, serverMain())
        }
}
