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
package com.vitorpamplona.amethyst.commons.video.publish

import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.references.reference
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip36SensitiveContent.contentWarning
import com.vitorpamplona.quartz.nip71Video.AddressableNormalVideoEvent
import com.vitorpamplona.quartz.nip71Video.AddressableShortVideoEvent
import com.vitorpamplona.quartz.nip71Video.VideoMeta
import com.vitorpamplona.quartz.nip71Video.blurhash
import com.vitorpamplona.quartz.nip71Video.dims
import com.vitorpamplona.quartz.nip71Video.duration
import com.vitorpamplona.quartz.nip71Video.hash
import com.vitorpamplona.quartz.nip71Video.image
import com.vitorpamplona.quartz.nip71Video.mimeType
import com.vitorpamplona.quartz.nip71Video.thumbhash
import com.vitorpamplona.quartz.nip71Video.title
import com.vitorpamplona.quartz.nip71Video.videoIMetas
import com.vitorpamplona.quartz.nip92IMeta.imeta
import com.vitorpamplona.quartz.nip92IMeta.imetaTagBuilder
import com.vitorpamplona.quartz.nip94FileMetadata.tags.DimensionTag
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** The MIME type of an HLS playlist, master or media. */
const val HLS_PLAYLIST_MIME = "application/vnd.apple.mpegurl"

/**
 * One uploaded HLS rendition: its pixel size, where its media playlist lives, and the hash and size
 * of its combined fMP4 (single-file layout), which the rendition's `imeta` carries.
 */
data class HlsPublishedRendition(
    val width: Int,
    val height: Int,
    val playlistUrl: String,
    val sha256: String?,
    val size: Long?,
)

/** What an HLS video event says: the uploaded renditions and master playlist, and the post's text. */
data class HlsVideoPublish(
    val renditions: List<HlsPublishedRendition>,
    val masterUrl: String,
    val masterSha256: String?,
    val title: String,
    val description: String,
    val alt: String? = null,
    val durationSeconds: Int? = null,
    val contentWarning: String? = null,
    val dTag: String? = null,
    val createdAt: Long? = null,
    // Poster JPEG URL (a frame of the source uploaded beside the segments), threaded into every
    // imeta's `image` so HLS-unaware surfaces have a still: the .m3u8 itself is a text manifest.
    val posterUrl: String? = null,
    // Identical for every rendition since the source frame is the same.
    val blurhash: String? = null,
    val thumbhash: String? = null,
)

sealed class HlsVideoEventTemplate {
    data class Horizontal(
        val template: EventTemplate<AddressableNormalVideoEvent>,
    ) : HlsVideoEventTemplate()

    data class Vertical(
        val template: EventTemplate<AddressableShortVideoEvent>,
    ) : HlsVideoEventTemplate()
}

/**
 * The unsigned NIP-71 [template], and the master's [masterDimension] (the largest rendition's WxH)
 * so the kind:1 sibling's imeta carries the same dim as the NIP-71 master imeta.
 */
data class HlsBuiltTemplate(
    val template: HlsVideoEventTemplate,
    val masterDimension: DimensionTag?,
)

/**
 * The NIP-71 event of an HLS upload, for any front end that publishes one: Android transcodes and
 * uploads the renditions; the shape of what it publishes lives here so iOS, desktop and amy could
 * publish the same. Orientation comes from the first rendition: portrait (height > width) is kind
 * 34236, otherwise 34235.
 *
 * One `imeta` for the master playlist (primary, so HLS-aware clients pick it) plus one per
 * rendition so HLS-unaware clients can still pick a variant. Every imeta is marked
 * `m application/vnd.apple.mpegurl`; a rendition's `x`/`size` are its combined fMP4's while its
 * `url` is its media playlist.
 */
