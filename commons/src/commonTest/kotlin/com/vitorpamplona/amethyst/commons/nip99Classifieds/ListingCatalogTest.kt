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
        trusted: Set<HexKey> = emptySet(),
        parentNote: (Address) -> Note? = cache::getAddressableNoteIfExists,
    ) = arrangeCatalog(notes.toSet(), parentNote) { it in trusted }

    private fun groups(
        items: List<Note>,
        parentNote: (Address) -> Note?,
    ) = productGroups(items.mapNotNull(ListedProduct::of), parentNote)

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
    fun aProductWithoutATitleOrAPriceDoesNotStandForItsVariations() {
        cache.justConsume(ClassifiedsEvent("e".repeat(64), seller, 1, arrayOf(arrayOf("d", "shirt")), "", "22".repeat(64)), null, true)
        val bare = cache.getOrCreateAddressableNote(Address(ClassifiedsEvent.KIND, seller, "shirt"))
        assertEquals("shirt", bare.event?.let { (it as ClassifiedsEvent).dTag() })
        assertEquals(listOf("red"), ds(arrange(variation("blue", at = 1), variation("red", at = 3))))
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
    fun aVariationOfAVariationOfAProductNotLoadedIsOneTile() {
        // "large" varies "blue", which varies a "shirt" nobody has.
        val blue = variation("blue", at = 2)
        val large = variation("large", parent = "blue", at = 3)
        for (items in listOf(listOf(blue, large), listOf(large, blue))) {
            val groups = groups(items, cache::getAddressableNoteIfExists)
            assertEquals(listOf(blue), groups.map { it.tile })
            assertEquals(listOf<Note>(large), groups.single().variations)
        }
        // Another colour is newer, so it stands for the shirt, and nothing is listed twice.
        val red = variation("red", at = 9)
        val group = groups(listOf(blue, large, red), cache::getAddressableNoteIfExists).single()
        assertEquals(red, group.tile)
        assertEquals(setOf<Note>(blue, large), group.variations.toSet())
    }

    @Test
    fun variationsOfOneAnotherAreOneTile() {
        val a = variation("a", parent = "b", at = 2)
        val b = variation("b", parent = "a", at = 3)
        val self = variation("self", parent = "self")
        val tail = variation("tail", parent = "a")
        val groups = groups(listOf(tail, a, b, self), cache::getAddressableNoteIfExists)
        assertEquals(2, groups.size)
        assertEquals(setOf<Note>(tail, a, b, self), groups.flatMapTo(HashSet()) { it.variations + it.tile })
        assertEquals(4, groups.sumOf { it.variations.size + 1 })
    }

    private val mugPhoto = arrayOf("image", "https://example.com/mug.jpg")

    @Test
    fun copiesFoldOnlyBehindATrustedSeller() {
        val original = listing("mug-1", mugPhoto, title = "Ceramic mug", at = 10)
        val lamp = listing("lamp", at = 12)
        val copy = listing("mug-2", mugPhoto, pubKey = copycat, title = "ceramic mug ", at = 13)
        assertEquals(listOf("lamp", "mug-1"), ds(arrange(original, lamp, copy, trusted = setOf(seller))))
        // Nobody trusted: nothing to choose by, least of all the date.
        assertEquals(listOf("mug-2", "lamp", "mug-1"), ds(arrange(original, lamp, copy)))
        // Both trusted: both are theirs to sell.
        assertEquals(listOf("mug-2", "lamp", "mug-1"), ds(arrange(original, lamp, copy, trusted = setOf(seller, copycat))))
        // Another picture may be another mug.
        val alike = listing("mug-3", arrayOf("image", "https://example.com/mine.jpg"), pubKey = copycat, title = "Ceramic mug", at = 14)
        assertEquals(listOf("mug-3", "mug-1"), ds(arrange(original, alike, trusted = setOf(seller))))
    }

    @Test
    fun oneSellersRepeatsAreOneTile() {
        val first = listing("mug-1", mugPhoto, title = "Mug", at = 10)
        val again = listing("mug-2", mugPhoto, title = "Mug", at = 11)
        assertEquals(listOf("mug-2"), ds(arrange(first, again)))
        assertEquals(listOf("mug-2"), ds(arrange(first, again, trusted = setOf(seller))))
        assertEquals(emptyList(), copiesOf(first, listOf(first, again)))
    }

    @Test
    fun aListingWithoutAPictureIsForSaleAndASoldOneIsNot() {
        assertTrue(listing("mug").isCatalogListing())
        assertTrue(!listing("lamp", arrayOf("status", "sold")).isCatalogListing())
    }
}
