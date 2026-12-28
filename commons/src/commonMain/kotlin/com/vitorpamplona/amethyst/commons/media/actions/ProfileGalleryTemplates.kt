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
package com.vitorpamplona.amethyst.commons.media.actions

import com.vitorpamplona.quartz.experimental.profileGallery.ProfileGalleryEntryEvent
import com.vitorpamplona.quartz.experimental.profileGallery.blurhash
import com.vitorpamplona.quartz.experimental.profileGallery.dimension
import com.vitorpamplona.quartz.experimental.profileGallery.fromEvent
import com.vitorpamplona.quartz.experimental.profileGallery.hash
import com.vitorpamplona.quartz.experimental.profileGallery.image
import com.vitorpamplona.quartz.experimental.profileGallery.mimeType
import com.vitorpamplona.quartz.experimental.profileGallery.thumbhash
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip10Notes.content.findURLs
import com.vitorpamplona.quartz.nip92IMeta.IMetaTag
import com.vitorpamplona.quartz.nip92IMeta.imetasByUrl
import com.vitorpamplona.quartz.nip94FileMetadata.FileMetadataEvent
import com.vitorpamplona.quartz.nip94FileMetadata.tags.DimensionTag

/**
 * Profile gallery entries (kind 1163) as the app's "add to gallery" (`Account.addToGallery`) and
 * `amy gallery add` build them: one media url of a post, with that post named. Pure: the callers
 * sign and send, and refuse to show a private note in public.
 */
object ProfileGalleryTemplates {
    fun entry(
        sourceId: HexKey,
        url: String,
        relay: NormalizedRelayUrl? = null,
        blurhash: String? = null,
        dim: DimensionTag? = null,
        hash: String? = null,
        mimeType: String? = null,
        thumbhash: String? = null,
        image: String? = null,
    ): EventTemplate<ProfileGalleryEntryEvent> =
        ProfileGalleryEntryEvent.build(url) {
            fromEvent(sourceId, relay)
            hash?.let { hash(it) }
            mimeType?.let { mimeType(it) }
            dim?.let { dimension(it) }
            blurhash?.let { blurhash(it) }
            thumbhash?.let { thumbhash(it) }
            image?.let { image(it) }
        }

    /** What [post] says about the file at [url]: its `imeta`, or the post itself when it is a file. Null when the post does not show it. */
    fun mediaOf(
        post: Event,
        url: String,
    ): IMetaTag? {
        post.tags.imetasByUrl()[url]?.let { return it }
        if (post is FileMetadataEvent && url in post.urls()) {
            return IMetaTag(
                url,
                buildMap {
                    post.mimeType()?.let { put("m", listOf(it)) }
                    post.hash()?.let { put("x", listOf(it)) }
                    post.dimensions()?.let { put("dim", listOf(it.toString())) }
                    post.blurhash()?.let { put("blurhash", listOf(it)) }
                    post.thumbhash()?.let { put("thumbhash", listOf(it)) }
                },
            )
        }
        return if (url in findURLs(post.content)) IMetaTag(url) else null
    }

    /** The entry that shows the file at [url] of [post] in the gallery, with what the post says about it. */
    fun entryOf(
        post: Event,
        media: IMetaTag,
        relay: NormalizedRelayUrl? = null,
    ): EventTemplate<ProfileGalleryEntryEvent> {
        fun property(name: String) = media.properties[name]?.firstOrNull()?.ifBlank { null }
        return entry(
            sourceId = post.id,
            url = media.url,
            relay = relay,
            blurhash = property("blurhash"),
            dim = property("dim")?.let(DimensionTag::parse),
            hash = property("x"),
            mimeType = property("m"),
            thumbhash = property("thumbhash"),
            image = property("image"),
        )
    }
}
