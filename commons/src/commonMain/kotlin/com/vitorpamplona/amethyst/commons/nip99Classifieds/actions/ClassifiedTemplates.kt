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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.actions

import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.geohash.geohash
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.hashtags
import com.vitorpamplona.quartz.nip01Core.tags.references.references
import com.vitorpamplona.quartz.nip10Notes.content.findHashtags
import com.vitorpamplona.quartz.nip10Notes.content.findNostrUris
import com.vitorpamplona.quartz.nip10Notes.content.findURLs
import com.vitorpamplona.quartz.nip18Reposts.quotes.quotes
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip30CustomEmoji.emojis
import com.vitorpamplona.quartz.nip36SensitiveContent.contentWarning
import com.vitorpamplona.quartz.nip40Expiration.expiration
import com.vitorpamplona.quartz.nip57Zaps.splits.BaseZapSplitSetup
import com.vitorpamplona.quartz.nip57Zaps.splits.zapSplits
import com.vitorpamplona.quartz.nip57Zaps.zapraiser.zapraiser
import com.vitorpamplona.quartz.nip92IMeta.IMetaTag
import com.vitorpamplona.quartz.nip92IMeta.imetas
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.ProductImageMeta
import com.vitorpamplona.quartz.nip99Classifieds.image
import com.vitorpamplona.quartz.nip99Classifieds.tags.ConditionTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.PriceTag

/**
 * NIP-99 classified listings (kind 30402) as the app's new-listing screen and `amy classified`
 * build them: priced in sats, the category as the first hashtag, every product picture both as an
 * `image` and an `imeta`. Pure: the callers sign and send.
 */
object ClassifiedTemplates {
    data class Listing(
        val title: String,
        val priceSats: String,
        val description: String,
        val location: String? = null,
        val condition: ConditionTag.CONDITION? = null,
        val category: String? = null,
        val pictures: List<ProductImageMeta> = emptyList(),
        val geohash: String? = null,
        val zapRaiserAmount: Long? = null,
        val zapSplits: List<BaseZapSplitSetup>? = null,
        val contentWarning: String? = null,
        val expiration: Long? = null,
        val emojis: List<EmojiUrlTag> = emptyList(),
        /** The `imeta` of files the description links to; the pictures' are added here. */
        val imetas: List<IMetaTag> = emptyList(),
    )

    fun listing(listing: Listing): EventTemplate<ClassifiedsEvent> {
        val text = listing.description
        return ClassifiedsEvent.build(
            listing.title,
            PriceTag(listing.priceSats, "SATS", null),
            text,
            listing.location?.ifBlank { null },
            listing.condition,
        ) {
            listing.pictures.forEach { image(it.url) }

            hashtags(listOfNotNull(listing.category?.ifBlank { null }) + findHashtags(text))
            quotes(findNostrUris(text))

            listing.geohash?.let { geohash(it) }
            listing.zapRaiserAmount?.let { zapraiser(it) }
            listing.zapSplits?.let { zapSplits(it) }
            listing.contentWarning?.let { contentWarning(it) }
            listing.expiration?.let { expiration(it) }

            emojis(listing.emojis)
            imetas(listing.imetas + listing.pictures.map { it.toIMeta() })
            references(findURLs(text))
        }
    }
}
