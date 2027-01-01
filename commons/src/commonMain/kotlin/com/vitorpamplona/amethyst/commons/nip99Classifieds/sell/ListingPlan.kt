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

import com.vitorpamplona.amethyst.commons.nip99Classifieds.actions.ClassifiedTemplates
import com.vitorpamplona.amethyst.commons.nip99Classifieds.actions.ClassifiedTemplates.Clear
import com.vitorpamplona.amethyst.commons.nip99Classifieds.actions.CollectionTemplates
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip92IMeta.IMetaTag
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.collection.ProductCollectionEvent
import com.vitorpamplona.quartz.nip99Classifieds.tags.PriceTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.ProductType
import com.vitorpamplona.quartz.nip99Classifieds.tags.ProductTypeTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.SpecTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.StatusTag
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * A published listing as an editor opened it: the event, its variations, and the form they filled.
 * [newest] is the version to write over, which may have moved since (an order took one from the
 * stock on another device): the edit is the seller's changes, on top of that.
 */
class PublishedListing private constructor(
    val event: ClassifiedsEvent,
    val variations: List<ClassifiedsEvent>,
    collectionsBefore: List<Address>?,
    private val earlier: EarlierPresses?,
    private val newest: (ClassifiedsEvent) -> ClassifiedsEvent?,
) {
    constructor(
        event: ClassifiedsEvent,
        variations: List<ClassifiedsEvent> = emptyList(),
        /** Where the product was filed when that isn't what [event] says: a collection may have missed an edit. */
        collectionsBefore: List<Address>? = null,
        newest: (ClassifiedsEvent) -> ClassifiedsEvent? = { null },
    ) : this(event, variations, collectionsBefore, null, newest)

    /** What presses of Publish that came back incomplete left behind. */
    private class EarlierPresses(
        /** The form the product itself was last written from. */
        val product: ListingForm,
        /** The same of each variation, by `d`: some may be a press behind. */
        val variations: Map<String, ListingForm>,
        /** The collections they changed, or tried to. */
        val collections: Set<Address>,
    )

    /** What [event] and [variations] say, read together. */
    private val read: ListingForm = ListingForm.of(event, variations).let { form -> collectionsBefore?.let { form.copy(collections = it) } ?: form }

    val form: ListingForm = earlier?.product ?: read

    /** Collections a press may have changed without the product saying so. */
    val collectionsTried: Set<Address> get() = earlier?.collections.orEmpty()

    /** The form the variation [dTag] was written from: what the seller changed in it since is what it lacks. */
    fun formOf(dTag: String): ListingForm? = listOfNotNull(earlier?.variations?.get(dTag), form, read).firstOrNull { form -> form.variants.any { it.dTag == dTag } }

    /**
     * What the next press starts from after [plan], made of [sent], came back incomplete with
     * [result]. What failed is still compared with the form it was written from before.
     */
    fun after(
        plan: ListingPlan,
        sent: ListingForm,
        result: PublishResult,
    ): PublishedListing {
        val out = result.events.filterIsInstance<ClassifiedsEvent>().associateBy { it.dTag() }
        val gone = if (result.deleteFailed) emptySet() else plan.removed.mapTo(HashSet()) { it.dTag() }
        val behind = plan.variations.mapNotNullTo(HashSet()) { planned -> planned.dTag.takeIf { it !in out } }
        val isProductBehind = plan.listing != null && event.dTag() !in out
        val known = variations.map { it.dTag() }
        val held = variations.map { out[it.dTag()] ?: it } + plan.variations.filter { it.dTag !in known }.mapNotNull { out[it.dTag] }
        val written = sent.variants.map { it.dTag }.filter { it !in behind }
        val bases = (known + behind).distinct().mapNotNull { dTag -> formOf(dTag)?.let { dTag to it } } + written.map { it to sent }
        return PublishedListing(
            event = out[event.dTag()] ?: event,
            variations = held.filter { it.dTag() !in gone },
            collectionsBefore = null,
            newest = newest,
            earlier = EarlierPresses(if (isProductBehind) form else sent, bases.toMap(), collectionsTried + form.collections + sent.collections),
        )
    }

    /**
     * This listing with the variations the relays turned out to have, for a form filled before they
     * answered: an edit is still what changed since then, and [latest] what it goes over.
     */
    fun over(now: PublishedListing?): PublishedListing = if (now == null) this else PublishedListing(event, now.variations, newest = now::latest)

    fun latest(event: ClassifiedsEvent): ClassifiedsEvent = newest(event)?.takeIf { it.createdAt >= event.createdAt } ?: event
}

