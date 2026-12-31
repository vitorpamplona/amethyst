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
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.builder
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip23LongContent.tags.ImageTag
import com.vitorpamplona.quartz.nip23LongContent.tags.SummaryTag
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.collection.ProductCollectionEvent
import com.vitorpamplona.quartz.nip99Classifieds.collection.image
import com.vitorpamplona.quartz.nip99Classifieds.collection.location
import com.vitorpamplona.quartz.nip99Classifieds.collection.products
import com.vitorpamplona.quartz.nip99Classifieds.collection.shippingOptions
import com.vitorpamplona.quartz.nip99Classifieds.collection.summary
import com.vitorpamplona.quartz.nip99Classifieds.collection.title
import com.vitorpamplona.quartz.nip99Classifieds.shipping.ShippingOptionEvent
import com.vitorpamplona.quartz.nip99Classifieds.tags.LocationTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.ShippingOptionTag
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * Open Markets collections (kind 30405) as the collection screen and `amy classified collection`
 * build them. Pure: the callers sign and send. An edit keeps every tag it doesn't name, in the
 * order it stands, and only touches the `a` tags of products.
 */
object CollectionTemplates {
    /** What a seller fills in. In an edit, null keeps what the collection says and blank removes it. */
    data class Details(
        val title: String? = null,
        val description: String? = null,
        val summary: String? = null,
        val image: String? = null,
        val location: String? = null,
        val products: List<Address>? = null,
        val shipping: List<Address>? = null,
    )

    fun create(
        details: Details,
        dTag: String = ClassifiedTemplates.newId(),
        now: Long = TimeUtils.now(),
    ): EventTemplate<ProductCollectionEvent> =
        ProductCollectionEvent.build(
            title = details.title.orEmpty().trim(),
            products =
                details.products
                    .orEmpty()
                    .map { it.normalized() }
                    .distinct(),
            description = details.description.orEmpty().trim(),
            dTag = dTag,
            createdAt = now,
        ) {
            details.summary
                ?.trim()
                ?.ifEmpty { null }
                ?.let { summary(it) }
            details.image
                ?.trim()
                ?.ifEmpty { null }
                ?.let { image(it) }
            details.location
                ?.trim()
                ?.ifEmpty { null }
                ?.let { location(it) }
            shippingOptions(
                details.shipping
                    .orEmpty()
                    .map { it.normalized() }
                    .distinct()
                    .map { ShippingOptionTag(it, null) },
            )
        }

    fun edit(
        collection: ProductCollectionEvent,
        details: Details,
        now: Long = TimeUtils.now(),
    ): EventTemplate<ProductCollectionEvent> {
        val tags =
            collection.tags.builder<ProductCollectionEvent> {
                details.title
                    ?.trim()
                    ?.ifEmpty { null }
                    ?.let { title(it) }
                details.summary?.trim()?.let { if (it.isEmpty()) remove(SummaryTag.TAG_NAME) else summary(it) }
                details.image?.trim()?.let { if (it.isEmpty()) remove(ImageTag.TAG_NAME) else image(it) }
                details.location?.trim()?.let { if (it.isEmpty()) remove(LocationTag.TAG_NAME) else location(it) }
                details.products?.let { wanted ->
                    val asked = wanted.map { it.normalized() }.distinct()
                    val held = HashSet<Address>()
                    remove(ATag.TAG_NAME)
                    collection.tags.forEach { tag ->
                        if (tag.isEmpty() || tag[0] != ATag.TAG_NAME) return@forEach
                        val address = ATag.parseAddress(tag)?.normalized()
                        if (address?.kind != ClassifiedsEvent.KIND || (address in asked && held.add(address))) add(tag)
                    }
                    products(asked.filter { held.add(it) })
                }
                details.shipping?.let { wanted ->
                    val asked = wanted.map { it.normalized() }.distinct()
                    val held = HashSet<Address>()
                    remove(ShippingOptionTag.TAG_NAME)
                    collection.tags.forEach { tag ->
                        if (tag.isEmpty() || tag[0] != ShippingOptionTag.TAG_NAME) return@forEach
                        val option = ShippingOptionTag.parse(tag)?.address?.normalized()
                        // A collection may point at another one's options; only its direct ones are chosen here.
                        if (option?.kind != ShippingOptionEvent.KIND || (option in asked && held.add(option))) add(tag)
                    }
                    shippingOptions(asked.filter { held.add(it) }.map { ShippingOptionTag(it, null) })
                }
            }
        return EventTemplate(TimeUtils.nextCreatedAt(collection.createdAt, now), ProductCollectionEvent.KIND, tags, details.description?.trim() ?: collection.content)
    }

    /** [collection] listing [product] too; null when it already does. */
    fun withProduct(
        collection: ProductCollectionEvent,
        product: Address,
        now: Long = TimeUtils.now(),
    ): EventTemplate<ProductCollectionEvent>? {
        val products = collection.products().map { it.normalized() }
        return if (product.normalized() in products) null else edit(collection, Details(products = products + product), now)
    }

    /** [collection] without [product]; null when it doesn't list it. */
    fun withoutProduct(
        collection: ProductCollectionEvent,
        product: Address,
        now: Long = TimeUtils.now(),
    ): EventTemplate<ProductCollectionEvent>? {
        val products = collection.products().map { it.normalized() }
        return if (product.normalized() !in products) null else edit(collection, Details(products = products - product.normalized()), now)
    }
}
