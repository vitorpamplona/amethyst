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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What `amy subscribe` asks a relay that dropped and came back, and which of its answers `--new` prints. */
class StreamResumeTest {
    private val relay = RelayUrlNormalizer.normalize("wss://one.example.com")
    private val other = RelayUrlNormalizer.normalize("wss://two.example.com")
    private val startedAt = TimeUtils.now() - 1000
    private val resume = StreamResume(startedAt)

    private fun event(
        id: Char,
        createdAt: Long,
    ) = Event(id.toString().repeat(64), "a".repeat(64), createdAt, 1, emptyArray(), "", "b".repeat(128))

    @Test
    fun aReconnectAsksForEverythingSinceTheNewestEventOnEveryTry() {
        val given = listOf(resume.onlyNewest(Filter(kinds = listOf(1))))
        assertEquals(1, given.single().limit)
        assertNull(resume.filtersFor(relay, given), "the first REQ goes as given")

        resume.onEvent(relay, event('1', startedAt - 500), false)
        resume.onEose(relay, given)
        val first = resume.filtersFor(relay, given)!!
        assertEquals(startedAt - 500, first.single().since)
        assertNull(first.single().limit)

        resume.onEvent(relay, event('2', startedAt + 10), false)
        resume.onEose(relay, first)
        val second = resume.filtersFor(relay, given)!!
        assertEquals(startedAt + 10, second.single().since)
        assertNull(second.single().limit)
        assertNull(resume.filtersFor(other, given), "another relay has its own state")
    }

    @Test
    fun aRelayThatHadNothingIsAskedFromTheStart() {
        val given = listOf(resume.onlyNewest(Filter(kinds = listOf(1))))
        resume.onEose(relay, given)
        assertEquals(startedAt, resume.filtersFor(relay, given)!!.single().since)
    }

    @Test
    fun onlyWhatTheRelayHadAtTheStartIsOld() {
        val old = event('1', startedAt - 5)
        assertFalse(resume.isNew(relay, old, false))
        resume.onEose(relay, listOf(Filter(kinds = listOf(1))))

        assertFalse(resume.isNew(relay, old, false), "sent again after the reconnect")
        assertTrue(resume.isNew(relay, event('2', startedAt + 5), false), "stored during the outage")
        assertTrue(resume.isNew(relay, event('3', startedAt + 6), true))
        assertTrue(resume.isNew(other, old, true), "live on another relay")
    }

    @Test
    fun backdatedGiftWrapsAreLookedForTwoDaysBack() {
        val given = listOf(resume.onlyNewest(Filter(kinds = listOf(GiftWrapEvent.KIND))))
        assertNull(given.single().limit, "the ones already there have to be known")
        assertEquals(startedAt - TimeUtils.twoDays(), given.single().since)

        resume.onEvent(relay, event('1', startedAt + 100), true)
        resume.onEose(relay, given)
        assertEquals(startedAt + 100 - TimeUtils.twoDays(), resume.filtersFor(relay, given)!!.single().since)
    }
}
