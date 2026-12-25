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
import com.vitorpamplona.amethyst.commons.service.uploads.MediaUri
import com.vitorpamplona.amethyst.commons.service.uploads.SelectedMedia
import com.vitorpamplona.amethyst.commons.service.uploads.UploadOrchestrator
import com.vitorpamplona.amethyst.commons.service.uploads.lastPathSegmentOrNull
import com.vitorpamplona.amethyst.commons.service.uploads.refineMediaType
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.io.encoding.Base64

private const val TAG = "AssistantPictures"

/** What [assistantPicture] made of a picked file. */
sealed interface AssistantPicture {
    class Ready(
        val image: ImageInput,
    ) : AssistantPicture

    /** It can't be read, isn't a picture the endpoints take, or is too large. */
    data object Unreadable : AssistantPicture

    /** It says where it was taken, and that couldn't be taken out. */
    data object KeepsLocation : AssistantPicture
}

/**
 * [media] as the model takes it. Shrunk first (HIGH: 1920 px) on every platform: the endpoints
 * scale a large picture down anyway, and a phone's full-size photo is past [ImageInput.MAX_BYTES].
 * The quiet preview compressor where the platform has one (Android, desktop), else the upload
 * compressor (iOS), which on Android would toast. A GIF or an animated WebP isn't shrunk, so it
 * keeps its frames.
 *
 * The picture goes to the user's AI provider, so it never carries the place it was taken: when the
 * bytes still hold a location ([carriesLocation]) after the shrink, or with no shrink at all, the
 * platform's stripper runs on them, and a picture that keeps its location anyway is refused. The
 * stripper may flatten an animated picture; the endpoints read one frame of it anyway.
 */
suspend fun MediaUploader.assistantPicture(picked: SelectedMedia): AssistantPicture =
    // Off the main thread: the composer calls this from a click, and the scan and the Base64 of a
    // few MB would stall frames.
    withContext(Dispatchers.Default) { prepare(picked) }

private suspend fun MediaUploader.prepare(picked: SelectedMedia): AssistantPicture {
    // An animated WebP says image/webp like a photo: only its header tells.
    val media = refineMediaType(picked)
    val temporary = mutableListOf<MediaUri>()
    try {
        val shrunk =
            if (media.isAnimated()) {
                null
            } else {
                attempt("shrink") {
                    previewImageCompression(media.uri, media.mimeType, CompressorQuality.HIGH)?.compressedUri
                        ?: compressIfNeeded(UploadOrchestrator(), media.uri, media.mimeType, CompressorQuality.HIGH, useH265 = false, convertGifToMp4 = false)
                            .uri
                            .takeIf { it != media.uri }
                }
            }
        shrunk?.let(temporary::add)
        var source = shrunk ?: media.uri
        var bytes = readPicture(source) ?: return AssistantPicture.Unreadable
        if (locatedOrUnknown(bytes)) {
            val stripped = attempt("strip") { stripMetadata(source, pictureType(bytes)) }
            if (stripped != null && stripped != source) {
                temporary += stripped
                source = stripped
                bytes = readPicture(source) ?: return AssistantPicture.Unreadable
            }
        }
        if (locatedOrUnknown(bytes)) return AssistantPicture.KeepsLocation
        val type = pictureType(bytes) ?: return AssistantPicture.Unreadable
        return AssistantPicture.Ready(ImageInput(media.uri.lastPathSegmentOrNull() ?: "picture", type, Base64.Default.encode(bytes)))
    } finally {
        temporary.forEach { discardTempFile(it) }
    }
}

/** [carriesLocation], failing closed: metadata it can't parse counts as a location. */
private fun locatedOrUnknown(bytes: ByteArray): Boolean =
    try {
        carriesLocation(bytes)
    } catch (e: Exception) {
        Log.w(TAG, "Could not read a picture's metadata", e)
        true
    }

/** The whole file, or null when it can't be read or is past [ImageInput.MAX_BYTES]. */
private suspend fun MediaUploader.readPicture(uri: MediaUri): ByteArray? = readRange(uri, 0, ImageInput.MAX_BYTES + 1)?.takeIf { it.size <= ImageInput.MAX_BYTES }

private suspend fun <T> attempt(
    step: String,
    block: suspend () -> T,
): T? =
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Could not $step a picture for the assistant", e)
        null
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
