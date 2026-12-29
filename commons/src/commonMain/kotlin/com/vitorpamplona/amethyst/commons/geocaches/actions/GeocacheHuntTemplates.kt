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
package com.vitorpamplona.amethyst.commons.geocaches.actions

import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.core.builder
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.update
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip01Core.tags.aTag.removeAddress
import com.vitorpamplona.quartz.nip01Core.tags.dTag.DTag
import com.vitorpamplona.quartz.nipCCGeocaching.curation.GeocacheCurationListEvent
import com.vitorpamplona.quartz.nipCCGeocaching.curation.GeocacheCurationRevision
import com.vitorpamplona.quartz.nipCCGeocaching.curation.listDescription
import com.vitorpamplona.quartz.nipCCGeocaching.curation.listImage
import com.vitorpamplona.quartz.nipCCGeocaching.curation.listMapStyle
import com.vitorpamplona.quartz.nipCCGeocaching.curation.listTheme
import com.vitorpamplona.quartz.nipCCGeocaching.curation.listTitle
import com.vitorpamplona.quartz.nipCCGeocaching.curation.tags.ListTheme
import com.vitorpamplona.quartz.nipCCGeocaching.curation.tags.ListThemeTag
import com.vitorpamplona.quartz.nipCCGeocaching.curation.tags.MapStyle
import com.vitorpamplona.quartz.nipCCGeocaching.curation.tags.MapStyleTag
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * NIP-CC hunts (kind 37517): caches in the order their author wants them visited, as the app's
 * hunt composer and `amy geocache hunt` build them. Pure: the caller signs and sends.
 */
object GeocacheHuntTemplates {
    data class Hunt(
        val title: String,
        /** In route order. */
        val caches: List<Address>,
        val description: String = "",
        val imageUrl: String = "",
        val theme: ListTheme? = null,
        val mapStyle: MapStyle? = null,
    )

    fun detailsOf(hunt: GeocacheCurationListEvent) =
        Hunt(
            title = hunt.title().orEmpty(),
            caches = hunt.geocaches(),
            description = hunt.description().orEmpty(),
            imageUrl = hunt.image().orEmpty(),
            theme = hunt.theme(),
            mapStyle = hunt.mapStyle(),
        )

    /** A hunt, new or, with [original], its next version at the same address; the tags [details] doesn't cover survive. */
    @OptIn(ExperimentalUuidApi::class)
    fun hunt(
        details: Hunt,
        original: GeocacheCurationListEvent? = null,
        now: Long = TimeUtils.now(),
    ): EventTemplate<GeocacheCurationListEvent> =
        EventTemplate(
            createdAt = TimeUtils.nextCreatedAt(original?.createdAt, now),
            kind = GeocacheCurationListEvent.KIND,
            tags =
                (original?.tags ?: emptyArray()).builder {
                    if (original == null) addUnique(DTag.assemble(Uuid.random().toString()))
                    listTitle(details.title.trim())
                    if (details.caches != original?.geocaches()) route(details.caches, original)

                    val description = details.description.trim()
                    if (description != original?.description().orEmpty()) {
                        if (description.isEmpty()) remove("description") else listDescription(description)
                    }
                    val image = details.imageUrl.trim()
                    if (image != original?.image().orEmpty()) {
                        if (image.isEmpty()) remove("image") else listImage(image)
                    }
                    if (details.theme != original?.theme()) details.theme?.let { listTheme(it) } ?: remove(ListThemeTag.TAG_NAME)
                    if (details.mapStyle != original?.mapStyle()) details.mapStyle?.let { listMapStyle(it) } ?: remove(MapStyleTag.TAG_NAME)
                },
            content = original?.content.orEmpty(),
        )

    /** The `a` tags of [caches], in order: the original's own where it has them, then its references that are no cache. */
    private fun TagArrayBuilder<GeocacheCurationListEvent>.route(
        caches: List<Address>,
        original: GeocacheCurationListEvent?,
    ) {
        val listed = original?.tags?.filter { it.isNotEmpty() && it[0] == ATag.TAG_NAME }.orEmpty()
        val cachesBefore = original?.geocaches().orEmpty().toSet()
        remove(ATag.TAG_NAME)
        caches.distinct().forEach { cache -> add(listed.firstOrNull { ATag.parseAddress(it) == cache } ?: ATag.assemble(cache, null)) }
        addAll(listed.filter { ATag.parseAddress(it) !in cachesBefore })
    }

    /** [hunt] with [cache] at its end. Null when it is on it already. */
    fun withCache(
        hunt: GeocacheCurationListEvent,
        cache: Address,
    ): EventTemplate<GeocacheCurationListEvent>? = if (GeocacheCurationRevision.contains(hunt, cache)) null else GeocacheCurationRevision.withCache(hunt, cache, createdAt = supersede(hunt))

    /** [hunt] without [cache]. Null when it is not on it. */
    fun withoutCache(
        hunt: GeocacheCurationListEvent,
        cache: Address,
    ): EventTemplate<GeocacheCurationListEvent>? = if (!GeocacheCurationRevision.contains(hunt, cache)) null else hunt.update(supersede(hunt)) { removeAddress(cache) }

    /** [hunt] with [cache] as its stop number [position], from 0. Null when it is not on it, or is there already. */
    fun withCacheAt(
        hunt: GeocacheCurationListEvent,
        cache: Address,
        position: Int,
    ): EventTemplate<GeocacheCurationListEvent>? {
        val route = hunt.geocaches()
        val from = route.indexOf(cache)
        if (from < 0) return null
        val moved = route.toMutableList().apply { add(position.coerceIn(0, route.size - 1), removeAt(from)) }
        return if (moved == route) null else hunt(detailsOf(hunt).copy(caches = moved), hunt)
    }

    private fun supersede(hunt: GeocacheCurationListEvent) = TimeUtils.nextCreatedAt(hunt.createdAt, TimeUtils.now())
}
