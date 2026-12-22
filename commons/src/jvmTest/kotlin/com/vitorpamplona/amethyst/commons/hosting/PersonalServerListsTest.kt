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
package com.vitorpamplona.amethyst.commons.hosting

import com.vitorpamplona.amethyst.commons.model.MyRelayList
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import kotlin.test.Test
import kotlin.test.assertEquals

class PersonalServerListsTest {
    private val addresses = PersonalServerAddresses("203.0.113.7")

    private fun state(
        lists: Map<MyRelayList, List<NormalizedRelayUrl>>,
        blossom: List<String> = emptyList(),
    ) = PersonalServerListState.of(addresses, { lists[it] ?: emptyList() }, blossom)

    @Test
    fun eachListLooksForItsOwnAddress() {
        val other = "wss://relay.example.com/".normalizeRelayUrl()
        val s =
            state(
                mapOf(
                    MyRelayList.OUTBOX to listOf(other, addresses.inbox),
                    // the inbox address in the DM list doesn't count: DMs go to /dm
                    MyRelayList.DM_INBOX to listOf(addresses.inbox),
                    MyRelayList.PRIVATE_HOME to listOf(addresses.private),
                ),
            )
        assertEquals(setOf(PersonalServerList.HOME, PersonalServerList.PRIVATE), s.present)
        assertEquals(setOf(PersonalServerList.INBOX, PersonalServerList.DM, PersonalServerList.BLOSSOM), s.missing)
    }

    @Test
    fun blossomMatchesWithOrWithoutTheSlash() {
        assertEquals(setOf(PersonalServerList.BLOSSOM), state(emptyMap(), listOf("https://203.0.113.7")).present)
        assertEquals(setOf(PersonalServerList.BLOSSOM), state(emptyMap(), listOf("HTTPS://203.0.113.7/")).present)
        assertEquals(emptySet(), state(emptyMap(), listOf("https://203.0.113.70/")).present)
    }

    @Test
    fun allPresentLeavesNothingMissing() {
        val s =
            state(
                mapOf(
                    MyRelayList.OUTBOX to listOf(addresses.inbox),
                    MyRelayList.INBOX to listOf(addresses.inbox),
                    MyRelayList.DM_INBOX to listOf(addresses.dm),
                    MyRelayList.PRIVATE_HOME to listOf(addresses.private),
                ),
                listOf(addresses.blossom),
            )
        assertEquals(emptySet(), s.missing)
    }
}
