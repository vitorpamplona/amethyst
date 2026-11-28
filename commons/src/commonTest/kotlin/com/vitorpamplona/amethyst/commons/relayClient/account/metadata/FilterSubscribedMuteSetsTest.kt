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
package com.vitorpamplona.amethyst.commons.relayClient.account.metadata

import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.ExplainedFilter
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.SubPurpose
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FilterSubscribedMuteSetsTest {
    private val account = "a".repeat(64)
    private val bob = "b".repeat(64)
    private val carol = "c".repeat(64)
    private val hint = RelayUrlNormalizer.normalize("wss://hint.example.com")
    private val otherHint = RelayUrlNormalizer.normalize("wss://other.example.com")
    private val bobOutbox = RelayUrlNormalizer.normalize("wss://bob-outbox.example.com")

    private fun build(
        entries: List<AddressBookmark>,
        outboxes: Map<HexKey, List<NormalizedRelayUrl>> = emptyMap(),
    ) = filterSubscribedMuteSets(entries, { outboxes[it] }, listOf(account))

    private fun entry(
        curator: HexKey,
        dTag: String,
        relayHint: NormalizedRelayUrl? = hint,
    ) = AddressBookmark(MuteSetEvent.createAddress(curator, dTag), relayHint)

    private fun List<RelayBasedFilter>.on(relay: NormalizedRelayUrl) = filter { it.relay == relay }.map { it.filter }

    private fun List<RelayBasedFilter>.setFilters() = filter { it.filter.kinds == listOf(MuteSetEvent.KIND) }

    private fun List<RelayBasedFilter>.deletionFilters() = filter { it.filter.kinds == listOf(DeletionRequestEvent.KIND) }

    @Test
    fun oneSubscriptionAsksForTheSetAndItsDeletionOnItsHint() {
        val filters = build(listOf(entry(bob, "spam")))

        val onHint = filters.on(hint)
        assertEquals(2, filters.size)
        assertEquals(2, onHint.size)

        val set = onHint.single { it.kinds == listOf(MuteSetEvent.KIND) }
        assertEquals(listOf(bob), set.authors)
        assertEquals(mapOf("d" to listOf("spam")), set.tags)
        assertNull(set.since, "replaceable sets carry no since")

        val deletion = onHint.single { it.kinds == listOf(DeletionRequestEvent.KIND) }
        assertEquals(listOf(bob), deletion.authors)
        assertEquals(mapOf("a" to listOf("${MuteSetEvent.KIND}:$bob:spam")), deletion.tags)
        assertNull(deletion.since)

        onHint.forEach {
            val explained = assertIs<ExplainedFilter>(it)
            assertEquals(SubPurpose.MODERATION, explained.purpose)
            assertEquals(listOf(account), explained.accountPubKeys)
        }
    }

    @Test
    fun twoSubscriptionsByOneCuratorOnOneRelayShareAFilter() {
        val filters = build(listOf(entry(bob, "spam"), entry(bob, "phishing")))

        val set = filters.setFilters().single()
        assertEquals(listOf(bob), set.filter.authors)
        assertEquals(mapOf("d" to listOf("phishing", "spam")), set.filter.tags)

        val deletion = filters.deletionFilters().single()
        assertEquals(mapOf("a" to listOf("${MuteSetEvent.KIND}:$bob:phishing", "${MuteSetEvent.KIND}:$bob:spam")), deletion.filter.tags)
    }

    @Test
    fun twoCuratorsOnOneRelayGetASetFilterEachAndShareTheDeletionFilter() {
        val filters = build(listOf(entry(bob, "spam"), entry(carol, "spam")))

        assertEquals<Set<List<HexKey>?>>(setOf(listOf(bob), listOf(carol)), filters.setFilters().mapTo(mutableSetOf()) { it.filter.authors })
        val deletion = filters.deletionFilters().single()
        assertEquals(listOf(bob, carol), deletion.filter.authors)
        assertEquals(2, deletion.filter.tags!!["a"]!!.size)
    }

    @Test
    fun theCuratorsKnownOutboxIsAskedBesideTheHint() {
        val filters = build(listOf(entry(bob, "spam")), mapOf(bob to listOf(bobOutbox)))

        assertEquals(setOf(hint, bobOutbox), filters.mapTo(mutableSetOf()) { it.relay })
        assertEquals(2, filters.on(bobOutbox).size)
    }

    @Test
    fun anEntryWithNoHintIsAskedOnlyOnTheOutbox() {
        val filters = build(listOf(entry(bob, "spam", relayHint = null)), mapOf(bob to listOf(bobOutbox)))

        assertEquals(setOf(bobOutbox), filters.mapTo(mutableSetOf()) { it.relay })
    }

    @Test
    fun anEntryWithNoHintAndNoKnownOutboxAsksNowhere() {
        assertEquals(emptyList(), build(listOf(entry(bob, "spam", relayHint = null))))

        val withAnother = build(listOf(entry(bob, "spam", relayHint = null), entry(carol, "other", otherHint)))
        assertEquals(setOf(otherHint), withAnother.mapTo(mutableSetOf()) { it.relay })
        assertTrue(withAnother.none { bob in it.filter.authors.orEmpty() })
    }

    @Test
    fun unsubscribingRemovesItsFilters() {
        val both = build(listOf(entry(bob, "spam"), entry(carol, "other", otherHint)))
        assertEquals(setOf(hint, otherHint), both.mapTo(mutableSetOf()) { it.relay })

        val after = build(listOf(entry(carol, "other", otherHint)))

        assertEquals(setOf(otherHint), after.mapTo(mutableSetOf()) { it.relay })
        assertTrue(after.none { bob in it.filter.authors.orEmpty() })
    }

    @Test
    fun noSubscriptionsBuildNoFilters() {
        assertEquals(emptyList(), build(emptyList()))
    }
}
