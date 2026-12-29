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

import com.vitorpamplona.quartz.nip01Core.core.builder
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.geohash.geohash
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.HashtagTag
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.hashtags
import com.vitorpamplona.quartz.nip01Core.tags.references.ReferenceTag
import com.vitorpamplona.quartz.nip01Core.tags.references.references
import com.vitorpamplona.quartz.nip10Notes.content.findHashtags
import com.vitorpamplona.quartz.nip10Notes.content.findNostrUris
import com.vitorpamplona.quartz.nip10Notes.content.findURLs
import com.vitorpamplona.quartz.nip18Reposts.quotes.QTag
import com.vitorpamplona.quartz.nip18Reposts.quotes.quotes
import com.vitorpamplona.quartz.nip23LongContent.tags.ImageTag
import com.vitorpamplona.quartz.nip23LongContent.tags.SummaryTag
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
import com.vitorpamplona.quartz.nip99Classifieds.condition
import com.vitorpamplona.quartz.nip99Classifieds.image
import com.vitorpamplona.quartz.nip99Classifieds.location
import com.vitorpamplona.quartz.nip99Classifieds.price
import com.vitorpamplona.quartz.nip99Classifieds.status
import com.vitorpamplona.quartz.nip99Classifieds.stock
import com.vitorpamplona.quartz.nip99Classifieds.summary
import com.vitorpamplona.quartz.nip99Classifieds.tags.ConditionTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.LocationTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.PriceTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.StatusTag
import com.vitorpamplona.quartz.nip99Classifieds.title
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * NIP-99 classified listings (kind 30402) as the app's new-listing screen and `amy classified`
 * build them: priced in sats unless told otherwise, the category as the first hashtag, every product
 * picture both as an `image` and an `imeta`. Pure: the callers sign and send.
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
        val currency: String = SATS,
        /** How often a recurring price is due: `month`, `week`, … */
        val frequency: String? = null,
        val summary: String? = null,
        /** How many are for sale; null is "not tracked". */
        val stock: Long? = null,
    )

    const val SATS = "SATS"

    fun listing(listing: Listing): EventTemplate<ClassifiedsEvent> {
        val text = listing.description
        return ClassifiedsEvent.build(
            listing.title,
            PriceTag(listing.priceSats, listing.currency, listing.frequency),
            text,
            listing.location?.ifBlank { null },
            listing.condition,
        ) {
            listing.pictures.forEach { image(it.url) }
            listing.summary?.ifBlank { null }?.let { summary(it) }
            listing.stock?.let { stock(it) }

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

    /** What to change in a listing: null keeps what it says, blank text (or no pictures) removes it. */
    data class Changes(
        val title: String? = null,
        val price: PriceTag? = null,
        val description: String? = null,
        val location: String? = null,
        val condition: ConditionTag.CONDITION? = null,
        val category: String? = null,
        val pictures: List<ProductImageMeta>? = null,
        val summary: String? = null,
        val stock: Long? = null,
        val status: StatusTag.STATUS? = null,
    )

    /**
     * The next version of [listing] with [changes] applied: the same address, and every tag this
     * does not name (shipping, specs, zap splits, …) kept as it is. A new description brings the
     * hashtags, quotes and links it mentions, in place of the old one's.
     */
    fun edit(
        listing: ClassifiedsEvent,
        changes: Changes,
        createdAt: Long = TimeUtils.nextCreatedAt(listing.createdAt),
    ): EventTemplate<ClassifiedsEvent> {
        val text = changes.description ?: listing.content
        val tags =
            listing.tags.builder<ClassifiedsEvent> {
                changes.title?.let { title(it) }
                changes.price?.let { price(it) }
                changes.status?.let { status(it) }
                changes.condition?.let { condition(it) }
                changes.stock?.let { stock(it) }
                changes.location?.let { if (it.isBlank()) remove(LocationTag.TAG_NAME) else location(it) }
                changes.summary?.let { if (it.isBlank()) remove(SummaryTag.TAG_NAME) else summary(it) }

                if (changes.description != null || changes.category != null) {
                    val mentioned = findHashtags(listing.content).mapTo(HashSet()) { it.lowercase() }
                    val own = listing.categories().filterNot { it.lowercase() in mentioned }
                    val old = own.firstOrNull()
                    val categories = changes.category?.let { new -> listOfNotNull(new.ifBlank { null }) + own.filterNot { it.equals(old, ignoreCase = true) } } ?: own
                    remove(HashtagTag.TAG_NAME)
                    // One spelling each: `hashtags` writes the lower-case one beside it.
                    hashtags((categories + findHashtags(text)).distinctBy { it.lowercase() })
                }
                if (changes.description != null) {
                    remove(QTag.TAG_NAME)
                    remove(ReferenceTag.TAG_NAME)
                    quotes(findNostrUris(text))
                    references(findURLs(text))
                }
                changes.pictures?.let { pictures ->
                    val dropped = listing.images().toSet()
                    val described = listing.tags.imetas().associateBy { it.url }
                    remove(ImageTag.TAG_NAME)
                    val otherFiles = listing.tags.imetas().filterNot { it.url in dropped }
                    remove(IMetaTag.TAG_NAME)
                    pictures.forEach { image(it.url) }
                    imetas(otherFiles + pictures.map { it.keeping(described[it.url]) })
                }
            }
        return EventTemplate(createdAt, ClassifiedsEvent.KIND, tags, text)
    }

    /** This picture's `imeta`, with what [before] says of the same file and this one doesn't. */
    private fun ProductImageMeta.keeping(before: IMetaTag?): IMetaTag {
        val now = toIMeta()
        return if (before == null) now else IMetaTag(url, before.properties + now.properties)
    }
}
