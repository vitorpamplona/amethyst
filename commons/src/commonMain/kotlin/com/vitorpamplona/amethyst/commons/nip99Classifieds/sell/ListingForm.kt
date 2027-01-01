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
import com.vitorpamplona.amethyst.commons.nip99Classifieds.MarketCategory
import com.vitorpamplona.amethyst.commons.nip99Classifieds.actions.ClassifiedTemplates
import com.vitorpamplona.amethyst.commons.nip99Classifieds.actions.ClassifiedTemplates.Clear
import com.vitorpamplona.amethyst.commons.nip99Classifieds.normalized
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.ProductImageMeta
import com.vitorpamplona.quartz.nip99Classifieds.tags.ConditionTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.PriceTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.ProductFormat
import com.vitorpamplona.quartz.nip99Classifieds.tags.ProductType
import com.vitorpamplona.quartz.nip99Classifieds.tags.ProductTypeTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.ShippingOptionTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.SpecTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.VisibilityTag

/** One row of the listing's facts: "Material", "Oak". */
@Immutable
data class SpecRow(
    val name: String = "",
    val value: String = "",
) {
    fun isBlank() = name.isBlank() && value.isBlank()

    fun isComplete() = name.isNotBlank() && value.isNotBlank()
}

/** A shipping option attached to a listing, and what this product adds to its price ("" for nothing). */
@Immutable
data class ShippingChoice(
    val address: Address,
    val extraCost: String = "",
)

/** What stops a form from being published, with the field to point at. */
enum class ListingProblem {
    NO_TITLE,
    PRICE_MISSING,
    PRICE_NOT_A_NUMBER,
    PRICE_NEGATIVE,
    PRICE_FRACTION_OF_A_SAT,
    PRICE_MAYBE_THOUSANDS,
    BAD_CURRENCY,
    BAD_STOCK,
    BAD_WEIGHT,
    BAD_DIMENSIONS,
    BAD_SHIPPING_EXTRA,
    INCOMPLETE_SPEC,
    BAD_VARIANT_PRICE,
    BAD_VARIANT_STOCK,
    NO_VARIANTS,

    /** An option without a name, or two with the same one. */
    BAD_OPTION_NAME,
}

/**
 * Everything a seller fills in for a listing, as typed. Immutable: the screen's ViewModel holds the
 * current one, and an edit is the difference between two ([changesSince]), so saving touches only
 * what the seller changed and every tag another app wrote stays.
 */
