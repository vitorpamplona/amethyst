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
package com.vitorpamplona.amethyst.commons.model.nip29RelayGroups

import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.model.cache.LocalCacheHost
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.utils.EventFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * A Buzz relay signs its notices (44100 "added you to this channel") with its NIP-11 `self` key,
 * which has no profile: the card must name the relay, not show a bare npub.
 */
class RelaySignedNoteTest {
    private val relaySelf = "aa".repeat(32)
    private val person = "bb".repeat(32)
    private val relay = RelayUrlNormalizer.normalize("ws://127.0.0.1:7502")
    private val other = RelayUrlNormalizer.normalize("ws://127.0.0.1:7503")

    private fun cache() =
        EventCache().apply {
            appHost =
                object : LocalCacheHost {
                    override val scope = CoroutineScope(Dispatchers.Unconfined)
                    override val isDebug = false
                    override val nip95Blobs = null
                    override val relayStats = null

                    override fun relaySelfPubKey(relay: NormalizedRelayUrl): HexKey? = if (relay == this@RelaySignedNoteTest.relay) relaySelf else null

                    override fun relayInfo(relay: NormalizedRelayUrl) = Nip11RelayInformation(self = relaySelfPubKey(relay))
                }
        }

    private fun notice(
        id: String,
        author: HexKey,
    ) = EventFactory.create<Event>(id, author, 100, 44100, arrayOf(arrayOf("p", person), arrayOf("h", "g")), "", "22".repeat(64))

    @Test
    fun aNoticeTheRelaySignedNamesTheRelay() {
        val cache = cache()
        cache.justConsume(notice("01".repeat(32), relaySelf), relay, true)
        val note = cache.getNoteIfExists("01".repeat(32))!!
        assertEquals(relay, cache.relayThatSigned(note))
    }

    @Test
    fun aPersonsNoteIsNoRelays() {
        val cache = cache()
        cache.justConsume(notice("02".repeat(32), person), relay, true)
        assertNull(cache.relayThatSigned(cache.getNoteIfExists("02".repeat(32))!!))
    }

    @Test
    fun theRelayKeySeenOnAnotherRelayIsNotThatRelays() {
        val cache = cache()
        cache.justConsume(notice("03".repeat(32), relaySelf), other, true)
        assertNull(cache.relayThatSigned(cache.getNoteIfExists("03".repeat(32))!!))
    }
}
