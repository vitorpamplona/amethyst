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
package com.vitorpamplona.amethyst.commons.service.uploads

import com.vitorpamplona.amethyst.commons.notices.UploadNotice
import com.vitorpamplona.amethyst.commons.service.uploads.video.VideoCompressionRules
import com.vitorpamplona.amethyst.commons.service.uploads.video.VideoResolution
import com.vitorpamplona.quartz.utils.Log
import okio.Path

/** The video or sound file to send for a picked one. */
class PreparedVideo(
    /** The picked file, or a new one for the caller to delete. */
    val path: Path,
    val mimeType: String,
    /** What the user should know about how it was prepared. */
    val notices: List<UploadNotice> = emptyList(),
    /** It holds only picture and sound: written anew, so neither location nor camera went along. */
    val stripped: Boolean,
)

/**
 * What happens to a picked video before it is sent, by the rules Android and the desktop follow: the
 * quality level's row of [VideoCompressionRules], the original when encoding fails or comes out no
 * smaller, and a metadata strip whenever the original goes up.
 */
class VideoPreparer(
    private val transcoder: VideoTranscoder,
    private val files: UploadFiles,
) {
    /** Null when there is nothing to do to a file of [type]: not a video or sound, or sent as it is. */
    suspend fun prepare(
        source: Path,
        type: String,
        quality: CompressorQuality,
        useH265: Boolean,
        stripMetadata: Boolean,
        convertGifToMp4: Boolean,
        onProgress: (Double) -> Unit,
    ): PreparedVideo? {
        val mime = type.lowercase()
        val isVideo = mime.startsWith("video/")
        val encodes = transcoder.support == VideoCompressionSupport.Supported
        return when {
            mime == GIF && convertGifToMp4 && encodes -> convertGif(source, type, onProgress)
            isVideo && quality != CompressorQuality.UNCOMPRESSED && encodes -> compress(source, type, quality, useH265, stripMetadata, onProgress)
            (isVideo || mime.startsWith("audio/")) && stripMetadata -> original(source, type, true, emptyList())
            else -> null
        }
    }

    private suspend fun compress(
        source: Path,
        type: String,
        quality: CompressorQuality,
        useH265: Boolean,
        stripMetadata: Boolean,
        onProgress: (Double) -> Unit,
    ): PreparedVideo {
        val hevc = useH265 && transcoder.encodesH265
        val encoded =
            transcoder.compress(source, targetFor(transcoder.probe(source), quality, hevc), onProgress)
                ?: return original(source, type, stripMetadata, listOf(UploadNotice.VideoCompressionFailed(null)))
        val before = files.size(source)
        val after = files.size(encoded.path)
        if (before != null && after != null && after >= before) {
            Log.i(TAG) { "The encoded video is not smaller ($after >= $before bytes): sending the original" }
            files.delete(encoded.path)
            return original(source, type, stripMetadata, listOf(UploadNotice.CompressionNotSmaller))
        }
        return PreparedVideo(encoded.path, encoded.mimeType, if (useH265 && !hevc) listOf(UploadNotice.HevcUnavailable) else emptyList(), stripped = true)
    }

    private suspend fun convertGif(
        source: Path,
        type: String,
        onProgress: (Double) -> Unit,
    ): PreparedVideo {
        // The Medium row's bitrate for the GIF's size, which it keeps, as Android's converter.
        val size = PictureHeaders.gifSize(files.readRange(source, 0, PictureHeaders.GIF_HEADER_BYTES))
        val bitrate = size?.let { (w, h) -> VideoCompressionRules.ruleFor(CompressorQuality.MEDIUM, VideoResolution(w, h).getStandard())?.getBitrateBps(DEFAULT_FRAME_RATE, false) }
        val converted =
            transcoder.convertGif(source, bitrate ?: VideoCompressionRules.PROBE_FAILED_BITRATE_BPS, onProgress)
                ?: return PreparedVideo(source, type, listOf(UploadNotice.VideoCompressionFailed(null)), stripped = true)
        return PreparedVideo(converted.path, converted.mimeType, stripped = true)
    }

    /** The picked file itself, rewritten without its metadata when asked and possible. */
    private suspend fun original(
        source: Path,
        type: String,
        stripMetadata: Boolean,
        notices: List<UploadNotice>,
    ): PreparedVideo {
        val clean = if (stripMetadata) transcoder.strip(source) else null
        return if (clean != null) {
            PreparedVideo(clean.path, clean.mimeType, notices, stripped = true)
        } else {
            PreparedVideo(source, type, notices, stripped = false)
        }
    }

    companion object {
        private const val TAG = "VideoPreparer"
        private const val GIF = "image/gif"
        private const val DEFAULT_FRAME_RATE = 30f

        /** The size and bitrate [quality] gives a video, or 2 Mbps at its own size when it can't be probed. */
        internal fun targetFor(
            probed: ProbedVideo?,
            quality: CompressorQuality,
            h265: Boolean,
        ): VideoTarget {
            val info = probed?.info
            val rule = info?.let { VideoCompressionRules.ruleFor(quality, it.resolution.getStandard()) } ?: return VideoTarget(null, null, VideoCompressionRules.PROBE_FAILED_BITRATE_BPS, h265)
            val size = info.resolution.limitedTo(rule.shortSide)
            return VideoTarget(size.width, size.height, rule.getBitrateBps(info.framerate.takeIf { it > 0f } ?: DEFAULT_FRAME_RATE, h265), h265)
        }
    }
}
