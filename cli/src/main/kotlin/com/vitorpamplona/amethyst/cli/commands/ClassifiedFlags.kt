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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.commons.nip99Classifieds.MarketCategory
import com.vitorpamplona.amethyst.commons.nip99Classifieds.normalized
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.BillingFrequency
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ListingForm
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ListingProblem
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.MarketCurrencies
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.Measure
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.PriceInput
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ShippingChoice
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.SpecRow
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.VariantMatrix
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.VariantOption
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.VariantRow
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.sides
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip99Classifieds.ProductImageMeta
import com.vitorpamplona.quartz.nip99Classifieds.collection.ProductCollectionEvent
import com.vitorpamplona.quartz.nip99Classifieds.shipping.ShippingOptionEvent
import com.vitorpamplona.quartz.nip99Classifieds.tags.ConditionTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.ProductFormat
import com.vitorpamplona.quartz.nip99Classifieds.tags.SpecTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.VisibilityTag

/** `"200 g"` as an amount and its unit. */
internal fun Args.measure(name: String): Measure? =
    flag(name)?.trim()?.ifEmpty { null }?.let { raw ->
        val number = raw.takeWhile { it.isDigit() || it == '.' }
        val unit = raw.drop(number.length).trim()
        requireNotNull(PriceInput.decimal(number)?.takeIf { unit.isNotEmpty() && unit.all(Char::isLetter) }?.let { Measure(it, unit) }) { "--$name expects an amount and a unit (200 g), got '$raw'" }
    }

/** `--price N` as a plain decimal in [currency]. */
internal fun Args.marketPrice(
    name: String,
    /** Null when it isn't known yet. Then the most permissive one judges here, and the form's own check follows. */
    currency: String?,
): String? =
    flag(name)?.let { raw ->
        val problem = PriceInput.problem(raw, currency ?: "BTC")
        require(problem == null) { "--$name expects a plain amount${currency?.let { " in $it" }.orEmpty()} (12.50), got '$raw': ${problem!!.name.lowercase().replace('_', ' ')}" }
        PriceInput.decimal(raw)
    }

internal fun Args.marketCurrency(): String? =
    flag("currency")?.trim()?.ifEmpty { null }?.let { raw ->
        MarketCurrencies.normalize(raw).also { require(MarketCurrencies.isCode(it)) { "--currency expects a code such as USD, EUR or SATS, got '$raw'" } }
    }

/** One of [kind] by its `naddr1…`, its coordinate or the `d` of one of [me]'s own. */
internal fun marketAddress(
    raw: String,
    kind: Int,
    me: HexKey,
    flag: String,
): Address = requireNotNull(RawEventSupport.resolveAddress(raw, kind, me)?.address?.normalized()) { "--$flag '$raw' does not name a kind $kind event" }

/**
 * The flags `classified publish` and `classified edit` share, read once and then laid over a
 * [ListingForm]: the app's own form, so both write the same listing. What was not given stays.
 */