@OptIn(ExperimentalUuidApi::class)
object HlsVideoEventBuilder {
    fun build(input: HlsVideoPublish): HlsBuiltTemplate {
        val firstRendition = input.renditions.firstOrNull()
        val isVertical = firstRendition != null && firstRendition.height > firstRendition.width

        val largest = input.renditions.maxByOrNull { it.width * it.height }
        val masterDimension = largest?.let { DimensionTag(it.width, it.height) }
        val posterImage = input.posterUrl?.let { listOf(it) } ?: emptyList()
        val masterVideoMeta =
            VideoMeta(
                url = input.masterUrl,
                mimeType = HLS_PLAYLIST_MIME,
                hash = input.masterSha256,
                dimension = masterDimension,
                alt = input.alt,
                image = posterImage,
                blurhash = input.blurhash,
                thumbhash = input.thumbhash,
            )

        val renditionMetas =
            input.renditions.map { rendition ->
                VideoMeta(
                    url = rendition.playlistUrl,
                    mimeType = HLS_PLAYLIST_MIME,
                    hash = rendition.sha256,
                    size = rendition.size?.toInt(),
                    dimension = DimensionTag(rendition.width, rendition.height),
                    image = posterImage,
                    blurhash = input.blurhash,
                    thumbhash = input.thumbhash,
                )
            }

        val videoMetas = listOf(masterVideoMeta) + renditionMetas
        val dTag = input.dTag ?: Uuid.random().toString()
        val createdAt = input.createdAt ?: TimeUtils.now()

        val template =
            if (isVertical) {
                HlsVideoEventTemplate.Vertical(
                    AddressableShortVideoEvent.build(input.description, dTag, createdAt) {
                        videoIMetas(videoMetas)
                        title(input.title)
                        input.durationSeconds?.let { duration(it) }
                        input.contentWarning?.let { contentWarning(it) }
                    },
                )
            } else {
                HlsVideoEventTemplate.Horizontal(
                    AddressableNormalVideoEvent.build(input.description, dTag, createdAt) {
                        videoIMetas(videoMetas)
                        title(input.title)
                        input.durationSeconds?.let { duration(it) }
                        input.contentWarning?.let { contentWarning(it) }
                    },
                )
            }

        return HlsBuiltTemplate(template, masterDimension)
    }
}

/**
 * The kind:1 note published beside an HLS video's NIP-71 event, so clients that don't speak NIP-71
 * still render a rich preview (poster, dim, blurhash/thumbhash), while NIP-71-aware ones find the
 * addressable form.
 *
 * Tags: one `imeta` mirroring the master rendition (url=master m3u8, m=hls, x=master sha256,
 * dim=master dim, image=poster, blurhash, thumbhash) and one `r` with the master URL. Content is
 * `title\n\ndescription\n\nmasterUrl`, blank fields skipped.
 *
 * No `a` tag back to the NIP-71 event: Amethyst's note renderer prefers the embedded addressable
 * form when one is present and shows a placeholder until relays return it, masking the rich imeta.
 * Without it, the kind:1 renders as a plain rich-imeta video note everywhere.
 */
object HlsKind1SiblingBuilder {
    fun build(
        title: String,
        description: String,
        masterUrl: String,
        masterSha256: String?,
        masterDimension: DimensionTag?,
        posterUrl: String?,
        blurhash: String?,
        thumbhash: String?,
        createdAt: Long? = null,
    ): EventTemplate<TextNoteEvent> {
        val content =
            listOf(title, description, masterUrl)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .joinToString("\n\n")

        val masterImeta =
            imetaTagBuilder(masterUrl) {
                mimeType(HLS_PLAYLIST_MIME)
                masterSha256?.let { hash(it) }
                masterDimension?.let { dims(it) }
                posterUrl?.let { image(it) }
                blurhash?.let { this.blurhash(it) }
                thumbhash?.let { this.thumbhash(it) }
            }

        return TextNoteEvent.build(content, createdAt ?: TimeUtils.now()) {
            imeta(masterImeta)
            reference(masterUrl)
        }
    }
}
