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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.amethyst.commons.model.topNavFeeds.TopFilter
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip51Lists.followSet.FollowSetEvent
import com.vitorpamplona.quartz.nip51Lists.muteList.MuteListEvent
import com.vitorpamplona.quartz.nip72ModCommunities.definition.CommunityDefinitionEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReadingToolServerTest {
    private val key = "460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c"
    private val muteList = Address(MuteListEvent.KIND, key, "")

    private fun parse(text: String) = ReadingToolServer.topFilterOf(text, muteList)

    @Test
    fun builtInFeedsRoundTripThroughTheirIds() {
        listOf(TopFilter.Global, TopFilter.AllFollows, TopFilter.AllUserFollows, TopFilter.DefaultFollows, TopFilter.AroundMe, TopFilter.Mine, TopFilter.AllFavoriteAlgoFeeds)
            .forEach { assertEquals(it.code, parse(ReadingToolServer.feedIdOf(it))?.code) }
        assertEquals(TopFilter.MuteList(muteList).code, parse("mute_list")?.code)
    }

    @Test
    fun hashtagsPlacesRelaysAndCustomFeedsParse() {
        assertEquals("Hashtag/bitcoin", parse("#Bitcoin")?.code)
        assertEquals("Geohash/u4pru", parse("geohash:u4pru")?.code)
        assertEquals("CustomFeed/abc", parse("custom:abc")?.code)
        val relay = parse("wss://nos.lol")
        assertIs<TopFilter.Relay>(relay)
        assertTrue(relay.url.startsWith("wss://nos.lol"))
        assertNull(parse("something else"))
        assertNull(parse("#"))
    }

    @Test
    fun anNaddrPicksTheFeedByItsKind() {
        val community = Address(CommunityDefinitionEvent.KIND, key, "nostr")
        val list = Address(FollowSetEvent.KIND, key, "friends")
        val communityId = ReadingToolServer.feedIdOf(TopFilter.Community(community))
        val listId = ReadingToolServer.feedIdOf(TopFilter.PeopleList(list))
        assertTrue(communityId.startsWith("naddr1"))
        assertEquals(TopFilter.Community(community).code, parse(communityId)?.code)
        assertEquals(TopFilter.PeopleList(list).code, parse("nostr:$listId")?.code)
    }

    @Test
    fun screenFeedIdsAreUniqueAndNeverClashWithTopBarIds() {
        val ids = ReadingToolServer.SCREEN_FEEDS.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        ids.forEach { assertNull(parse(it), "$it is also a top-bar id") }
    }

    @Test
    fun everyToolIsReadOnlyAndNamedOnce() {
        val names = ReadingToolServer.TOOLS.map { it.name }
        assertEquals(names.size, names.toSet().size)
        assertEquals(names, ReadingToolServer.SPEC.readOnly)
        assertTrue(ReadingToolServer.SPEC.alwaysAsk.isEmpty())
        val taken = (AccountToolServer.TOOLS + NavigationToolServer.TOOLS).map { it.name }.toSet()
        assertTrue(names.none { it in taken }, names.filter { it in taken }.toString())
    }

    @Test
    fun ageAndTitleRead() {
        assertEquals("5 min ago", ReadingToolServer.agoOf(1_000, now = 1_300))
        assertEquals("2 h ago", ReadingToolServer.agoOf(0, now = 7_200))
        assertEquals("3 d ago", ReadingToolServer.agoOf(0, now = 3 * 86_400))
    }
}
