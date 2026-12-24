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

import com.vitorpamplona.agents.HostToolResult
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nip34Git.state.GitRepositoryRefs
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.nip34Git.review.GitReviewEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusClosedEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What an agent may do to a Nostr repository with the user's yes, against a real GRASP server and real git. */
class NostrActionsTest : GraspRepositoryTest() {
    private val tool =
        RepositoryToolServer(
            GitHubActions(gh = { null }),
            NostrActions(
                { sessionOf(signedIn) },
                // The relays here are in-process and answer in milliseconds; the account's public
                // fallback relays are unreachable, so the app's 5 s reads and 15 s publishes would
                // only be waited out on them, and each of them earns a re-send that adds 5 s more.
                refsOf = { GitRepositoryRefs(it.account, it.http, settleMs = 100L, relayIdleMs = FAST_IDLE_MS, publishTimeoutS = FAST_PUBLISH_S, publishRetries = 0) },
                relayIdleMs = FAST_IDLE_MS,
                publishTimeoutS = FAST_PUBLISH_S,
                publishRetries = 0,
            ),
        ) { _, _, card ->
            cards.add(card)
            whileAsking()
        }

    private suspend fun call(
        name: String,
        arguments: String,
    ): HostToolResult = tool.call(name, Json.parseToJsonElement(arguments).jsonObject)

    // The cache holds notes weakly, so a GC between two calls dropped the announcement the first one
    // loaded, and the second had only the account's own relays to ask, which are offline here (CI
    // failures). Held from before it is loaded, as a screen showing the repository holds it.
    private var announced: AddressableNote? = null

    private val repository get() = NAddress.create(30617, maintainer.pubKey, identifier, relay)

    /** The proposal's repository with two more branches: one merged already, one not. */
    private suspend fun openRepository() {
        openProposal()
        announced = LocalCache.getOrCreateAddressableNote(Address(30617, maintainer.pubKey, identifier))
        val fix = git(work, "rev-parse", "fix")
        git(bare, "fetch", "--quiet", work.absolutePath, "main:done", "fix:wip")
        publish(
            maintainer,
            30618,
            "",
            arrayOf("d", identifier),
            arrayOf("refs/heads/main", mainTip),
            arrayOf("refs/heads/done", mainTip),
            arrayOf("refs/heads/wip", fix),
            arrayOf("HEAD", "ref: refs/heads/main"),
            arrayOf("kept", "as signed"),
            at = TimeUtils.now() - 50,
        )
    }

    private fun serverRefs() = git(bare, "for-each-ref", "--format=%(refname)", "refs/heads", "refs/tags").lines()

    private suspend fun signed() = states().maxBy { it.createdAt }

    private suspend inline fun <reified T : Event> await(
        kind: Int,
        tag: String = "e",
        value: String = proposal.id,
    ): T =
        withTimeout(10_000) {
            while (true) {
                engine.store
                    .query<T>(Filter(kinds = listOf(kind), tags = mapOf(tag to listOf(value))))
                    .maxByOrNull { it.createdAt }
                    ?.let { return@withTimeout it }
                delay(50)
            }
            error("unreachable")
        }

    private fun CardKey.isOnTheCard() =
        cards
            .last()
            .lines
            .filterIsInstance<CardText.Text>()
            .any { it.key == this }

    @Test
    fun aBranchIsDeletedFromTheStateAndTheServer() =
        runBlocking {
            openRepository()
            whileAsking = { false }
            assertTrue(call(RepositoryToolServer.DELETE_BRANCH, """{"repository":"$repository","branch":"wip"}""").isError)
            assertTrue("refs/heads/wip" in serverRefs())
            whileAsking = { true }
            val done = call(RepositoryToolServer.DELETE_BRANCH, """{"repository":"$repository","branch":"wip"}""")
            assertFalse(done.isError, done.text)
            assertEquals(listOf("refs/heads/done", "refs/heads/main"), serverRefs())
            assertEquals(setOf("main", "done"), signed().branches().map { it.shortName }.toSet())
            assertEquals("main", signed().head())
            assertTrue(signed().tags.any { it.contentEquals(arrayOf("kept", "as signed")) })
            assertTrue(CardKey.REPOSITORY_UNMERGED.isOnTheCard())

            assertFalse(call(RepositoryToolServer.DELETE_BRANCH, """{"repository":"$repository","branch":"done"}""").isError)
            assertFalse(CardKey.REPOSITORY_UNMERGED.isOnTheCard())
            val asked = cards.size
            assertContains(call(RepositoryToolServer.DELETE_BRANCH, """{"repository":"$repository","branch":"main"}""").text, "default branch")
            assertEquals(asked, cards.size)
            assertEquals(mainTip, serverMain())
        }

    @Test
    fun aTagIsMadeAtACommitTheServerHas() =
        runBlocking {
            openRepository()
            val done = call(RepositoryToolServer.TAG, """{"repository":"$repository","tag":"v1.0","target":"main"}""")
            assertFalse(done.isError, done.text)
            assertEquals(mainTip, git(bare, "rev-parse", "refs/tags/v1.0"))
            assertEquals(mainTip, signed().tagRefs().single().commit)
            // Known by now: its coordinate is enough, with no relay to ask in it.
            assertContains(call(RepositoryToolServer.TAG, """{"repository":"30617:${maintainer.pubKey}:$identifier","tag":"v1.0","target":"main"}""").text, "exists already")

            // A commit no server has: refused, and the state signed back.
            val missing = "d".repeat(40)
            val refused = call(RepositoryToolServer.TAG, """{"repository":"$repository","tag":"v2.0","target":"$missing"}""")
            assertTrue(refused.isError, refused.text)
            assertEquals(listOf("v1.0"), signed().tagRefs().map { it.shortName })
        }

