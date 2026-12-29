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
package com.vitorpamplona.amethyst.commons.relayClient.gitRepo

import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.GitRepositoryListState
import com.vitorpamplona.amethyst.commons.relayClient.event.EventFinderQueryState
import com.vitorpamplona.amethyst.commons.relayClient.event.loaders.filterMissingAddressables
import com.vitorpamplona.amethyst.commons.relayClient.event.watchers.filterNewVersionsOfAddresses
import com.vitorpamplona.amethyst.commons.relayClient.event.watchers.filterRepliesAndReactionsToAddresses
import com.vitorpamplona.amethyst.commons.relayClient.event.watchers.filterRepliesAndReactionsToNotes
import com.vitorpamplona.amethyst.commons.relayClient.user.UserFinderAccount
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip34Git.issue.GitIssueEvent
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.gitRepositoryList.GitRepositoryListEvent
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayInfo
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayType
import com.vitorpamplona.quartz.nip85TrustedAssertions.list.tags.ServiceProviderTag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** GRASP-08: a private repository, followed in the encrypted half of kind 10018, is never named to a relay that isn't its own. */
class PrivateRepositoryRelaysTest {
    private val public = NormalizedRelayUrl("wss://public.test/")
    private val home = NormalizedRelayUrl("wss://home.test/")
    private val me = NostrSignerInternal(KeyPair())
    private val owner = NostrSignerInternal(KeyPair())
    private val partner = NostrSignerInternal(KeyPair())
    private val cache = EventCache()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @AfterTest
    fun stop() = scope.cancel()

    private suspend fun publicOutboxes() =
        listOf(owner, partner).forEach {
            cache.justConsume(AdvertisedRelayListEvent.create(listOf(AdvertisedRelayInfo(public, AdvertisedRelayType.BOTH)), it), null, true)
        }

    private suspend fun announce(
        dTag: String,
        isPrivate: Boolean,
    ): GitRepositoryEvent =
        owner
            .sign<GitRepositoryEvent>(
                GitRepositoryEvent.build(name = dTag, dTag = dTag) {
                    add(arrayOf("relays", home.url))
                    add(arrayOf("maintainers", owner.pubKey, partner.pubKey))
                    if (isPrivate) add(arrayOf("private", "true"))
                },
            ).also { cache.justConsume(it, null, true) }

    private fun note(address: Address) = cache.getOrCreateAddressableNote(address)

    private fun relays(filters: List<RelayBasedFilter>?) = filters.orEmpty().map { it.relay }.toSet()

    private fun missing(
        note: AddressableNote,
        follows: GitRepositoryListState,
    ) = relays(filterMissingAddressables(cache, listOf(EventFinderQueryState(note, account(follows)))))

    @Test
    fun aPrivateFollowIsAskedOnlyOfTheRelayItWasSavedWith() =
        runBlocking<Unit> {
            publicOutboxes()
            val secret = Address(GitRepositoryEvent.KIND, owner.pubKey, "secret")
            val unhinted = Address(GitRepositoryEvent.KIND, owner.pubKey, "unhinted")
            val open = Address(GitRepositoryEvent.KIND, owner.pubKey, "open")
            val list =
                GitRepositoryListEvent.create(
                    publicRepositories = listOf(AddressBookmark(open)),
                    privateRepositories = listOf(AddressBookmark(secret, home), AddressBookmark(unhinted)),
                    signer = me,
                )
            cache.justConsume(list, null, true)
            val follows = GitRepositoryListState(me, cache, scope)
            withTimeout(10_000) { follows.repositoryAddressSet.first { it.size == 3 } }

            assertEquals(setOf(home), missing(note(secret), follows))
            assertEquals(emptySet(), missing(note(unhinted), follows), "no relay is known to be its own")
            assertEquals(setOf(public), missing(note(open), follows))
        }

