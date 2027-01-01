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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.sell

import androidx.compose.runtime.Immutable
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.cache.filterIntoSet
import com.vitorpamplona.amethyst.commons.nip99Classifieds.listingStatus
import com.vitorpamplona.amethyst.commons.nip99Classifieds.normalized
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PagedFetchResult
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllPagesFromPool
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.InactiveClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.collection.ProductCollectionEvent
import com.vitorpamplona.quartz.nip99Classifieds.shipping.ShippingOptionEvent
import com.vitorpamplona.quartz.nip99Classifieds.tags.StatusTag
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** One product of a shop, with the variations it sells. */
@Immutable
data class ShopProduct(
    val listing: ClassifiedsEvent,
    val variations: List<ClassifiedsEvent>,
    /** The kind 30403 that keeps what the product said before it was taken off sale. */
    val inactive: InactiveClassifiedsEvent? = null,
    /** False when only [inactive] exists, and [listing] is just a view of it: nothing to edit until it is on sale. */
    val isPublished: Boolean = true,
) {
    val isInactive get() = !isPublished || (inactive != null && listing.isOffSale())

    /** On sale as far as its seller said, but written so that no buyer's app can order it. */
    fun needsFix() =
        !isInactive && listing.listingStatus() == null &&
            (if (variations.isEmpty()) listing.productType()?.isVariable() != true && !listing.isPurchasable() else variations.any { it.listingStatus() == null && !it.isPurchasable() })

    val isSold get() = listing.status() == StatusTag.STATUS.SOLD.value

    val isHidden get() = listing.isHidden()

    /** Items left over every variation; null when any of them isn't counted. */
    fun stock(): Long? {
        if (variations.isEmpty()) return listing.stock()
        val counts = variations.map { it.stock() ?: return null }
        return counts.sum()
    }
}

/** Everything a seller has, right after their relays were asked. */
class ShopSnapshot(
    private val listings: List<ClassifiedsEvent>,
    private val inactive: List<InactiveClassifiedsEvent> = emptyList(),
    val collections: List<ProductCollectionEvent> = emptyList(),
    /** The cache holds its notes weakly: these stay in it for as long as this does. */
    val notes: List<Note> = emptyList(),
) {
    fun listing(address: Address): ClassifiedsEvent? = listings.firstOrNull { it.address() == address }

    fun variationsOf(product: ClassifiedsEvent): List<ClassifiedsEvent> = listings.filter { VariantMatrix.isVariationOf(it, product) }

    /** The inactive copies of the product at [address] and of its variations. */
    fun copiesOf(address: Address): List<InactiveClassifiedsEvent> = inactive.filter { it.dTag() == address.dTag || it.listing().parentProduct()?.normalized() == address }
}

/** A seller's own events: what the shop screen, the editors and `amy` read. */
object ShopCatalog {
    val KINDS = listOf(ClassifiedsEvent.KIND, ProductCollectionEvent.KIND, ShippingOptionEvent.KIND, InactiveClassifiedsEvent.KIND)

    fun filter(seller: HexKey) = Filter(kinds = KINDS, authors = listOf(seller))

    /** Products newest first, each with its variations; a variation whose product is gone stands alone. */
    fun products(
        published: List<ClassifiedsEvent>,
        inactive: List<InactiveClassifiedsEvent> = emptyList(),
    ): List<ShopProduct> {
        val copies = inactive.associateBy { it.dTag() }
        val held = published.mapTo(HashSet()) { it.dTag() }
        val listings = published + inactive.filter { it.dTag() !in held }.map { it.listing() }
        val byAddress = listings.associateBy { it.address() }
        val (children, products) = listings.partition { SellerActions.productOf(it).let { parent -> parent != it.address() && parent in byAddress } }
        val byParent = children.groupBy { SellerActions.productOf(it) }
        return products
            .sortedWith(compareByDescending<ClassifiedsEvent> { it.publishedAt() ?: it.createdAt }.thenBy { it.dTag() })
            .map { ShopProduct(it, byParent[it.address()].orEmpty(), copies[it.dTag()], it.dTag() in held) }
    }

    fun variationsOf(product: ClassifiedsEvent): List<ClassifiedsEvent> = listings(product.pubKey).filter { VariantMatrix.isVariationOf(it, product) }

    fun listings(seller: HexKey): List<ClassifiedsEvent> = cached(ClassifiedsEvent.KIND, seller)

    fun collections(seller: HexKey): List<ProductCollectionEvent> = cached(ProductCollectionEvent.KIND, seller)

    fun shippingOptions(seller: HexKey): List<ShippingOptionEvent> = cached(ShippingOptionEvent.KIND, seller)

    fun inactive(seller: HexKey): List<InactiveClassifiedsEvent> = cached(InactiveClassifiedsEvent.KIND, seller)

    fun listing(address: Address): ClassifiedsEvent? = LocalCache.addressables.get(address)?.event as? ClassifiedsEvent

    /** The collections of [seller] that hold [product] in their own list. */
    fun holding(
        collections: List<ProductCollectionEvent>,
        product: Address,
    ) = collections.filter { it.pubKey == product.pubKeyHex && it.products().any { listed -> listed.normalized() == product } }

    private inline fun <reified T> cached(
        kind: Int,
        seller: HexKey,
    ): List<T> = LocalCache.addressables.filterIntoSet(kind, seller) { _, note -> note.event is T }.mapNotNull { it.event as? T }

    /**
     * Brings everything the account sells from its own relays into the cache. An edit made without
     * it could miss a variation published from another device. False when no relay answered.
     */
    suspend fun load(account: Account): Boolean = fetch(account) != null

    /** What the account sells as its relays have it now; null when none answered. */
    suspend fun fetch(account: Account): ShopSnapshot? {
        val seller = account.signer.pubKey
        return load(account, filter(seller)) { notes -> ShopSnapshot(listings(seller), inactive(seller), collections(seller), notes) }
    }

    /** The account's profile as its relays have it now; null when none answered, or it has none. */
    suspend fun loadProfile(account: Account): MetadataEvent? = load(account, Filter(kinds = listOf(MetadataEvent.KIND), authors = listOf(account.signer.pubKey), limit = 1)) { account.userMetadata.getUserMetadataEvent() }

    /**
     * Page by page: one answer of a relay stops at its own limit, and the oldest variations of a large
     * shop would be missing from it. A relay counts as having answered once it gave everything.
     */
    private suspend fun <T> load(
        account: Account,
        filter: Filter,
        read: (List<Note>) -> T,
    ): T? {
        val relays = account.outboxRelays.flow.value
        if (relays.isEmpty()) return null
        val found = ArrayList<Pair<NormalizedRelayUrl, Event>>()
        val adding = Mutex()
        val isServed = MutableStateFlow(false)
        account.client.fetchAllPagesFromPool(
            filters = relays.associateWith { listOf(filter) },
            idleTimeoutMs = 8_000,
            maxConcurrentRelays = relays.size,
            onRelayResult = { _, result -> if (result.drained || result.end == PagedFetchResult.End.LIMIT_REACHED) isServed.value = true },
        ) { event, relay -> adding.withLock { found.add(relay to event) } }
        val notes = found.mapNotNull { (_, event) -> (event as? AddressableEvent)?.let { LocalCache.getOrCreateAddressableNote(it.address()) } }
        found.forEach { (relay, event) -> LocalCache.justConsume(event, relay, false) }
        if (!isServed.value) return null
        return read(notes)
    }
}
