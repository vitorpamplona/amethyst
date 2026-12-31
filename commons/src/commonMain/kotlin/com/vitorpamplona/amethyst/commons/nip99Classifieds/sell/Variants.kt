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

    private fun String.same(other: String) = trim().equals(other.trim(), ignoreCase = true)

    private fun List<SpecTag>.sameAs(other: List<SpecTag>) = size == other.size && indices.all { this[it].key.same(other[it].key) && this[it].value.same(other[it].value) }

    /** The values of an option as they make rows: no blanks, and one written twice is one. */
    private fun VariantOption.choices() = values.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }

    /** Every combination of [options]; an option without a value is not one yet. */
    fun combinations(options: List<VariantOption>): List<List<SpecTag>> {
        val ready = options.filter { it.choices().isNotEmpty() }
        if (ready.isEmpty()) return emptyList()
        return ready.fold(listOf(emptyList())) { rows, option -> rows.flatMap { row -> option.choices().map { row + SpecTag(option.name.trim(), it) } } }
    }

    /** Whether every option with a value has a name of its own: two called "Size" would be one to a buyer. */
    fun areNamed(options: List<VariantOption>): Boolean {
        val names = options.filter { it.choices().isNotEmpty() }.map { it.name.trim().lowercase() }
        return names.none { it.isEmpty() } && names.distinct().size == names.size
    }

    /** The rows of a form after its options changed. */
    class Rows(
        val rows: List<VariantRow>,
        /** Rows no longer offered: a value taken out and typed again is the same listing. */
        val dropped: List<VariantRow>,
    )

    /** The rows of a product that had no options. */
    fun rows(options: List<VariantOption>): List<VariantRow> = change(emptyList(), options, emptyList())?.rows.orEmpty()

    /**
     * What becomes of [rows] when their options go from [before] to [after]; null when that makes
     * more than [MAX_ROWS]. A row is a published listing, so it lives on through a new name of its
     * option or of its value, told by position, with its price, stock, picture and `d`. An option
     * added gives each row its first value. Only the combinations of a value that is new are
     * created, never the others the seller doesn't have.
     */
    fun change(
        before: List<VariantOption>,
        after: List<VariantOption>,
        rows: List<VariantRow>,
        dropped: List<VariantRow> = emptyList(),
    ): Rows? {
        val (named, loose) = rows.partition { it.choices.isNotEmpty() }
        val moves = Moves(before, after)
        // Checked before combining: a pasted list of values can make millions.
        if (after.fold(1L) { total, option -> (total * option.choices().size.coerceAtLeast(1)).coerceAtMost(MAX_COMBINED) } >= MAX_COMBINED) return null

        val carried = LinkedHashMap<List<String>, VariantRow>()
        val gone = ArrayList<VariantRow>()
        named.forEach { row ->
            val choices = moves.carry(row.choices)
            val key = choices?.map { it.value.lowercase() }
            if (key == null || key in carried) gone.add(moves.rename(row)) else carried[key] = row.copy(choices = choices)
        }
        val spare = (dropped.map(moves::rename) + gone).toMutableList()
        val offered =
            combinations(after).mapNotNull { choices ->
                carried[choices.map { it.value.lowercase() }]
                    ?: if (moves.isNew(choices, hadRows = named.isNotEmpty())) {
                        spare.lastOrNull { it.choices.sameAs(choices) }?.also(spare::remove)?.copy(choices = choices) ?: VariantRow(choices)
                    } else {
                        null
                    }
            }
        val all = loose + offered
        return if (all.size > MAX_ROWS && all.size > rows.size) null else Rows(all, spare)
    }

    private const val MAX_COMBINED = 10_000L

    /** Which option and value of [before] each one of [after] was. */
    private class Moves(
        before: List<VariantOption>,
        after: List<VariantOption>,
    ) {
        private class Option(
            val name: String,
            val values: List<String>,
        )

        private val old = before.map { Option(it.name.trim(), it.choices()) }
        private val new = after.map { Option(it.name.trim(), it.choices()) }
        private val oldReady = old.indices.filter { old[it].values.isNotEmpty() }
        private val newReady = new.indices.filter { new[it].values.isNotEmpty() }

        /** The index in [old] of each of [new], or null for an option that wasn't there. */
        private val source: List<Int?> = sources()

        private fun sources(): List<Int?> {
            val found = arrayOfNulls<Int>(new.size)
            val free = old.indices.toMutableSet()

            fun match(
                index: Int,
                from: Int?,
            ) {
                if (found[index] == null && from != null && free.remove(from)) found[index] = from
            }
            new.indices.forEach { i -> match(i, i.takeIf { old.getOrNull(it)?.name?.same(new[i].name) == true }) }
            new.indices.forEach { i -> match(i, free.firstOrNull { old[it].name.same(new[i].name) }) }
            // Another name in the same place: the same option, unless it shares no value either.
            if (old.size == new.size) {
                new.indices.filter { found[it] == null }.zip(free.sorted()).forEach { (i, j) ->
                    if (old[j].values.isEmpty() || new[i].values.any { value -> old[j].values.any { it.same(value) } }) match(i, j)
                }
            }
            return found.toList()
        }

        /** The value of option [index] that [value] is now; null when it was taken out. */
        private fun valueNow(
            index: Int,
            value: String,
        ): String? {
            val now = new[index].values
            now.firstOrNull { it.same(value) }?.let { return it }
            val was = old[source[index] ?: return null].values
            if (was.size != now.size) return null
            return now.getOrNull(was.indexOfFirst { it.same(value) })?.takeIf { renamed -> was.none { it.same(renamed) } }
        }

        /** [choices] by the index of their option in [old]; null when they are of other options. */
        private fun byOption(choices: List<SpecTag>): Map<Int, String>? {
            if (choices.size == oldReady.size && choices.indices.all { choices[it].key.same(old[oldReady[it]].name) }) {
                return oldReady.withIndex().associate { (at, option) -> option to choices[at].value }
            }
            return choices.associate { choice -> (old.indices.firstOrNull { old[it].name.same(choice.key) } ?: return null) to choice.value }
        }

        /** The choices of a row now; null when one of its values was taken out. */
        fun carry(choices: List<SpecTag>): List<SpecTag>? {
            val was = byOption(choices).orEmpty()
            return newReady
                .map { index ->
                    val value = source[index]?.let(was::get)
                    SpecTag(new[index].name, if (value == null) new[index].values.first() else valueNow(index, value) ?: return null)
                }.ifEmpty { null }
        }

        /** A row that isn't offered, under the names its options and values have now, so it is found again. */
        fun rename(row: VariantRow): VariantRow {
            val was = byOption(row.choices) ?: return row
            if (was.keys.any { it !in source }) return row
            val now = newReady.map { index -> SpecTag(new[index].name, source[index]?.let(was::get)?.let { valueNow(index, it) ?: it } ?: new[index].values.first()) }
            return if (now.isEmpty()) row else row.copy(choices = now)
        }

        /** Whether [choices] have a value the seller just added. Without rows, everything is new. */
        fun isNew(
            choices: List<SpecTag>,
            hadRows: Boolean,
        ): Boolean =
            newReady.withIndex().any { (at, index) ->
                val value = choices[at].value
                val was = source[index]?.let { old[it].values }.orEmpty()
                if (was.isEmpty()) {
                    !hadRows || !value.same(new[index].values.first())
                } else {
                    was.none { valueNow(index, it)?.same(value) == true }
                }
            }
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

    /**
     * The options of [rows] that [parent] names as a fact of its own, and that no two rows need to
     * be told apart: a fact ("Material") the seller was changing when some of the variations failed.
     * The events of another app whose product happens to name one of its options look the same, so
     * the seller is told instead of anything being changed for them.
     */
    fun unevenFacts(
        parent: ClassifiedsEvent,
        options: List<VariantOption>,
        rows: List<VariantRow>,
    ): List<VariantOption> {
        fun told(without: List<VariantOption>) = rows.distinctBy { row -> row.choices.filter { choice -> without.none { it.name.same(choice.key) } }.map { it.value.lowercase() } }.size
        return options.fold(emptyList()) { uneven, option ->
            if (parent.spec(option.name) != null && told(uneven + option) == told(emptyList())) uneven + option else uneven
        }
    }

    private fun ClassifiedsEvent.spec(key: String): SpecTag? = specs().firstOrNull { it.key.equals(key, ignoreCase = true) }

    // A draft is one private event, so its unpublished variations travel inside it. Never published.

    private const val DRAFT_TAG = "amethyst_variant"
    private const val DRAFT_OPTION_TAG = "amethyst_option"

    /** Never published: [base] is what the draft edits, so it can't become a second product. */
    fun draftTags(
        form: ListingForm,
        base: EditBase? = null,
    ): List<Array<String>> =
        base?.toTags().orEmpty() +
            form.options.map { arrayOf(DRAFT_OPTION_TAG, it.name) + it.values } +
            form.variants.map { row ->
                arrayOf(DRAFT_TAG, row.dTag, row.price, row.stock, row.picture?.url.orEmpty(), row.name) + row.choices.flatMap { listOf(it.key, it.value) }
            }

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
