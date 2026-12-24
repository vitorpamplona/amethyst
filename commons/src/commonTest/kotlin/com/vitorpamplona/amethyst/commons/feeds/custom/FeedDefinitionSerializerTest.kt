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
package com.vitorpamplona.amethyst.commons.feeds.custom

import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FeedDefinitionSerializerTest {
    @Test
    fun everySourceRoundTrips() {
        fun feed(
            id: String,
            emoji: String,
            source: FeedSource,
            pinned: Boolean = false,
            pinOrder: Int = Int.MAX_VALUE,
            refreshMode: RefreshMode = RefreshMode.LIVE_STREAM,
        ) = FeedDefinition(id = id, name = "Feed $id", emoji = emoji, pinned = pinned, pinOrder = pinOrder, source = source, refreshMode = refreshMode, createdAt = 1000L)

        val feeds =
            listOf(
                feed(
                    "filter",
                    "\u20BF",
                    FeedSource.Filter(
                        hashtags = persistentListOf("bitcoin", "btc"),
                        authors = persistentListOf("abc123"),
                        relays = persistentListOf("wss://relay.damus.io"),
                        excludeAuthors = persistentListOf("spammer"),
                        excludeKeywords = persistentListOf("scam"),
                        kinds = persistentListOf(1, 6),
                    ),
                    pinned = true,
                    pinOrder = 0,
                ),
                feed("global", "\uD83C\uDF10", FeedSource.Global, pinned = true, pinOrder = 1),
                feed("following", "\uD83C\uDFE0", FeedSource.Following),
                feed("dvm", "\uD83D\uDD25", FeedSource.DVM(kind = 31990, pubkey = "dvmpub123", dTag = "trending"), pinned = true, pinOrder = 2, refreshMode = RefreshMode.POLL_5MIN),
                feed("people", "\uD83D\uDC65", FeedSource.PeopleList(kind = 30000, pubkey = "mypub", dTag = "devs")),
                feed("interest", "\uD83D\uDEE0", FeedSource.InterestSet(kind = 30015, pubkey = "mypub", dTag = "nostrdev")),
                feed("relay", "\uD83D\uDCE1", FeedSource.SingleRelay(url = "wss://relay.damus.io")),
            )

        assertEquals(feeds, FeedDefinitionSerializer.deserializeList(FeedDefinitionSerializer.serializeList(feeds)))
    }

    @Test
    fun emptyJsonReturnsEmptyList() {
        assertEquals(emptyList(), FeedDefinitionSerializer.deserializeList(""))
        assertEquals(emptyList(), FeedDefinitionSerializer.deserializeList("  "))
    }

    @Test
    fun serializesToExpectedWireFormat() {
        // Pins the byte-exact JSON output so any future change to the
        // serializer (field order, null handling, number formatting) is
        // caught here. Users have feeds saved on disk in this exact format
        // and may share JSON between app versions; downstream consumers
        // depend on the field order being stable.
        val feed =
            FeedDefinition(
                id = "test-1",
                name = "Bitcoin",
                emoji = "₿",
                pinned = true,
                pinOrder = 0,
                source =
                    FeedSource.Filter(
                        hashtags = persistentListOf("bitcoin", "btc"),
                        authors = persistentListOf("abc123"),
                        relays = persistentListOf("wss://relay.damus.io"),
                        excludeAuthors = persistentListOf("spammer"),
                        excludeKeywords = persistentListOf("scam"),
                        kinds = persistentListOf(1, 6),
                    ),
                refreshMode = RefreshMode.LIVE_STREAM,
                createdAt = 1000L,
            )

        val expected =
            """[{"id":"test-1","name":"Bitcoin","emoji":"₿","pinned":true,""" +
                """"pinOrder":0,"refreshMode":"LIVE_STREAM","createdAt":1000,""" +
                """"source":{"type":"filter","hashtags":["bitcoin","btc"],""" +
                """"authors":["abc123"],"relays":["wss://relay.damus.io"],""" +
                """"excludeAuthors":["spammer"],"excludeKeywords":["scam"],""" +
                """"kinds":[1,6]}}]"""

        assertEquals(expected, FeedDefinitionSerializer.serializeList(listOf(feed)))
    }

    @Test
    fun parsesLegacyJacksonOutput() {
        // Wire format previously emitted by ObjectMapper. Users have feed
        // definitions stored on disk in exactly this shape — the new
        // kotlinx.serialization-backed parser must keep accepting it.
        val legacy =
            """[{"id":"x","name":"Bitcoin","emoji":"₿","pinned":true,"pinOrder":0,""" +
                """"refreshMode":"LIVE_STREAM","createdAt":1000,""" +
                """"source":{"type":"filter","hashtags":["bitcoin","btc"],"authors":["abc"],""" +
                """"relays":[],"excludeAuthors":[],"excludeKeywords":[],"kinds":[1,6]}}]"""

        val feeds = FeedDefinitionSerializer.deserializeList(legacy)
        assertEquals(1, feeds.size)
        val feed = feeds[0]
        assertEquals("x", feed.id)
        assertEquals("Bitcoin", feed.name)
        assertEquals("₿", feed.emoji)
        assertTrue(feed.pinned)
        assertEquals(0, feed.pinOrder)
        assertEquals(RefreshMode.LIVE_STREAM, feed.refreshMode)
        assertEquals(1000L, feed.createdAt)
        val source = feed.source as FeedSource.Filter
        assertEquals(persistentListOf("bitcoin", "btc"), source.hashtags)
        assertEquals(persistentListOf("abc"), source.authors)
        assertEquals(persistentListOf(1, 6), source.kinds)
    }
}
