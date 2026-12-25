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
import com.vitorpamplona.quartz.buzz.forum.ForumCommentEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip43RelayMembers.addMember.RelayAddMemberEvent
import com.vitorpamplona.quartz.nip43RelayMembers.removeMember.RelayRemoveMemberEvent
import com.vitorpamplona.quartz.utils.EventFactory
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Which events mark a relay as Buzz. The mark switches the group composer to Buzz's shape, which
 * writes mentions as plain `@Name` text, so a vanilla relay marked by mistake loses every mention.
 */
class BuzzDialectDetectionTest {
    private val relaySelf = "aa".repeat(32)
    private val member = "bb".repeat(32)
    private val relay = RelayUrlNormalizer.normalize("wss://orionis.social")

    @BeforeTest
    fun setUp() = BuzzRelayDialect.clearForTesting()

    @AfterTest
    fun tearDown() = BuzzRelayDialect.clearForTesting()

    private fun event(
        id: String,
        kind: Int,
        tags: Array<Array<String>>,
    ): Event = EventFactory.create(id, relaySelf, 100, kind, tags, "", "22".repeat(64))

    @Test
    fun nip43MemberDeltasDoNotMarkTheRelayAsBuzz() {
        val cache = EventCache()
        val added = event("01".repeat(32), RelayAddMemberEvent.KIND, arrayOf(arrayOf("-"), arrayOf("p", member)))
        val removed = event("02".repeat(32), RelayRemoveMemberEvent.KIND, arrayOf(arrayOf("-"), arrayOf("p", member)))

        assertTrue(added is RelayAddMemberEvent)
        assertTrue(removed is RelayRemoveMemberEvent)
        assertTrue(cache.justConsume(added, relay, true))
        assertTrue(cache.justConsume(removed, relay, true))

        assertFalse(BuzzRelayDialect.isBuzz(relay), "kinds 8000/8001 are plain NIP-43, served by non-Buzz relays")
    }

    @Test
    fun aBuzzOnlyKindStillMarksTheRelay() {
        val cache = EventCache()
        val comment = event("03".repeat(32), ForumCommentEvent.KIND, arrayOf(arrayOf("h", "group"), arrayOf("e", "04".repeat(32))))

        assertTrue(comment is ForumCommentEvent)
        cache.justConsume(comment, relay, true)

        assertTrue(BuzzRelayDialect.isBuzz(relay))
    }
}
