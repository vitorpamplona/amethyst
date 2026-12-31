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
package com.vitorpamplona.amethyst.commons.products.dal

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.LiveHiddenUsers
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.TopFilter
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.global.GlobalTopNavFilter
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals

/** What the products feed lists, from the cache and as events arrive. */
class ProductsFeedFilterTest {
    private val seller = NostrSignerSync(KeyPair())

    private val account =
        mockk<Account>().also {
            every { it.settings.defaultProductsFollowList } returns MutableStateFlow(TopFilter.Global)
            every { it.liveProductsFollowLists } returns MutableStateFlow(GlobalTopNavFilter(MutableStateFlow(emptySet()), MutableStateFlow(emptySet()), MutableStateFlow(emptySet())))
            every { it.hiddenUsers.flow } returns MutableStateFlow(LiveHiddenUsers.EMPTY)
            every { it.trustRankOf(any()) } returns null
        }

    private val filter = ProductsFeedFilter(account)

    private fun list(
        d: String,
        createdAt: Long,
        vararg tags: Array<String>,
    ): Note {
        val event =
            seller.sign<Event>(
                EventTemplate(createdAt, ClassifiedsEvent.KIND, arrayOf(arrayOf("d", d), arrayOf("title", d), arrayOf("price", "10", "USD"), *tags), ""),
            )
        LocalCache.justConsume(event, null, false)
        return LocalCache.getOrCreateAddressableNote((event as ClassifiedsEvent).address())
    }

    private fun mine(feed: List<Note>) = feed.filter { it.author?.pubkeyHex == seller.pubKey }.map { it.event?.dTag() }

    private fun Event.dTag() = tags.first { it[0] == "d" }[1]

    @Test
    fun aListingWithoutAPictureAndASoldOneAreLoadedAndAHiddenOneIsNot() {
        val held = listOf(list("mug", 1_700_000_001L), list("lamp", 1_700_000_002L, arrayOf("status", "sold")), list("vase", 1_700_000_003L, arrayOf("visibility", "hidden")))
        assertEquals(3, held.size)
        assertEquals(listOf("lamp", "mug"), mine(filter.feed()))
    }

    @Test
    fun olderListingsThatFitTheFilterStayBeyondTheCap() {
        val shown = (1..filter.limit()).map { list("new-$it", 1_750_000_000L + it) }.reversed()
        val rare = list("rare", 1_600_000_002L)
        val shirt = list("shirt", 1_600_000_000L)
        val blue = list("rare-blue", 1_600_000_001L, arrayOf("type", "variation", "physical"), arrayOf("a", "30402:${seller.pubKey}:shirt"))
        val other = list("other", 1_600_000_003L)
        val page = setOf(rare, shirt, blue, other)

        assertEquals(shown, filter.updateListWith(shown, page))
        filter.isWanted = { it.dTag().startsWith("rare") }
        // With the product a variation belongs to, which is held by nothing else.
        assertEquals(shown + listOf(rare, blue, shirt), filter.updateListWith(shown, page))
        assertEquals(shown + listOf(rare, blue, shirt), filter.loadTop().filter { it.author?.pubkeyHex == seller.pubKey })
    }

    @Test
    fun aListingHiddenWhileOnScreenLeaves() {
        val chair = list("chair", 1_700_000_001L)
        val table = list("table", 1_700_000_002L)
        val shown = filter.updateListWith(emptyList(), setOf(chair, table))
        assertEquals(listOf("table", "chair"), mine(shown))

        list("table", 1_700_000_003L, arrayOf("visibility", "hidden"))
        assertEquals(listOf("chair"), mine(filter.updateListWith(shown, setOf(table))))
    }
}
