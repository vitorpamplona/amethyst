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
package com.vitorpamplona.amethyst.commons.service.upload

import com.vitorpamplona.amethyst.commons.service.image.BlurhashWrapper
import com.vitorpamplona.amethyst.commons.service.image.ThumbhashWrapper
import com.vitorpamplona.amethyst.commons.service.upload.ImageReencoder.ReencodeResult
import com.vitorpamplona.amethyst.commons.service.uploads.PreviewHashes
import com.vitorpamplona.amethyst.commons.util.deleteOrWarn
import com.vitorpamplona.quartz.nip94FileMetadata.tags.DimensionTag
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Runs [block] with the bytes a JVM upload sends: [file] re-encoded at [quality], or, when passed
 * through (no [quality], or an animated image the re-encoder keeps), stripped of its metadata
 * ([MediaCompressor.stripImage]) if [stripExif]. When that strip fails, [onStrippingFailed] says whether the original may go; a
 * `false` throws [StrippingFailedException]. [preCompressed] is a re-encode the caller already ran; it is used as is and, like
 * every temp made here, deleted afterwards, even on cancellation. [block] also gets the metadata of
 * the bytes it is handed.
 */
suspend fun <T> withPreparedMediaFile(
    file: File,
    stripExif: Boolean,
    quality: ImageCompressionTarget?,
    readMetadata: suspend (File) -> MediaMetadata = { MediaMetadataReader.compute(it) },
    preCompressed: File? = null,
    onStrippingFailed: suspend () -> Boolean = { true },
    block: suspend (prepared: File, metadata: MediaMetadata) -> T,
): T {
    var reencodedTemp: File? = null
    var strippedTemp: File? = null
    try {
        val reencode =
            when {
                preCompressed != null -> ReencodeResult.Reencoded(preCompressed)
                quality == null -> ReencodeResult.PassThrough(ImageReencoder.PassReason.BypassByUser)
                else -> ImageReencoder.reencode(file, quality)
            }
        val afterReencode =
            when (reencode) {
                is ReencodeResult.Reencoded -> reencode.file.also { reencodedTemp = it }
                is ReencodeResult.PassThrough -> file
            }
        // A re-encode already wiped EXIF; only an original still carries it.
        val finalFile =
            if (stripExif && reencode is ReencodeResult.PassThrough) {
                when (val stripped = MediaCompressor.stripImage(afterReencode)) {
                    is ImageFileStrip.Stripped -> {
                        stripped.file.also { strippedTemp = it }
                    }

                    is ImageFileStrip.Failed -> {
                        Log.w("PreparedMediaFile", "Metadata strip failed for ${file.name}", stripped.cause)
                        if (!onStrippingFailed()) throw StrippingFailedException("could not remove the metadata of ${file.name}")
                        afterReencode
                    }

                    else -> {
                        afterReencode
                    }
                }
            } else {
                afterReencode
            }
        return block(finalFile, readMetadata(finalFile))
    } finally {
        withContext(NonCancellable) {
            strippedTemp?.deleteOrWarn("PreparedMediaFile", "prepared stripped temp")
            reencodedTemp?.deleteOrWarn("PreparedMediaFile", "prepared reencoded temp")
        }
    }
}

/** What the shared uploader writes into a header besides hash and size: dimensions and preview hashes. */
fun MediaMetadata.previewHashes() =
    PreviewHashes(
        blurhash = blurhash?.let { BlurhashWrapper(it) },
        thumbhash = thumbhash?.let { ThumbhashWrapper(it) },
        dim = width?.let { w -> height?.let { h -> DimensionTag(w, h) } },
    )