/** What a form's description brings with it, worked out by the composer. */
class DescriptionExtras(
    val emojis: List<EmojiUrlTag> = emptyList(),
    val imetas: List<IMetaTag> = emptyList(),
)

/** One event to sign, named the way the seller knows it. */
class PlannedVariation(
    val label: String,
    val dTag: String,
    val template: EventTemplate<ClassifiedsEvent>,
)

/**
 * Every event one press of Publish takes: the product, its variations, the variations no longer
 * offered, and the seller's collections it joins or leaves. Null or empty where nothing changed, so
 * an edit of one variation's stock signs one event.
 */
class ListingPlan(
    val address: Address,
    val listing: EventTemplate<ClassifiedsEvent>?,
    val variations: List<PlannedVariation>,
    val removed: List<ClassifiedsEvent>,
    val collections: List<EventTemplate<ProductCollectionEvent>>,
) {
    fun isEmpty() = listing == null && variations.isEmpty() && removed.isEmpty() && collections.isEmpty()
}

object ListingPlanner {
    /**
     * The events that turn [published] (null for a new product) into [form]. [extras] null leaves
     * the zap split, geohash, warning and expiration of an edited listing as they are.
     */
    fun plan(
        form: ListingForm,
        seller: HexKey,
        published: PublishedListing? = null,
        extras: ClassifiedTemplates.Extras? = null,
        description: DescriptionExtras = DescriptionExtras(),
        myCollections: List<ProductCollectionEvent> = emptyList(),
        now: Long = TimeUtils.now(),
    ): ListingPlan {
        val address = Address(ClassifiedsEvent.KIND, seller, form.dTag)
        val listing =
            if (published == null) {
                ClassifiedTemplates.listing(
                    form.toListing(extras ?: ClassifiedTemplates.Extras(), now).copy(emojis = description.emojis, imetas = description.imetas),
                )
            } else {
                val current = published.latest(published.event)
                ClassifiedTemplates
                    .edit(
                        current,
                        form.changesSince(published.form).copy(extras = extras, emojis = description.emojis, imetas = description.imetas),
                        TimeUtils.nextCreatedAt(current.createdAt, now),
                    ).takeUnless { it.says(current) }
            }

        val dates = publishedDates(form, published, now)
        // One added to a product that is off sale is off sale too, and goes back on with it.
        val status = published?.let { it.latest(it.event).status() }?.let { says -> StatusTag.STATUS.entries.firstOrNull { it.value == says } }
        val children = published?.let { it.variations.map(it::latest) }.orEmpty().associateBy { it.dTag() }
        val variations =
            form.variants.mapIndexedNotNull { index, row ->
                val child = children[row.dTag]
                val template =
                    if (child == null) {
                        newVariation(form, row, address, extras ?: published?.let { ClassifiedTemplates.extrasOf(it.event) }, description, now, dates[index], status)
                    } else {
                        editVariation(form, row, child, published!!, extras, description, now)
                    }
                template?.let { PlannedVariation(row.label(), row.dTag, it) }
            }
        val kept = form.variants.mapTo(HashSet()) { it.dTag }
        val removed = children.values.filter { it.dTag() !in kept }

        val joined = form.collections.toSet()
        val before =
            published
                ?.form
                ?.collections
                .orEmpty()
                .toSet()
        val tried = published?.collectionsTried.orEmpty()
        val collections =
            myCollections.filter { it.pubKey == seller }.mapNotNull { collection ->
                when (collection.address()) {
                    in joined - (before - tried) -> CollectionTemplates.withProduct(collection, address, now)
                    in before + tried - joined -> CollectionTemplates.withoutProduct(collection, address, now)
                    else -> null
                }
            }
        return ListingPlan(address, listing, variations, removed, collections)
    }

