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
package com.vitorpamplona.amethyst.commons.nip99Classifieds

import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.collection.ProductCollectionEvent
import com.vitorpamplona.quartz.nip99Classifieds.tags.ConditionTag

/** `["weight", "454", "g"]` as "454 g"; the bare number when the unit is missing. */
fun ClassifiedsEvent.packageWeight(): String? = measure("weight")

/** `["dim", "40x40x10", "cm"]` as "40 × 40 × 10 cm". */
fun ClassifiedsEvent.packageDimensions(): String? = measure("dim")?.replace(DIMENSION_SEPARATOR, "$1 × ")

private val DIMENSION_SEPARATOR = Regex("""(\d)\s*[xX*×]\s*(?=[\d.])""")

private fun ClassifiedsEvent.measure(name: String): String? {
    val tag = tags.firstOrNull { it.size > 1 && it[0] == name && it[1].isNotBlank() } ?: return null
    return listOfNotNull(tag[1].trim(), tag.getOrNull(2)?.trim()?.ifEmpty { null }).joinToString(" ")
}

/** The condition NIP-99's composer offers, in any case ("New"); null for a seller's own words. */
fun ClassifiedsEvent.knownCondition(): ConditionTag.CONDITION? = condition()?.trim()?.lowercase()?.let { ConditionTag.CONDITION.parse(it) }

/**
 * Where the listing is, as text to show. Open Markets lets the tag point at a collection to take
 * its location ([locationCollection]) instead: that address is never something to read.
 */
fun ClassifiedsEvent.locationText(): String? = location()?.trim()?.ifEmpty { null }?.takeIf { Address.parse(it) == null }

/** The collection whose location the listing takes, when its `location` is that collection's address. */
fun ClassifiedsEvent.locationCollection(): Address? =
    location()
        ?.trim()
        ?.let { Address.parse(it) }
        ?.takeIf { it.kind == ProductCollectionEvent.KIND }
        ?.normalized()

/** The collection's own location as text; an address there is not followed any further. */
fun ProductCollectionEvent.locationText(): String? = location()?.trim()?.ifEmpty { null }?.takeIf { Address.parse(it) == null }

/** How far down a description its summary still reads as said twice, in characters. */
private const val DESCRIPTION_TOP = 200

/**
 * The summary a listing's page shows above its description, or null when it says nothing the page
 * does not: a third of the listings in the wild fill it with the title or the top of the description.
 */
fun ClassifiedsEvent.summaryBesideDescription(): String? {
    val summary = summary()?.trim()?.ifEmpty { null } ?: return null
    val opening = summary.comparable().trimEnd('.', '\u2026', ' ')
    if (opening.isEmpty() || title()?.comparable() == opening) return null
    // Anywhere near the top: many descriptions open with the title, then say the summary.
    if (opening in content.comparable().take(opening.length + DESCRIPTION_TOP)) return null
    return summary
}

private val NOT_WORDS = Regex("""[\s#*_>`]+""")

/** Case, spacing and Markdown marks aside. */
private fun String.comparable() = replace(NOT_WORDS, " ").trim().lowercase()

/** The chat draft a shopper takes to the seller: the listing's link, then what they wrote. */
fun messageToSeller(
    listing: Note,
    text: String,
): String = listing.toNostrUri() + "\n\n" + text.trim()
