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
package com.vitorpamplona.amethyst.commons.relayClient.search

import com.vitorpamplona.amethyst.commons.model.buzz.BuzzRelayDialect
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMetadataEvent
import com.vitorpamplona.quartz.nipC7Chats.ChatEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The search box's tokens have to survive the trip to the REQ.
 *
 * They did not before: the whole box, chips and all, went into the NIP-50 `search` string, so
 * `from:npub1… bitcoin` asked relays for the literal text of its own tokens. These pin the
 * conversion so that cannot come back.
 */
class SearchPostsByTextTest {
    private companion object {
        const val NPUB = "npub180cvv07tjdrrgpa0j7j7tmnyl2yr6yr7l8j4s3evf6u64th6gkwsyjh6w6"
    }

    private val relay = RelayUrlNormalizer.normalizeOrNull("wss://relay.example.com")!!

    private fun filtersFor(text: String) = searchPostsByText(text, relay).map { it.filter }

    @Test
    fun plainTextStillTravelsAsTheSearchString() {
        val filters = filtersFor("bitcoin lightning")
        assertTrue(filters.isNotEmpty())
        assertTrue(filters.all { it.search == "bitcoin lightning" })
        assertTrue(filters.all { it.authors == null })
    }

    @Test
    fun aFromTokenBecomesAnAuthorsFieldAndLeavesTheSearchString() {
        val filters = filtersFor("from:$NPUB bitcoin")
        assertTrue(filters.isNotEmpty())
        // The npub is asked as `authors`, never as text — the whole point.
        assertTrue(filters.all { it.authors?.size == 1 })
        assertTrue(filters.all { it.search == "bitcoin" })
        assertTrue(filters.none { it.search?.contains("npub1") == true })
    }

    @Test
    fun aDateTokenBecomesAWindowOnEveryFilter() {
        val filters = filtersFor("since:2026-01-01 until:2026-12-31 zaps")
        assertTrue(filters.isNotEmpty())
        assertTrue(filters.all { it.since != null && it.until != null })
        assertTrue(filters.all { it.search == "zaps" })
    }

    @Test
    fun aHashtagBecomesATagFilterRatherThanASearchTerm() {
        val filters = filtersFor("#bitcoin")
        assertTrue(filters.any { it.tags?.get("t")?.contains("bitcoin") == true })
        // Nothing is left for NIP-50 once the tag is lifted out.
        assertTrue(filters.all { it.search == null })
    }

    @Test
    fun aQueryThatNamesNothingAsksNothing() {
        assertEquals(emptyList(), searchPostsByText("", relay))
        assertEquals(emptyList(), searchPostsByText("   ", relay))
    }

    @Test
    fun everyFilterCarriesTheSearchPurposeAndAKindWindow() {
        filtersFor("bitcoin").forEach {
            assertTrue(it.kinds?.isNotEmpty() == true, "a search filter must name its kinds")
            assertNull(it.ids)
        }
    }

    @Test
    fun aKindTokenNarrowsTheWindowInsteadOfBeingIgnored() {
        // The box drew a `kind:` chip while the REQ still asked for all three fallback groups —
        // the field promising a narrowing that never reached the relay.
        val filters = filtersFor("kind:article bitcoin")
        assertTrue(filters.isNotEmpty())
        assertTrue(filters.all { it.kinds == listOf(30023) }, "kinds were ${filters.map { it.kinds }}")
        assertTrue(filters.all { it.search == "bitcoin" })
    }

    @Test
    fun aQueryNamingNoKindStillAsksTheWholeRenderableSet() {
        val named = filtersFor("kind:article bitcoin")
        val unnamed = filtersFor("bitcoin")
        assertTrue(unnamed.size > named.size, "the fallback fan-out must survive")
        assertTrue(unnamed.any { (it.kinds?.size ?: 0) > 1 })
    }

    @Test
    fun aKindOnlyQueryStillAsksNothing() {
        // A bare kind window is not a search: it would be an unbounded REQ for every recent
        // event of that kind, which the builder refuses for exactly that reason.
        assertTrue(filtersFor("kind:article").isEmpty())
    }

