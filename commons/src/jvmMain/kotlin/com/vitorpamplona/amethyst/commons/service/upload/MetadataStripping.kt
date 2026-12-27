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

import com.vitorpamplona.amethyst.commons.service.upload.video.FfmpegVideoCompressor
import com.vitorpamplona.amethyst.commons.service.upload.video.VideoCompressor
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** A file's metadata (where and when it was taken, the device) could not be removed. */
class StrippingFailedException(
    message: String,
) : Exception(message)

/** A file ready to send: [file] of type [mimeType], and what became of the metadata it had. */
class CleanedMedia(
    val file: File,
    val mimeType: String,
    val outcome: MetadataOutcome,
    /** The video had subtitles, which don't go: cameras and drones write positions there. */
    val leftOutSubtitles: Boolean = false,
) {
    /** Whether the file may still carry metadata nobody asked to keep. */
    val mayCarryMetadata get() = outcome == MetadataOutcome.NOT_SUPPORTED && (mimeType.startsWith("image/") || mimeType.startsWith("video/") || mimeType.startsWith("audio/"))
}

/** Removes a media file's metadata with the apps' strippers, for a caller that has no one to ask when it fails. */
object MetadataStripping {
    /**
     * Runs [block] on [file] without its metadata: a picture's ([MediaCompressor.stripImage]), a
     * video's or audio's container tags (through ffmpeg). Throws [StrippingFailedException], and
     * runs nothing, when one of those can't be cleaned. Other formats, and any file with
     * [keepMetadata], go as they are; [CleanedMedia.outcome] says which it was.
     */
    suspend fun <T> withStripped(
        file: File,
        mimeType: String = MediaMetadataReader.typeOf(file),
        keepMetadata: Boolean = false,
        video: VideoCompressor = FfmpegVideoCompressor(),
        block: suspend (CleanedMedia) -> T,
    ): T {
        val cleaned = if (keepMetadata) CleanedMedia(file, mimeType, MetadataOutcome.KEPT) else clean(file, mimeType, video)
        return try {
            block(cleaned)
        } finally {
            if (cleaned.file != file && !cleaned.file.delete() && cleaned.file.exists()) Log.w("MetadataStripping") { "could not delete ${cleaned.file}" }
        }
    }

    private suspend fun clean(
        file: File,
        mimeType: String,
        video: VideoCompressor,
    ): CleanedMedia =
        when (val image = withContext(Dispatchers.IO) { MediaCompressor.stripImage(file) }) {
            is ImageFileStrip.Stripped -> {
                CleanedMedia(image.file, imageType(file, mimeType), MetadataOutcome.STRIPPED)
            }

            is ImageFileStrip.Clean -> {
                CleanedMedia(file, imageType(file, mimeType), MetadataOutcome.NONE_FOUND)
            }

            is ImageFileStrip.Failed -> {
                throw StrippingFailedException("could not remove the metadata of ${file.name} (${image.cause.message})")
            }

            is ImageFileStrip.NotSupported -> {
                when {
                    // Remuxed into an MP4, whatever it came in.
                    mimeType.startsWith("video/") -> CleanedMedia(video.strip(file) ?: failed(file, video), "video/mp4", MetadataOutcome.STRIPPED, video.hasSubtitles(file))

                    // Checked first, so a plain recording needs no ffmpeg.
                    mimeType.startsWith("audio/") && withContext(Dispatchers.IO) { WavChunks.holdsOnlySound(file) } -> CleanedMedia(file, mimeType, MetadataOutcome.NONE_FOUND)

                    mimeType.startsWith("audio/") -> CleanedMedia(video.stripAudio(file) ?: failed(file, video), mimeType, MetadataOutcome.STRIPPED)

                    else -> CleanedMedia(file, mimeType, MetadataOutcome.NOT_SUPPORTED)
                }
            }
        }

    /** The type of a file whose bytes are a picture, whatever its name says; one the caller chose is kept. */
    private fun imageType(
        file: File,
        mimeType: String,
    ) = if (mimeType.startsWith("image/")) mimeType else ImageFormatSniffer.sniff(file).mimeType

    private fun failed(
        file: File,
        video: VideoCompressor,
    ): Nothing =
        throw StrippingFailedException(
            if (video.available) "ffmpeg could not remove the metadata of ${file.name}" else "removing the metadata of ${file.name} needs ffmpeg, which is not installed",
        )
}
