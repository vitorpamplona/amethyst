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
package com.vitorpamplona.amethyst.commons.relays

import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.UserContext
import com.vitorpamplona.amethyst.commons.relayClient.user.pickRelaysToLoadUsers
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.hints.HintIndexer
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.isDialableFromOthers
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip17Dm.settings.DmRelayListEvent
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Someone else's relay list or a pile of relay hints decides which sockets this app opens, so
 * each is capped: one kind 10002 must not make the client dial hundreds of relays.
 */
class OthersRelayFanOutCapTest {
    private val stranger = NostrSignerSync(KeyPair())
    private val context = UserContext { addr -> AddressableNote(addr) }
    private val many = (1..50).map { RelayUrlNormalizer.normalizeOrNull("wss://relay$it.example.com")!! }

    private fun strangerWithLists(): User {
        val user = User(stranger.pubKey, context)
        val nip65: AdvertisedRelayListEvent = stranger.sign(1_000, AdvertisedRelayListEvent.KIND, many.map { arrayOf("r", it.url) }.toTypedArray(), "")
        val dm: DmRelayListEvent = stranger.sign(1_000, DmRelayListEvent.KIND, many.map { arrayOf("relay", it.url) }.toTypedArray(), "")
        user.nip65RelayListNote.loadEvent(nip65, user, emptyList())
        user.dmRelayListNote.loadEvent(dm, user, emptyList())
        return user
    }

    @Test
    fun anotherUsersRelayListsAreCapped() {
        val user = strangerWithLists()
        assertEquals(many.take(MAX_RELAYS_PER_OTHER_USER), user.outboxRelays())
        assertEquals(many.take(MAX_RELAYS_PER_OTHER_USER), user.inboxRelays())
        assertEquals(many.take(MAX_RELAYS_PER_OTHER_USER), user.dmInboxRelays())
        assertTrue(MAX_RELAYS_PER_OTHER_USER in 5..10)
    }

    @Test
    fun loadingAUserDialsAtMostTheCapOfTheirOutbox() {
        val user = strangerWithLists()
        val dialed = load(user, HintIndexer { it.isDialableFromOthers() }).keys
        assertEquals(MAX_RELAYS_PER_OTHER_USER, dialed.size, "dialed $dialed")
    }

    @Test
    fun hintsPerLookupAreCapped() {
        val hints = HintIndexer { it.isDialableFromOthers() }
        many.forEach { hints.addKey(stranger.pubKey, it) }
        assertEquals(MAX_HINT_RELAYS_PER_LOOKUP, hints.cappedHintsForKey(stranger.pubKey).size)

        val dialed = load(User(stranger.pubKey, context), hints).keys
        assertTrue(dialed.size <= MAX_HINT_RELAYS_PER_LOOKUP, "dialed ${dialed.size}: $dialed")
    }

    private fun load(
        user: User,
        hints: HintIndexer,
    ) = pickRelaysToLoadUsers(
        users = setOf(user),
        relayHints = hints,
        indexRelays = emptySet(),
        homeRelays = emptySet(),
        searchRelays = emptySet(),
        connected = emptySet(),
        commonRelays = emptySet(),
        cannotConnectRelays = emptySet(),
        hasTried = EOSEAccountFast(),
    )
}
