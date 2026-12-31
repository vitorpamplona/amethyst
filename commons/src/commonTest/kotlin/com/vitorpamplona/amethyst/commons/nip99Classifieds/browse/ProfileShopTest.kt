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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.browse

import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.collection.ProductCollectionEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ProfileShopTest {
    private val seller = "aa".repeat(32)
    private val cache = EventCache()
    private var ids = 0

    private fun listing(
        d: String,
        vararg tags: Array<String>,
    ): Note {
        val id = (++ids).toString(16).padStart(64, '0')
        cache.justConsume(ClassifiedsEvent(id, seller, ids.toLong(), arrayOf(arrayOf("d", d), arrayOf("title", d), arrayOf("price", "10", "USD"), *tags), "", "22".repeat(64)), null, true)
        return cache.getOrCreateAddressableNote(Address(ClassifiedsEvent.KIND, seller, d))
    }

    private fun collection(
        d: String,
        vararg products: String,
    ): Note {
        val tags = products.map { arrayOf("a", "30402:$seller:$it") }.toTypedArray()
        cache.justConsume(ProductCollectionEvent((++ids).toString(16).padStart(64, '0'), seller, ids.toLong(), arrayOf(arrayOf("d", d), arrayOf("title", d), *tags), "", "22".repeat(64)), null, true)
        return cache.getOrCreateAddressableNote(Address(ProductCollectionEvent.KIND, seller, d))
    }

    private fun List<Note>.ds() = map { it.address()?.dTag }

    @Test
    fun forSaleCollectionsAndSoldApart() {
        val notes =
            listOf(
                listing("mug"),
                listing("lamp", arrayOf("status", "sold")),
                listing("draft", arrayOf("visibility", "hidden")),
                listing("shirt", arrayOf("type", "variable", "physical")),
                listing("shirt-l", arrayOf("type", "variation", "physical"), arrayOf("a", "30402:$seller:shirt")),
                collection("summer", "mug"),
                collection("empty"),
            )
        val shop = ProfileShop.of(notes, cache::getAddressableNoteIfExists)
        assertEquals(listOf<String?>("shirt", "mug"), shop.forSale.ds())
        assertEquals(listOf<String?>("lamp"), shop.sold.ds())
        assertEquals(listOf<String?>("summer"), shop.collections.ds())
        assertTrue(ProfileShop.of(emptyList(), cache::getAddressableNoteIfExists).isEmpty)
    }
}
