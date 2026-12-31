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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout

import androidx.compose.runtime.Immutable
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.VariantMatrix
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent

/** Why a value can't be picked together with what is picked already. */
enum class VariantUnavailable {
    /** The variation exists and is sold, ended or out of stock. */
    SOLD_OUT,

    /** The seller has no such combination. */
    NOT_OFFERED,
}

@Immutable
data class VariantValue(
    val value: String,
    val isPicked: Boolean,
    /** Null when it can be picked. */
    val unavailable: VariantUnavailable?,
)

/** One thing to choose. [name] is null when the variations name no option they differ in: then their own titles are the values. */
@Immutable
data class VariantChoice(
    val name: String?,
    val values: List<VariantValue>,
) {
    val picked: String? get() = values.firstOrNull { it.isPicked }?.value
}

/** What the buyer picked so far: a value by [VariantChoice.name]. */
typealias VariantPicks = Map<String?, String>

/**
 * The variations of a `variable` product as a buyer chooses among them. The options are the ones
 * the seller's own form reads ([VariantMatrix.read]); variations these don't tell apart are chosen
 * by their titles.
 */
@Immutable
class ListingVariants(
    parent: ClassifiedsEvent,
    val variations: List<ClassifiedsEvent>,
) {
    private class Entry(
        val product: ClassifiedsEvent,
        val values: Map<String?, String>,
    )

    private val options: List<Pair<String?, List<String>>>
    private val entries: List<Entry>

    init {
        val (named, _) = VariantMatrix.read(parent, variations)
        val keys = if (variations.isEmpty()) emptyList() else named.map { it.name }
        val byOption =
            variations.map { product ->
                val specs = product.specs()
                Entry(product, keys.associateWith { key -> specs.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value.orEmpty() })
            }
        val isTold = keys.isNotEmpty() && byOption.distinctBy { entry -> entry.values.values.map { it.lowercase() } }.size == byOption.size
        if (isTold) {
            entries = byOption
            options = named.map { option -> option.name to option.values }
        } else {
            val titles = uniqueTitles(variations)
            entries = variations.mapIndexed { index, product -> Entry(product, mapOf(null to titles[index])) }
            options = if (titles.isEmpty()) emptyList() else listOf(null to titles)
        }
    }

    val isEmpty: Boolean get() = entries.isEmpty()

    /** Whether any variation can be bought. */
    val isAnyForSale: Boolean get() = entries.any { it.product.isForSale() }

    /** The options with what [picks] leaves open. */
    fun choices(picks: VariantPicks): List<VariantChoice> =
        options.map { (name, values) ->
            VariantChoice(
                name = name,
                values =
                    values.map { value ->
                        val others = picks.filterKeys { it != name }
                        VariantValue(value, picks[name].same(value), unavailable(others + (name to value)))
                    },
            )
        }

    /** [picks] with [value] of [name] picked, or put back when it was. */
    fun pick(
        picks: VariantPicks,
        name: String?,
        value: String,
    ): VariantPicks = if (picks[name].same(value)) picks - name else picks + (name to value)

    /** The variation [picks] names once every option has a value. */
    fun find(picks: VariantPicks): ClassifiedsEvent? = if (options.any { (name, _) -> name !in picks }) null else matching(picks).firstOrNull()?.product

    /** The picks that name [product]; none for a listing that is not one of the variations. */
    fun picksOf(product: ClassifiedsEvent): VariantPicks =
        entries
            .firstOrNull { it.product.address() == product.address() }
            ?.values
            .orEmpty()

    /** Whether some variation has all of [picks]: a seller's edit may have taken it away. */
    fun holds(picks: VariantPicks): Boolean = picks.keys.all { name -> options.any { it.first == name } } && matching(picks).isNotEmpty()

    /** The options still without a value. */
    fun missing(picks: VariantPicks): List<String?> = options.map { it.first }.filter { it !in picks }

    /** The picks with the only variation there is, so nobody has to choose out of one. */
    fun initialPicks(): VariantPicks = entries.singleOrNull()?.values.orEmpty()

    private fun unavailable(picks: VariantPicks): VariantUnavailable? {
        val found = matching(picks)
        return when {
            found.isEmpty() -> VariantUnavailable.NOT_OFFERED
            found.none { it.product.isForSale() } -> VariantUnavailable.SOLD_OUT
            else -> null
        }
    }

    private fun matching(picks: VariantPicks) = entries.filter { entry -> picks.all { (name, value) -> entry.values[name].same(value) } }

    private fun String?.same(other: String) = this != null && equals(other, ignoreCase = true)

    private fun uniqueTitles(variations: List<ClassifiedsEvent>): List<String> {
        val seen = HashMap<String, Int>()
        return variations.map { product ->
            val title = product.title()?.trim()?.ifEmpty { null } ?: product.dTag()
            val times = (seen[title.lowercase()] ?: 0) + 1
            seen[title.lowercase()] = times
            if (times == 1) title else "$title ($times)"
        }
    }
}
