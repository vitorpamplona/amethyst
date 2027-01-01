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
import com.vitorpamplona.amethyst.commons.relayClient.user.watchers.filterUserMetadataForKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayInfo
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * With Tor on and unable to connect, the author's relays are held back: they neither answer nor
 * fail. Their profile was then never asked of anyone else, so the feed showed a bare npub.
 */
class HeldRelaysMetadataTest {
    private val outbox = NormalizedRelayUrl("wss://outbox.test/")
    private val otherOutbox = NormalizedRelayUrl("wss://other-outbox.test/")
    private val index = NormalizedRelayUrl("wss://index.test/")
    private val mine = NormalizedRelayUrl("wss://mine.test/")
    private val mineViaTor = NormalizedRelayUrl("wss://mine-via-tor.test/")

    private val cache = EventCache()
    private val author = NostrSignerSync(KeyPair())

    private fun author(vararg relays: NormalizedRelayUrl): User {
        if (relays.isNotEmpty()) {
            val list = AdvertisedRelayListEvent.create(relays.map { AdvertisedRelayInfo(it, AdvertisedRelayType.BOTH) }, author)
            assertTrue(cache.justConsume(list, null, true))
        }
        return cache.getOrCreateUser(author.pubKey)
    }

    private fun relaysAsked(
        user: User,
        held: Set<NormalizedRelayUrl>,
        answered: Set<NormalizedRelayUrl> = emptySet(),
        failed: Set<NormalizedRelayUrl> = emptySet(),
    ) = filterUserMetadataForKey(
        authors = setOf(user),
        relayHints = cache.relayHints,
        indexRelays = setOf(index),
        cannotConnectRelays = failed,
        since = { _, relay -> if (relay in answered) 1L else null },
        ownRelays = setOf(mine, mineViaTor),
        canDial = { it !in held },
    ).mapTo(mutableSetOf()) { it.relay }

    @Test
    fun relaysThatCanBeDialedAreTheOnlyOnesAsked() {
        assertEquals(setOf(outbox), relaysAsked(author(outbox), held = emptySet()))
    }

    @Test
    fun heldRelaysSendTheQuestionToOwnRelays() {
        // The held ones stay in the plan: they are asked as soon as Tor is up.
        assertEquals(setOf(outbox, index, mine), relaysAsked(author(outbox), held = setOf(outbox, index, mineViaTor)))
    }

    @Test
    fun aRelayStillToAnswerIsWaitedFor() {
        val user = author(outbox, otherOutbox)
        val held = setOf(outbox, index, mineViaTor)

        assertEquals(setOf(outbox, otherOutbox), relaysAsked(user, held))
        assertEquals(setOf(outbox, otherOutbox, index, mine), relaysAsked(user, held, answered = setOf(otherOutbox)))
    }

    @Test
    fun indexRelaysThatCanBeDialedComeBeforeOwnRelays() {
        val user = author(outbox)
        val held = setOf(outbox, mineViaTor)

        assertEquals(setOf(outbox, index), relaysAsked(user, held))
        assertEquals(setOf(outbox, index, mine), relaysAsked(user, held, answered = setOf(index)))
    }

    @Test
    fun ownRelaysAreNotAskedWhenNothingIsHeld() {
        assertEquals(setOf(index), relaysAsked(author(outbox), held = emptySet(), failed = setOf(outbox)))
    }

    @Test
    fun anAuthorWithoutARelayListFallsBackToo() {
        assertEquals(setOf(index, mine), relaysAsked(author(), held = setOf(index, mineViaTor)))
    }

    @Test
    fun aKnownProfileStaysWithItsOwnRelays() {
        val user = author(outbox)
        assertTrue(cache.justConsume(author.sign(MetadataEvent.createNew(name = "Alice")), null, true))

        assertEquals(setOf(outbox), relaysAsked(user, held = setOf(outbox, index, mineViaTor)))
    }
}
