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

import com.vitorpamplona.amethyst.commons.feeds.sortedByDefaultFeedOrder
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent

/** What the marketplace feeds list: a complete listing that is still for sale. */
fun Note.isCatalogListing(): Boolean {
    val listing = event as? ClassifiedsEvent ?: return false
    return listing.isListable() && listing.isInCatalog()
}

/** A product with the variations of it that are on sale; [variations] is empty for a plain listing. */
class ProductGroup(
    val tile: Note,
    val variations: List<Note> = emptyList(),
)

/** A listing, with the ones that are the same product from other sellers. */
class CopyGroup(
    val shown: Note,
    val copies: List<Note> = emptyList(),
)

/**
 * The marketplace card of the Discover tab, newest first: what is for sale, one tile per product
 * ([productGroups]) and one per copied listing ([copiesAside]).
 */
fun arrangeCatalog(
    items: Collection<Note>,
    parentNote: (Address) -> Note?,
    rankOf: (HexKey) -> Int?,
): List<Note> {
    val tiles = productGroups(items, parentNote).map { it.tile }.filter { it.isCatalogListing() }
    return copiesAside(tiles, rankOf).map { it.shown }.toSet().sortedByDefaultFeedOrder()
}

/**
 * One group per product. A variation ("Shirt, blue, L") gives way to the product it varies when
 * [parentNote] has it. Until the product is loaded, the newest of its variations stands for it.
 * Only the seller's own product counts as the parent: the tag is a claim, and one about somebody
 * else's listing is not followed.
 */
fun productGroups(
    items: Collection<Note>,
    parentNote: (Address) -> Note?,
): List<ProductGroup> {
    if (items.none { it.parentAddress() != null }) return items.map { ProductGroup(it) }

    val variations = LinkedHashMap<Note, MutableList<Note>>(items.size)
    val orphans = LinkedHashMap<Address, MutableList<Note>>()
    for (item in items) {
        val parent = item.parentAddress()
        if (parent == null) {
            if (item !in variations) variations[item] = mutableListOf()
            continue
        }
        val parentTile = parentNote(parent)?.takeIf { it.event is ClassifiedsEvent }
        if (parentTile == null) {
            orphans.getOrPut(parent) { mutableListOf() }.add(item)
        } else {
            variations.getOrPut(parentTile) { mutableListOf() }.add(item)
        }
    }
    return variations.map { (tile, sold) -> ProductGroup(tile, sold) } +
        orphans.values.map { siblings ->
            val newest = siblings.maxBy { it.createdAt() ?: 0L }
            ProductGroup(newest, siblings.filter { it !== newest })
        }
}

private fun Note.parentAddress(): Address? {
    val listing = event as? ClassifiedsEvent ?: return null
    return listing.parentProduct()?.normalized()?.takeIf { it.pubKeyHex == listing.pubKey }
}

/**
 * [listings] with every product that several sellers list alike as one group, wherever its copies
 * are in the list. Among sellers the reader's Web of Trust ranks, the best ranked one is shown, and
 * the same title and price are enough to call the rest copies. When [rankOf] knows none of them
 * there is nothing to choose by: the picture (or the text, without one) has to be the same too, and
 * the newest is only the one on top. Either way the group keeps the others, for the tile to say so.
 */
fun copiesAside(
    listings: Collection<Note>,
    rankOf: (HexKey) -> Int?,
): List<CopyGroup> {
    val out = ArrayList<CopyGroup>(listings.size)
    val alike = LinkedHashMap<String, MutableList<Note>>()
    for (note in listings) {
        val key = (note.event as? ClassifiedsEvent)?.copyKey()
        if (key == null) out.add(CopyGroup(note)) else alike.getOrPut(key) { ArrayList(1) }.add(note)
    }
    for (group in alike.values) {
        val sellers = group.sellers()
        val best = if (sellers.size < 2) null else sellers.filter { rankOf(it) != null }.maxByOrNull { rankOf(it) ?: 0 }
        if (best != null) {
            // The seller's own repeats are theirs to make; the copies go with the newest of them.
            val (own, copies) = group.partition { it.event?.pubKey == best }
            val newest = own.maxBy { it.createdAt() ?: 0L }
            own.mapTo(out) { CopyGroup(it, if (it === newest) copies else emptyList()) }
        } else if (sellers.size < 2) {
            group.mapTo(out) { CopyGroup(it) }
        } else {
            group.groupBy { (it.event as? ClassifiedsEvent)?.lookKey() }.forEach { (look, same) ->
                if (look == null || same.sellers().size < 2) {
                    same.mapTo(out) { CopyGroup(it) }
                } else {
                    val newest = same.maxBy { it.createdAt() ?: 0L }
                    out.add(CopyGroup(newest, same.filter { it !== newest }))
                }
            }
        }
    }
    return out
}

/** Other sellers' listings among [listings] that are the same product as [note], newest first. */
fun copiesOf(
    note: Note,
    listings: Collection<Note>,
): List<Note> {
    val listing = note.event as? ClassifiedsEvent ?: return emptyList()
    val key = listing.copyKey() ?: return emptyList()
    val look = listing.lookKey() ?: return emptyList()
    return listings
        .filter { other ->
            val event = other.event as? ClassifiedsEvent
            event != null && event.pubKey != listing.pubKey && event.copyKey() == key && event.lookKey() == look && other.isCatalogListing()
        }.sortedByDefaultFeedOrder()
}

private fun List<Note>.sellers(): Set<HexKey> = mapNotNullTo(LinkedHashSet()) { it.event?.pubKey }

/** What makes two sellers' listings read as the same one: the title and the price. */
private fun ClassifiedsEvent.copyKey(): String? {
    val title = title()?.trim()?.lowercase()?.ifEmpty { null } ?: return null
    val price = price() ?: return null
    return "$title\n${price.amount.trim()}\n${price.currency?.trim()?.lowercase()}\n${price.frequency?.trim()?.lowercase().orEmpty()}"
}

/** What it looks like: its first picture, or its text when it has none. */
private fun ClassifiedsEvent.lookKey(): String? = (image() ?: content).trim().ifEmpty { null }
