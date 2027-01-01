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

import com.vitorpamplona.amethyst.commons.nip99Classifieds.normalized
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.Measure
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.toTag
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.core.builder
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip01Core.tags.geohash.GeoHashTag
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
import com.vitorpamplona.quartz.nip36SensitiveContent.ContentWarningTag
import com.vitorpamplona.quartz.nip36SensitiveContent.contentWarning
import com.vitorpamplona.quartz.nip36SensitiveContent.contentWarningReason
import com.vitorpamplona.quartz.nip36SensitiveContent.isSensitive
import com.vitorpamplona.quartz.nip40Expiration.ExpirationTag
import com.vitorpamplona.quartz.nip40Expiration.expiration
import com.vitorpamplona.quartz.nip57Zaps.splits.BaseZapSplitSetup
import com.vitorpamplona.quartz.nip57Zaps.splits.zapSplitSetup
import com.vitorpamplona.quartz.nip57Zaps.splits.zapSplits
import com.vitorpamplona.quartz.nip57Zaps.zapraiser.ZapRaiserTag
import com.vitorpamplona.quartz.nip57Zaps.zapraiser.zapraiser
import com.vitorpamplona.quartz.nip57Zaps.zapraiser.zapraiserAmount
import com.vitorpamplona.quartz.nip92IMeta.IMetaTag
import com.vitorpamplona.quartz.nip92IMeta.imetas
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.ProductImageMeta
import com.vitorpamplona.quartz.nip99Classifieds.collection.ProductCollectionEvent
import com.vitorpamplona.quartz.nip99Classifieds.condition
import com.vitorpamplona.quartz.nip99Classifieds.location
import com.vitorpamplona.quartz.nip99Classifieds.price
import com.vitorpamplona.quartz.nip99Classifieds.productType
import com.vitorpamplona.quartz.nip99Classifieds.publishedAt
import com.vitorpamplona.quartz.nip99Classifieds.shippingOptions
import com.vitorpamplona.quartz.nip99Classifieds.specs
import com.vitorpamplona.quartz.nip99Classifieds.status
import com.vitorpamplona.quartz.nip99Classifieds.stock
import com.vitorpamplona.quartz.nip99Classifieds.summary
import com.vitorpamplona.quartz.nip99Classifieds.tags.ConditionTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.LocationTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.PriceTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.ProductFormat
import com.vitorpamplona.quartz.nip99Classifieds.tags.ProductType
import com.vitorpamplona.quartz.nip99Classifieds.tags.ProductTypeTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.ShippingOptionTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.SpecTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.StatusTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.StockTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.VisibilityTag
import com.vitorpamplona.quartz.nip99Classifieds.title
import com.vitorpamplona.quartz.nip99Classifieds.visibility
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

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
        /** The listing's `d`: a new one unless given, so a draft and its publication share it. */
        val dTag: String? = null,
        /** Categories and discovery terms beside [category]. */
        val topics: List<String> = emptyList(),
        val type: ProductType? = null,
        /** Physical or digital; a reader takes a listing that doesn't say as digital. */
        val format: ProductFormat? = null,
        val visibility: VisibilityTag.VISIBILITY? = null,
        /** Null writes none, which readers take as active. */
        val status: StatusTag.STATUS? = null,
        val specs: List<SpecTag> = emptyList(),
        val weight: Measure? = null,
        /** `<length>x<width>x<height>`. */
        val dimensions: Measure? = null,
        val shipping: List<ShippingOptionTag> = emptyList(),
        /** The collections this listing files itself under. */
        val collections: List<Address> = emptyList(),
        /** The `variable` product this one is a variation of. */
        val parent: Address? = null,
        val createdAt: Long? = null,
        /** When it was first published, if that isn't [createdAt]. */
        val publishedAt: Long? = null,
    )

    /** A fresh `d` for a listing, a variation, a collection or a shipping option. */
    @OptIn(ExperimentalUuidApi::class)
    fun newId(): String = Uuid.random().toString()

    const val SATS = "SATS"

    fun listing(listing: Listing): EventTemplate<ClassifiedsEvent> {
        val text = listing.description
        val now = listing.createdAt ?: TimeUtils.now()
        return ClassifiedsEvent.build(
            listing.title,
            PriceTag(listing.priceSats, listing.currency, listing.frequency),
            text,
            listing.location?.ifBlank { null },
            listing.condition,
            dTag = listing.dTag ?: newId(),
            createdAt = now,
        ) {
            publishedAt(listing.publishedAt ?: now)
            pictures(listing.pictures)
            listing.summary?.ifBlank { null }?.let { summary(it) }
            listing.stock?.let { stock(it) }

            if (listing.type != null || listing.format != null) productType(listing.type ?: ProductType.SIMPLE, listing.format)
            listing.visibility?.let { visibility(it) }
            listing.status?.let { status(it) }
            specs(listing.specs)
            listing.weight?.let { add(it.toTag(WEIGHT)) }
            listing.dimensions?.let { add(it.toTag(DIMENSIONS)) }
            shippingOptions(listing.shipping)
            listing.parent?.let { add(ATag.assemble(it, null)) }
            listing.collections.forEach { add(ATag.assemble(it, null)) }

            hashtags((listOfNotNull(listing.category?.ifBlank { null }) + listing.topics.filter { it.isNotBlank() } + findHashtags(text)).distinctBy { it.lowercase() })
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
        /** Every category and discovery term, in place of the listing's own (the description's hashtags stay). */
        val topics: List<String>? = null,
        val type: ProductTypeTag? = null,
        val visibility: VisibilityTag.VISIBILITY? = null,
        val specs: List<SpecTag>? = null,
        val weight: Measure? = null,
        val dimensions: Measure? = null,
        val shipping: List<ShippingOptionTag>? = null,
        val collections: List<Address>? = null,
        val extras: Extras? = null,
        /** For a new description: its custom emojis and the files it links to. */
        val emojis: List<EmojiUrlTag> = emptyList(),
        val imetas: List<IMetaTag> = emptyList(),
        /** Fields to clear, by [Clear]. */
        val clear: Set<Clear> = emptySet(),
    ) {
        fun isEmpty() = this == Changes()
    }

    /** The single-value fields an edit may take away. */
    enum class Clear(
        val tagName: String,
    ) {
        CONDITION(ConditionTag.TAG_NAME),
        STOCK(StockTag.TAG_NAME),
        WEIGHT(ClassifiedTemplates.WEIGHT),
        DIMENSIONS(ClassifiedTemplates.DIMENSIONS),
    }

    /** What every post of the app can carry; an edit replaces them together, null meaning "none". */
    data class Extras(
        val geohash: String? = null,
        val zapRaiserAmount: Long? = null,
        val zapSplits: List<BaseZapSplitSetup>? = null,
        val contentWarning: String? = null,
        val expiration: Long? = null,
    )

    const val WEIGHT = "weight"
    const val DIMENSIONS = "dim"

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

                changes.type?.let { type -> productType(type.type ?: ProductType.SIMPLE, type.format) }
                changes.visibility?.let { visibility(it) }
                changes.weight?.let { addUnique(it.toTag(WEIGHT)) }
                changes.dimensions?.let { addUnique(it.toTag(DIMENSIONS)) }
                changes.clear.forEach { remove(it.tagName) }
                changes.specs?.let { specs ->
                    remove(SpecTag.TAG_NAME)
                    specs(specs)
                }
                changes.shipping?.let { replaceShipping(listing.tags, it) }
                changes.collections?.let { replaceCollections(listing.tags, it) }
                changes.extras?.let { replaceExtras(it) }

                if (changes.description != null || changes.category != null || changes.topics != null) {
                    val own = ownTopics(listing)
                    val old = own.firstOrNull()
                    val categories =
                        changes.topics
                            ?: changes.category?.let { new -> listOfNotNull(new.ifBlank { null }) + own.filterNot { it.equals(old, ignoreCase = true) } }
                            ?: own
                    remove(HashtagTag.TAG_NAME)
                    // One spelling each: `hashtags` writes the lower-case one beside it.
                    hashtags((categories + findHashtags(text)).distinctBy { it.lowercase() })
                }
                if (changes.description != null) {
                    remove(QTag.TAG_NAME)
                    remove(ReferenceTag.TAG_NAME)
                    quotes(findNostrUris(text))
                    references(findURLs(text))
                    changes.emojis.forEach { addUniqueValueIfNew(it.toTagArray()) }
                    val described = listing.tags.imetas().mapTo(HashSet()) { it.url }
                    imetas(changes.imetas.filterNot { it.url in described })
                }
                changes.pictures?.let { pictures ->
                    val dropped = listing.images().toSet()
                    val described = listing.tags.imetas().associateBy { it.url }
                    remove(ImageTag.TAG_NAME)
                    val otherFiles = listing.tags.imetas().filterNot { it.url in dropped } + changes.imetas.filterNot { it.url in described }
                    remove(IMetaTag.TAG_NAME)
                    pictures(pictures, listing.tags)
                    imetas(otherFiles + pictures.map { it.keeping(described[it.url]) })
                }
            }
        return EventTemplate(createdAt, ClassifiedsEvent.KIND, tags, text)
    }

    fun extrasOf(listing: ClassifiedsEvent) =
        Extras(
            geohash = listing.geohash(),
            zapRaiserAmount = listing.zapraiserAmount(),
            zapSplits = listing.tags.zapSplitSetup().ifEmpty { null },
            contentWarning = if (listing.isSensitive()) listing.contentWarningReason().orEmpty() else null,
            expiration = listing.expiration(),
        )

    /** The categories the seller gave [listing], one spelling each, without the hashtags its description mentions. */
    fun ownTopics(listing: ClassifiedsEvent): List<String> {
        val mentioned = findHashtags(listing.content).mapTo(HashSet()) { it.lowercase() }
        return listing.categories().filterNot { it.lowercase() in mentioned }.distinctBy { it.lowercase() }
    }

    /** Pictures in the order they show, which the third slot says to apps that sort by it. */
    private fun TagArrayBuilder<ClassifiedsEvent>.pictures(
        pictures: List<ProductImageMeta>,
        before: TagArray = emptyArray(),
    ) = pictures.forEachIndexed { order, picture ->
        val size = picture.dimension?.toString() ?: before.firstOrNull { it.size > 2 && it[0] == ImageTag.TAG_NAME && it[1] == picture.url }?.get(2)
        add(arrayOf(ImageTag.TAG_NAME, picture.url, size.orEmpty(), order.toString()))
    }

    /** [wanted] in place of the options the listing names; one that stays as it was keeps its tag, extra slots included. */
    private fun TagArrayBuilder<ClassifiedsEvent>.replaceShipping(
        before: TagArray,
        wanted: List<ShippingOptionTag>,
    ) {
        val unread = before.filter { it.isNotEmpty() && it[0] == ShippingOptionTag.TAG_NAME && ShippingOptionTag.parse(it) == null }
        val kept = before.mapNotNull { tag -> ShippingOptionTag.parse(tag)?.let { it.normalized() to tag } }.toMap()
        remove(ShippingOptionTag.TAG_NAME)
        unread.forEach { add(it) }
        wanted.forEach { add(kept[it.normalized()] ?: it.toTagArray()) }
    }

    private fun ShippingOptionTag.normalized() = copy(address = address.normalized())

    /** [wanted] in place of the `a` tags of collections; every other `a` (a variation's parent) stays. */
    private fun TagArrayBuilder<ClassifiedsEvent>.replaceCollections(
        before: TagArray,
        wanted: List<Address>,
    ) {
        val asked = wanted.map { it.normalized() }
        val held = HashSet<Address>()
        remove(ATag.TAG_NAME)
        before.forEach { tag ->
            if (tag.isEmpty() || tag[0] != ATag.TAG_NAME) return@forEach
            val address = ATag.parseAddress(tag)?.normalized()
            if (address?.kind != ProductCollectionEvent.KIND) {
                add(tag)
            } else if (address in asked && held.add(address)) {
                add(tag)
            }
        }
        asked.forEach { if (held.add(it)) add(ATag.assemble(it, null)) }
    }

    private fun TagArrayBuilder<ClassifiedsEvent>.replaceExtras(extras: Extras) {
        remove(GeoHashTag.TAG_NAME)
        remove(ZapRaiserTag.TAG_NAME)
        remove(BaseZapSplitSetup.TAG_NAME)
        remove(ContentWarningTag.TAG_NAME)
        remove(ExpirationTag.TAG_NAME)
        extras.geohash?.let { geohash(it) }
        extras.zapRaiserAmount?.let { zapraiser(it) }
        extras.zapSplits?.let { zapSplits(it) }
        extras.contentWarning?.let { contentWarning(it) }
        extras.expiration?.let { expiration(it) }
    }

    /** This picture's `imeta`, with what [before] says of the same file and this one doesn't. */
    private fun ProductImageMeta.keeping(before: IMetaTag?): IMetaTag {
        val now = toIMeta()
        return if (before == null) now else IMetaTag(url, before.properties + now.properties)
    }
}
