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
package com.vitorpamplona.amethyst.commons.model.buzz

import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.quartz.buzz.notifications.MemberAddedNotificationEvent
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.utils.EventFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** A Buzz membership notice counts only when the relay that served it signed it (NIP-11 `self`). */
class BuzzMembershipNoticeSignerTest {
    private val me = "aa".repeat(32)
    private val relaySelf = "bb".repeat(32)
    private val attacker = "ee".repeat(32)
    private val relay = RelayUrlNormalizer.normalize("wss://buzz.example.com")
    private val cache = EventCache()

    private fun notice(
        id: String,
        signer: String,
    ) = cache.getNoteIfExists(
        EventFactory
            .create<MemberAddedNotificationEvent>(id, signer, 100, MemberAddedNotificationEvent.KIND, arrayOf(arrayOf("p", me), arrayOf("h", "channel-1")), "", "22".repeat(64))
            .also { cache.justConsume(it, relay, true) }
            .id,
    )!!

    @Test
    fun aNoticeNotSignedByTheRelayIsIgnored() {
        assertNull(notice("03".repeat(32), attacker).toMembershipNotice(setOf(relay)) { relaySelf })
    }

    @Test
    fun aNoticeIsWithheldWhileTheRelayKeyIsUnknown() {
        assertNull(notice("04".repeat(32), relaySelf).toMembershipNotice(setOf(relay)) { null })
    }

    @Test
    fun theRelaysOwnNoticeCounts() {
        val parsed = notice("05".repeat(32), relaySelf).toMembershipNotice(setOf(relay)) { relaySelf }
        assertEquals("channel-1", parsed?.channelId)
        assertEquals(relay, parsed?.relay)
    }
}
