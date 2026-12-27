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
package com.vitorpamplona.amethyst.ios

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.mediaServers.ServerName
import com.vitorpamplona.amethyst.commons.service.http.IRoleBasedHttpClientBuilder
import com.vitorpamplona.amethyst.commons.service.image.BlurhashWrapper
import com.vitorpamplona.amethyst.commons.service.image.ThumbhashWrapper
import com.vitorpamplona.amethyst.commons.service.upload.BlossomClient
import com.vitorpamplona.amethyst.commons.service.upload.FileHeader
import com.vitorpamplona.amethyst.commons.service.uploads.CompressorQuality
import com.vitorpamplona.amethyst.commons.service.uploads.ImageCrop
import com.vitorpamplona.amethyst.commons.service.uploads.MediaCompressorResult
import com.vitorpamplona.amethyst.commons.service.uploads.MediaUploader
import com.vitorpamplona.amethyst.commons.service.uploads.MediaUri
import com.vitorpamplona.amethyst.commons.service.uploads.Nip96Port
import com.vitorpamplona.amethyst.commons.service.uploads.PreviewHashes
import com.vitorpamplona.amethyst.commons.service.uploads.ServerUploader
import com.vitorpamplona.amethyst.commons.service.uploads.StringMediaUri
import com.vitorpamplona.amethyst.commons.service.uploads.UploadBlob
import com.vitorpamplona.amethyst.commons.service.uploads.UploadError
import com.vitorpamplona.amethyst.commons.service.uploads.UploadOrchestrator
import com.vitorpamplona.amethyst.commons.service.uploads.UploadingState
import com.vitorpamplona.amethyst.commons.service.uploads.extensionFromMimeType
import com.vitorpamplona.amethyst.commons.service.uploads.metadata.ImageMetadataStripper
import com.vitorpamplona.amethyst.commons.service.uploads.metadata.ImageStrip
import com.vitorpamplona.amethyst.commons.service.uploads.uploadAccount
import com.vitorpamplona.amethyst.commons.ui.uploads.uploadFailureText
import com.vitorpamplona.crypto.SymmetricCipher
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip94FileMetadata.tags.DimensionTag
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import okio.use
import kotlin.coroutines.cancellation.CancellationException
import kotlin.random.Random

/**
 * iOS uploads: the shared [ServerUploader] (Blossom with fallback servers, `/media`, the
 * served-file check, mirrors, Buzz workspaces, NIP-96) on the app's Ktor client, as Android and
 * the desktop run it on OkHttp. Still pictures are re-encoded by [IosImageTranscoder], which applies the
 * quality slider and drops location and camera metadata; the pictures it can't write (GIF, WebP,
 * AVIF) are cleaned by [ImageMetadataStripper]. Videos and audio go up as they are: when
 * the user asked for metadata to be stripped, [MediaUploader.upload]'s `onStrippingFailed` asks
 * first. Video compression comes with the rest of B5.
 */