    /**
     * The `published_at` of each row that has no listing yet. Rows are read back in that order, so
     * the first ones out are seconds apart, and one that failed then takes the second left for it
     * between its neighbours. Where there is none left, it comes last.
     */
    private fun publishedDates(
        form: ListingForm,
        published: PublishedListing?,
        now: Long,
    ): List<Long> {
        val out = published?.variations.orEmpty().associate { it.dTag() to (it.publishedAt() ?: it.createdAt) }
        val rows = form.variants.map { out[it.dTag] }
        val dates = rows.mapIndexed { index, date -> date ?: (now - (rows.size - index)) }.toMutableList()
        var start = 0
        while (start < rows.size) {
            if (rows[start] != null) {
                start++
                continue
            }
            val end = (start until rows.size).firstOrNull { rows[it] != null } ?: break
            val next = rows[end]!!
            val previous = if (start == 0) 0 else dates[start - 1]
            if (next - (end - start) > previous) (start until end).forEach { dates[it] = next - (end - it) }
            start = end
        }
        return dates
    }

    private fun variationTitle(
        form: ListingForm,
        row: VariantRow,
    ) = if (row.choices.isEmpty()) row.name else "${form.title.trim()} - ${row.label()}"

    private fun variationPrice(
        form: ListingForm,
        row: VariantRow,
    ): PriceTag {
        val shared = form.priceTag()
        return PriceInput.decimal(row.price)?.let { shared.copy(amount = it) } ?: shared
    }

    /** The product's facts, then the choices: a variation says everything itself, nothing cascades. */
    private fun variationSpecs(
        facts: List<SpecTag>,
        row: VariantRow,
    ) = facts.filter { fact -> row.choices.none { it.key.equals(fact.key, ignoreCase = true) } } + row.choices

    private fun newVariation(
        form: ListingForm,
        row: VariantRow,
        parent: Address,
        extras: ClassifiedTemplates.Extras?,
        description: DescriptionExtras,
        now: Long,
        publishedAt: Long,
        status: StatusTag.STATUS?,
    ): EventTemplate<ClassifiedsEvent> {
        val shared = form.toListing(extras ?: ClassifiedTemplates.Extras(), now)
        val price = variationPrice(form, row)
        return ClassifiedTemplates.listing(
            shared.copy(
                title = variationTitle(form, row),
                priceSats = price.amount,
                pictures = row.picture?.let { listOf(it) } ?: form.pictures,
                stock = PriceInput.count(row.stock),
                dTag = row.dTag,
                type = ProductType.VARIATION,
                specs = variationSpecs(form.specTags(), row),
                // The product is in the collection; its sizes and colors are reached through it.
                collections = emptyList(),
                parent = parent,
                publishedAt = publishedAt,
                status = status,
                emojis = description.emojis,
                imetas = description.imetas,
            ),
        )
    }

