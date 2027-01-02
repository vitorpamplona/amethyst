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
package com.vitorpamplona.amethyst.commons.model.nip51Lists

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.MyRelayList
import com.vitorpamplona.amethyst.commons.model.addRelayTo
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.relayLists.GenericRelayListCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.RefusingSigner
import com.vitorpamplona.amethyst.commons.muteSets.MuteSetScreenHarness
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.addRelay
import com.vitorpamplona.amethyst.commons.relays.checkup.relaysIn
import com.vitorpamplona.amethyst.commons.relays.checkup.removeRelay
import com.vitorpamplona.amethyst.commons.relays.checkup.replaceRelay
import com.vitorpamplona.amethyst.commons.relays.checkup.saveRelays
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip37Drafts.privateOutbox.PrivateOutboxRelayListEvent
import com.vitorpamplona.quartz.nip50Search.SearchRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.PrivateTagArrayEvent
import com.vitorpamplona.quartz.nip51Lists.encryption.PrivateTagsInContent
import com.vitorpamplona.quartz.nip51Lists.relayLists.BlockedRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.BroadcastRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.FavoriteRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.IndexerRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.ProxyRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.TrustedRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.tags.RelayTag
import com.vitorpamplona.quartz.nip51Lists.relayLists.tags.relays
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The decryption cache answers "no private relays" for a while after a signer timed out or refused.
 * An edit that took its relays from there, with the signer working again by the time it saved,
 * published a list of the new relay alone. It must read the list again, or fail.
 */
class PrivateRelayListEditTest {
    private val harness = MuteSetScreenHarness()
    private val signer = RefusingSigner(NostrSignerInternal(harness.keyPair))
    private val account = harness.account(signer)

    /**
     * The account's flows read the lists too, on threads of their own, and one that was about to ask as
     * the first refusal came asks once more. Answered by then, it would show the relays a test needs the
     * user not to have seen, so once a list is seeded the signer answers this thread only, which the edits run on.
     */
    private val answerOnlyTheEdits = Thread.currentThread().let { edits -> { _: String -> if (Thread.currentThread() !== edits) throw signer.decryptRefusal() } }

    private val first = RelayUrlNormalizer.normalize("wss://first.example.com")
    private val second = RelayUrlNormalizer.normalize("wss://second.example.com")
    private val fresh = RelayUrlNormalizer.normalize("wss://fresh.example.com")

    @AfterTest
    fun tearDown() = harness.close()

    /** One edit of the private list of [kind], and what it should leave there. */
    private class Edit(
        val name: String,
        val kind: Int,
        val expected: List<NormalizedRelayUrl>,
        val run: suspend Account.() -> Unit,
    )

    private val privateRoles =
        mapOf(
            RelayRole.SEARCH to SearchRelayListEvent.KIND,
            RelayRole.FAVORITE to FavoriteRelayListEvent.KIND,
            RelayRole.INDEXER to IndexerRelayListEvent.KIND,
            RelayRole.BROADCAST to BroadcastRelayListEvent.KIND,
            RelayRole.PRIVATE_HOME to PrivateOutboxRelayListEvent.KIND,
            RelayRole.PROXY to ProxyRelayListEvent.KIND,
            RelayRole.TRUSTED to TrustedRelayListEvent.KIND,
        )

    private val edits =
        listOf(
            Edit("followRelayFeed", FavoriteRelayListEvent.KIND, listOf(first, second, fresh)) { followRelayFeed(fresh) },
            Edit("unfollowRelayFeed", FavoriteRelayListEvent.KIND, listOf(second)) { unfollowRelayFeed(first) },
            Edit("blockRelay", BlockedRelayListEvent.KIND, listOf(first, second, fresh)) { blockRelay(fresh) },
            Edit("adoptTrustProviderRelay trusted", TrustedRelayListEvent.KIND, listOf(first, second, fresh)) { trustedRelayList.addRelay(fresh)?.let { sendMyPublicAndPrivateOutbox(it) } },
            Edit("adoptTrustProviderRelay search", SearchRelayListEvent.KIND, listOf(first, second, fresh)) { searchRelayList.withRelay(fresh)?.let { saveSearchRelayList(it) } },
            Edit("adoptTrustProviderRelay indexer", IndexerRelayListEvent.KIND, listOf(first, second, fresh)) { indexerRelayList.withRelay(fresh)?.let { saveIndexerRelayList(it) } },
        ) +
            MyRelayList.entries.mapNotNull { list ->
                val kind = privateRoles.entries.firstOrNull { it.key.list == list }?.value ?: return@mapNotNull null
                Edit("addRelayTo $list", kind, listOf(first, second, fresh)) { addRelayTo(list, fresh) }
            } +
            privateRoles.flatMap { (role, kind) ->
                listOf(
                    Edit("addRelay $role", kind, listOf(first, second, fresh)) { check(addRelay(role, fresh)) },
                    Edit("replaceRelay $role", kind, listOf(fresh, second)) { check(replaceRelay(role, fresh, first)) },
                    Edit("removeRelay $role", kind, listOf(second)) { check(removeRelay(role, first)) },
                    Edit("saveRelays $role", kind, listOf(fresh, first, second)) { check(saveRelays(role, listOf(fresh), shown = emptySet())) },
                )
            }

