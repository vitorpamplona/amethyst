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
 * A listing as it was when an arrangement of the marketplace began. The note's own event can be
 * replaced or deleted by another thread at any moment, and a sort whose dates move fails.
 */
class ListedProduct(
    val note: Note,
    val event: ClassifiedsEvent,
) {
    companion object {
        fun of(note: Note): ListedProduct? = (note.event as? ClassifiedsEvent)?.let { ListedProduct(note, it) }

        val NEWEST_FIRST: Comparator<ListedProduct> = compareByDescending<ListedProduct> { it.event.createdAt }.thenBy { it.note.idHex }
    }
}

/** A product with the variations of it that are on sale; [sold] is empty for a plain listing. */
class ProductGroup(
    val product: ListedProduct,
    val sold: List<ListedProduct> = emptyList(),
) {
    val tile: Note get() = product.note
    val variations: List<Note> get() = sold.map { it.note }
}

/** A tile for a listing, and everybody's listings that look the same. */
class CopyGroup(
    val shown: ListedProduct,
    /** With [shown] itself. One list for every tile of the same look. */
    val alike: List<Note> = listOf(shown.note),
)

/**
 * The marketplace card of the Discover tab, newest first: what is for sale, one tile per product
 * ([productGroups]) and copies folded behind the sellers the reader trusts ([copiesAside]).
 */
fun arrangeCatalog(
    items: Collection<Note>,
    parentNote: (Address) -> Note?,
    isTrusted: (HexKey) -> Boolean,
): List<Note> {
    val tiles = productGroups(items.mapNotNull(ListedProduct::of), parentNote).map { it.product }.filter { it.event.isListable() && it.event.isInCatalog() }
    return copiesAside(tiles, isTrusted).map { it.shown }.sortedWith(ListedProduct.NEWEST_FIRST).map { it.note }
}

/**
 * One group per product, and every one of [items] in exactly one of them. A variation ("Shirt,
 * blue, L") gives way to the product it varies when [parentNote] has it, however many steps up that
 * is. Until the product is loaded, or when it has no title or price to show, the newest of its
 * variations that is for sale stands for it. Only the seller's own product counts as the parent: the tag is a claim,
 * and one about somebody else's listing is not followed.
 */
fun productGroups(
    items: Collection<ListedProduct>,
    parentNote: (Address) -> Note?,
): List<ProductGroup> {
    val parents = ProductTree(items, parentNote)
    if (items.none { it.parentAddress() != null }) return items.map { ProductGroup(it) }

    val loaded = LinkedHashMap<Note, LinkedHashSet<ListedProduct>>(items.size)
    val orphans = LinkedHashMap<Address, LinkedHashSet<ListedProduct>>()
    for (item in items) {
        val top = parents.topOf(item)
        if (top.missing != null) {
            orphans.getOrPut(top.missing) { LinkedHashSet() }.add(item)
        } else {
            val variations = loaded.getOrPut(top.product.note) { LinkedHashSet() }
            if (item.note != top.product.note) variations.add(item)
        }
    }
    return loaded.map { (tile, variations) -> ProductGroup(parents.listed(tile), variations.toList()) } +
        orphans.map { (product, siblings) ->
            val direct = siblings.filter { it.parentAddress() == product }.ifEmpty { siblings }
            val newest =
                direct
                    .filter { it.event.isInCatalog() }
                    .ifEmpty { siblings.filter { it.event.isInCatalog() } }
                    .ifEmpty { direct }
                    .maxBy { it.event.createdAt }
            ProductGroup(newest, siblings.filter { it !== newest })
        }
}

private class TopProduct(
    /** The highest listing that is loaded. */
    val product: ListedProduct,
    /** What [product] varies in turn, when that isn't loaded. */
    val missing: Address?,
)

/** Reads each listing once, those only reached as somebody's parent too. */
private class ProductTree(
    items: Collection<ListedProduct>,
    private val parentNote: (Address) -> Note?,
) {
    private val known = HashMap<Note, ListedProduct>(items.size * 2).apply { items.forEach { put(it.note, it) } }
    private val tops = HashMap<Note, TopProduct>()

    fun listed(note: Note): ListedProduct = known.getValue(note)

    private fun parentOf(address: Address): ListedProduct? {
        val note = parentNote(address) ?: return null
        return (known[note] ?: ListedProduct.of(note)?.also { known[note] = it })?.takeIf { it.event.isListable() }
    }

    /** Follows [item] up to the product it belongs to, and keeps the answer for everything on the way. */
    fun topOf(item: ListedProduct): TopProduct {
        val path = LinkedHashSet<ListedProduct>()
        var current = listed(item.note)
        var top = tops[item.note]
        while (top == null) {
            path.add(current)
            val parent = current.parentAddress()
            val above = parent?.let(::parentOf)
            when {
                above == null -> {
                    top = TopProduct(current, parent)
                }

                // They vary one another: any will do, as long as all of them give the same answer.
                above in path -> {
                    top = TopProduct(path.dropWhile { it !== above }.minBy { it.note.idHex }, null)
                }

                else -> {
                    top = tops[above.note]
                    current = above
                }
            }
        }
        path.forEach { tops[it.note] = top }
        return top
    }
}

private fun ListedProduct.parentAddress(): Address? = event.parentAddress()

/** The listing's product, for a variation of one of the same seller. */
internal fun Note.parentAddress(): Address? = (event as? ClassifiedsEvent)?.parentAddress()

private fun ClassifiedsEvent.parentAddress(): Address? = parentProduct()?.normalized()?.takeIf { it.pubKeyHex == pubKey }

/**
 * [listings] with the copies of a product (the same title, price, and picture or text) folded, but
 * only behind the sellers the reader trusts, who keep a tile each. Nothing else says whose product
 * it is: a copycat can post the older listing, or be ranked by strangers. So when none of its
 * sellers is trusted each keeps a tile, and every tile knows the others, to say so. One seller's
 * repeats are one tile, the newest.
 */
fun copiesAside(
    listings: Collection<ListedProduct>,
    isTrusted: (HexKey) -> Boolean,
): List<CopyGroup> {
    val out = ArrayList<CopyGroup>(listings.size)
    val alike = LinkedHashMap<String, MutableList<ListedProduct>>()
    for (listed in listings) {
        val key = listed.event.copyKey()
        if (key == null) out.add(CopyGroup(listed)) else alike.getOrPut(key) { ArrayList(1) }.add(listed)
    }
    for (group in alike.values) {
        val perSeller = group.groupBy { it.event.pubKey }.values.map { own -> own.maxBy { it.event.createdAt } }
        val trusted = if (perSeller.size > 1) perSeller.filter { isTrusted(it.event.pubKey) } else emptyList()
        val notes = group.map { it.note }
        trusted.ifEmpty { perSeller }.mapTo(out) { CopyGroup(it, notes) }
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
    return listings
        .filter { other ->
            val event = other.event as? ClassifiedsEvent
            event != null && event.pubKey != listing.pubKey && event.copyKey() == key && other.isCatalogListing()
        }.sortedByDefaultFeedOrder()
}

/** What makes two listings read as the same one: the title, the price, and the first picture or, without one, the text. */
private fun ClassifiedsEvent.copyKey(): String? {
    val title = title()?.trim()?.lowercase()?.ifEmpty { null } ?: return null
    val price = price() ?: return null
    val look = image()?.trim()?.ifEmpty { null } ?: content.trim().ifEmpty { null } ?: return null
    return "$title\n${price.amount.trim()}\n${price.currency?.trim()?.lowercase()}\n${price.frequency?.trim()?.lowercase().orEmpty()}\n$look"
}
