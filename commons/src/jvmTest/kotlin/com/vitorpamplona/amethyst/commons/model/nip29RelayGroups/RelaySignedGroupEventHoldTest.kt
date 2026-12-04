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

import com.vitorpamplona.amethyst.commons.model.buzz.BuzzRelayDialect
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.model.cache.LocalCacheHost
import com.vitorpamplona.quartz.buzz.pmPinnedMessages.ChannelPinsEvent
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip29RelayGroups.GroupId
import com.vitorpamplona.quartz.utils.EventFactory
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** A cache host that knows [relay]'s NIP-11 `self` key once [self] is set. */
class RelaySelfKnownHost(
    private val relay: NormalizedRelayUrl,
    var self: HexKey?,
) : LocalCacheHost by LocalCacheHost {
    override fun relaySelfPubKey(relay: NormalizedRelayUrl): HexKey? = if (relay == this.relay) self else null
}

/**
 * A relay-signed NIP-29/Buzz group event is only folded into its channel once the serving relay's
 * NIP-11 `self` key is known and matches: before then a user's forgery looks the same.
 */
class RelaySignedGroupEventHoldTest {
    private val relaySelf = "aa".repeat(32)
    private val attacker = "ee".repeat(32)
    private val gid = "0b5f3c2e-1d4a-4b6c-8e9f-0a1b2c3d4e5f"
    private val relay = RelayUrlNormalizer.normalize("ws://127.0.0.1:7501")
    private val msg1 = "11".repeat(32)
    private val msg2 = "33".repeat(32)

    @BeforeTest
    fun setUp() = BuzzRelayDialect.clearForTesting()

    @AfterTest
    fun tearDown() = BuzzRelayDialect.clearForTesting()

    private fun pins(
        createdAt: Long,
        signer: String,
        vararg ids: String,
    ): ChannelPinsEvent {
        val tags = (listOf(arrayOf("d", gid), arrayOf("h", gid)) + ids.map { arrayOf("e", it) }).toTypedArray()
        val id = (createdAt.toString(16) + signer.take(8)).padStart(64, '0')
        return EventFactory.create(id, signer, createdAt, ChannelPinsEvent.KIND, tags, "", "22".repeat(64)) as ChannelPinsEvent
    }

    private fun EventCache.pinsOf() = getRelayGroupChannelIfExists(GroupId(gid, relay))?.pinnedEventIds

    @Test
    fun aForgeryIsNotAppliedWhileTheRelayKeyIsUnknown() {
        val cache = EventCache()
        cache.appHost = RelaySelfKnownHost(relay, self = null)

        cache.justConsume(pins(100, attacker, msg1), relay, true)

        assertNull(cache.pinsOf()?.takeIf { it.isNotEmpty() }, "an unverifiable list must not reach the channel")
    }

    @Test
    fun heldEventsAreAppliedOnlyIfTheRelaySignedThemOnceTheKeyIsKnown() {
        val cache = EventCache()
        val host = RelaySelfKnownHost(relay, self = null)
        cache.appHost = host

        cache.justConsume(pins(100, attacker, msg1), relay, true)
        cache.justConsume(pins(101, relaySelf, msg2), relay, true)
        assertNull(cache.pinsOf()?.takeIf { it.isNotEmpty() })

        host.self = relaySelf
        cache.releaseRelaySignedGroupEvents(relay)

        assertEquals(listOf(msg2), cache.pinsOf(), "the relay's own list applies, the forgery never does")
        assertEquals(0, cache.relaySelfKeyHold.heldCount(relay))
    }
}
