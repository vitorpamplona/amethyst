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

import com.vitorpamplona.amethyst.commons.claudecode.NostrProposalPublisher.ProposalRoute
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestUpdateEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A workstream's branch sent to a real GRASP server (geode's) as a Nostr proposal, then its next version. */
class NostrProposalGraspTest : GraspRepositoryTest() {
    private val publisher = NostrProposalPublisher { sessionOf(signedIn) }
    private val repo get() = NostrRepoRef(maintainer.pubKey, identifier, 30617)

    private suspend fun stored(kind: Int) = engine.store.query<Event>(Filter(kinds = listOf(kind), authors = listOf(contributor.pubKey)))

    @Test
    fun theBranchGoesAsAPullRequestThenItsNewCommitsAsANewVersion() =
        runBlocking {
            openProposal()
            signedIn = contributor
            git(work, "checkout", "--quiet", "-b", "agent/w", "main")
            val first = commit("c.txt", "c\n")

            val sent = publisher.publish(work, repo, "agent/w", "main", "Add c", "Why c", proposalId = null, cloneUrl = cloneUrl)
            sent as? NostrProposalPublisher.Result.Sent ?: error((sent as NostrProposalPublisher.Result.Blocked).reason)
            assertEquals(ProposalRoute.OPEN_PULL_REQUEST, sent.route)
            assertTrue(sent.url.startsWith("nostr:nevent1"), sent.url)
            val pr = stored(GitPullRequestEvent.KIND).single { it.id == sent.eventId }
            assertTrue(pr.tags.any { it[0] == "c" && it[1] == first }, pr.toJson())
            assertTrue(pr.tags.any { it[0] == "subject" && it[1] == "Add c" }, pr.toJson())
            // The server holds the commits under the event's id, and the branch remembers its proposal.
            assertEquals(first, git(bare, "rev-parse", "refs/nostr/${sent.eventId}"))
            assertEquals(sent.eventId, git(work, "config", "--get", "branch.agent/w.${GitWorkspace.KEY_PROPOSAL}"))
            assertEquals("OPEN", publisher.state(sent.url)?.state)

            val second = commit("d.txt", "d\n")
            val again = publisher.publish(work, repo, "agent/w", "main", "", "", proposalId = sent.eventId, cloneUrl = cloneUrl)
            again as? NostrProposalPublisher.Result.Sent ?: error((again as NostrProposalPublisher.Result.Blocked).reason)
            assertEquals(ProposalRoute.UPDATE_PULL_REQUEST, again.route)
            assertEquals(sent.eventId, again.eventId)
            val update = stored(GitPullRequestUpdateEvent.KIND).single()
            assertTrue(update.tags.any { it[0] == "c" && it[1] == second }, update.toJson())
        }

    @Test
    fun aMergedProposalTakesNoUntitledNewVersion() =
        runBlocking {
            openProposal()
            signedIn = contributor
            git(work, "checkout", "--quiet", "-b", "agent/m", "main")
            commit("m.txt", "m\n")
            val sent = publisher.publish(work, repo, "agent/m", "main", "Add m", "", proposalId = null, cloneUrl = cloneUrl)
            sent as? NostrProposalPublisher.Result.Sent ?: error((sent as NostrProposalPublisher.Result.Blocked).reason)
            // A maintainer marks it merged.
            publish(
                maintainer,
                1631,
                "",
                arrayOf("e", sent.eventId, relay.url, "root"),
                arrayOf("a", "30617:${maintainer.pubKey}:$identifier", relay.url),
                arrayOf("p", contributor.pubKey),
                at = TimeUtils.now(),
            )
            commit("n.txt", "n\n")

            // The agent's unasked update: no new proposal with an empty title, and the branch forgets the merged one.
            val update = publisher.publish(work, repo, "agent/m", "main", "", "", proposalId = sent.eventId, cloneUrl = cloneUrl)
            update as? NostrProposalPublisher.Result.Ended ?: error("not ended: $update")
            assertEquals("MERGED", update.state)
            assertEquals(1, stored(GitPullRequestEvent.KIND).count { it.tags.any { t -> t[0] == "subject" && t[1] == "Add m" } })
            assertTrue(stored(GitPullRequestUpdateEvent.KIND).isEmpty())
            assertNull(GitWorkspace.git(work, "config", "--get", "branch.agent/m.${GitWorkspace.KEY_PROPOSAL}"))
        }

    @Test
    fun noBaseSendsNoWholeHistory() =
        runBlocking {
            openProposal()
            signedIn = contributor
            // Announced on the GRASP server, but with no signed state, and the clone has no origin/main.
            val unsigned = "$identifier-u"
            publish(maintainer, 30617, "", arrayOf("d", unsigned), arrayOf("name", "U"), arrayOf("clone", "$base/$npub/$unsigned.git"), arrayOf("relays", relay.url))
            git(work, "checkout", "--quiet", "-b", "agent/u", "main")
            commit("u.txt", "u\n")
            val result = publisher.publish(work, NostrRepoRef(maintainer.pubKey, unsigned, 30617), "agent/u", "main", "U", "", proposalId = null, cloneUrl = cloneUrl)
            result as? NostrProposalPublisher.Result.Blocked ?: error("sent: $result")
            assertTrue(result.reason.contains("can't find where agent/u left main"), result.reason)
            assertTrue(stored(GitPullRequestEvent.KIND).none { it.tags.any { t -> t[0] == "subject" && t[1] == "U" } })
        }

    @Test
    fun aRepositoryWithNoGraspServerGetsItAsPatches() =
        runBlocking {
            openProposal()
            signedIn = contributor
            // Served by a host that is no relay: the commits travel in the events.
            val plain = "$identifier-p"
            publish(maintainer, 30617, "", arrayOf("d", plain), arrayOf("name", "Plain"), arrayOf("clone", "https://git.example.invalid/app.git"), arrayOf("relays", relay.url))
            publish(maintainer, 30618, "", arrayOf("d", plain), arrayOf("refs/heads/main", mainTip), arrayOf("HEAD", "ref: refs/heads/main"))
            git(work, "checkout", "--quiet", "-b", "agent/p", "main")
            val tip = commit("e.txt", "e\n")

            val sent = publisher.publish(work, NostrRepoRef(maintainer.pubKey, plain, 30617), "agent/p", "main", "Add e", "Why e", proposalId = null, cloneUrl = cloneUrl)
            sent as? NostrProposalPublisher.Result.Sent ?: error((sent as NostrProposalPublisher.Result.Blocked).reason)
            assertEquals(ProposalRoute.SEND_PATCHES, sent.route)
            val patches = stored(GitPatchEvent.KIND)
            // A cover letter carrying the title, then the commit as a patch.
            assertEquals(2, patches.size, patches.joinToString { it.toJson() })
            assertTrue(patches.any { it.id == sent.eventId && it.content.contains("Add e") })
            assertTrue(patches.any { p -> p.tags.any { it[0] == "commit" && it[1] == tip } })
        }

    @Test
    fun aCloneOnAnotherBranchIsToldToCheckItOut() =
        runBlocking {
            openProposal()
            signedIn = contributor
            val result = publisher.publish(work, repo, "agent/w", "main", "T", "", proposalId = null)
            result as NostrProposalPublisher.Result.Blocked
            assertTrue(result.reason.contains("check agent/w out"), result.reason)
        }
}
