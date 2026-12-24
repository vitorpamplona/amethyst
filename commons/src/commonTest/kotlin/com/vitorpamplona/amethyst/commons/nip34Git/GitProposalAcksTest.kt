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

import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.nip34Git.authority.GitAuthority
import com.vitorpamplona.amethyst.commons.nip34Git.merge.GitMergeEngine
import com.vitorpamplona.amethyst.commons.nip34Git.merge.GitMergeTargets
import com.vitorpamplona.amethyst.commons.nip34Git.proposal.GitProposalHost
import com.vitorpamplona.amethyst.commons.nip34Git.proposal.GitProposalResult
import com.vitorpamplona.amethyst.commons.nip34Git.proposal.GitProposalTarget
import com.vitorpamplona.amethyst.commons.nip34Git.proposal.GitProposals
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip34Git.git.GitByteSource
import com.vitorpamplona.quartz.nip34Git.git.GitHttpResponse
import com.vitorpamplona.quartz.nip34Git.git.GitHttpTransport
import com.vitorpamplona.quartz.nip34Git.git.GitPerson
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * A pull request's result carries each relay's answer to its event, from the host that published
 * it: what lets `amy git pr` exit non-zero when no relay took it and lets the app's PR screen say so.
 */
class GitProposalAcksTest {
    private val relay = RelayUrlNormalizer.normalizeOrNull("wss://relay.example")!!

    private class Host(
        override val signer: NostrSigner,
        val answer: PublishResult,
    ) : GitProposalHost {
        val published = mutableListOf<Pair<Event, Set<NormalizedRelayUrl>>>()

        override fun author(): GitPerson = GitMergeEngine.committer("Me", "me@nostr")

        override suspend fun publish(
            event: Event,
            repositoryRelays: Set<NormalizedRelayUrl>,
            private: Boolean,
        ): Map<NormalizedRelayUrl, PublishResult> {
            published.add(event to repositoryRelays)
            return repositoryRelays.associateWith { answer }
        }
    }

    /** No GRASP server and a known merge base: nothing is fetched or pushed. */
    private object NoNetwork : GitHttpTransport {
        override suspend fun get(
            url: String,
            headers: Map<String, String>,
        ): GitHttpResponse = error("no network in this test")

        override suspend fun post(
            url: String,
            headers: Map<String, String>,
            contentType: String,
            body: ByteArray,
        ): GitHttpResponse = error("no network in this test")

        override suspend fun <T> postStreaming(
            url: String,
            headers: Map<String, String>,
            contentType: String,
            body: ByteArray,
            read: (status: Int, body: GitByteSource) -> T,
        ): T = error("no network in this test")
    }

    private suspend fun open(answer: PublishResult): Pair<GitProposalResult, Host> {
        val signer = NostrSignerInternal(KeyPair())
        val owner = "1".repeat(64)
        val announcement =
            GitRepositoryEvent(
                "e".repeat(64),
                owner,
                1,
                arrayOf(arrayOf("d", "din"), arrayOf("clone", "https://git.example/din.git"), arrayOf("relays", relay.url), arrayOf("r", "a".repeat(40), "euc")),
                "",
                "0".repeat(128),
            )
        val target = GitProposalTarget(Address(GitRepositoryEvent.KIND, owner, "din"), announcement, relay, listOf(announcement), null, GitMergeTargets.of(listOf(announcement)))
        val host = Host(signer, answer)
        val proposals = GitProposals(host, NoNetwork, EventCache(), GitAuthority.of(mapOf("din" to mapOf(owner to announcement))), null)
        val result = proposals.openPullRequest(target, listOf("https://fork.example/din.git"), "b".repeat(40), "Title", "body", knownMergeBase = "c".repeat(40))
        return result to host
    }

    @Test
    fun theAcksOfTheEventComeBackWithIt() =
        runTest {
            val (result, host) = open(PublishResult(true, ""))
            val published = assertIs<GitProposalResult.Published>(result)
            assertEquals(1, host.published.size)
            assertEquals(
                published.event.id,
                host.published
                    .single()
                    .first.id,
            )
            assertTrue(relay in host.published.single().second)
            assertEquals(setOf(relay), published.acks.keys)
            assertFalse(published.reachedNoRelay)
        }

    @Test
    fun noRelayTakingItIsVisible() =
        runTest {
            val (result, _) = open(PublishResult(false, "blocked: not today"))
            val published = assertIs<GitProposalResult.Published>(result)
            assertTrue(published.reachedNoRelay)
            assertTrue("blocked: not today" in published.refusals())
        }
}
