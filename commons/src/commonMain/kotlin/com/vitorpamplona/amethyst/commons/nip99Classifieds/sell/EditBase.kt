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

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent

/**
 * The published events an unfinished edit was started from: the product and its variations, `d` to
 * event id. The draft keeps it, because by the time it is opened again another device may have
 * changed the product, and saving the draft would undo that.
 */
class EditBase(
    val ids: Map<String, HexKey>,
) {
    /** Whether [now] is not what the edit was started from. */
    fun isOutdated(now: PublishedListing): Boolean = of(now).ids != ids

    /**
     * [form] with the variations [now] has that didn't exist when the edit began: the seller never
     * saw them in it, so leaving them out was no decision to delete them.
     */
    fun withAdded(
        form: ListingForm,
        now: PublishedListing,
    ): ListingForm {
        val added = now.form.variants.filter { row -> row.dTag !in ids && form.variants.none { it.dTag == row.dTag } }
        if (added.isEmpty()) return form
        val options =
            now.form.options.fold(form.options) { options, option ->
                val index = options.indexOfFirst { it.name.trim().equals(option.name.trim(), ignoreCase = true) }
                if (index < 0) {
                    options + option
                } else {
                    val held = options[index]
                    options.toMutableList().also { it[index] = held.copy(values = (held.values + option.values).distinctBy { value -> value.trim().lowercase() }) }
                }
            }
        return form.copy(options = options, variants = form.variants + added)
    }

    /** This base once the variations [now] added are in the form too. */
    fun including(now: PublishedListing) = EditBase(of(now).ids + ids)

    fun toTags(): List<Array<String>> = ids.map { arrayOf(TAG, it.key, it.value) }

    companion object {
        private const val TAG = "amethyst_edit"

        fun of(published: PublishedListing) = EditBase((published.variations + published.event).associate { it.dTag() to it.id })

        /** Null for the draft of a new product. */
        fun of(draft: ClassifiedsEvent): EditBase? = of(draft.tags)

        private fun of(tags: TagArray): EditBase? =
            tags
                .filter { it.size > 2 && it[0] == TAG }
                .associate { it[1] to it[2] }
                .ifEmpty { null }
                ?.let(::EditBase)
    }
}