internal class IosMediaUploader(
    private val blossom: BlossomClient,
    nip96: Nip96Port,
    private val tempDir: Path,
) : MediaUploader {
    private val fs = FileSystem.SYSTEM

    private val servers =
        ServerUploader(
            blossomFor = { blossom },
            nip96 = nip96,
            describeImage = { bytes, mime ->
                withContext(Dispatchers.Default) {
                    IosImageTranscoder.describe(bytes, mime ?: OCTET_STREAM)?.let { PreviewHashes(it.blurhash?.let(::BlurhashWrapper), it.thumbhash?.let(::ThumbhashWrapper), DimensionTag(it.width, it.height)) }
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
    ) {
        val local get() = PreviewHashes(blurhash?.let { BlurhashWrapper(it) }, thumbhash?.let { ThumbhashWrapper(it) }, dim)
    }

    /**
     * Reads [uri] and gets it ready to send: a still re-encoded when the slider or [stripMetadata]
     * asks for it. Null when the user declined to send a video or audio file whose metadata this
     * platform cannot strip yet.
     */
    private suspend fun prepare(
        uri: MediaUri,
        mimeType: String?,
        quality: CompressorQuality,
        stripMetadata: Boolean,
        onStrippingFailed: suspend () -> Boolean,
    ): Prepared? {
        val original = withContext(Dispatchers.IO) { fs.read(pathOf(uri)) { readByteArray() } }
        val type = mimeType ?: mimeType(uri) ?: OCTET_STREAM
        // A picture this can't write again (GIF, WebP, AVIF) is cleaned as it is.
        val strip = if (stripMetadata && !IosImageTranscoder.reencodes(type)) withContext(Dispatchers.Default) { ImageMetadataStripper.strip(original) } else null
        if (strip is ImageStrip.Failed && !onStrippingFailed()) return null
        val bytes = (strip as? ImageStrip.Stripped)?.bytes ?: original
        if (IosImageTranscoder.reencodes(type) && (stripMetadata || quality != CompressorQuality.UNCOMPRESSED)) {
            val image =
                withContext(Dispatchers.Default) {
                    IosImageTranscoder.reencode(bytes, type, quality.imageMaxDimension, if (quality == CompressorQuality.UNCOMPRESSED) LOSSLESS_ENOUGH else quality.imageQuality)
                }
            // A still that can't be decoded can't be stripped either: refuse rather than leak.
            if (image == null) {
                if (stripMetadata && !onStrippingFailed()) return null
            } else {
                return Prepared(image.bytes, image.mimeType, DimensionTag(image.width, image.height), image.blurhash, image.thumbhash)
            }
        }
        val isTimed = type.startsWith("video") || type.startsWith("audio")
        if (stripMetadata && isTimed && !onStrippingFailed()) return null
        val described = if (type.startsWith("image")) withContext(Dispatchers.Default) { IosImageTranscoder.describe(bytes, type) } else null
        return Prepared(bytes, type, described?.let { DimensionTag(it.width, it.height) }, described?.blurhash, described?.thumbhash)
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
    ): UploadingState.UploadingFinalState = send(progress, uri, mimeType, alt, contentWarningReason, compressionQuality, null, server, account, stripMetadata, onStrippingFailed, forcedSigner)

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
    ): UploadingState.UploadingFinalState = send(progress, uri, mimeType, alt, contentWarningReason, compressionQuality, encrypt, server, account, stripMetadata, onStrippingFailed, forcedSigner)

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
        stripMetadata: Boolean,
        onStrippingFailed: suspend () -> Boolean,
        forcedSigner: NostrSigner?,
    ): UploadingState.UploadingFinalState {
        val blob =
            try {
                progress.updateState(0.0, UploadingState.Compressing)
                val prepared = prepare(uri, mimeType, quality, stripMetadata, onStrippingFailed) ?: return progress.error(UploadError.UPLOAD_CANCELLED)
                withContext(Dispatchers.Default) {
                    if (cipher == null) {
                        UploadBlob.of(prepared.bytes, prepared.mimeType, prepared.local, pathOf(uri).name)
                    } else {
                        UploadBlob.encrypted(prepared.bytes, prepared.mimeType, cipher, prepared.local)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not prepare $uri", e)
                return progress.error(UploadError.FAILED_TO_UPLOAD_MEDIA, e.message ?: e::class.simpleName.orEmpty())
            }
        return servers.upload(progress, blob, server, account.uploadAccount(), alt, contentWarningReason, forcedSigner)
    }

    override suspend fun compressIfNeeded(
        progress: UploadOrchestrator,
        uri: MediaUri,
        mimeType: String?,
        compressionQuality: CompressorQuality,
        useH265: Boolean,
        convertGifToMp4: Boolean,
    ): MediaCompressorResult {
        if (compressionQuality == CompressorQuality.UNCOMPRESSED || !IosImageTranscoder.reencodes(mimeType)) return MediaCompressorResult(uri, mimeType, fileSize(uri))
        val image =
            withContext(Dispatchers.Default) {
                val bytes = fs.read(pathOf(uri)) { readByteArray() }
                IosImageTranscoder.reencode(bytes, mimeType, compressionQuality.imageMaxDimension, compressionQuality.imageQuality)
            } ?: return MediaCompressorResult(uri, mimeType, fileSize(uri))
        val written = writeTemp(image.bytes, image.mimeType)
        return MediaCompressorResult(written, image.mimeType, image.bytes.size.toLong())
    }

    /**
     * The Studio's Crop and the avatar and banner crop. Anything UIKit decodes can be cropped; the
     * result is re-encoded like [compressIfNeeded]'s, so no metadata goes with it.
     */
    override suspend fun cropImage(
        uri: MediaUri,
        mimeType: String?,
        crop: ImageCrop,
    ): MediaCompressorResult? {
        val image =
            withContext(Dispatchers.Default) {
                val bytes = runCatching { fs.read(pathOf(uri)) { readByteArray() } }.getOrNull() ?: return@withContext null
                IosImageTranscoder.crop(bytes, mimeType, crop, CROP_JPEG_QUALITY, CROP_MAX_PIXELS)
            } ?: return null
        val written = writeTemp(image.bytes, image.mimeType)
        return MediaCompressorResult(written, image.mimeType, image.bytes.size.toLong())
    }

    override suspend fun stripMetadata(
        uri: MediaUri,
        mimeType: String?,
    ): MediaUri {
        if (!IosImageTranscoder.reencodes(mimeType)) {
            val strip = withContext(Dispatchers.Default) { ImageMetadataStripper.strip(fs.read(pathOf(uri)) { readByteArray() }) }
            return if (strip is ImageStrip.Stripped) writeTemp(strip.bytes, mimeType ?: mimeType(uri) ?: OCTET_STREAM) else uri
        }
        val image =
            withContext(Dispatchers.Default) {
                IosImageTranscoder.reencode(fs.read(pathOf(uri)) { readByteArray() }, mimeType, null, LOSSLESS_ENOUGH)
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
        val image = if (mime.startsWith("image")) withContext(Dispatchers.Default) { IosImageTranscoder.describe(bytes, mime) } else null
        return FileHeader(
            mimeType = mime,
            hash = sha256(bytes).toHexKey(),
            size = bytes.size,
            dim = image?.let { DimensionTag(it.width, it.height) },
            blurHash = image?.blurhash?.let { BlurhashWrapper(it) },
            thumbHash = image?.thumbhash?.let { ThumbhashWrapper(it) },
        )
    }

    override fun mimeType(uri: MediaUri): String? = MIME_BY_EXTENSION[pathOf(uri).name.substringAfterLast('.', "").lowercase()]

    override suspend fun readBytes(uri: MediaUri): ByteArray? =
        try {
            withContext(Dispatchers.IO) { fs.read(pathOf(uri)) { readByteArray() } }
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
            withContext(Dispatchers.IO) {
                fs.openReadOnly(pathOf(uri)).use { handle ->
                    val out = ByteArray(length)
                    val read = handle.read(offset, out, 0, length)
                    if (read <= 0) ByteArray(0) else out.copyOf(read)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not read $uri", e)
            null
        }

    override fun fileSize(uri: MediaUri): Long? = runCatching { fs.metadataOrNull(pathOf(uri))?.size }.getOrNull()

    override fun discardTempFile(uri: MediaUri) {
        val path = pathOf(uri)
        if (path.parent != tempDir) return
        try {
            fs.delete(path, mustExist = false)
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
        return StringMediaUri(path.toString())
    }

    companion object {
        private const val TAG = "IosMediaUploader"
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
                "mp4" to "video/mp4",
                "m4v" to "video/x-m4v",
                "mov" to "video/quicktime",
                "webm" to "video/webm",
                "m4a" to "audio/mp4",
                "mp3" to "audio/mpeg",
                "ogg" to "audio/ogg",
                "opus" to "audio/opus",
                "wav" to "audio/wav",
                "pdf" to "application/pdf",
            )
    }
}