    private fun cacheOf(kind: Int): GenericRelayListCache<*> =
        when (kind) {
            SearchRelayListEvent.KIND -> account.searchRelayListDecryptionCache
            FavoriteRelayListEvent.KIND -> account.favoriteRelayListDecryptionCache
            IndexerRelayListEvent.KIND -> account.indexerRelayListDecryptionCache
            BroadcastRelayListEvent.KIND -> account.broadcastRelayListDecryptionCache
            PrivateOutboxRelayListEvent.KIND -> account.privateStorageDecryptionCache
            ProxyRelayListEvent.KIND -> account.proxyRelayListDecryptionCache
            TrustedRelayListEvent.KIND -> account.trustedRelayListDecryptionCache
            else -> account.blockedRelayListDecryptionCache
        }

    @Suppress("UNCHECKED_CAST")
    private suspend fun failedToRead(event: PrivateTagArrayEvent) = (cacheOf(event.kind) as GenericRelayListCache<PrivateTagArrayEvent>).relays(event)

    private fun current(kind: Int) = LocalCache.getAddressableNoteIfExists(Address(kind, signer.pubKey, ""))?.event as PrivateTagArrayEvent

    private var clock = TimeUtils.now() - 100_000

    /** A list of [kind] holding [first] and [second] in private, whose first reads by the app failed. */
    private suspend fun seedUnread(kind: Int): PrivateTagArrayEvent {
        clock = maxOf(clock, (LocalCache.getAddressableNoteIfExists(Address(kind, signer.pubKey, ""))?.event?.createdAt ?: 0)) + 1
        val content = PrivateTagsInContent.encryptNip44(arrayOf(RelayTag.assemble(first), RelayTag.assemble(second)), signer)
        val held: Event = signer.sign(clock, kind, emptyArray(), content)
        signer.refuseDecrypt = true
        signer.onDecrypt = answerOnlyTheEdits
        LocalCache.justConsumeMyOwnEvent(held)
        val list = current(kind)
        assertEquals(held.id, list.id)
        assertTrue(failedToRead(list).isEmpty(), "kind $kind: the refused read is cached")
        // The screens read the flows, which now hold no relay either.
        val role = privateRoles.entries.firstOrNull { it.value == kind }?.key
        if (role != null) withTimeout(30_000) { while (account.relaysIn(role).isNotEmpty()) delay(10) }
        return list
    }

    private fun afterATransient(failure: () -> Exception) =
        runBlocking {
            signer.decryptRefusal = failure
            val wrong =
                edits.mapNotNull { edit ->
                    seedUnread(edit.kind)
                    signer.refuseDecrypt = false
                    edit.run(account)
                    val saved = current(edit.kind)
                    val relays = saved.tags.relays() + saved.decrypt(signer).relays()
                    if (relays.toSet() == edit.expected.toSet()) null else "${edit.name}: ${relays.map { it.url }}"
                }
            assertEquals(emptyList(), wrong)
        }

    @Test
    fun aTimeoutDoesNotShortenTheListTheNextEditPublishes() = afterATransient { SignerExceptions.TimedOutException("no answer") }

    @Test
    fun aRefusalDoesNotShortenTheListTheNextEditPublishes() = afterATransient { SignerExceptions.ManuallyUnauthorizedException("no") }

    @Test
    fun anEditTheSignerNeverLetsReadFailsAndPublishesNothing() =
        runBlocking {
            edits.forEach { edit ->
                val held = seedUnread(edit.kind)
                // The role edits answer false, which `check` turns into this.
                val failure = assertFailsWith<Exception>(edit.name) { edit.run(account) }
                assertTrue(failure is SignerExceptions.UnauthorizedDecryptionException || failure is IllegalStateException, "${edit.name}: $failure")
                assertEquals(held.id, current(edit.kind).id, edit.name)
                signer.refuseDecrypt = false
            }
            assertFalse(harness.client.published.any { it.kind in privateRoles.values })
        }

    @Test
    fun aListThatChangesWhileTheSignerAnswersKeepsWhatTheUserNeverSaw() =
        runBlocking {
            val kind = BroadcastRelayListEvent.KIND
            val held = seedUnread(kind)
            signer.refuseDecrypt = false
            // While the save waits for the signer, a version with both relays in the open arrives.
            val newer: Event = signer.sign(held.createdAt + 1, kind, arrayOf(RelayTag.assemble(first), RelayTag.assemble(second)), "")
            signer.onDecrypt = {
                answerOnlyTheEdits(it)
                signer.onDecrypt = answerOnlyTheEdits
                LocalCache.justConsumeMyOwnEvent(newer)
                runBlocking { withTimeout(30_000) { while (account.relaysIn(RelayRole.BROADCAST).size < 2) delay(10) } }
            }
            assertTrue(account.saveRelays(RelayRole.BROADCAST, listOf(fresh)))
            assertEquals(setOf(fresh, first, second), current(kind).let { it.tags.relays() + it.decrypt(signer).relays() }.toSet())
        }

    @Test
    fun aRelayTheUserTookOutOfTheListTheySawIsRemoved() =
        runBlocking {
            seedUnread(SearchRelayListEvent.KIND)
            signer.refuseDecrypt = false
            // They saw the first one only: the second was not decrypted yet.
            account.saveSearchRelayList(listOf(fresh), shown = setOf(first))
            assertEquals(listOf(fresh, second), current(SearchRelayListEvent.KIND).let { it.tags.relays() + it.decrypt(signer).relays() }.distinct())
        }
}