    @Test
    fun aGroupScopedSearchAlsoAsksTheGroupsHostRelay() {
        // A channel's messages live on its host relay; the account's search relays have never seen them.
        val host = RelayUrlNormalizer.normalizeOrNull("ws://buzz.example.test:7890")!!
        val hosts = mapOf("0b6f3c1e-4a2d-4c8e-9f10-2a3b4c5d6e7f" to listOf(host))
        val relays = searchRelaysFor("group:0b6f3c1e-4a2d-4c8e-9f10-2a3b4c5d6e7f private channel", setOf(relay)) { hosts[it].orEmpty() }
        assertEquals(setOf(relay, host), relays)

        // An unscoped search stays on the search relays.
        assertEquals(setOf(relay), searchRelaysFor("private channel", setOf(relay)) { hosts[it].orEmpty() })

        // And the host relay gets the `#h`-scoped NIP-50 filter.
        val onHost = searchPostsByText("group:0b6f3c1e-4a2d-4c8e-9f10-2a3b4c5d6e7f private channel", host).map { it.filter }
        assertTrue(onHost.any { it.tags?.get("h") == listOf("0b6f3c1e-4a2d-4c8e-9f10-2a3b4c5d6e7f") && it.search == "private channel" })
    }

    @Test
    fun aGroupSearchFitsInOneBuzzReqAndStaysChannelScoped() {
        // block/buzz refuses a REQ of more than 10 filters outright (protocol.rs MAX_FILTERS_PER_REQ),
        // before it even logs it, and a filter with no channel tag makes the whole subscription global,
        // which never sees channel-scoped events. So on Buzz the in-channel search must be at most 10
        // filters, every one of them `#h`-scoped.
        val host = RelayUrlNormalizer.normalizeOrNull("ws://buzz.example.test:7890")!!
        BuzzRelayDialect.clearForTesting()
        BuzzRelayDialect.mark(host)
        try {
            val filters = searchPostsByText("group:0b6f3c1e-4a2d-4c8e-9f10-2a3b4c5d6e7f needle", host).map { it.filter }
            assertTrue(filters.size <= 10, "${filters.size} filters")
            assertTrue(filters.all { it.tags?.get("h") == listOf("0b6f3c1e-4a2d-4c8e-9f10-2a3b4c5d6e7f") })
            assertTrue(filters.any { ChatEvent.KIND in it.kinds.orEmpty() && it.search == "needle" })
        } finally {
            BuzzRelayDialect.clearForTesting()
        }
    }

    @Test
    fun aGroupSearchWithAHashtagStaysChannelScopedOnBuzz() {
        // The hashtag (t/l) and comment-scope arms carry the search but no `#h`: one of them in the
        // REQ makes the whole Buzz subscription global, so the channel's messages never come back.
        val host = RelayUrlNormalizer.normalizeOrNull("ws://buzz.example.test:7890")!!
        BuzzRelayDialect.clearForTesting()
        BuzzRelayDialect.mark(host)
        try {
            val filters = searchPostsByText("group:abc #bitcoin needle", host).map { it.filter }
            assertTrue(filters.isNotEmpty())
            assertTrue(filters.all { it.tags?.get("h") == listOf("abc") }, filters.joinToString { it.toJson() })
            val tagOnly = searchPostsByText("group:abc #bitcoin", host).map { it.filter }
            assertTrue(tagOnly.isNotEmpty())
            assertTrue(tagOnly.all { it.tags?.get("h") == listOf("abc") }, tagOnly.joinToString { it.toJson() })
        } finally {
            BuzzRelayDialect.clearForTesting()
        }
    }

    @Test
    fun aGroupSearchAsksForTheRoomsMetadataOnce() {
        // The same bare 39000 filter used to ride every kind group of the union.
        val filters = searchPostsByText("group:abc needle", relay).map { it.filter }
        assertEquals(1, filters.count { it.kinds == listOf(GroupMetadataEvent.KIND) })
    }
}
