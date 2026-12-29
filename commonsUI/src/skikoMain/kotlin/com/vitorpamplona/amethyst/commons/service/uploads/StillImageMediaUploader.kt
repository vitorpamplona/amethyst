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

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.mediaServers.ServerName
import com.vitorpamplona.amethyst.commons.notices.UploadNotice
import com.vitorpamplona.amethyst.commons.service.http.HttpBody
import com.vitorpamplona.amethyst.commons.service.http.IRoleBasedHttpClientBuilder
import com.vitorpamplona.amethyst.commons.service.image.BlurhashWrapper
import com.vitorpamplona.amethyst.commons.service.image.ThumbhashWrapper
import com.vitorpamplona.amethyst.commons.service.upload.BlossomClient
import com.vitorpamplona.amethyst.commons.service.upload.FileHeader
import com.vitorpamplona.amethyst.commons.service.uploads.metadata.ImageMetadataStripper
import com.vitorpamplona.amethyst.commons.service.uploads.metadata.ImageStrip
import com.vitorpamplona.amethyst.commons.service.uploads.video.VideoHdrInfo
import com.vitorpamplona.amethyst.commons.service.uploads.video.VideoInfo
import com.vitorpamplona.amethyst.commons.ui.uploads.uploadFailureText
import com.vitorpamplona.amethyst.commons.util.platformFileSystem
import com.vitorpamplona.crypto.SymmetricCipher
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip94FileMetadata.tags.DimensionTag
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.IOException
import okio.Path
import okio.Path.Companion.toPath
import kotlin.coroutines.cancellation.CancellationException
import kotlin.random.Random

/**
 * Uploads where Skia or the system re-encodes still pictures (iOS, the web): the shared
 * [ServerUploader] (Blossom with fallback servers, `/media`, the served-file check, mirrors, Buzz
 * workspaces, NIP-96), as Android and the desktop run it. Pictures are re-encoded by [transcoder],
 * which applies the quality slider and drops location and camera metadata; the ones it can't write
 * (GIF, WebP, AVIF) are cleaned by [ImageMetadataStripper].
 *
 * Videos and audio go through [videos] where there is one (the web): compressed, trimmed, or
 * rewritten without their metadata. Without one (iOS), or when it can't, they go up as they are:
 * when the user asked for metadata to be stripped, [MediaUploader.upload]'s `onStrippingFailed` asks
 * first.
 */
