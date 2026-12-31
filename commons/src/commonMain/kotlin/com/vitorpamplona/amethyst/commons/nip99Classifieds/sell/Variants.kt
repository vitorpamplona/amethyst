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
import com.vitorpamplona.amethyst.commons.nip99Classifieds.actions.ClassifiedTemplates
import com.vitorpamplona.amethyst.commons.nip99Classifieds.normalized
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.ProductImageMeta
import com.vitorpamplona.quartz.nip99Classifieds.tags.SpecTag

/** One thing a buyer picks: "Size", with "S", "M" and "L". */
@Immutable
data class VariantOption(
    val name: String,
    val values: List<String> = emptyList(),
)

/** One purchasable combination of the options, a listing of its own once published. */
@Immutable
data class VariantRow(
    /** The value of each option, in the options' order; empty for another app's variation that names none. */
    val choices: List<SpecTag>,
    /** Blank for the product's own price. */
    val price: String = "",
    val stock: String = "",
    /** Null for the product's own pictures. */
    val picture: ProductImageMeta? = null,
    /** The variation listing's `d`, given once and kept for its whole life. */
    val dTag: String = ClassifiedTemplates.newId(),
    /** What another app called it, for a variation without [choices]. */
    val name: String = "",
    /** Its published price while no buyer's app can read it, as in [ListingForm.priceToFix]. */
    val priceToFix: String? = null,
) {
    val isPriceUnfixed: Boolean get() = priceToFix != null && price == priceToFix

    fun label(): String = choices.joinToString(" / ") { it.value }.ifEmpty { name }
}

/** Turns options into variation rows, and back. */
object VariantMatrix {
    /** Past this a product is a catalog: every combination is an event to sign. */
    const val MAX_ROWS = 60

    private fun SpecTag.same(other: SpecTag) = key.trim().equals(other.key.trim(), ignoreCase = true) && value.trim().equals(other.value.trim(), ignoreCase = true)

    private fun List<SpecTag>.sameAs(other: List<SpecTag>) = size == other.size && holds(other)

    private fun List<SpecTag>.holds(other: List<SpecTag>) = other.all { wanted -> any { it.same(wanted) } }

    /** Every combination of [options]; an option still without a name or a value is not one yet. */
    fun combinations(options: List<VariantOption>): List<List<SpecTag>> {
        val ready = options.filter { it.name.isNotBlank() && it.values.any { value -> value.isNotBlank() } }
        if (ready.isEmpty()) return emptyList()
        return ready.fold(listOf(emptyList())) { rows, option ->
            rows.flatMap { row ->
                option.values
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .distinctBy { it.lowercase() }
                    .map { row + SpecTag(option.name.trim(), it) }
            }
        }
    }

    fun isTooMany(options: List<VariantOption>) = options.fold(1L) { total, option -> (total * option.values.count { it.isNotBlank() }.coerceAtLeast(1)).coerceAtMost(Int.MAX_VALUE.toLong()) } > MAX_ROWS

    /**
     * The rows for [options], keeping what [known] already says: a combination that was there keeps
     * its price, stock, picture and `d`. [known] is every row this form has held, so a value removed
     * and typed again comes back as the same listing. When an option is added, each row moves to
     * the first combination that has its choices ("S" becomes "S / Red"), so published variations
     * change instead of being replaced.
     */
    fun rows(
        options: List<VariantOption>,
        known: List<VariantRow>,
    ): List<VariantRow> {
        val loose = known.filter { it.choices.isEmpty() }.distinctBy { it.dTag }
        val named = known.filter { it.choices.isNotEmpty() }
        val taken = HashSet<String>()
        val wanted = combinations(options)
        val exact =
            wanted.map { choices ->
                named.lastOrNull { it.dTag !in taken && it.choices.sameAs(choices) }?.also { taken.add(it.dTag) }?.copy(choices = choices)
            }
        val rows =
            wanted.mapIndexed { index, choices ->
                exact[index]
                    ?: named.lastOrNull { it.dTag !in taken && choices.size > it.choices.size && choices.holds(it.choices) }?.also { taken.add(it.dTag) }?.copy(choices = choices)
                    ?: VariantRow(choices)
            }
        return loose + rows
    }

