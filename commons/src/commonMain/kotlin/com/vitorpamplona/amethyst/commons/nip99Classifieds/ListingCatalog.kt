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

/**
 * [items] as the marketplace shows them, newest first, one tile per product:
 *
 * - a variation ("Shirt, blue, L") gives way to the product it varies when [parentNote] has it,
 *   and is left out when that product is itself off the catalog. Until the product is loaded, the
 *   newest of its variations stands for it. Only the seller's own product counts as the parent:
 *   the tag is a claim, and one about somebody else's listing is not followed;
 * - the same title at the same price from different sellers, next to each other, is one listing
 *   copied: the seller the reader's Web of Trust ranks highest keeps the tile. When [rankOf] knows
 *   none of them there is nothing to choose by, and all of them stay.
 */
fun arrangeCatalog(
    items: Collection<Note>,
    parentNote: (Address) -> Note?,
    rankOf: (HexKey) -> Int?,
): List<Note> = collapseCopies(oneTilePerProduct(items, parentNote).sortedByDefaultFeedOrder(), rankOf)

private fun oneTilePerProduct(
    items: Collection<Note>,
    parentNote: (Address) -> Note?,
): Collection<Note> {
    if (items.none { it.parentAddress() != null }) return items

    val tiles = LinkedHashSet<Note>(items.size)
    val orphans = LinkedHashMap<Address, Note>()
    for (item in items) {
        val parent = item.parentAddress()
        if (parent == null) {
            tiles.add(item)
            continue
        }
        val parentTile = parentNote(parent)?.takeIf { it.event is ClassifiedsEvent }
        when {
            parentTile == null -> {
                val shown = orphans[parent]
                if (shown == null || (item.createdAt() ?: 0L) > (shown.createdAt() ?: 0L)) orphans[parent] = item
            }

            parentTile.isCatalogListing() -> {
                tiles.add(parentTile)
            }
        }
    }
    tiles.addAll(orphans.values)
    return tiles
}

private fun Note.parentAddress(): Address? {
    val listing = event as? ClassifiedsEvent ?: return null
    return listing.parentProduct()?.normalized()?.takeIf { it.pubKeyHex == listing.pubKey }
}

private fun collapseCopies(
    sorted: List<Note>,
    rankOf: (HexKey) -> Int?,
): List<Note> {
    val out = ArrayList<Note>(sorted.size)
    var start = 0
    while (start < sorted.size) {
        val key = (sorted[start].event as? ClassifiedsEvent)?.copyKey()
        var end = start + 1
        while (key != null && end < sorted.size && (sorted[end].event as? ClassifiedsEvent)?.copyKey() == key) end++
        out.addAll(bestCopies(sorted.subList(start, end), rankOf))
        start = end
    }
    return if (out.size == sorted.size) sorted else out
}

/** The listings of the best ranked seller among [run], or all of them when nobody is ranked. */
private fun bestCopies(
    run: List<Note>,
    rankOf: (HexKey) -> Int?,
): List<Note> {
    val sellers = run.mapNotNullTo(LinkedHashSet()) { it.event?.pubKey }
    if (sellers.size < 2) return run
    val best = sellers.filter { rankOf(it) != null }.maxByOrNull { rankOf(it) ?: 0 } ?: return run
    return run.filter { it.event?.pubKey == best }
}

/** What makes two sellers' listings read as the same one: the title and the price. */
private fun ClassifiedsEvent.copyKey(): String? {
    val title = title()?.trim()?.lowercase()?.ifEmpty { null } ?: return null
    val price = price() ?: return null
    return "$title\n${price.amount.trim()}\n${price.currency?.trim()?.lowercase()}"
}
