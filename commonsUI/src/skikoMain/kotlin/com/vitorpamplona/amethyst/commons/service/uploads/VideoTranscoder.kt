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

import com.vitorpamplona.amethyst.commons.service.uploads.video.VideoInfo
import okio.Path

/** What a video (or a sound file) says about itself. */
class ProbedVideo(
    /** The size as it displays, after any rotation, and the frame rate; null for sound alone. */
    val info: VideoInfo?,
    val durationMs: Long,
    /** HLG or PQ. */
    val isHdr: Boolean,
)

/** What to encode a video as. */
class VideoTarget(
    /** The size as it displays; null keeps the source's. */
    val width: Int?,
    val height: Int?,
    val bitrate: Int,
    val h265: Boolean,
)

/** A file a [VideoTranscoder] wrote, for the caller to delete ([UploadFiles.delete]). It holds no metadata. */
class TranscodedVideo(
    val path: Path,
    val mimeType: String,
    /** The size as it displays; 0 for sound alone. */
    val width: Int,
    val height: Int,
)

/**
 * The platform's video tools for [StillImageMediaUploader]. Every call that writes a file returns
 * null when it can't (a codec this platform lacks, a file it can't read) and leaves nothing behind
 * when it is cancelled.
 */
interface VideoTranscoder {
    /** Whether [compress] and [convertGif] work here. Snapshot state where it takes time to find out. */
    val support: VideoCompressionSupport

    /** Whether [compress] can write H.265 here. */
    val encodesH265: Boolean

    suspend fun probe(source: Path): ProbedVideo?

    /** An MP4 of [source], the rotation applied and the sound kept. [onProgress] goes from 0 to 1. */
    suspend fun compress(
        source: Path,
        target: VideoTarget,
        onProgress: (Double) -> Unit,
    ): TranscodedVideo?

    /** The GIF at [source] as an MP4 of its own size. */
    suspend fun convertGif(
        source: Path,
        bitrate: Int,
        onProgress: (Double) -> Unit,
    ): TranscodedVideo?

    /** The picture and sound of [source], a video or a sound file, as they are, without anything else it says. */
    suspend fun strip(source: Path): TranscodedVideo?

    /** [strip] of one part, from the key frame at or before its start. */
    suspend fun trim(
        source: Path,
        trim: VideoTrim,
    ): TranscodedVideo?

    /** The frame at each of [times], no larger than [maxEdge] on its long side, as JPEGs. */
    suspend fun frames(
        source: Path,
        times: List<Long>,
        maxEdge: Int,
    ): List<ByteArray?>
}
