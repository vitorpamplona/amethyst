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
package com.vitorpamplona.amethyst.commons.nip99Classifieds

import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ListingCatalogTest {
    private val seller = "aa".repeat(32)
    private val copycat = "bb".repeat(32)
    private val cache = EventCache()
    private var ids = 0

    private fun listing(
        d: String,
        vararg tags: Array<String>,
        pubKey: String = seller,
        at: Long = 1_700_000_000L,
        title: String = d,
    ): AddressableNote {
        val event =
            ClassifiedsEvent(
                (++ids).toString(16).padStart(64, '0'),
                pubKey,
                at,
                arrayOf(arrayOf("d", d), arrayOf("title", title), arrayOf("price", "10", "USD"), *tags),
                "",
                "22".repeat(64),
            )
        cache.justConsume(event, null, true)
        val note = cache.getOrCreateAddressableNote(event.address())
        assertEquals(event.id, note.event?.id, "the cache kept another version")
        return note
    }

    private fun variation(
        d: String,
        parent: String = "shirt",
        parentSeller: String = seller,
        at: Long = 1_700_000_000L,
    ) = listing(d, arrayOf("type", "variation", "physical"), arrayOf("a", "30402:$parentSeller:$parent"), at = at)

    private fun arrange(
        vararg notes: Note,
        ranks: Map<HexKey, Int> = emptyMap(),
        parentNote: (Address) -> Note? = cache::getAddressableNoteIfExists,
    ) = arrangeCatalog(notes.toSet(), parentNote) { ranks[it] }

    private fun ds(notes: List<Note>) = notes.map { (it.event as ClassifiedsEvent).dTag() }

    @Test
    fun variationsGiveWayToTheirProduct() {
        val shirt = listing("shirt", arrayOf("type", "variable", "physical"), at = 5)
        val mug = listing("mug", at = 7)
        // The product shows even when only its variations are in the feed.
        assertEquals(listOf("mug", "shirt"), ds(arrange(mug, variation("blue"), variation("red"))))
        assertEquals(listOf("mug", "shirt"), ds(arrange(mug, shirt, variation("green"))))
    }

    @Test
    fun oneVariationStandsForAProductNotLoaded() {
        assertEquals(listOf("red"), ds(arrange(variation("blue", at = 1), variation("red", at = 3), variation("green", at = 2))))
    }

    @Test
    fun aSoldProductTakesItsVariationsWithIt() {
        listing("shirt", arrayOf("type", "variable", "physical"), arrayOf("status", "sold"))
        assertTrue(arrange(variation("blue")).isEmpty())
    }

    @Test
    fun aVariationCannotTakeAStrangersTile() {
        listing("shirt", pubKey = copycat)
        assertEquals(listOf("blue"), ds(arrange(variation("blue", parentSeller = copycat))))
    }

    @Test
    fun copiesSideBySideKeepTheMostTrustedSeller() {
        val original = listing("mug-1", title = "Ceramic mug", at = 10)
        val copy = listing("mug-2", pubKey = copycat, title = "ceramic mug ", at = 11)
        val other = listing("lamp", at = 12)
        assertEquals(listOf("lamp", "mug-1"), ds(arrange(original, copy, other, ranks = mapOf(seller to 80, copycat to 3))))
        assertEquals(listOf("lamp", "mug-1"), ds(arrange(original, copy, other, ranks = mapOf(seller to 80))))
        // Nobody ranked: nothing to choose by.
        assertEquals(listOf("lamp", "mug-2", "mug-1"), ds(arrange(original, copy, other)))
    }

    @Test
    fun oneSellersOwnRepeatsStayAndDistantCopiesGo() {
        val ranks = mapOf(seller to 80, copycat to 3)
        val mug = listing("mug-1", title = "Mug", at = 10)
        assertEquals(2, arrange(mug, listing("mug-2", title = "Mug", at = 11), ranks = ranks).size)
        val apart = arrange(mug, listing("lamp", at = 11), listing("mug-3", pubKey = copycat, title = "Mug", at = 12), ranks = ranks)
        assertEquals(listOf("lamp", "mug-1"), ds(apart))
    }

    @Test
    fun theSamePictureFromManyStrangersIsOneTileThatKeepsTheOthers() {
        fun chair(
            n: Int,
            picture: String = "https://example.com/chair.jpg",
        ) = listing("chair-$n", arrayOf("image", picture), pubKey = n.toString().repeat(64), title = "Chair", at = n.toLong())

        val burst = listOf(chair(1), chair(2), chair(3), chair(4, "https://example.com/mine.jpg"))
        val groups = copiesAside(burst) { null }.associate { (it.shown.event as ClassifiedsEvent).dTag() to ds(it.copies) }
        // The fourth has a picture of its own: it may be another chair.
        assertEquals(mapOf("chair-3" to listOf("chair-1", "chair-2"), "chair-4" to emptyList()), groups)

        val ranked = copiesAside(burst) { if (it == "1".repeat(64)) 50 else null }.single()
        assertEquals("chair-1", (ranked.shown.event as ClassifiedsEvent).dTag())
        assertEquals(3, ranked.copies.size)
    }

    @Test
    fun aListingWithoutAPictureIsForSaleAndASoldOneIsNot() {
        assertTrue(listing("mug").isCatalogListing())
        assertTrue(!listing("lamp", arrayOf("status", "sold")).isCatalogListing())
    }
}
