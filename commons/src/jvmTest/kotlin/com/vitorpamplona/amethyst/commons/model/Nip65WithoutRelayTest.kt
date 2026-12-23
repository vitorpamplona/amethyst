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
package com.vitorpamplona.amethyst.commons.model

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayInfo
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class Nip65WithoutRelayTest {
    private val mine = "wss://203.0.113.7/".normalizeRelayUrl()
    private val other = "wss://relay.example.com/".normalizeRelayUrl()

    @Test
    fun bothKeepsTheOtherDirection() {
        val all = listOf(AdvertisedRelayInfo(other, AdvertisedRelayType.BOTH), AdvertisedRelayInfo(mine, AdvertisedRelayType.BOTH))
        assertEquals(
            listOf(other to AdvertisedRelayType.BOTH, mine to AdvertisedRelayType.READ),
            nip65WithoutRelay(all, mine, AdvertisedRelayType.WRITE)?.pairs(),
        )
    }

    @Test
    fun theLastDirectionDropsTheTagAndItsDuplicates() {
        val all = listOf(AdvertisedRelayInfo(mine, AdvertisedRelayType.WRITE), AdvertisedRelayInfo(other, AdvertisedRelayType.READ), AdvertisedRelayInfo(mine, AdvertisedRelayType.WRITE))
        assertEquals(listOf(other to AdvertisedRelayType.READ), nip65WithoutRelay(all, mine, AdvertisedRelayType.WRITE)?.pairs())
    }

    @Test
    fun aRelayNotAdvertisedThatWayChangesNothing() {
        val all = listOf(AdvertisedRelayInfo(mine, AdvertisedRelayType.READ))
        assertNull(nip65WithoutRelay(all, mine, AdvertisedRelayType.WRITE))
        assertNull(nip65WithoutRelay(emptyList(), mine, AdvertisedRelayType.READ))
    }

    @Test
    fun removingBothDirectionsOneAtATimeEmptiesIt() {
        val all = listOf(AdvertisedRelayInfo(mine, AdvertisedRelayType.BOTH))
        val afterWrite = nip65WithoutRelay(all, mine, AdvertisedRelayType.WRITE)!!
        assertEquals(listOf(mine to AdvertisedRelayType.READ), afterWrite.pairs())
        assertEquals(emptyList(), nip65WithoutRelay(afterWrite, mine, AdvertisedRelayType.READ)?.pairs())
    }

    private fun List<AdvertisedRelayInfo>.pairs() = map { it.relayUrl to it.type }
}