internal class ClassifiedFlags(
    args: Args,
    knownCurrency: String? = null,
) {
    val title = args.flag("title")?.trim()
    val currency = args.marketCurrency()

    // The listing's own currency is not known yet in an edit; ListingForm.problems() checks again then.
    val price = args.marketPrice("price", currency ?: knownCurrency)
    private val frequency = args.flag("frequency")?.trim()
    private val summary = args.flag("summary")
    private val stock =
        args.flag("stock")?.trim()?.also { raw ->
            require(raw.isEmpty() || PriceInput.count(raw) != null) { "--stock expects a whole number of at least 0, got '$raw'" }
        }
    private val location = args.flag("location")
    private val category = args.flag("category")
    private val topics = args.flag("topic")
    private val condition =
        args.flag("condition")?.let { raw ->
            requireNotNull(ConditionTag.CONDITION.entries.firstOrNull { it.code == raw.lowercase() }) { "--condition expects $CONDITIONS, got '$raw'" }
        }
    private val images =
        args
            .urlListFlag("image")
            .takeIf { args.given("image") }
            ?.distinct()
            ?.map { ProductImageMeta(url = it) }
    private val format =
        args.flag("type")?.let { raw ->
            requireNotNull(ProductFormat.entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) }) { "--type expects physical|digital, got '$raw'" }
        }
    private val visibility =
        args.flag("visibility")?.let { raw ->
            requireNotNull(VisibilityTag.VISIBILITY.entries.firstOrNull { it.code == raw.trim().lowercase() }) { "--visibility expects on-sale|hidden|pre-order, got '$raw'" }
        }
    private val weight = args.measure("weight")
    private val clearWeight = args.flag("weight")?.isBlank() == true
    private val size =
        args.flag("dim")?.trim()?.let { raw ->
            if (raw.isEmpty()) return@let Measure("", "")
            val parts = raw.split(' ').filter { it.isNotEmpty() }
            val measure = if (parts.size == 2) Measure(parts[0], parts[1]) else null
            requireNotNull(measure?.takeIf { it.sides() != null }) { "--dim expects LxWxH and a unit (10x20x5 cm), got '$raw'" }
        }
    private val specs =
        args
            .flagAll("spec")
            .takeIf { args.given("spec") }
            ?.filter { it.isNotBlank() }
            ?.map { raw -> pair(raw, "spec").let { SpecRow(it.first, it.second) } }
    private val shipping = args.flagAll("shipping").takeIf { args.given("shipping") }?.filter { it.isNotBlank() }
    private val collections = args.listFlagOrNull("collection")

    /** `--collection` was given: the collections are brought in line even when the listing says so already. */
    val givesCollections = collections != null
    private val options =
        args.flagAll("option").takeIf { args.given("option") }?.filter { it.isNotBlank() }?.map { raw ->
            val (name, values) = pair(raw, "option")
            VariantOption(name, values.split(',').map { it.trim() }.filter { it.isNotEmpty() })
        }
    private val variants =
        args.flagAll("variant").map { raw ->
            val (label, values) = pair(raw, "variant")
            val cells = values.split(',', limit = 3).map { it.trim() }
            VariantFlag(label, cells[0], cells.getOrElse(1) { "" }, cells.getOrElse(2) { "" })
        }

    private class VariantFlag(
        val label: String,
        val price: String,
        val stock: String,
        val image: String,
    )

    val anyGiven =
        listOf(title, currency, price, frequency, summary, stock, location, category, topics, condition, images, format, visibility, weight, size, specs, shipping, collections, options)
            .any { it != null } || clearWeight || variants.isNotEmpty()

    private fun pair(
        raw: String,
        flag: String,
    ): Pair<String, String> {
        val name = raw.substringBefore('=').trim()
        val value = raw.substringAfter('=', "").trim()
        require(name.isNotEmpty() && value.isNotEmpty()) { "--$flag expects NAME=VALUE, got '$raw'" }
        return name to value
    }

    fun applyTo(
        form: ListingForm,
        me: HexKey,
    ): ListingForm {
        // The category is the first topic; `--category` replaces it and `--topic` the others.
        val oldTopics = form.topicList()
        val first = category?.trim() ?: oldTopics.firstOrNull()
        val stable = first?.let { MarketCategory.of(it) }
        val others = topics?.split(',')?.map { it.trim() } ?: oldTopics.drop(1)
        val retagged = category != null || topics != null
        val sides = size?.sides()
        val known = form.variants
        val newOptions = options ?: form.options
        var rows = if (options == null) known else requireNotNull(rowsOf(options, form)) { "the options make more than ${VariantMatrix.MAX_ROWS} variations" }
        variants.forEach { flag ->
            val index = rows.indexOfFirst { it.label().replace(" / ", "/").equals(flag.label, ignoreCase = true) || it.dTag == flag.label }
            require(index >= 0) { "--variant '${flag.label}' is not one of: ${rows.joinToString { it.label().replace(" / ", "/") }}" }
            rows = rows.toMutableList().also { it[index] = flag.applyTo(it[index]) }
        }
        return form.copy(
            title = title ?: form.title,
            price = price ?: form.price,
            // Given on the command line, it is what the seller means.
            priceToFix = form.priceToFix.takeIf { price == null },
            currency = currency ?: form.currency,
            frequency = if (frequency != null) frequency.ifEmpty { null }?.let { BillingFrequency.of(it)?.code ?: it } else form.frequency,
            summary = summary ?: form.summary,
            stock = stock ?: form.stock,
            location = location ?: form.location,
            condition = condition ?: form.condition,
            category = if (retagged) stable else form.category,
            topics = if (retagged) (listOfNotNull(first.takeIf { stable == null }) + others).filter { it.isNotEmpty() }.joinToString(", ") else form.topics,
            pictures = images ?: form.pictures,
            format = format ?: form.format,
            visibility = visibility ?: form.visibility,
            weight = if (clearWeight) "" else weight?.value ?: form.weight,
            weightUnit = weight?.unit ?: form.weightUnit,
            length = if (size == null) form.length else sides?.first.orEmpty(),
            width = if (size == null) form.width else sides?.second.orEmpty(),
            height = if (size == null) form.height else sides?.third.orEmpty(),
            sizeUnit = size?.unit?.ifEmpty { null } ?: form.sizeUnit,
            specs = specs ?: form.specs,
            shipping = shipping?.map { shippingChoice(it, me) } ?: form.shipping,
            collections = collections?.map { marketAddress(it, ProductCollectionEvent.KIND, me, "collection") } ?: form.collections,
            options = newOptions,
            variants = rows,
        )
    }

    /**
     * The rows of [form] under [options], and every combination that has none: the command line names
     * all of them, where the app's form knows which ones the seller took out. So an edit with the
     * options of a publish that came back incomplete sends what is missing. Null for too many.
     */
    private fun rowsOf(
        options: List<VariantOption>,
        form: ListingForm,
    ): List<VariantRow>? {
        val (named, loose) = (VariantMatrix.change(form.options, options, form.variants)?.rows ?: return null).partition { it.choices.isNotEmpty() }

        fun values(choices: List<SpecTag>) = choices.map { it.value.trim().lowercase() }
        val held = named.associateBy { values(it.choices) }
        val rows = loose + VariantMatrix.combinations(options).map { held[values(it)] ?: VariantRow(it) }
        return rows.takeUnless { it.size > VariantMatrix.MAX_ROWS && it.size > form.variants.size }
    }

    private fun VariantFlag.applyTo(row: VariantRow) =
        row.copy(
            price = price.ifEmpty { row.price },
            priceToFix = row.priceToFix.takeIf { price.isEmpty() },
            stock = stock.ifEmpty { row.stock },
            picture = image.ifEmpty { null }?.let { ProductImageMeta(it) } ?: row.picture,
        )

    private fun shippingChoice(
        raw: String,
        me: HexKey,
    ) = ShippingChoice(marketAddress(raw.substringBefore('='), ShippingOptionEvent.KIND, me, "shipping"), raw.substringAfter('=', "").trim())

    companion object {
        val CONDITIONS = ConditionTag.CONDITION.entries.joinToString("|") { it.code }

        /** `bad_args` for the first thing that keeps [form] from being published. */
        fun check(form: ListingForm) {
            val problems = form.problems()
            require(problems.isEmpty()) {
                when (problems.first()) {
                    ListingProblem.NO_TITLE -> "a listing needs a title"
                    ListingProblem.PRICE_MISSING -> "the listing has no price yet: give --price"
                    ListingProblem.PRICE_NOT_A_NUMBER, ListingProblem.PRICE_NEGATIVE -> "'${form.price}' is not a price buyers can read: give --price as a plain number"
                    ListingProblem.PRICE_FRACTION_OF_A_SAT -> "'${form.price}' is a fraction of a sat"
                    ListingProblem.PRICE_MAYBE_THOUSANDS -> "'${form.price}' may be thousands: give --price without a separator (1000), or with two decimals (1.00)"
                    ListingProblem.BAD_CURRENCY -> if (form.currency.isBlank()) "the price has no currency: give --currency" else "'${form.currency}' is not a currency code"
                    ListingProblem.BAD_STOCK -> "'${form.stock}' is not a stock"
                    ListingProblem.BAD_WEIGHT -> "'${form.weight}' is not a weight"
                    ListingProblem.BAD_DIMENSIONS -> "the dimensions are not three numbers"
                    ListingProblem.BAD_SHIPPING_EXTRA -> "--shipping OPTION=EXTRA takes a plain amount in ${form.currency}"
                    ListingProblem.INCOMPLETE_SPEC -> "a spec needs a name and a value"
                    ListingProblem.BAD_VARIANT_PRICE -> "--variant LABEL=PRICE,STOCK,IMAGE takes a plain price in ${form.currency}"
                    ListingProblem.BAD_VARIANT_STOCK -> "--variant LABEL=PRICE,STOCK,IMAGE takes a whole stock"
                    ListingProblem.NO_VARIANTS -> "--option expects NAME=VALUE,VALUE"
                    ListingProblem.BAD_OPTION_NAME -> "two options have the same name"
                }
            }
        }
    }
}
