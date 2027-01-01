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

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.nip99Classifieds.normalized
import com.vitorpamplona.amethyst.commons.notices.MarketNotice
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.tags.StatusTag
import com.vitorpamplona.quartz.utils.runCatchingCancellable

/**
 * The one-tap changes to a product of the user's own. Each one asks the relays first and acts on the
 * product and variations they have now: a screen opened by a link holds the product alone, so what
 * it shows would leave the variations on sale. Throws [MarketNotice.ShopUnreachable], having changed
 * nothing, when no relay answers; only [delete] goes on with what the cache holds.
 */
class OwnProducts(
    private val seller: SellerActions,
    /** The variations of a product the cache holds, for when no relay answers. */
    private val cachedVariations: (ClassifiedsEvent) -> List<ClassifiedsEvent> = { emptyList() },
    private val fetch: suspend () -> ShopSnapshot?,
) {
    /** The shop now, for a screen that shows it before it is changed. */
    suspend fun shop(): ShopSnapshot = runCatchingCancellable { fetch() }.getOrNull() ?: throw UserNoticeException(MarketNotice.ShopUnreachable)

    private fun ShopSnapshot.newest(shown: ClassifiedsEvent) = listing(shown.address())?.takeIf { it.createdAt >= shown.createdAt } ?: shown

    /** The newest version of [shown] and its variations. */
    private suspend fun <T> withNewest(
        shown: ClassifiedsEvent,
        action: suspend ShopSnapshot.(ClassifiedsEvent, List<ClassifiedsEvent>) -> T,
    ): T {
        val shop = shop()
        val now = shop.newest(shown)
        return shop.action(now, shop.variationsOf(now))
    }

    suspend fun setStatus(
        shown: ClassifiedsEvent,
        status: StatusTag.STATUS,
    ): PublishResult = withNewest(shown) { product, variations -> seller.setStatus(product, variations, status) }

    suspend fun takeOffSale(shown: ClassifiedsEvent): SaleResult = withNewest(shown) { product, variations -> seller.deactivate(listOf(product) + variations, copiesOf(product.address())) }

    /** [product] by address: what is shown may only be a view of its inactive copy. */
    suspend fun putOnSale(
        product: Address,
        fromCopies: Boolean = false,
    ): SaleResult {
        val shop = shop()
        val copies = shop.copiesOf(product)
        val listing = shop.listing(product)
        val variations = (listing ?: copies.firstOrNull { it.dTag() == product.dTag }?.listing())?.let(shop::variationsOf).orEmpty()
        return seller.activate(listOfNotNull(listing) + variations, copies, fromCopies = fromCopies)
    }

    /** [counts] by `d`; null stops counting. */
    suspend fun setStock(
        shown: ClassifiedsEvent,
        counts: Map<String, Long?>,
    ) = withNewest(shown) { product, variations ->
        (variations + product).forEach { item ->
            if (item.dTag() in counts && item.stock() != counts[item.dTag()]) seller.setStock(item, counts[item.dTag()])
        }
    }

    /**
     * The listings that were deleted. A deletion request can't undo anyone's edit, so it goes out
     * without an answer from the relays too, for [shown] and the variations at hand.
     */
    suspend fun delete(shown: ClassifiedsEvent): List<ClassifiedsEvent> {
        val shop = runCatchingCancellable { fetch() }.getOrNull()
        val product = shop?.newest(shown) ?: shown
        val variations = shop?.variationsOf(product) ?: cachedVariations(product)
        seller.delete(
            product,
            variations,
            shop?.let { ShopCatalog.holding(it.collections, product.address().normalized()) }.orEmpty(),
            shop?.copiesOf(product.address()).orEmpty(),
        )
        return listOf(product) + variations
    }

    companion object {
        fun of(account: Account) = OwnProducts(SellerActions.of(account), ShopCatalog::variationsOf) { ShopCatalog.fetch(account) }
    }
}
