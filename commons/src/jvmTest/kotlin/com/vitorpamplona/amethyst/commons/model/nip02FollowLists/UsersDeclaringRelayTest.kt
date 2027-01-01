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
package com.vitorpamplona.amethyst.commons.model.nip02FollowLists

import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip17Dm.settings.DmRelayListEvent
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import kotlin.test.Test
import kotlin.test.assertEquals

class UsersDeclaringRelayTest {
    private val cache = EventCache()
    private val relay = NormalizedRelayUrl("wss://relay.example.com/")
    private val other = NormalizedRelayUrl("wss://other.example.com/")
    private val lan = NormalizedRelayUrl("ws://192.168.1.10/")

    private fun user(
        i: Int,
        nip65: List<Array<String>> = emptyList(),
        dm: List<NormalizedRelayUrl> = emptyList(),
    ): User {
        val pubkey = i.toString().repeat(64)
        val user = cache.getOrCreateUser(pubkey)
        if (nip65.isNotEmpty()) {
            val event = AdvertisedRelayListEvent("a$i".repeat(32), pubkey, 1_000, nip65.toTypedArray(), "", "f".repeat(128))
            user.nip65RelayListNote.loadEvent(event, user, emptyList())
        }
        if (dm.isNotEmpty()) {
            val event = DmRelayListEvent("b$i".repeat(32), pubkey, 1_000, dm.map { arrayOf("relay", it.url) }.toTypedArray(), "", "f".repeat(128))
            user.dmRelayListNote.loadEvent(event, user, emptyList())
        }
        return user
    }

    @Test
    fun findsReadWriteAndDmRelaysOncePerUser() {
        val dmOnly = user(1, dm = listOf(other, relay))
        val writes = user(2, nip65 = listOf(arrayOf("r", relay.url, "write")))
        val reads = user(3, nip65 = listOf(arrayOf("r", other.url), arrayOf("r", relay.url, "read")))
        val both = user(4, nip65 = listOf(arrayOf("r", relay.url)), dm = listOf(relay))
        val elsewhere = user(5, nip65 = listOf(arrayOf("r", other.url)), dm = listOf(other))
        val unknown = user(6)

        assertEquals(listOf(writes, reads, both, dmOnly), listOf(dmOnly, writes, reads, both, elsewhere, unknown).declaringRelay(relay))
    }

    @Test
    fun aLocalRelayIsNobodys() {
        val user = user(7, nip65 = listOf(arrayOf("r", lan.url)), dm = listOf(lan))
        assertEquals(emptyList(), listOf(user).declaringRelay(lan))
    }
}
