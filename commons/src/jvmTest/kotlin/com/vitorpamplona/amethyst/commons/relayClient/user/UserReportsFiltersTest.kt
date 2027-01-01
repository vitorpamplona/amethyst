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
package com.vitorpamplona.amethyst.commons.relayClient.user

import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.relayClient.user.watchers.UserReportsSubAssembler
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip85TrustedAssertions.list.tags.ServiceProviderTag
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

class UserReportsFiltersTest {
    private val cache = EventCache()
    private val relays = (0 until 12).map { NormalizedRelayUrl("wss://r$it.example.com/") }

    private fun pubkey(
        prefix: Int,
        i: Int,
    ) = "$prefix".repeat(4) + i.toString(16).padStart(60, '0')

    private data class Ask(
        val relay: NormalizedRelayUrl,
        val authors: List<HexKey>?,
        val targets: List<HexKey>?,
        val since: Long?,
    )

    private fun List<RelayBasedFilter>?.asks() = orEmpty().map { Ask(it.relay, it.filter.authors, it.filter.tags?.get("p"), it.filter.since) }

    /** What each relay must be asked: the users it has not answered for from scratch, the others since the oldest answer. */
    private fun expected(
        accounts: List<FakeAccount>,
        users: List<User>,
    ) = accounts.flatMap { account ->
        account.follows.flatMap { (relay, trusted) ->
            val (answered, unanswered) = users.partition { it.reports().latestEOSEs.since()[relay] != null }
            listOfNotNull(
                unanswered.ifEmpty { null }?.let { Ask(relay, trusted.sorted(), it.map { u -> u.pubkeyHex }.sorted(), null) },
                answered.ifEmpty { null }?.let {
                    Ask(
                        relay,
                        trusted.sorted(),
                        it.map { u -> u.pubkeyHex }.sorted(),
                        it.minOf { u ->
                            u
                                .reports()
                                .latestEOSEs
                                .since()[relay]!!
                                .time
                        },
                    )
                },
            )
        }
    }

    @Test
    fun everyRelayIsAskedWhatItHasNotAnswered() {
        val random = Random(3)
        val users = (0 until 40).map { cache.getOrCreateUser(pubkey(1, random.nextInt(1 shl 20))) }.distinct()
        val accounts = (0 until 2).map { a -> FakeAccount(pubkey(2, a), relays.drop(a).associateWith { (0 until 5).mapTo(mutableSetOf()) { pubkey(3, random.nextInt(1 shl 20)) } }) }
        // The base class hands over one key per user, whichever account's screen drew it.
        val keys = users.mapIndexed { i, user -> UserFinderQueryState(user, accounts[i % 2]) }
        val reports = UserReportsSubAssembler(EmptyNostrClient(), cache) { keys.toSet() }

        repeat(6) { round ->
            assertEquals(expected(accounts, users), reports.updateFilter(keys, null).asks(), "round $round")
            // r0 answers for everyone, the others for some.
            users.forEach { user ->
                if (round == 0) user.reports().latestEOSEs.newEose(relays[0], random.nextLong(1_000, 2_000))
                relays.drop(1).forEach { if (random.nextInt(4) == 0) user.reports().latestEOSEs.newEose(it, random.nextLong(1_000, 9_000)) }
            }
        }

        // A new outbox map is read, not the sorted copy of the last one.
        accounts[0].follows = mapOf(relays[5] to setOf(pubkey(3, 9), pubkey(3, 4)))
        assertEquals(expected(accounts, users), reports.updateFilter(keys, null).asks())
        reports.destroy()
    }

    /** An EOSE is recorded only on a user whose report cache exists: asking must make it. */
    @Test
    fun anAnswerIsRecordedForAUserNeverReadBefore() {
        val user = cache.getOrCreateUser(pubkey(1, 77))
        val keys = listOf(UserFinderQueryState(user, FakeAccount(pubkey(2, 7), mapOf(relays[0] to setOf(pubkey(3, 1))))))
        val reports = UserReportsSubAssembler(EmptyNostrClient(), cache) { keys.toSet() }
        val sent = reports.updateFilter(keys, null)!!.map { it.filter }
        reports.newEose(relays[0], 1_234L, sent)
        assertEquals(
            1_234L,
            reports
                .updateFilter(keys, null)
                .asks()
                .single()
                .since,
        )
        reports.destroy()
    }

    private class FakeAccount(
        override val userFinderPubkeyHex: HexKey,
        var follows: Map<NormalizedRelayUrl, Set<HexKey>>,
    ) : UserFinderAccount {
        override fun indexRelays(): Set<NormalizedRelayUrl> = emptySet()

        override fun outboxHomeRelays(): Set<NormalizedRelayUrl> = emptySet()

        override fun searchRelays(): Set<NormalizedRelayUrl> = emptySet()

        override fun searchOnlyRelays(): Set<NormalizedRelayUrl> = emptySet()

        override fun followPlusAllMineWithSearchRelays(): Set<NormalizedRelayUrl> = emptySet()

        override fun commonRelays(): Set<NormalizedRelayUrl> = emptySet()

        override fun cardHomeRelays(): Set<NormalizedRelayUrl> = emptySet()

        override fun trustProvider(): ServiceProviderTag? = null

        override fun followerCountProvider(): ServiceProviderTag? = null

        override fun declaredFollowsByOutboxRelay() = follows
    }
}
