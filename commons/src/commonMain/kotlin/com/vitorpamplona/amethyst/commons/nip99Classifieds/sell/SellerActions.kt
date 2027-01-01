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
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nip99Classifieds.actions.ClassifiedTemplates
import com.vitorpamplona.amethyst.commons.nip99Classifieds.actions.CollectionTemplates
import com.vitorpamplona.amethyst.commons.nip99Classifieds.normalized
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.InactiveClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.collection.ProductCollectionEvent
import com.vitorpamplona.quartz.nip99Classifieds.tags.StatusTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.VisibilityTag
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException

/** Signs and sends for a seller: the app's account, or `amy`'s context. Throws when signing fails. */
interface ShopPublisher {
    suspend fun <T : Event> send(template: EventTemplate<T>): T

    /** Deletion requests (NIP-09) for the seller's own [events]. */
    suspend fun delete(events: List<Event>)
}

class AccountShopPublisher(
    private val account: Account,
) : ShopPublisher {
    override suspend fun <T : Event> send(template: EventTemplate<T>): T = account.signAndComputeBroadcast(template)

    override suspend fun delete(events: List<Event>) {
        val notes = events.map { LocalCache.getOrCreateNote(it) }
        check(account.delete(notes)) { "nothing was deleted" }
    }
}

/**
 * What came of publishing a product: events are separate, so some may go out and others not.
 * Publishing the same form again sends only what is missing, since every variation kept its `d`.
 */
class PublishResult(
    /**
     * The product as it is out now: as it was before while its edit waits for a variation that
     * failed. Null when nothing went out: without a new product, nothing after it is tried.
     */
    val listing: ClassifiedsEvent?,
    val published: List<String>,
    val failed: List<String>,
    val removed: Int,
    val collectionsFailed: Int,
    val deleteFailed: Boolean,
    /** Every event sent, in order. */
    val events: List<Event>,
) {
    val isComplete get() = listing != null && failed.isEmpty() && collectionsFailed == 0 && !deleteFailed
}

/** Out of the catalog and not for sale, which is how a deactivated listing is left. */
fun ClassifiedsEvent.isOffSale() = isHidden() && status() == StatusTag.STATUS.SOLD.value

/** What came of taking a product off sale, or putting it back. */
class SaleResult(
    /** The items that stayed as they were, by title. */
    val failed: List<String>,
    /** Inactive copies whose deletion failed after their listing went back on sale. */
    val copiesLeft: Int = 0,
    /** The items whose own listing was not found, only the copy kept when they went off sale. */
    val notFound: List<String> = emptyList(),
) {
    val isComplete get() = failed.isEmpty() && copiesLeft == 0 && notFound.isEmpty()
}

