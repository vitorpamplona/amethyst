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
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.cache.filterIntoSet
import com.vitorpamplona.amethyst.commons.nip99Classifieds.listingStatus
import com.vitorpamplona.amethyst.commons.nip99Classifieds.normalized
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllWithHooks
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.InactiveClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.collection.ProductCollectionEvent
import com.vitorpamplona.quartz.nip99Classifieds.shipping.ShippingOptionEvent
import com.vitorpamplona.quartz.nip99Classifieds.tags.StatusTag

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
    suspend fun load(account: Account): Boolean = load(account, filter(account.signer.pubKey))

    /** The account's profile as its relays have it now; null when none answered, or it has none. */
    suspend fun loadProfile(account: Account): MetadataEvent? = if (load(account, Filter(kinds = listOf(MetadataEvent.KIND), authors = listOf(account.signer.pubKey)))) account.userMetadata.getUserMetadataEvent() else null

    private suspend fun load(
        account: Account,
        filter: Filter,
    ): Boolean {
        val relays = account.outboxRelays.flow.value
        if (relays.isEmpty()) return false
        val found = account.client.fetchAllWithHooks(relays.associateWith { listOf(filter) }, idleTimeoutMs = 8_000) { _, _ -> true }
        found.events.forEach { (relay, event) -> LocalCache.justConsume(event, relay, false) }
        return found.anyRelayServed
    }
}
