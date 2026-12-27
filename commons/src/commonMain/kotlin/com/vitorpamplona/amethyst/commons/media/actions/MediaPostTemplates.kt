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

import com.vitorpamplona.amethyst.commons.model.VideoPostKind
import com.vitorpamplona.amethyst.commons.richtext.RichTextParser
import com.vitorpamplona.amethyst.commons.service.upload.FileHeader
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.hashtags
import com.vitorpamplona.quartz.nip01Core.tags.references.references
import com.vitorpamplona.quartz.nip10Notes.content.findHashtags
import com.vitorpamplona.quartz.nip10Notes.content.findNostrUris
import com.vitorpamplona.quartz.nip10Notes.content.findURLs
import com.vitorpamplona.quartz.nip18Reposts.quotes.quotes
import com.vitorpamplona.quartz.nip31Alts.alt
import com.vitorpamplona.quartz.nip36SensitiveContent.contentWarning
import com.vitorpamplona.quartz.nip68Picture.PictureEvent
import com.vitorpamplona.quartz.nip68Picture.PictureMeta
import com.vitorpamplona.quartz.nip68Picture.pictureIMeta
import com.vitorpamplona.quartz.nip71Video.VideoMeta
import com.vitorpamplona.quartz.nip71Video.VideoNormalEvent
import com.vitorpamplona.quartz.nip71Video.VideoShortEvent
import com.vitorpamplona.quartz.nip94FileMetadata.FileMetadataEvent
import com.vitorpamplona.quartz.nip94FileMetadata.blurhash
import com.vitorpamplona.quartz.nip94FileMetadata.dimension
import com.vitorpamplona.quartz.nip94FileMetadata.fileSize
import com.vitorpamplona.quartz.nip94FileMetadata.hash
import com.vitorpamplona.quartz.nip94FileMetadata.magnet
import com.vitorpamplona.quartz.nip94FileMetadata.mimeType
import com.vitorpamplona.quartz.nip94FileMetadata.originalHash
import com.vitorpamplona.quartz.nip94FileMetadata.thumbhash
import com.vitorpamplona.quartz.nip94FileMetadata.url

/**
 * Media posts as the app's media composer (`Account.sendHeader`, `sendAllAsOnePictureEvent`) and
 * `amy media post` build them: uploaded pictures as one NIP-68 picture post, a video as NIP-71
 * (short or normal), anything else as a NIP-94 file. Pure: the callers sign and send.
 */
object MediaPostTemplates {
    fun isImage(
        url: String,
        mimeType: String?,
    ): Boolean = mimeType?.startsWith("image/") == true || RichTextParser.isImageUrl(url)

    fun isVideo(
        url: String,
        mimeType: String?,
    ): Boolean = mimeType?.startsWith("video/") == true || RichTextParser.isVideoUrl(url)

    /**
     * One picture post with every image in [headers], keyed by url. Each image's `alt` is its own
     * from [altByUrl], or the [caption] when it has none.
     */
    fun pictures(
        headers: Map<String, FileHeader>,
        caption: String?,
        contentWarningReason: String?,
        altByUrl: Map<String, String> = emptyMap(),
    ): EventTemplate<PictureEvent> {
        val iMetas =
            headers.map {
                PictureMeta(
                    url = it.key,
                    mimeType = it.value.mimeType,
                    blurhash = it.value.blurHash?.blurhash,
                    dimension = it.value.dim,
                    alt = altByUrl[it.key] ?: caption,
                    hash = it.value.hash,
                    size = it.value.size,
                    service = null,
                    fallback = emptyList(),
                    annotations = emptyList(),
                    thumbhash = it.value.thumbHash?.thumbhash,
                )
            }

        return PictureEvent.build(iMetas, caption ?: "") {
            caption?.let {
                hashtags(findHashtags(it))
                references(findURLs(it))
                quotes(findNostrUris(it))
            }
            contentWarningReason?.let { contentWarning(it) }
        }
    }

    /**
     * One post for one uploaded file: a picture, a video (short or normal by [videoKind]) or a file
     * metadata event, which a video of unknown size is too. [alt] describes the file; [content] is
     * the post's text (the composer's caption).
     */
    fun file(
        url: String,
        header: FileHeader,
        alt: String?,
        contentWarningReason: String?,
        originalHash: String? = null,
        magnetUri: String? = null,
        videoKind: VideoPostKind = VideoPostKind.AUTO,
        content: String? = alt,
    ): EventTemplate<out Event> {
        // A local, so the null check below smart-casts: FileHeader has a public API type.
        val dim = header.dim

        return if (isImage(url, header.mimeType)) {
            PictureEvent.build(content ?: "") {
                content?.let {
                    hashtags(findHashtags(it))
                    references(findURLs(it))
                    quotes(findNostrUris(it))
                }
                pictureIMeta(
                    url = url,
                    mimeType = header.mimeType,
                    blurhash = header.blurHash?.blurhash,
                    dimension = dim,
                    hash = header.hash,
                    size = header.size,
                    alt = alt,
                    thumbhash = header.thumbHash?.thumbhash,
                )
                contentWarningReason?.let { contentWarning(it) }
            }
        } else if (isVideo(url, header.mimeType) && dim != null) {
            val videoMeta =
                VideoMeta(
                    url = url,
                    hash = header.hash,
                    size = header.size,
                    mimeType = header.mimeType,
                    dimension = dim,
                    blurhash = header.blurHash?.blurhash,
                    alt = alt,
                    thumbhash = header.thumbHash?.thumbhash,
                )

            // The composer forces the kind when it was opened from a feed that only reads one of
            // them (Shorts, Longs) or from that feed's share target, so the post lands where the
            // user asked for it. Everywhere else the orientation decides.
            if (videoKind.isShort(dim)) {
                VideoShortEvent.build(videoMeta, content ?: "") {
                    contentWarningReason?.let { contentWarning(it) }
                }
            } else {
                VideoNormalEvent.build(videoMeta, content ?: "") {
                    contentWarningReason?.let { contentWarning(it) }
                }
            }
        } else {
            // NIP-94's builder says one text twice; the file's description and the post's text are two.
            eventTemplate<FileMetadataEvent>(FileMetadataEvent.KIND, content ?: "") {
                url(url)
                alt?.ifBlank { null }?.let { alt(it) }
                hash(header.hash)
                fileSize(header.size)

                header.mimeType?.let { mimeType(it) }
                dim?.let { dimension(it) }
                header.blurHash?.let { blurhash(it.blurhash) }
                header.thumbHash?.let { thumbhash(it.thumbhash) }

                originalHash?.let { originalHash(it) }
                magnetUri?.let { magnet(it) }

                contentWarningReason?.let { contentWarning(it) }
            }
        }
    }
}
