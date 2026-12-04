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
import com.vitorpamplona.amethyst.commons.model.mediaServers.ServerType
import com.vitorpamplona.amethyst.commons.model.mediaServers.blossomUploadOrder
import com.vitorpamplona.amethyst.commons.service.http.IRoleBasedHttpClientBuilder
import com.vitorpamplona.amethyst.commons.service.image.BlurhashWrapper
import com.vitorpamplona.amethyst.commons.service.image.ThumbhashWrapper
import com.vitorpamplona.amethyst.commons.service.upload.BlossomAuth
import com.vitorpamplona.amethyst.commons.service.upload.FileHeader
import com.vitorpamplona.amethyst.commons.service.upload.KtorBlossomClient
import com.vitorpamplona.amethyst.commons.service.upload.ServedBlob
import com.vitorpamplona.amethyst.commons.service.upload.blossom.BlossomUploadMirror
import com.vitorpamplona.amethyst.commons.service.upload.uploadToFirstAccepting
import com.vitorpamplona.amethyst.commons.service.uploads.CompressorQuality
import com.vitorpamplona.amethyst.commons.service.uploads.ImageCrop
import com.vitorpamplona.amethyst.commons.service.uploads.MediaCompressorResult
import com.vitorpamplona.amethyst.commons.service.uploads.MediaUploader
import com.vitorpamplona.amethyst.commons.service.uploads.MediaUri
import com.vitorpamplona.amethyst.commons.service.uploads.StringMediaUri
import com.vitorpamplona.amethyst.commons.service.uploads.UploadError
import com.vitorpamplona.amethyst.commons.service.uploads.UploadOrchestrator
import com.vitorpamplona.amethyst.commons.service.uploads.UploadingState
import com.vitorpamplona.amethyst.commons.service.uploads.extensionFromMimeType
import com.vitorpamplona.amethyst.commons.service.uploads.nip96.Nip96Client
import com.vitorpamplona.crypto.SymmetricCipher
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip94FileMetadata.tags.DimensionTag
import com.vitorpamplona.quartz.nip98HttpAuth.HTTPAuthorizationEvent
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import okio.use
import kotlin.coroutines.cancellation.CancellationException
import kotlin.random.Random

/**
 * iOS uploads: Blossom, over the app's Ktor client ([KtorBlossomClient]), trying the user's other
 * Blossom servers when the chosen one refuses ([uploadToFirstAccepting], shared with the JVM).
 * NIP-96 servers go through [Nip96Client], the one Android and the desktop use, over Ktor
 * ([KtorNip96Transport]). Still pictures are re-encoded by [IosImageTranscoder], which applies the
 * quality slider and drops location and camera metadata. Videos and audio go up as they are: when
 * the user asked for metadata to be stripped, [MediaUploader.upload]'s `onStrippingFailed` asks
 * first. Video compression comes with the rest of B5.
 */