    /**
     * What the seller changed on the product reaches each variation, but only where the variation
     * said the same as the product before: a title, picture or fact another app gave it stays.
     */
    private fun editVariation(
        form: ListingForm,
        row: VariantRow,
        child: ClassifiedsEvent,
        published: PublishedListing,
        extras: ClassifiedTemplates.Extras?,
        description: DescriptionExtras,
        now: Long,
    ): EventTemplate<ClassifiedsEvent>? {
        val before = published.formOf(row.dTag) ?: published.form
        val rowBefore = before.variants.firstOrNull { it.dTag == row.dTag } ?: row
        val shared = form.changesSince(before)
        val price = variationPrice(form, row)
        // An edit that stopped halfway leaves the variations with different facts, which then read as
        // one more option: the title only ever named the options the seller gave.
        val chosenBefore = rowBefore.copy(choices = rowBefore.choices.filter { choice -> row.choices.any { it.key.equals(choice.key, ignoreCase = true) } })
        val titlesBefore = listOf(rowBefore, chosenBefore, row).map { variationTitle(before, it) }
        val picturesBefore = rowBefore.picture?.let { listOf(it.url) } ?: before.pictures.map { it.url }
        val pictures = row.picture?.let { listOf(it) } ?: form.pictures
        val specsBefore = child.specs()
        val added = form.specTags()

        // Of an option that is gone, unless the product still says it as a fact.
        fun isOldChoice(fact: SpecTag) = fact !in added && rowBefore.choices.any { it.key.equals(fact.key, ignoreCase = true) }
        val facts =
            if (shared.specs == null) {
                specsBefore.filterNot(::isOldChoice)
            } else {
                val dropped = before.specTags().toSet()
                specsBefore.filter { fact -> fact !in dropped && !isOldChoice(fact) && added.none { it.key.equals(fact.key, ignoreCase = true) } } + added
            }
        val stock = PriceInput.count(row.stock)
        val says = ListingForm.of(child)

        fun <T> same(read: ListingForm.() -> T) = read(says) == read(before)
        val clear =
            shared.clear.filterTo(HashSet()) {
                when (it) {
                    Clear.CONDITION -> same { condition }

                    Clear.WEIGHT -> same { weightMeasure() }

                    Clear.DIMENSIONS -> same { sizeMeasure() }

                    // A variation counts its own.
                    Clear.STOCK -> false
                }
            }
        if (row.stock.isBlank() && rowBefore.stock.isNotBlank()) clear.add(Clear.STOCK)
        val changes =
            shared.copy(
                title = variationTitle(form, row).takeIf { child.title() in titlesBefore && it != child.title() },
                price = price.takeIf { it != variationPrice(before, rowBefore) || PublishedPrice.of(child.tags).isUnreadable },
                description = shared.description?.takeIf { child.content == before.description },
                summary = shared.summary?.takeIf { child.summary().orEmpty() == before.summary.trim() },
                pictures = pictures.takeIf { it.map { picture -> picture.url } != picturesBefore && (row.picture?.url != rowBefore.picture?.url || child.images().distinct() == picturesBefore) },
                stock = stock?.takeIf { row.stock != rowBefore.stock },
                type = shared.type?.let { ProductTypeTag(ProductType.VARIATION, it.format) }?.takeIf { it.format != child.productType()?.format },
                specs = variationSpecs(facts, row).takeIf { it.toSet() != specsBefore.toSet() },
                collections = null,
                condition = shared.condition?.takeIf { same { condition } },
                location = shared.location?.takeIf { same { location.trim() } },
                topics = shared.topics?.takeIf { same { topicList() } },
                visibility = shared.visibility?.takeIf { same { visibility } },
                weight = shared.weight?.takeIf { same { weightMeasure() } },
                dimensions = shared.dimensions?.takeIf { same { sizeMeasure() } },
                shipping = shared.shipping?.takeIf { same { shippingTags() } },
                extras = extras,
                emojis = description.emojis,
                imetas = description.imetas,
                clear = clear,
            )
        return ClassifiedTemplates.edit(child, changes, TimeUtils.nextCreatedAt(child.createdAt, now)).takeUnless { it.says(child) }
    }

    /** Whether publishing this template would say nothing [event] doesn't. */
    private fun EventTemplate<ClassifiedsEvent>.says(event: ClassifiedsEvent) = content == event.content && tags.asComparable() == event.tags.asComparable()

    /** Tags grouped by name: an edit may move a group, never the order inside one. */
    private fun TagArray.asComparable() = map { it.toList() }.filter { it.isNotEmpty() }.groupBy { it[0] }
}