    /**
     * The options and rows of a published product. The options are the specs its [variations] all
     * name and don't all share; one shared by every variation ("Material: cotton") is a plain fact.
     */
    fun read(
        parent: ClassifiedsEvent,
        variations: List<ClassifiedsEvent>,
    ): Pair<List<VariantOption>, List<VariantRow>> {
        if (variations.isEmpty()) return readDraft(parent)
        val children = variations.sortedWith(compareBy({ it.publishedAt() ?: it.createdAt }, { it.dTag() }))
        val parentSpecs = parent.specs()
        val keys =
            children
                .first()
                .specs()
                .map { it.key }
                .distinctBy { it.lowercase() }
                .filter { key -> children.all { child -> child.spec(key) != null } }
                .filter { key ->
                    val values = children.mapNotNull { it.spec(key)?.value?.lowercase() }.distinct()
                    values.size > 1 || (children.size == 1 && parentSpecs.none { it.key.equals(key, ignoreCase = true) })
                }
        val options = keys.map { key -> VariantOption(key, children.mapNotNull { it.spec(key)?.value }.distinctBy { it.lowercase() }) }
        val parentPrice = PublishedPrice.of(parent.tags).text
        val rows =
            children.map { child ->
                val price = PublishedPrice.of(child.tags)
                VariantRow(
                    choices = keys.mapNotNull { child.spec(it) },
                    price = price.text.takeIf { it != parentPrice }.orEmpty(),
                    priceToFix = price.needsFix?.takeIf { it != parentPrice },
                    stock = child.stock()?.toString().orEmpty(),
                    picture = child.imageMetas().firstOrNull()?.takeIf { child.images() != parent.images() },
                    dTag = child.dTag(),
                    name = child.title().orEmpty(),
                )
            }
        return options to rows
    }

    private fun ClassifiedsEvent.spec(key: String): SpecTag? = specs().firstOrNull { it.key.equals(key, ignoreCase = true) }

    // A draft is one private event, so its unpublished variations travel inside it. Never published.

    private const val DRAFT_TAG = "amethyst_variant"
    private const val DRAFT_OPTION_TAG = "amethyst_option"

    private const val DRAFT_OF_AN_EDIT_TAG = "amethyst_edit"

    /** [isAnEdit]: the listing is published already, so the draft must never become a second one. */
    fun draftTags(
        form: ListingForm,
        isAnEdit: Boolean = false,
    ): List<Array<String>> =
        (if (isAnEdit) listOf(arrayOf(DRAFT_OF_AN_EDIT_TAG, "1")) else emptyList()) +
            form.options.map { arrayOf(DRAFT_OPTION_TAG, it.name) + it.values } +
            form.variants.map { row ->
                arrayOf(DRAFT_TAG, row.dTag, row.price, row.stock, row.picture?.url.orEmpty(), row.name) + row.choices.flatMap { listOf(it.key, it.value) }
            }

    fun isDraftOfAnEdit(draft: ClassifiedsEvent) = draft.tags.any { it.size > 1 && it[0] == DRAFT_OF_AN_EDIT_TAG }

    private fun readDraft(draft: ClassifiedsEvent): Pair<List<VariantOption>, List<VariantRow>> {
        val options = draft.tags.filter { it.size > 1 && it[0] == DRAFT_OPTION_TAG }.map { VariantOption(it[1], it.drop(2)) }
        val rows =
            draft.tags.filter { it.size > 5 && it[0] == DRAFT_TAG }.map { tag ->
                VariantRow(
                    choices =
                        tag
                            .drop(6)
                            .chunked(2)
                            .filter { it.size == 2 }
                            .map { SpecTag(it[0], it[1]) },
                    price = tag[2],
                    stock = tag[3],
                    picture = tag[4].ifEmpty { null }?.let { ProductImageMeta(it) },
                    dTag = tag[1],
                    name = tag[5],
                )
            }
        return options to rows
    }

    /** Whether [child] is a variation of [parent]. */
    fun isVariationOf(
        child: ClassifiedsEvent,
        parent: ClassifiedsEvent,
    ) = child.pubKey == parent.pubKey && child.parentProduct()?.normalized() == parent.address()
}