    @Test
    fun aFollowedPrivateRepositoryIsSavedWithItsOwnRelay() =
        runBlocking<Unit> {
            publicOutboxes()
            val note = note(announce("secret", isPrivate = true).address())
            // Seen on the author's outbox too, the hint any other note would be saved with.
            note.addRelay(public)

            val saved = GitRepositoryListState(me, cache, scope).addRepository(note)

            assertEquals(listOf<NormalizedRelayUrl?>(home), saved.privateRepositories(me)?.map { it.relayHint })
            assertTrue(saved.publicRepositories().isEmpty())
        }

    @Test
    fun aLoadedPrivateRepositoryIsWatchedOnlyOnItsOwnRelays() =
        runBlocking<Unit> {
            publicOutboxes()
            val event = announce("secret", isPrivate = true)
            val secret = note(event.address())
            val open = note(announce("open", isPrivate = false).address())

            assertEquals(setOf(home), relays(filterNewVersionsOfAddresses(listOf(secret))))
            assertEquals(setOf(home), relays(filterRepliesAndReactionsToAddresses(listOf(secret))))
            assertEquals(setOf(home), repositoryRelays(cache, secret, event))
            assertTrue(public in relays(filterNewVersionsOfAddresses(listOf(open))))
            assertTrue(public in relays(filterRepliesAndReactionsToAddresses(listOf(open))))
        }

    @Test
    fun aCoMaintainersUnloadedAnnouncementIsNotLookedForInTheirOutbox() =
        runBlocking<Unit> {
            publicOutboxes()
            announce("secret", isPrivate = true)
            announce("open", isPrivate = false)
            val follows = GitRepositoryListState(me, cache, scope)

            assertEquals(setOf(home), missing(note(Address(GitRepositoryEvent.KIND, partner.pubKey, "secret")), follows))
            assertTrue(public in missing(note(Address(GitRepositoryEvent.KIND, partner.pubKey, "open")), follows))
        }

    @Test
    fun anIssueOfAPrivateRepositoryAndItsCommentsStayOnItsRelays() =
        runBlocking<Unit> {
            publicOutboxes()

            suspend fun issueIn(repository: GitRepositoryEvent): List<Event> {
                val issue = partner.sign<GitIssueEvent>(GitIssueEvent.build("Broken", "it broke", EventHintBundle(repository), emptyList(), emptyList()))
                val comment = partner.sign<CommentEvent>(CommentEvent.replyBuilder("me too", EventHintBundle<Event>(issue)))
                return listOf(issue, comment).onEach { cache.justConsume(it, null, true) }
            }

            issueIn(announce("secret", isPrivate = true)).forEach {
                assertEquals(setOf(home), relays(filterRepliesAndReactionsToNotes(listOf(cache.getNoteIfExists(it.id)!!))), "kind ${it.kind}")
            }
            issueIn(announce("open", isPrivate = false)).forEach {
                assertNull(cache.getNoteIfExists(it.id)!!.privateGitRelays())
                assertTrue(public in relays(filterRepliesAndReactionsToNotes(listOf(cache.getNoteIfExists(it.id)!!))), "kind ${it.kind}")
            }
        }

    private fun account(follows: GitRepositoryListState) =
        object : UserFinderAccount {
            override val userFinderPubkeyHex: HexKey = me.pubKey

            override fun indexRelays(): Set<NormalizedRelayUrl> = emptySet()

            override fun outboxHomeRelays(): Set<NormalizedRelayUrl> = emptySet()

            override fun searchRelays(): Set<NormalizedRelayUrl> = emptySet()

            override fun searchOnlyRelays(): Set<NormalizedRelayUrl> = emptySet()

            override fun followPlusAllMineWithSearchRelays(): Set<NormalizedRelayUrl> = setOf(public)

            override fun commonRelays(): Set<NormalizedRelayUrl> = emptySet()

            override fun cardHomeRelays(): Set<NormalizedRelayUrl> = emptySet()

            override fun trustProvider(): ServiceProviderTag? = null

            override fun followerCountProvider(): ServiceProviderTag? = null

            override fun declaredFollowsByOutboxRelay(): Map<NormalizedRelayUrl, Set<HexKey>> = emptyMap()

            override fun privatelyFollowedRepositoryRelays(repository: Address) = follows.privatelyFollowedRelays(repository)
        }
}