@Immutable
data class ListingForm(
    /** The listing's `d`, kept from the first draft to every later edit. */
    val dTag: String = ClassifiedTemplates.newId(),
    val title: String = "",
    val description: String = "",
    val price: String = "",
    val currency: String = ClassifiedTemplates.SATS,
    /** A [BillingFrequency] code, or whatever another app wrote; null for a one-time price. */
    val frequency: String? = null,
    val summary: String = "",
    val stock: String = "",
    /** Null when an existing listing doesn't say. */
    val format: ProductFormat? = ProductFormat.PHYSICAL,
    val condition: ConditionTag.CONDITION? = null,
    val category: MarketCategory? = null,
    /** Categories beside [category], as typed: separated by commas. */
    val topics: String = "",
    val location: String = "",
    val specs: List<SpecRow> = emptyList(),
    val weight: String = "",
    val weightUnit: String = "g",
    val length: String = "",
    val width: String = "",
    val height: String = "",
    val sizeUnit: String = "cm",
    val visibility: VisibilityTag.VISIBILITY = VisibilityTag.VISIBILITY.ON_SALE,
    val shipping: List<ShippingChoice> = emptyList(),
    val collections: List<Address> = emptyList(),
    val pictures: List<ProductImageMeta> = emptyList(),
    val options: List<VariantOption> = emptyList(),
    val variants: List<VariantRow> = emptyList(),
    /** The product this listing is itself a variation of; its own page edits it like any other. */
    val parent: Address? = null,
    /** A product with options whose variations are not on this device: it stays one. */
    val hasUnseenVariations: Boolean = false,
    /** Facts of the product that its published variations don't agree on ([VariantMatrix.unevenFacts]). */
    private val unevenFacts: List<VariantOption> = emptyList(),
    /** The category's tag as the listing writes it, when that is an old localized label. */
    val oldCategoryTag: String? = null,
    /** The published price while no buyer's app can read it ([PublishedPrice]): it can't be saved as it is. */
    val priceToFix: String? = null,
    val isPriceUnreadable: Boolean = false,
) {
    val isPriceUnfixed: Boolean get() = priceToFix != null && price == priceToFix

    val hasOptions: Boolean get() = options.isNotEmpty() || variants.isNotEmpty()

    fun problems(): Set<ListingProblem> =
        buildSet {
            if (title.isBlank()) add(ListingProblem.NO_TITLE)
            when (PriceInput.problem(price, currency)) {
                AmountProblem.MISSING -> {
                    if (!hasOptions || variants.any { it.price.isBlank() }) add(ListingProblem.PRICE_MISSING)
                }

                AmountProblem.NOT_A_NUMBER -> {
                    add(ListingProblem.PRICE_NOT_A_NUMBER)
                }

                AmountProblem.NEGATIVE -> {
                    add(ListingProblem.PRICE_NEGATIVE)
                }

                AmountProblem.FRACTION_OF_A_SAT -> {
                    add(ListingProblem.PRICE_FRACTION_OF_A_SAT)
                }

                AmountProblem.MAYBE_THOUSANDS -> {
                    add(ListingProblem.PRICE_MAYBE_THOUSANDS)
                }

                null -> {
                    if (isPriceUnfixed) add(ListingProblem.PRICE_NOT_A_NUMBER)
                }
            }
            if (currency.isBlank() || !MarketCurrencies.isCode(MarketCurrencies.normalize(currency))) add(ListingProblem.BAD_CURRENCY)
            if (!hasOptions && stock.isNotBlank() && PriceInput.count(stock) == null) add(ListingProblem.BAD_STOCK)
            if (weight.isNotBlank() && PriceInput.decimal(weight) == null) add(ListingProblem.BAD_WEIGHT)
            val sides = listOf(length, width, height)
            if (sides.any { it.isNotBlank() } && sides.any { PriceInput.decimal(it) == null }) add(ListingProblem.BAD_DIMENSIONS)
            if (shipping.any { it.extraCost.isNotBlank() && PriceInput.problem(it.extraCost, currency) != null }) add(ListingProblem.BAD_SHIPPING_EXTRA)
            if (specs.any { !it.isBlank() && !it.isComplete() }) add(ListingProblem.INCOMPLETE_SPEC)
            if (variants.any { it.isPriceUnfixed || (it.price.isNotBlank() && PriceInput.problem(it.price, currency) != null) }) add(ListingProblem.BAD_VARIANT_PRICE)
            if (variants.any { it.stock.isNotBlank() && PriceInput.count(it.stock) == null }) add(ListingProblem.BAD_VARIANT_STOCK)
            if (options.isNotEmpty() && variants.isEmpty()) add(ListingProblem.NO_VARIANTS)
            if (!VariantMatrix.areNamed(options)) add(ListingProblem.BAD_OPTION_NAME)
        }

    fun isPublishable() = problems().isEmpty()

    /** Nothing worth keeping as a draft. */
    fun isBlank() =
        title.isBlank() && description.isBlank() && price.isBlank() && summary.isBlank() && location.isBlank() &&
            pictures.isEmpty() && specs.all { it.isBlank() } && variants.isEmpty()

    fun topicList(): List<String> =
        (listOfNotNull(category?.tag) + topics.split(',', '\n').map { it.trim().removePrefix("#").trim() }.filter { it.isNotEmpty() })
            .distinctBy { it.lowercase() }

    /** The price as published. A product with options that names none starts at its cheapest variation. */
    fun priceTag(): PriceTag {
        val amount = PriceInput.decimal(price) ?: if (price.isBlank()) cheapestVariant() ?: price else price
        return PriceTag(amount.trim(), MarketCurrencies.normalize(currency), frequency)
    }

    private fun cheapestVariant(): String? =
        variants
            .mapNotNull { PriceInput.decimal(it.price) }
            .minByOrNull { it.toDouble() }

    fun productType() =
        when {
            parent != null -> ProductTypeTag(ProductType.VARIATION, format)
            hasOptions || hasUnseenVariations -> ProductTypeTag(ProductType.VARIABLE, format)
            format == null -> null
            else -> ProductTypeTag(ProductType.SIMPLE, format)
        }

    fun specTags() = specs.filter { it.isComplete() }.map { SpecTag(it.name.trim(), it.value.trim()) }

    /** What the variations say of a fact they don't agree on, until the seller changes it: that makes them agree. */
    fun unevenSpecs(): List<VariantOption> = unevenFacts.filter { fact -> specTags().any { it.key.equals(fact.name, ignoreCase = true) && it.value == fact.values.first() } }

    fun weightMeasure() = PriceInput.decimal(weight)?.let { Measure(it, weightUnit) }

    fun sizeMeasure(): Measure? {
        val sides = listOf(length, width, height).map { PriceInput.decimal(it) ?: return null }
        return Measure(sides.joinToString("x"), sizeUnit)
    }

    fun shippingTags() = if (format == ProductFormat.DIGITAL) emptyList() else shipping.map { ShippingOptionTag(it.address, PriceInput.decimal(it.extraCost)?.takeIf { extra -> extra.any { c -> c in '1'..'9' } }) }

    /** The whole form as a new listing. A draft may hold values that can't be published yet. */
    fun toListing(
        extras: ClassifiedTemplates.Extras = ClassifiedTemplates.Extras(),
        createdAt: Long? = null,
    ): ClassifiedTemplates.Listing {
        val price = priceTag()
        return ClassifiedTemplates.Listing(
            title = title.trim(),
            priceSats = price.amount,
            description = description,
            location = location.trim(),
            condition = condition,
            pictures = pictures,
            geohash = extras.geohash,
            zapRaiserAmount = extras.zapRaiserAmount,
            zapSplits = extras.zapSplits,
            contentWarning = extras.contentWarning,
            expiration = extras.expiration,
            currency = price.currency ?: ClassifiedTemplates.SATS,
            frequency = frequency,
            summary = summary.trim().ifEmpty { null },
            stock = if (hasOptions) null else PriceInput.count(stock),
            dTag = dTag,
            topics = topicList(),
            type = productType()?.type,
            format = format,
            // On sale is what an absent tag means.
            visibility = visibility.takeIf { it != VisibilityTag.VISIBILITY.ON_SALE },
            specs = specTags(),
            weight = weightMeasure(),
            dimensions = sizeMeasure(),
            shipping = shippingTags(),
            collections = collections,
            parent = parent,
            createdAt = createdAt,
        )
    }

    /**
     * What the seller changed since [before], the form as it was filled from the listing. A field
     * they left alone is not in it, so its tag is republished as it was written.
     */
    fun changesSince(before: ListingForm): ClassifiedTemplates.Changes {
        fun <T> changed(read: ListingForm.() -> T): T? = read(this).takeIf { it != read(before) }

        fun <T> cleared(read: ListingForm.() -> T?) = read(this) == null && read(before) != null
        return ClassifiedTemplates.Changes(
            title = changed { title.trim() },
            // A price no app reads is written again, whatever it says now.
            price = changed { priceTag() } ?: priceTag().takeIf { before.isPriceUnreadable },
            description = changed { description },
            location = changed { location.trim() },
            condition = changed { condition },
            // By address: a picture read back from a draft is the same one.
            pictures = pictures.takeIf { new -> new.map { it.url } != before.pictures.map { it.url } },
            summary = changed { summary.trim() },
            stock = changed { publishedStock() },
            // Saving also trades an old localized category for its stable tag.
            topics = changed { topicList() } ?: topicList().takeIf { before.oldCategoryTag != null },
            // Without its options and with no format to say, it still has to stop being `variable`: that one can't be bought.
            type = changed { productType() } ?: ProductTypeTag(ProductType.SIMPLE, null).takeIf { productType() == null && before.productType()?.isVariable() == true },
            visibility = changed { visibility },
            specs = changed { specTags() },
            weight = changed { weightMeasure() },
            dimensions = changed { sizeMeasure() },
            shipping = changed { shippingTags() },
            collections = changed { collections },
            clear =
                buildSet {
                    if (cleared { condition }) add(Clear.CONDITION)
                    if (cleared { publishedStock() }) add(Clear.STOCK)
                    if (cleared { weightMeasure() }) add(Clear.WEIGHT)
                    if (cleared { sizeMeasure() }) add(Clear.DIMENSIONS)
                },
        )
    }

    private fun publishedStock(): Long? = if (hasOptions) null else PriceInput.count(stock)

    companion object {
        /**
         * The form for [listing], with [variations] (its children) as rows. Used to edit it, to
         * duplicate it, and to reopen a draft, whose half-typed values come back as they were.
         */
        fun of(
            listing: ClassifiedsEvent,
            variations: List<ClassifiedsEvent> = emptyList(),
        ): ListingForm {
            val price = PublishedPrice.of(listing.tags)
            val own = ClassifiedTemplates.ownTopics(listing)
            val category = own.firstNotNullOfOrNull { MarketCategory.of(it) }
            val categoryTag = own.firstOrNull { MarketCategory.of(it) != null }
            val weight = listing.tags.measure(ClassifiedTemplates.WEIGHT)
            val size = listing.tags.measure(ClassifiedTemplates.DIMENSIONS)
            val sides = size?.sides()
            val (options, rows) = VariantMatrix.read(listing, variations)
            val uneven = if (variations.isEmpty()) emptyList() else VariantMatrix.unevenFacts(listing, options, rows)
            val unevenNames = uneven.map { it.name.lowercase() }
            return ListingForm(
                dTag = listing.dTag(),
                title = listing.title().orEmpty(),
                description = listing.content,
                price = price.text,
                currency = price.currency,
                frequency = price.frequency,
                // A draft's half-typed price is the seller's own, and still judged as typed.
                priceToFix = price.needsFix,
                isPriceUnreadable = price.isUnreadable,
                summary = listing.summary().orEmpty(),
                stock = listing.stock()?.toString().orEmpty(),
                format = listing.productType()?.format,
                condition = listing.conditionValid(),
                category = category,
                topics = own.filter { it != categoryTag }.joinToString(", "),
                location = listing.location().orEmpty(),
                specs = listing.specs().map { SpecRow(it.key, it.value) },
                weight = weight?.value.orEmpty(),
                weightUnit = weight?.unit?.ifEmpty { null } ?: "g",
                length = sides?.first.orEmpty(),
                width = sides?.second.orEmpty(),
                height = sides?.third.orEmpty(),
                sizeUnit = size?.unit?.ifEmpty { null } ?: "cm",
                visibility = listing.visibility() ?: VisibilityTag.VISIBILITY.ON_SALE,
                shipping = listing.shippingOptions().map { ShippingChoice(it.address.normalized(), it.extraCost.orEmpty()) }.distinctBy { it.address },
                collections = listing.collections().map { it.normalized() }.distinct(),
                // The same picture twice shows once, and stays as it is written until the pictures change.
                pictures = listing.imageMetas().distinctBy { it.url },
                options = options - uneven.toSet(),
                variants = if (uneven.isEmpty()) rows else rows.map { row -> row.copy(choices = row.choices.filter { it.key.lowercase() !in unevenNames }) },
                unevenFacts =
                    uneven.map { fact ->
                        val own = listing.specs().first { it.key.equals(fact.name, ignoreCase = true) }
                        VariantOption(own.key.trim(), (listOf(own.value.trim()) + fact.values).distinctBy { it.lowercase() })
                    },
                parent = listing.parentProduct()?.normalized(),
                hasUnseenVariations = listing.productType()?.type == ProductType.VARIABLE && rows.isEmpty() && options.isEmpty(),
                oldCategoryTag = categoryTag?.takeIf { category != null && !it.equals(category.tag, ignoreCase = true) },
            )
        }
    }
}
