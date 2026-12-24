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
package com.vitorpamplona.amethyst.service.uploads.hls

import com.davotoula.lightcompressor.hls.HlsRenditionSummary
import com.davotoula.lightcompressor.hls.HlsUploaded
import com.vitorpamplona.amethyst.commons.service.uploads.MediaUploadResult
import com.vitorpamplona.amethyst.commons.video.publish.HlsBuiltTemplate
import com.vitorpamplona.amethyst.commons.video.publish.HlsPublishedRendition
import com.vitorpamplona.amethyst.commons.video.publish.HlsVideoPublish
import com.vitorpamplona.amethyst.commons.video.publish.HlsVideoEventBuilder as SharedHlsVideoEventBuilder

/** LightCompressor's HLS result and the post's text: what [HlsVideoEventBuilder] turns into the shared input. */
data class HlsVideoPublishInput(
    val renditions: List<HlsRenditionSummary>,
    val uploads: Map<String, HlsUploaded<MediaUploadResult>>,
    val masterUrl: String,
    val masterSha256: String?,
    val title: String,
    val description: String,
    val alt: String? = null,
    val durationSeconds: Int? = null,
    val contentWarning: String? = null,
    val dTag: String? = null,
    val createdAt: Long? = null,
    val posterUrl: String? = null,
    val blurhash: String? = null,
    val thumbhash: String? = null,
)

/**
 * Android's HLS upload as the shared NIP-71 event ([SharedHlsVideoEventBuilder] in commons): each
 * LightCompressor rendition becomes its uploaded media playlist and combined fMP4.
 */
object HlsVideoEventBuilder {
    fun build(input: HlsVideoPublishInput): HlsBuiltTemplate =
        SharedHlsVideoEventBuilder.build(
            HlsVideoPublish(
                renditions =
                    input.renditions.map { summary ->
                        val combinedFilename = summary.combinedFilename ?: "${summary.rendition.resolution.label}.mp4"
                        val combined = input.uploads[combinedFilename]?.metadata
                        val playlist = input.uploads[summary.playlistFilename] ?: error("No upload recorded for media playlist ${summary.playlistFilename}")
                        HlsPublishedRendition(summary.width, summary.height, playlist.url, combined?.sha256, combined?.size)
                    },
                masterUrl = input.masterUrl,
                masterSha256 = input.masterSha256,
                title = input.title,
                description = input.description,
                alt = input.alt,
                durationSeconds = input.durationSeconds,
                contentWarning = input.contentWarning,
                dTag = input.dTag,
                createdAt = input.createdAt,
                posterUrl = input.posterUrl,
                blurhash = input.blurhash,
                thumbhash = input.thumbhash,
            ),
        )
}