class IosMediaUploader(
    private val blossom: KtorBlossomClient,
    private val nip96: Nip96Client<ByteArray>,
    private val tempDir: Path,
) : MediaUploader {
    private val fs = FileSystem.SYSTEM

    private fun pathOf(uri: MediaUri): Path {
        val value = uri.toString()
        return value.removePrefix("file://").toPath()
    }

    private fun isBlossom(server: ServerName) = server.type == ServerType.Blossom || server.type == ServerType.BuzzWorkspace

    private fun fallbacks(
        server: ServerName,
        account: Account,
    ): List<String> = blossomUploadOrder(server, account.blossomServers.hostNameFlow.value).drop(1).map { it.baseUrl }

    /** The bytes to send and what the `imeta` tag says about them. */
    private class Prepared(
        val bytes: ByteArray,
        val mimeType: String,
        val dim: DimensionTag?,
        val blurhash: String?,
        val thumbhash: String?,
    ) {
        fun header(
            hash: String,
            size: Int,
        ) = FileHeader(mimeType, hash, size, dim, blurhash?.let { BlurhashWrapper(it) }, thumbhash?.let { ThumbhashWrapper(it) })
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
        val bytes = withContext(Dispatchers.IO) { fs.read(pathOf(uri)) { readByteArray() } }
        val type = mimeType ?: mimeType(uri) ?: OCTET_STREAM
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

    private fun failed(
        progress: UploadOrchestrator,
        e: Exception,
    ): UploadingState.UploadingFinalState {
        if (e is CancellationException) throw e
        Log.w(TAG, "Upload failed", e)
        return progress.error(UploadError.FAILED_TO_UPLOAD_MEDIA, e.message ?: e::class.simpleName.orEmpty())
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
        if (!isBlossom(server)) return sendNip96(progress, uri, mimeType, alt, contentWarningReason, quality, cipher, server, account, stripMetadata, onStrippingFailed, forcedSigner)
        return try {
            progress.updateState(0.0, UploadingState.Compressing)
            val prepared = prepare(uri, mimeType, quality, stripMetadata, onStrippingFailed) ?: return progress.error(UploadError.UPLOAD_CANCELLED)
            val plainHash = sha256(prepared.bytes).toHexKey()
            // An encrypted blob goes up as an opaque octet stream, so the server can't tell what it holds.
            val body = cipher?.encrypt(prepared.bytes) ?: prepared.bytes
            val hash = if (cipher == null) plainHash else sha256(body).toHexKey()
            val contentType = if (cipher == null) prepared.mimeType else OCTET_STREAM
            // BUD-05: the user asked servers to optimize. Never an encrypted blob, which a re-encode would ruin.
            if (cipher == null && optimizes(server, account, forcedSigner)) return sendToMedia(progress, prepared, hash, alt, server, account)
            val auth = BlossomAuth.createUploadAuth(hash, body.size.toLong(), alt ?: if (cipher == null) "Upload $hash" else "Encrypted upload", forcedSigner ?: account.signer)

            progress.updateState(COMPRESSING_CEILING, UploadingState.Uploading)
            val onProgress = progress.uploadProgress(COMPRESSING_CEILING, SENT_CEILING)
            val fallbackServers = fallbacks(server, account)
            val accepted =
                uploadToFirstAccepting(server.baseUrl, fallbackServers) { target ->
                    blossom.uploadOrHeld(hash, body.size.toLong(), contentType, target) {
                        blossom.upload(body, contentType, target, auth, onProgress)
                    }
                }
            val url = accepted.result.url ?: return progress.error(UploadError.SERVER_DID_NOT_PROVIDE_URL)
            val finished =
                progress.finish(
                    UploadOrchestrator.OrchestratorResult.ServerResult(
                        fileHeader = prepared.header(hash, body.size),
                        url = url,
                        magnet = null,
                        uploadedHash = accepted.result.sha256 ?: hash,
                        mimeTypeBeforeEncryption = if (cipher == null) null else prepared.mimeType,
                        hashBeforeEncryption = if (cipher == null) null else plainHash,
                        notices = listOfNotNull(accepted.notice(server.baseUrl)),
                    ),
                )
            if (finished is UploadingState.Finished && BlossomUploadMirror.wanted(account, server.type == ServerType.BuzzWorkspace, forcedSigner)) {
                mirrorInBackground(url, accepted.result.sha256 ?: hash, body.size.toLong(), contentType, accepted.server, account)
            }
            finished
        } catch (e: Exception) {
            failed(progress, e)
        }
    }

    /** As on Android: only the account's own uploads to a public server, never a Buzz workspace's. */
    private fun optimizes(
        server: ServerName,
        account: Account,
        forcedSigner: NostrSigner?,
    ) = server.type == ServerType.Blossom && forcedSigner == null && account.settings.optimizeMediaOnUpload.value

    /**
     * BUD-05 `PUT /media` to the chosen server, which may re-encode the file: what it serves is
     * downloaded once and hashed for the `imeta` tag. No fallback server, as on Android: one that
     * lacks `/media` fails the upload rather than silently storing an unoptimized copy elsewhere.
     */
    private suspend fun sendToMedia(
        progress: UploadOrchestrator,
        prepared: Prepared,
        hash: String,
        alt: String?,
        server: ServerName,
        account: Account,
    ): UploadingState.UploadingFinalState {
        val size = prepared.bytes.size.toLong()
        val auth = account.createBlossomMediaAuth(hash, size, alt ?: "Upload $hash").toAuthorizationHeader()

        progress.updateState(COMPRESSING_CEILING, UploadingState.Uploading)
        val result = blossom.uploadMedia(prepared.bytes, prepared.mimeType, server.baseUrl, auth, progress.uploadProgress(COMPRESSING_CEILING, READ_BACK_CEILING))
        val url = result.url?.ifBlank { null } ?: return progress.error(UploadError.SERVER_DID_NOT_PROVIDE_URL)

        progress.updateState(READ_BACK_CEILING, UploadingState.Downloading)
        val served = hashServed(url) ?: return progress.error(UploadError.COULD_NOT_DOWNLOAD_FROM_SERVER)
        progress.updateState(HASHING_CEILING, UploadingState.Hashing)
        val servedHash = served.sha256
        val servedSize = served.size.toInt()
        // An optimized picture may have another size or format: describe what is served. Only a
        // changed picture is downloaded whole, for its dimensions and preview hashes.
        val servedType = result.type ?: prepared.mimeType
        val described =
            if (servedHash != hash && servedType.startsWith("image")) {
                blossom.download(url)?.let { bytes -> withContext(Dispatchers.Default) { IosImageTranscoder.describe(bytes, servedType) } }
            } else {
                null
            }
        val header =
            if (described != null) {
                FileHeader(servedType, servedHash, servedSize, DimensionTag(described.width, described.height), described.blurhash?.let { BlurhashWrapper(it) }, described.thumbhash?.let { ThumbhashWrapper(it) })
            } else {
                prepared.header(servedHash, servedSize).let { if (servedType == it.mimeType) it else FileHeader(servedType, servedHash, servedSize, it.dim, it.blurHash, it.thumbHash) }
            }

        val finished =
            progress.finish(
                UploadOrchestrator.OrchestratorResult.ServerResult(
                    fileHeader = header,
                    url = url,
                    magnet = null,
                    uploadedHash = servedHash,
                    mimeTypeBeforeEncryption = null,
                    hashBeforeEncryption = null,
                ),
            )
        if (finished is UploadingState.Finished && BlossomUploadMirror.wanted(account, buzzWorkspace = false, forcedSigner = null)) {
            mirrorInBackground(url, servedHash, served.size, servedType, server.baseUrl, account)
        }
        return finished
    }

    /**
     * "Mirror uploads to all servers": the user's other Blossom servers pull the blob, after the
     * upload is done and on the account's scope, so it never delays or fails the post.
     */
    private fun mirrorInBackground(
        url: String,
        hash: String,
        size: Long,
        contentType: String,
        primary: String,
        account: Account,
    ) {
        account.scope.launch {
            try {
                BlossomUploadMirror.mirror(url, hash, size, contentType, primary, account) { blossom }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Background mirror failed", e)
            }
        }
    }

    /**
     * Sends to a NIP-96 server, as Android and the desktop do: the server may re-encode the file,
     * so what it serves is downloaded once and hashed for the `imeta` tag.
     */
    private suspend fun sendNip96(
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
    ): UploadingState.UploadingFinalState =
        try {
            progress.updateState(0.0, UploadingState.Compressing)
            val prepared = prepare(uri, mimeType, quality, stripMetadata, onStrippingFailed) ?: return progress.error(UploadError.UPLOAD_CANCELLED)
            val plainHash = if (cipher == null) null else sha256(prepared.bytes).toHexKey()
            val body = cipher?.encrypt(prepared.bytes) ?: prepared.bytes
            val contentType = if (cipher == null) prepared.mimeType else OCTET_STREAM
            val httpAuth: suspend (String, String, ByteArray?) -> HTTPAuthorizationEvent? =
                if (forcedSigner != null) {
                    { url, method, payload -> forcedSigner.sign(HTTPAuthorizationEvent.build(url, method, payload)) }
                } else {
                    account::createHTTPAuthorization
                }

            progress.updateState(COMPRESSING_CEILING, UploadingState.Uploading)
            val result =
                nip96.upload(
                    body = body,
                    length = body.size.toLong(),
                    contentType = contentType,
                    alt = alt,
                    sensitiveContent = contentWarningReason,
                    server = nip96.loadServerInfo(server.baseUrl),
                    onProgress = { percent -> progress.updateState(NIP96_SENT_CEILING + (NIP96_PROCESSING_SPAN * percent), UploadingState.ServerProcessing) },
                    httpAuth = httpAuth,
                    extensionFor = { extensionFromMimeType(it) },
                    onUploadProgress = progress.uploadProgress(COMPRESSING_CEILING, NIP96_SENT_CEILING),
                )

            val url = result.url?.ifBlank { null } ?: return progress.error(UploadError.SERVER_DID_NOT_PROVIDE_URL)
            progress.updateState(READ_BACK_CEILING, UploadingState.Downloading)
            val served = hashServed(url) ?: return progress.error(UploadError.COULD_NOT_DOWNLOAD_FROM_SERVER)
            progress.updateState(HASHING_CEILING, UploadingState.Hashing)
            val hash = served.sha256
            val local = prepared.header(hash, served.size.toInt())
            progress.finish(
                UploadOrchestrator.OrchestratorResult.ServerResult(
                    fileHeader =
                        FileHeader(
                            mimeType = result.type ?: contentType,
                            hash = hash,
                            size = served.size.toInt(),
                            dim = result.dimension ?: local.dim,
                            blurHash = result.blurHash ?: local.blurHash,
                            thumbHash = result.thumbHash ?: local.thumbHash,
                        ),
                    url = url,
                    magnet = result.magnet,
                    uploadedHash = result.sha256,
                    mimeTypeBeforeEncryption = if (cipher == null) null else prepared.mimeType,
                    hashBeforeEncryption = plainHash,
                ),
            )
        } catch (e: SignerExceptions.ReadOnlyException) {
            progress.error(UploadError.LOGIN_WITH_PRIVATE_KEY)
        } catch (e: Exception) {
            failed(progress, e)
        }

    /**
     * The hash and size of what [url] serves, asked again for a while: a NIP-96 server may not serve
     * a file at once. Hashed as it streams, as Android does, so a long video is never held in memory
     * a second time.
     */
    private suspend fun hashServed(url: String): ServedBlob? {
        repeat(SERVED_ATTEMPTS) { attempt ->
            blossom.hashServed(url)?.let { return it }
            if (attempt < SERVED_ATTEMPTS - 1) delay(SERVED_RETRY_MS)
        }
        return null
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
        if (!IosImageTranscoder.reencodes(mimeType)) return uri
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
        val bytes = blossom.download(url) ?: return null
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

        private const val COMPRESSING_CEILING = 0.2
        private const val SENT_CEILING = 0.95

        // A NIP-96 or BUD-05 server may change the file, so it is read back: those steps share the bar.
        private const val NIP96_SENT_CEILING = 0.4
        private const val NIP96_PROCESSING_SPAN = 0.2
        private const val READ_BACK_CEILING = 0.6
        private const val HASHING_CEILING = 0.8

        // As Android's ImageDownloader: 15 tries a second apart.
        private const val SERVED_ATTEMPTS = 15
        private const val SERVED_RETRY_MS = 1000L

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