class StillImageMediaUploader(
    private val blossom: BlossomClient,
    nip96: Nip96Port,
    private val tempDir: Path,
    private val transcoder: StillImageTranscoder,
    /** What the user calls the file at a path, where that is not the path's own name (the web's copies). */
    private val pickedName: (Path) -> String? = { null },
    private val videos: VideoTranscoder? = null,
    private val files: UploadFiles = UploadFiles(),
) : MediaUploader {
    private val fs = platformFileSystem

    private val videoPreparer = videos?.let { VideoPreparer(it, files) }

    /** The temp files [videos] wrote, which hold no metadata: a strip leaves them alone. */
    private val clean = HashSet<Path>()

    override val videoCompression: VideoCompressionSupport get() = videos?.support ?: VideoCompressionSupport.Unsupported

    override val encodesH265: Boolean get() = videos?.encodesH265 ?: false

    override val videoTrim: Boolean get() = videos != null

    private val servers =
        ServerUploader(
            blossomFor = { blossom },
            nip96 = nip96,
            describeImage = { bytes, mime ->
                withContext(Dispatchers.Default) {
                    transcoder.describe(bytes, mime ?: OCTET_STREAM)?.let { PreviewHashes(it.blurhash?.let(::BlurhashWrapper), it.thumbhash?.let(::ThumbhashWrapper), DimensionTag(it.width, it.height)) }
                }
            },
            failureText = ::uploadFailureText,
        )

    private fun pathOf(uri: MediaUri): Path {
        val value = uri.toString()
        return value.removePrefix("file://").toPath()
    }

    /** The bytes to send and what the `imeta` tag says about them. */
    private class Prepared(
        val bytes: ByteArray,
        val mimeType: String,
        val dim: DimensionTag?,
        val blurhash: String?,
        val thumbhash: String?,
        val notices: List<UploadNotice> = emptyList(),
    ) {
        val local get() = PreviewHashes(blurhash?.let { BlurhashWrapper(it) }, thumbhash?.let { ThumbhashWrapper(it) }, dim)
    }

    /**
     * Reads [uri] and gets it ready to send: a still re-encoded when the slider or [stripMetadata]
     * asks for it. Null when the user declined to send a file whose metadata this platform cannot
     * strip: a video or audio without [videos], or a picture neither [transcoder] nor [ImageMetadataStripper] can clean.
     */
    private suspend fun prepare(
        uri: MediaUri,
        mimeType: String?,
        quality: CompressorQuality,
        useH265: Boolean,
        stripMetadata: Boolean,
        convertGifToMp4: Boolean,
        onStrippingFailed: suspend () -> Boolean,
        onProgress: (Double) -> Unit,
    ): Prepared? {
        val source = pathOf(uri)
        val type = mimeType ?: mimeType(uri) ?: OCTET_STREAM
        // Said now, not after minutes of rewriting a file that comes out as long.
        val limit = files.maxBytes
        if (limit != null && quality == CompressorQuality.UNCOMPRESSED && (files.size(source) ?: 0) > limit) throw IOException("The file is too large to send")
        if (videoPreparer != null) {
            val isPlayed = isPlayed(type)
            val owesStrip = stripMetadata && isPlayed && source !in clean
            val video = videoPreparer.prepare(source, type, quality, useH265, owesStrip, convertGifToMp4, onProgress)
            try {
                if (owesStrip && video?.stripped != true && !onStrippingFailed()) return null
                if (video != null || isPlayed) return readVideo(video ?: PreparedVideo(source, type, stripped = false))
            } finally {
                if (video != null && video.path != source) files.delete(video.path)
            }
        }
        val bytes = files.read(source)
        if (transcoder.reencodes(type) && (stripMetadata || quality != CompressorQuality.UNCOMPRESSED)) {
            val image =
                withContext(Dispatchers.Default) {
                    transcoder.reencode(bytes, type, quality.imageMaxDimension, if (quality == CompressorQuality.UNCOMPRESSED) LOSSLESS_ENOUGH else quality.imageQuality)
                }
            // A still that can't be decoded can't be stripped either: refuse rather than leak.
            if (image == null) {
                if (stripMetadata && !onStrippingFailed()) return null
            } else {
                return Prepared(image.bytes, image.mimeType, DimensionTag(image.width, image.height), image.blurhash, image.thumbhash)
            }
        }
        // A picture this can't write again is cleaned as it is.
        val strip = if (stripMetadata && !transcoder.reencodes(type)) withContext(Dispatchers.Default) { ImageMetadataStripper.strip(bytes) } else null
        val mayTell = strip is ImageStrip.Failed || (strip is ImageStrip.NotSupported && mayHoldMetadata(type))
        if (mayTell && !onStrippingFailed()) return null
        val sent = (strip as? ImageStrip.Stripped)?.bytes ?: bytes
        val described = if (type.startsWith("image")) withContext(Dispatchers.Default) { transcoder.describe(sent, type) } else null
        return Prepared(sent, type, described?.let { DimensionTag(it.width, it.height) }, described?.blurhash, described?.thumbhash)
    }

    /** The bytes of [video] with its size and the preview hashes of its first frame, as Android sends them. */
    private suspend fun readVideo(video: PreparedVideo): Prepared {
        val isVideo = isVideo(video.mimeType)
        val frame = if (isVideo) videos?.frames(video.path, listOf(0L), HASHED_FRAME_EDGE)?.firstOrNull() else null
        val described = frame?.let { withContext(Dispatchers.Default) { transcoder.describe(it, JPEG) } }
        val size = if (isVideo) videos?.probe(video.path)?.info?.resolution else null
        return Prepared(files.read(video.path), video.mimeType, size?.let { DimensionTag(it.width, it.height) }, described?.blurhash, described?.thumbhash, video.notices)
    }

    private fun isPlayed(type: String?) = type != null && (isVideo(type) || type.startsWith("audio", ignoreCase = true))

    private fun isVideo(type: String) = type.startsWith("video", ignoreCase = true)

    /** Whether a file sent as it is may say where it was made. A picture that is re-encoded was dealt with before. */
    private fun mayHoldMetadata(type: String): Boolean {
        val lower = type.lowercase()
        return when {
            lower.startsWith("video") || lower.startsWith("audio") -> true
            lower.startsWith("image") -> lower !in WITHOUT_LOCATION && !transcoder.reencodes(lower)
            else -> false
        }
    }

    override suspend fun upload(
        progress: UploadOrchestrator,
        uri: MediaUri,
        mimeType: String?,
        alt: String?,
        contentWarningReason: String?,
        compressionQuality: CompressorQuality,
        server: ServerName,
        account: Account,
        useH265: Boolean,
        stripMetadata: Boolean,
        onStrippingFailed: suspend () -> Boolean,
        convertGifToMp4: Boolean,
        forcedSigner: NostrSigner?,
    ): UploadingState.UploadingFinalState = send(progress, uri, mimeType, alt, contentWarningReason, compressionQuality, null, server, account, useH265, stripMetadata, onStrippingFailed, convertGifToMp4, forcedSigner)

    override suspend fun uploadEncrypted(
        progress: UploadOrchestrator,
        uri: MediaUri,
        mimeType: String?,
        alt: String?,
        contentWarningReason: String?,
        compressionQuality: CompressorQuality,
        encrypt: SymmetricCipher,
        server: ServerName,
        account: Account,
        useH265: Boolean,
        stripMetadata: Boolean,
        onStrippingFailed: suspend () -> Boolean,
        convertGifToMp4: Boolean,
        forcedSigner: NostrSigner?,
    ): UploadingState.UploadingFinalState = send(progress, uri, mimeType, alt, contentWarningReason, compressionQuality, encrypt, server, account, useH265, stripMetadata, onStrippingFailed, convertGifToMp4, forcedSigner)

    /**
     * Gets the file ready here (re-encoded, encrypted) and hands it to the shared [ServerUploader],
     * which Android, the desktop and amy use too: fallback servers, `/media`, the served-file
     * check, mirroring, Buzz workspaces and NIP-96.
     */
    private suspend fun send(
        progress: UploadOrchestrator,
        uri: MediaUri,
        mimeType: String?,
        alt: String?,
        contentWarningReason: String?,
        quality: CompressorQuality,
        cipher: SymmetricCipher?,
        server: ServerName,
        account: Account,
        useH265: Boolean,
        stripMetadata: Boolean,
        onStrippingFailed: suspend () -> Boolean,
        convertGifToMp4: Boolean,
        forcedSigner: NostrSigner?,
    ): UploadingState.UploadingFinalState {
        var notices = emptyList<UploadNotice>()
        val blob =
            try {
                progress.updateState(0.0, UploadingState.Compressing)
                val prepared =
                    prepare(uri, mimeType, quality, useH265, stripMetadata, convertGifToMp4, onStrippingFailed, compressing(progress))
                        ?: return progress.error(UploadError.UPLOAD_CANCELLED)
                notices = prepared.notices
                if (cipher == null) {
                    UploadBlob(HttpBody.of(prepared.bytes, prepared.mimeType), files.hashOf(prepared.bytes), pathOf(uri).name, prepared.local)
                } else {
                    withContext(Dispatchers.Default) { UploadBlob.encrypted(prepared.bytes, prepared.mimeType, cipher, prepared.local) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not prepare $uri", e)
                return progress.error(UploadError.FAILED_TO_UPLOAD_MEDIA, e.message ?: e::class.simpleName.orEmpty())
            }
        val sent = servers.upload(progress, blob, server, account.uploadAccount(), alt, contentWarningReason, forcedSigner)
        val result = (sent as? UploadingState.Finished)?.result as? UploadOrchestrator.OrchestratorResult.ServerResult
        if (result == null || notices.isEmpty()) return sent
        return progress.finish(notices.fold(result) { told, notice -> told.withNotice(notice) })
    }

    /** Shows an encoder's 0 to 1 on the part of the bar before the upload's own. */
    private fun compressing(progress: UploadOrchestrator): (Double) -> Unit = { fraction -> progress.updateState(COMPRESSING_START + (COMPRESSING_END - COMPRESSING_START) * fraction.coerceIn(0.0, 1.0), UploadingState.Compressing) }

    override suspend fun probeVideo(uri: MediaUri): VideoInfo? = videos?.probe(pathOf(uri))?.info

    // The encoders here write 8-bit video, so HDR is always tone mapped.
    override suspend fun probeHdr(uri: MediaUri): VideoHdrInfo? = videos?.probe(pathOf(uri))?.let { VideoHdrInfo(isHdr = it.isHdr, canKeepHdr = false) }

    override suspend fun videoDurationMs(uri: MediaUri): Long? = videos?.probe(pathOf(uri))?.durationMs

    override suspend fun videoFrame(
        uri: MediaUri,
        atMs: Long,
        maxEdge: Int,
    ): ByteArray? = videoFrames(uri, listOf(atMs), maxEdge).firstOrNull()

    override suspend fun videoFrames(
        uri: MediaUri,
        times: List<Long>,
        maxEdge: Int,
    ): List<ByteArray?> = videos?.frames(pathOf(uri), times, maxEdge) ?: times.map { null }

    override suspend fun trimVideo(
        uri: MediaUri,
        mimeType: String?,
        trim: VideoTrim,
    ): MediaCompressorResult? = videos?.trim(pathOf(uri), trim)?.let { cleanResult(it) }

    /** A file [videos] wrote, which its caller discards with [discardTempFile]. */
    private fun cleanResult(video: TranscodedVideo): MediaCompressorResult = cleanResult(video.path, video.mimeType)

    private fun cleanResult(
        path: Path,
        mimeType: String,
    ): MediaCompressorResult {
        clean += path
        return MediaCompressorResult(mediaUriOfFile(path), mimeType, files.size(path))
    }

    override suspend fun compressIfNeeded(
        progress: UploadOrchestrator,
        uri: MediaUri,
        mimeType: String?,
        compressionQuality: CompressorQuality,
        useH265: Boolean,
        convertGifToMp4: Boolean,
    ): MediaCompressorResult {
        val source = pathOf(uri)
        val type = mimeType ?: mimeType(uri) ?: OCTET_STREAM
        val video = videoPreparer?.prepare(source, type, compressionQuality, useH265, stripMetadata = false, convertGifToMp4, compressing(progress))
        if (video != null && video.path != source) return cleanResult(video.path, video.mimeType)
        if (compressionQuality == CompressorQuality.UNCOMPRESSED || !transcoder.reencodes(mimeType)) return MediaCompressorResult(uri, mimeType, fileSize(uri))
        val image =
            withContext(Dispatchers.Default) {
                val bytes = files.read(source)
                transcoder.reencode(bytes, mimeType, compressionQuality.imageMaxDimension, compressionQuality.imageQuality)
            } ?: return MediaCompressorResult(uri, mimeType, fileSize(uri))
        val written = writeTemp(image.bytes, image.mimeType)
        return MediaCompressorResult(written, image.mimeType, image.bytes.size.toLong())
    }

    /**
     * The Studio's Crop and the avatar and banner crop. Anything the platform decodes can be cropped; the
     * result is re-encoded like [compressIfNeeded]'s, so no metadata goes with it.
     */
    override suspend fun cropImage(
        uri: MediaUri,
        mimeType: String?,
        crop: ImageCrop,
    ): MediaCompressorResult? {
        val image =
            withContext(Dispatchers.Default) {
                val bytes = readBytes(uri) ?: return@withContext null
                transcoder.crop(bytes, mimeType, crop, CROP_JPEG_QUALITY, CROP_MAX_PIXELS)
            } ?: return null
        val written = writeTemp(image.bytes, image.mimeType)
        return MediaCompressorResult(written, image.mimeType, image.bytes.size.toLong())
    }

    override fun canStripMetadata(mimeType: String?): Boolean = mimeType?.lowercase() in CLEANED_AS_THEY_ARE || !mayHoldMetadata(mimeType ?: OCTET_STREAM) || (videos != null && isPlayed(mimeType))

    override suspend fun stripMetadata(
        uri: MediaUri,
        mimeType: String?,
    ): MediaUri {
        if (videos != null && isPlayed(mimeType)) {
            val source = pathOf(uri)
            if (source in clean) return uri
            // Never the original: its caller was told it would be clean (canStripMetadata).
            return cleanResult(videos.strip(source) ?: error(NOT_CLEANED)).uri
        }
        if (!transcoder.reencodes(mimeType)) {
            return when (val strip = withContext(Dispatchers.Default) { ImageMetadataStripper.strip(files.read(pathOf(uri))) }) {
                is ImageStrip.Stripped -> writeTemp(strip.bytes, mimeType ?: mimeType(uri) ?: OCTET_STREAM)
                ImageStrip.Clean -> uri
                else -> if (mimeType?.lowercase() in CLEANED_AS_THEY_ARE) error(NOT_CLEANED) else uri
            }
        }
        val image =
            withContext(Dispatchers.Default) {
                transcoder.reencode(files.read(pathOf(uri)), mimeType, null, LOSSLESS_ENOUGH)
            } ?: return uri
        return writeTemp(image.bytes, image.mimeType)
    }

    override suspend fun remoteFileHeader(
        url: String,
        httpClients: IRoleBasedHttpClientBuilder,
    ): FileHeader? {
        val bytes =
            try {
                blossom.download(url)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Download of $url failed", e)
                null
            } ?: return null
        val extension =
            url
                .substringBefore('?')
                .substringAfterLast('/')
                .substringAfterLast('.', "")
                .lowercase()
        val mime = MIME_BY_EXTENSION[extension] ?: OCTET_STREAM
        val image = if (mime.startsWith("image")) withContext(Dispatchers.Default) { transcoder.describe(bytes, mime) } else null
        return FileHeader(
            mimeType = mime,
            hash = sha256(bytes).toHexKey(),
            size = bytes.size,
            dim = image?.let { DimensionTag(it.width, it.height) },
            blurHash = image?.blurhash?.let { BlurhashWrapper(it) },
            thumbHash = image?.thumbhash?.let { ThumbhashWrapper(it) },
        )
    }

    override fun displayName(uri: MediaUri): String? = pickedName(pathOf(uri)) ?: super.displayName(uri)

    override fun mimeType(uri: MediaUri): String? = MIME_BY_EXTENSION[pathOf(uri).name.substringAfterLast('.', "").lowercase()]

    override suspend fun readBytes(uri: MediaUri): ByteArray? =
        try {
            files.read(pathOf(uri))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not read $uri", e)
            null
        }

    override suspend fun readRange(
        uri: MediaUri,
        offset: Long,
        length: Int,
    ): ByteArray? =
        try {
            files.readRange(pathOf(uri), offset, length)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not read $uri", e)
            null
        }

    override fun fileSize(uri: MediaUri): Long? = runCatching { files.size(pathOf(uri)) }.getOrNull()

    override fun discardTempFile(uri: MediaUri) {
        val path = pathOf(uri)
        if (path.parent != tempDir && path !in clean) return
        clean -= path
        try {
            files.delete(path)
        } catch (e: Exception) {
            Log.w(TAG, "Could not delete $path", e)
        }
    }

    private fun writeTemp(
        bytes: ByteArray,
        mimeType: String,
    ): MediaUri {
        fs.createDirectories(tempDir)
        val extension = extensionFromMimeType(mimeType) ?: "bin"
        val path = tempDir / "upload-${Random.nextLong().toULong().toString(16)}.$extension"
        fs.write(path) { write(bytes) }
        return mediaUriOfFile(path)
    }

    companion object {
        private const val TAG = "StillImageMediaUploader"
        private const val JPEG = "image/jpeg"

        // The frame a video's preview hashes are read from: they hold a few colors.
        private const val HASHED_FRAME_EDGE = 320

        // The upload's own part of the bar starts at COMPRESSING_END, as on the desktop.
        private const val COMPRESSING_START = 0.02
        private const val COMPRESSING_END = 0.2
        private const val NOT_CLEANED = "The location and camera details of this file could not be removed"

        /** What [ImageMetadataStripper] cleans where it can't be re-encoded. */
        private val CLEANED_AS_THEY_ARE = setOf("image/webp", "image/gif", "image/heic", "image/heif", "image/avif")
        private val WITHOUT_LOCATION = setOf("image/gif", "image/svg+xml")
        private const val OCTET_STREAM = "application/octet-stream"

        // The slider's "uncompressed" still has to be re-encoded to drop metadata.
        private const val LOSSLESS_ENOUGH = 95

        // As on Android: a crop keeps its detail up to 16 MP, written as a high-quality JPEG.
        private const val CROP_MAX_PIXELS = 4096L * 4096L
        private const val CROP_JPEG_QUALITY = 92

        private val MIME_BY_EXTENSION =
            mapOf(
                "jpg" to "image/jpeg",
                "jpeg" to "image/jpeg",
                "png" to "image/png",
                "gif" to "image/gif",
                "webp" to "image/webp",
                "heic" to "image/heic",
                "heif" to "image/heif",
                "avif" to "image/avif",
                "svg" to "image/svg+xml",
                "tif" to "image/tiff",
                "tiff" to "image/tiff",
                "dng" to "image/x-adobe-dng",
                "mp4" to "video/mp4",
                "m4v" to "video/x-m4v",
                "mov" to "video/quicktime",
                "webm" to "video/webm",
                "mkv" to "video/x-matroska",
                "3gp" to "video/3gpp",
                "avi" to "video/x-msvideo",
                "m4a" to "audio/mp4",
                "mp3" to "audio/mpeg",
                "ogg" to "audio/ogg",
                "opus" to "audio/opus",
                "wav" to "audio/wav",
                "aac" to "audio/aac",
                "flac" to "audio/flac",
                "pdf" to "application/pdf",
            )
    }
}
