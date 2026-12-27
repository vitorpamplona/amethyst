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

/** Removes a media file's metadata with the apps' strippers, for a caller that has no one to ask when it fails. */
object MetadataStripping {
    /**
     * Runs [block] on [file] without its metadata: a JPEG's EXIF, a video's or audio's container
     * tags (through ffmpeg). Throws [StrippingFailedException], and runs nothing, when a file that
     * may carry some can't be cleaned. Other files go as they are.
     */
    suspend fun <T> withStripped(
        file: File,
        mimeType: String,
        video: VideoCompressor = FfmpegVideoCompressor(),
        block: suspend (File) -> T,
    ): T {
        val stripped =
            when {
                mimeType.startsWith("video/") -> video.strip(file) ?: throw StrippingFailedException("could not remove the metadata of ${file.name} (is ffmpeg installed?)")
                mimeType.startsWith("audio/") -> video.stripAudio(file) ?: throw StrippingFailedException("could not remove the metadata of ${file.name} (is ffmpeg installed?)")
                else -> withContext(Dispatchers.IO) { withoutExif(file) }
            }
        return try {
            block(stripped)
        } finally {
            if (stripped != file && !stripped.delete() && stripped.exists()) Log.w("MetadataStripping") { "could not delete $stripped" }
        }
    }

    private fun withoutExif(file: File): File {
        if (ImageFormatSniffer.sniff(file) !is ImageFormat.Jpeg) return file
        val stripped = MediaCompressor.stripExif(file)
        if (stripped != file) return stripped
        // stripExif hands the original back both when there is nothing to cut and when it fails.
        val bytes = file.readBytes()
        if (JpegSegments.withoutExif(bytes)?.size != bytes.size) throw StrippingFailedException("could not remove the metadata of ${file.name}")
        return file
    }
}