    @Test
    fun aStateSignedByAnotherMeanwhileIsNotUndone() =
        runBlocking {
            openRepository()
            whileAsking = {
                publish(maintainer, 30618, "", arrayOf("d", identifier), arrayOf("refs/heads/main", mainTip), arrayOf("refs/heads/wip", mainTip), arrayOf("HEAD", "ref: refs/heads/main"), at = TimeUtils.now())
                true
            }
            val refused = call(RepositoryToolServer.DELETE_BRANCH, """{"repository":"$repository","branch":"wip"}""")
            assertContains(refused.text, "while the user was deciding")
            assertEquals(mainTip, signed().branches().single { it.shortName == "wip" }.commit)
        }

    @Test
    fun onlyAMaintainerChangesARepository() =
        runBlocking {
            openRepository()
            signedIn = contributor
            listOf(
                RepositoryToolServer.DELETE_BRANCH to """{"repository":"$repository","branch":"wip"}""",
                RepositoryToolServer.TAG to """{"repository":"$repository","tag":"v1","target":"main"}""",
                RepositoryToolServer.SIGN_STATE to """{"repository":"$repository","branches":{"x":"$mainTip"}}""",
            ).forEach { (name, arguments) -> assertContains(call(name, arguments).text, "not a maintainer") }
            assertTrue(cards.isEmpty())
        }

    @Test
    fun aProposalIsReviewedThenClosed() =
        runBlocking {
            openRepository()
            val reviewed = call(RepositoryToolServer.REVIEW, """{"pull_request":"${proposalRef()}","verdict":"request_changes","body":"Test it"}""")
            assertFalse(reviewed.isError, reviewed.text)
            val review = await<GitReviewEvent>(GitReviewEvent.KIND)
            assertEquals("Test it", review.content)
            assertEquals(GitReviewEvent.Verdict.CHANGES_REQUIRED, review.verdict())

            val closed = call(RepositoryToolServer.CLOSE, """{"pull_request":"${proposalRef()}"}""")
            assertFalse(closed.isError, closed.text)
            assertEquals(maintainer.pubKey, await<GitStatusClosedEvent>(GitStatusClosedEvent.KIND).pubKey)
            assertContains(call(RepositoryToolServer.CLOSE, """{"pull_request":"${proposalRef()}"}""").text, "already closed")
            assertEquals(2, cards.size)
        }

    @Test
    fun itsAuthorMayCloseAProposalAndAnyoneElseMayNot() =
        runBlocking {
            openRepository()
            signedIn = NostrSignerInternal(KeyPair())
            assertContains(call(RepositoryToolServer.CLOSE, """{"pull_request":"${proposalRef()}"}""").text, "is neither")
            assertTrue(cards.isEmpty())
            signedIn = contributor
            val closed = call(RepositoryToolServer.CLOSE, """{"pull_request":"${proposalRef()}"}""")
            assertFalse(closed.isError, closed.text)
        }

    @Test
    fun anotherAccountMeanwhileIsNotTheOneThatWasAsked() =
        runBlocking {
            openRepository()
            whileAsking = {
                signedIn = contributor
                true
            }
            assertContains(call(RepositoryToolServer.CLOSE, """{"pull_request":"${proposalRef()}"}""").text, "another account")
        }

    @Test
    fun theStateIsSignedButNeverMovesTheDefaultBranch() =
        runBlocking {
            openRepository()
            val fix = git(work, "rev-parse", "fix")
            assertContains(call(RepositoryToolServer.SIGN_STATE, """{"repository":"$repository","branches":{"main":"$fix"}}""").text, MergeToolServer.MERGE)
            // Nor by making it the default on the way.
            assertTrue(call(RepositoryToolServer.SIGN_STATE, """{"repository":"$repository","branches":{"wip":"$mainTip"},"head":"wip"}""").isError)
            assertTrue(cards.isEmpty())
            val done = call(RepositoryToolServer.SIGN_STATE, """{"repository":"$repository","branches":{"next":"$fix"}}""")
            assertFalse(done.isError, done.text)
            assertEquals(fix, signed().branches().single { it.shortName == "next" }.commit)
            assertEquals(mainTip, signed().branches().single { it.shortName == "main" }.commit)
        }

    /** Offline from the account's relays: an announcement it already made there would go unseen, and be replaced. */
    @Test
    fun withoutItsRelaysARepositoryIsNotTakenForNew() =
        runBlocking {
            openRepository()
            val refused = call(RepositoryToolServer.ANNOUNCE, """{"identifier":"new-$identifier","clone":["$cloneUrl"],"relays":["${relay.url}"]}""")
            assertContains(refused.text, "relays answered")
            assertTrue(cards.isEmpty())
        }

    @Test
    fun anAnnouncementIsChangedAndTheRestKept() =
        runBlocking {
            openRepository()
            assertFalse(call(RepositoryToolServer.TAG, """{"repository":"$repository","tag":"v1.0","target":"main"}""").isError)
            val arguments = """{"identifier":"$identifier","description":"What it does"}"""
            val done = call(RepositoryToolServer.ANNOUNCE, arguments)
            assertFalse(done.isError, done.text)
            assertTrue(phrase(CardKey.REPOSITORY_DETAILS, itemsOf(listOf("+ description: What it does"))) in cards.last().lines, "${cards.last().lines}")
            val now = await<GitRepositoryEvent>(30617, "d", identifier)
            assertEquals("What it does", now.description())
            assertEquals("App", now.name())
            assertEquals(listOf(cloneUrl), now.clones())
            assertContains(call(RepositoryToolServer.ANNOUNCE, arguments).text, "already says that")
        }

    private companion object {
        const val FAST_IDLE_MS = 500L
        const val FAST_PUBLISH_S = 2L
    }
}
