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
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestEvent
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NostrProposalPublisherTest {
    private val pr = GitPullRequestEvent("1".repeat(64), "2".repeat(64), 1, emptyArray(), "", "3".repeat(128))
    private val patch = GitPatchEvent("4".repeat(64), "2".repeat(64), 1, arrayOf(arrayOf("t", "root")), "", "3".repeat(128))

    private fun routeOf(
        existing: Event?,
        hasGrasp: Boolean,
        patchesFit: Boolean,
    ) = NostrProposalPublisher.routeOf(existing, hasGrasp, patchesFit)

    @Test
    fun aNewProposalIsAPullRequestWhereAGraspServerHoldsTheCommitsElsePatches() {
        assertEquals(ProposalRoute.OPEN_PULL_REQUEST, routeOf(null, hasGrasp = true, patchesFit = true))
        assertEquals(ProposalRoute.SEND_PATCHES, routeOf(null, hasGrasp = false, patchesFit = true))
        assertNull(routeOf(null, hasGrasp = false, patchesFit = false))
    }

    @Test
    fun aProposalKeepsItsKind() {
        assertEquals(ProposalRoute.UPDATE_PULL_REQUEST, routeOf(pr, hasGrasp = true, patchesFit = true))
        assertNull(routeOf(pr, hasGrasp = false, patchesFit = true))
        assertEquals(ProposalRoute.REVISE_PATCHES, routeOf(patch, hasGrasp = true, patchesFit = true))
        // Too big for patches now: a pull request in its place, where a server can hold it.
        assertEquals(ProposalRoute.REPLACE_PATCHES, routeOf(patch, hasGrasp = true, patchesFit = false))
        assertNull(routeOf(patch, hasGrasp = false, patchesFit = false))
    }

    @Test
    fun aProposalsLinkIsTellableFromAGitHubOneAndGivesItsId() {
        val id = "a".repeat(64)
        val url = NostrProposalPublisher.urlOf(id)
        assertTrue(url.startsWith("nostr:nevent1"), url)
        assertTrue(NostrProposalPublisher.isNostr(url))
        assertEquals(id, NostrProposalPublisher.eventIdOf(url))
        assertNull(NostrProposalPublisher.eventIdOf("https://github.com/o/app/pull/7"))
        assertEquals(PublishPlace.NOSTR, PublishPlace.ofUrl(url))
        assertEquals(PublishPlace.GITHUB, PublishPlace.ofUrl("https://github.com/o/app/pull/7"))
    }

    @Test
    fun aGraspServersCloneUrlNamesItsRelay() {
        assertEquals("wss://relay.ngit.dev/", NostrProposalPublisher.relayOfServer("https://relay.ngit.dev/npub1x/app.git")?.url)
        assertEquals("ws://127.0.0.1:7771/", NostrProposalPublisher.relayOfServer("http://127.0.0.1:7771/npub1x/app.git")?.url)
        assertNull(NostrProposalPublisher.relayOfServer("git@github.com:o/app.git"))
    }

    @Test
    fun withNoAccountSignedInNothingIsSentAndTheUserIsTold() =
        runBlocking {
            val result = NostrProposalPublisher { null }.publish(File("."), NostrRepoRef("a".repeat(64), "app", 30617), "b", "main", "T", "", null)
            val blocked = result as NostrProposalPublisher.Result.Blocked
            assertTrue(blocked.forUser)
            assertTrue(blocked.reason.contains("no Nostr account"), blocked.reason)
        }
}