/** The seller's side of a shop, shared by the screens and `amy classified`. */
class SellerActions(
    private val publisher: ShopPublisher,
) {
    /**
     * Sends every event of [plan], then the removals and the collections. A new product goes first,
     * since its variations point at it. The edit of [current] goes after its variations, and only
     * when all of them went out: what a variation still lacks is told by comparing it with the
     * product, so publishing again from any device, or after a restart, finishes the edit.
     */
    suspend fun publish(
        plan: ListingPlan,
        current: ClassifiedsEvent? = null,
    ): PublishResult {
        val sent = ArrayList<Event>()
        var listing = current ?: plan.listing?.let { attempt { publisher.send(it) } }?.also(sent::add)
        if (listing == null) return PublishResult(null, emptyList(), plan.variations.map { it.label }, 0, 0, false, sent)

        val published = ArrayList<String>()
        val failed = ArrayList<String>()
        plan.variations.forEach { variation ->
            val event = attempt { publisher.send(variation.template) }
            if (event == null) failed.add(variation.label) else published.add(variation.label)
            event?.let(sent::add)
        }
        if (current != null && plan.listing != null) {
            if (failed.isEmpty()) attempt { publisher.send(plan.listing) }?.also(sent::add)?.let { listing = it } ?: failed.add(current.title().orEmpty())
        }
        val deleted = plan.removed.isEmpty() || attempt { publisher.delete(plan.removed) } != null
        val collectionsFailed = plan.collections.count { collection -> attempt { publisher.send(collection).also(sent::add) } == null }
        val isNothingOut = sent.isEmpty() && (plan.removed.isEmpty() || !deleted)
        return PublishResult(
            listing = listing.takeUnless { failed.isNotEmpty() && isNothingOut },
            published = published,
            failed = failed,
            removed = if (deleted) plan.removed.size else 0,
            collectionsFailed = collectionsFailed,
            deleteFailed = !deleted,
            events = sent,
        )
    }

    /** Marks a product sold or available again, its variations too: each is bought on its own. */
    suspend fun setStatus(
        product: ClassifiedsEvent,
        variations: List<ClassifiedsEvent>,
        status: StatusTag.STATUS,
    ): PublishResult = editAll(product, variations.filter { it.status() != status.value }) { ClassifiedTemplates.Changes(status = status) }

    /**
     * Takes [items] (a product and its variations) off sale until [activate]. Each one's inactive
     * copy goes out first, so what it said is never lost; then the listing itself is replaced as
     * hidden and sold, since the copy has an address of its own and retracts nothing. An item whose
     * copy or whose replacement failed is reported as still on sale, and calling again finishes it.
     */
    suspend fun deactivate(
        items: List<ClassifiedsEvent>,
        inactive: List<InactiveClassifiedsEvent>,
        now: Long = TimeUtils.now(),
    ): SaleResult {
        val copies = inactive.associateBy { it.dTag() }
        val failed = ArrayList<String>()
        items.forEach { item ->
            val copy = copies[item.dTag()]
            if (copy != null && item.isOffSale()) return@forEach
            attempt {
                publisher.send(InactiveClassifiedsEvent.build(EventTemplate(TimeUtils.nextCreatedAt(copy?.createdAt ?: 0L, now), ClassifiedsEvent.KIND, item.tags, item.content)))
                publisher.send(ClassifiedTemplates.edit(item, OFF_SALE, TimeUtils.nextCreatedAt(item.createdAt, now)))
            } ?: failed.add(item.title().orEmpty())
        }
        return SaleResult(failed)
    }

    /**
     * Puts back on sale what [deactivate] took off: the listing goes out with the status and
     * visibility its copy kept, and then the copy is deleted. Edits made while it was off sale stay.
     *
     * A copy without its listing is either a product another app only published as inactive, or one
     * whose newer listing is on a relay that didn't answer. Publishing it could undo every later
     * edit, so it is only named in the result unless [fromCopies]: the seller said to.
     */
    suspend fun activate(
        items: List<ClassifiedsEvent>,
        inactive: List<InactiveClassifiedsEvent>,
        now: Long = TimeUtils.now(),
        fromCopies: Boolean = false,
    ): SaleResult {
        val listings = items.associateBy { it.dTag() }
        val copies = inactive.associateBy { it.dTag() }
        val failed = ArrayList<String>()
        val notFound = ArrayList<String>()
        val done = ArrayList<InactiveClassifiedsEvent>()
        (listings.keys + copies.keys).forEach { dTag ->
            val item = listings[dTag]
            val copy = copies[dTag]
            if (item == null && !fromCopies) {
                notFound.add(copy?.listing()?.title().orEmpty())
                return@forEach
            }
            val template =
                if (item == null) {
                    copy?.activation(now)
                } else if (item.isOffSale()) {
                    ClassifiedTemplates.edit(item, backOnSale(copy), TimeUtils.nextCreatedAt(item.createdAt, now))
                } else {
                    null
                }
            if (template != null && attempt { publisher.send(template) } == null) {
                failed.add((item ?: copy?.listing())?.title().orEmpty())
            } else {
                copy?.let(done::add)
            }
        }
        val copiesLeft = if (done.isEmpty() || attempt { publisher.delete(done) } != null) 0 else done.size
        return SaleResult(failed, copiesLeft, notFound)
    }

    private fun InactiveClassifiedsEvent.activation(now: Long): EventTemplate<ClassifiedsEvent> {
        val on = TimeUtils.nextCreatedAt(createdAt, now)
        return if (listing().isOffSale()) ClassifiedTemplates.edit(listing(), backOnSale(null), on) else activate(on)
    }

    private fun backOnSale(copy: InactiveClassifiedsEvent?): ClassifiedTemplates.Changes {
        val before = copy?.listing()?.takeUnless { it.isOffSale() }
        return ClassifiedTemplates.Changes(
            status = StatusTag.STATUS.entries.firstOrNull { it.value == before?.status() } ?: StatusTag.STATUS.ACTIVE,
            visibility = before?.visibility() ?: VisibilityTag.VISIBILITY.ON_SALE,
        )
    }

    /** Null [stock] stops counting. */
    suspend fun setStock(
        listing: ClassifiedsEvent,
        stock: Long?,
    ): ClassifiedsEvent = publisher.send(ClassifiedTemplates.edit(listing, stockChange(stock)))

    private fun stockChange(stock: Long?) = if (stock == null) ClassifiedTemplates.Changes(clear = setOf(ClassifiedTemplates.Clear.STOCK)) else ClassifiedTemplates.Changes(stock = stock)

    private suspend fun editAll(
        product: ClassifiedsEvent,
        variations: List<ClassifiedsEvent>,
        changes: (ClassifiedsEvent) -> ClassifiedTemplates.Changes,
    ): PublishResult =
        publish(
            ListingPlan(
                address = product.address(),
                listing = ClassifiedTemplates.edit(product, changes(product)),
                variations = variations.map { PlannedVariation(it.title().orEmpty(), it.dTag(), ClassifiedTemplates.edit(it, changes(it))) },
                removed = emptyList(),
                collections = emptyList(),
            ),
        )

    /**
     * Deletes a product with its variations, and takes it out of the [collections] that list it.
     * Returns the collections that still list it because their update failed.
     */
    suspend fun delete(
        product: ClassifiedsEvent,
        variations: List<ClassifiedsEvent>,
        collections: List<ProductCollectionEvent>,
        inactive: List<InactiveClassifiedsEvent> = emptyList(),
        now: Long = TimeUtils.now(),
    ): List<ProductCollectionEvent> {
        val dTags = (variations + product).mapTo(HashSet()) { it.dTag() }
        publisher.delete(listOf(product) + variations + inactive.filter { it.dTag() in dTags || VariantMatrix.isVariationOf(it.listing(), product) })
        val address = product.address().normalized()
        return collections.filter { collection ->
            val without = CollectionTemplates.withoutProduct(collection, address, now)
            without != null && attempt { publisher.send(without) } == null
        }
    }

    private suspend fun <T : Any> attempt(action: suspend () -> T): T? =
        try {
            action()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("SellerActions", "A listing's event was not published", e)
            null
        }

    companion object {
        private val OFF_SALE = ClassifiedTemplates.Changes(status = StatusTag.STATUS.SOLD, visibility = VisibilityTag.VISIBILITY.HIDDEN)

        fun of(account: Account) = SellerActions(AccountShopPublisher(account))

        /** A copy of [published] to publish as a new product, on sale even when the original was taken off. */
        fun duplicate(published: PublishedListing): ListingForm = duplicate(published.form).let { if (published.event.isOffSale()) it.copy(visibility = VisibilityTag.VISIBILITY.ON_SALE) else it }

        /** The same facts under new `d`s. */
        fun duplicate(form: ListingForm): ListingForm =
            form.copy(
                dTag = ClassifiedTemplates.newId(),
                parent = null,
                hasUnseenVariations = false,
                oldCategoryTag = null,
                variants = form.variants.map { it.copy(dTag = ClassifiedTemplates.newId()) },
            )

        /** The address of the product a listing belongs to: its parent's, for a variation. */
        fun productOf(listing: ClassifiedsEvent): Address = listing.parentProduct()?.normalized()?.takeIf { it.pubKeyHex == listing.pubKey } ?: listing.address()
    }
}
