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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.assistant

import com.vitorpamplona.agents.ImageInput
import com.vitorpamplona.amethyst.commons.service.uploads.CompressorQuality
import com.vitorpamplona.amethyst.commons.service.uploads.MediaUploader
import com.vitorpamplona.amethyst.commons.service.uploads.SelectedMedia
import com.vitorpamplona.amethyst.commons.service.uploads.UploadOrchestrator
import com.vitorpamplona.amethyst.commons.service.uploads.lastPathSegmentOrNull
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlin.io.encoding.Base64

private const val TAG = "AssistantPictures"

/**
 * [media] as the model takes a picture, or null when it can't be read, isn't a picture the
 * endpoints take, or is too large. Shrunk first (HIGH: 1920 px) on every platform: the endpoints
 * scale a large picture down anyway, and a phone's full-size photo is past [ImageInput.MAX_BYTES].
 * The quiet preview compressor where the platform has one (Android, desktop), else the upload
 * compressor (iOS), which on Android would toast. A GIF goes as it is, so it keeps its frames.
 */
suspend fun MediaUploader.assistantPicture(media: SelectedMedia): ImageInput? {
    val shrunk =
        if (media.isAnimated()) {
            null
        } else {
            try {
                previewImageCompression(media.uri, media.mimeType, CompressorQuality.HIGH)?.compressedUri
                    ?: compressIfNeeded(UploadOrchestrator(), media.uri, media.mimeType, CompressorQuality.HIGH, useH265 = false, convertGifToMp4 = false)
                        .uri
                        .takeIf { it != media.uri }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not shrink a picture for the assistant", e)
                null
            }
        }
    try {
        val bytes = readRange(shrunk ?: media.uri, 0, ImageInput.MAX_BYTES + 1) ?: return null
        if (bytes.size > ImageInput.MAX_BYTES) return null
        val type = pictureType(bytes) ?: return null
        return ImageInput(media.uri.lastPathSegmentOrNull() ?: "picture", type, Base64.Default.encode(bytes))
    } finally {
        shrunk?.let { discardTempFile(it) }
    }
}

/** The picture formats the OpenAI-compatible endpoints take, by their first bytes. */
internal fun pictureType(bytes: ByteArray): String? {
    fun at(
        index: Int,
        vararg values: Int,
    ) = bytes.size >= index + values.size && values.indices.all { bytes[index + it].toInt() and 0xFF == values[it] }
    return when {
        at(0, 0xFF, 0xD8, 0xFF) -> "image/jpeg"
        at(0, 0x89, 0x50, 0x4E, 0x47) -> "image/png"
        at(0, 0x47, 0x49, 0x46, 0x38) -> "image/gif"
        at(0, 0x52, 0x49, 0x46, 0x46) && at(8, 0x57, 0x45, 0x42, 0x50) -> "image/webp"
        else -> null
    }
}
