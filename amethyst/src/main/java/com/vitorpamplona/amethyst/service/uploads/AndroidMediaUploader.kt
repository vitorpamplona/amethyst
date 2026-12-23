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
package com.vitorpamplona.amethyst.service.uploads

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.exifinterface.media.ExifInterface
import com.vitorpamplona.amethyst.Amethyst
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.mediaServers.ServerName
import com.vitorpamplona.amethyst.commons.service.http.HttpBody
import com.vitorpamplona.amethyst.commons.service.http.IRoleBasedHttpClientBuilder
import com.vitorpamplona.amethyst.commons.service.http.OkHttpPort
import com.vitorpamplona.amethyst.commons.service.upload.BlossomClient
import com.vitorpamplona.amethyst.commons.service.upload.FileHeader
import com.vitorpamplona.amethyst.commons.service.upload.stream
import com.vitorpamplona.amethyst.commons.service.uploads.CompressorQuality
import com.vitorpamplona.amethyst.commons.service.uploads.ImageCompressionPreview
import com.vitorpamplona.amethyst.commons.service.uploads.ImageCrop
import com.vitorpamplona.amethyst.commons.service.uploads.ImageDownloader
import com.vitorpamplona.amethyst.commons.service.uploads.ImageFileStats
import com.vitorpamplona.amethyst.commons.service.uploads.MediaCompressorResult
import com.vitorpamplona.amethyst.commons.service.uploads.MediaUploader
import com.vitorpamplona.amethyst.commons.service.uploads.MediaUri
import com.vitorpamplona.amethyst.commons.service.uploads.PreviewHashes
import com.vitorpamplona.amethyst.commons.service.uploads.ServerUploader
import com.vitorpamplona.amethyst.commons.service.uploads.StripDecision
import com.vitorpamplona.amethyst.commons.service.uploads.UploadBlob
import com.vitorpamplona.amethyst.commons.service.uploads.UploadError
import com.vitorpamplona.amethyst.commons.service.uploads.UploadOrchestrator
import com.vitorpamplona.amethyst.commons.service.uploads.UploadingState
import com.vitorpamplona.amethyst.commons.service.uploads.UploadingState.UploadingFinalState
import com.vitorpamplona.amethyst.commons.service.uploads.VideoCompressionSupport
import com.vitorpamplona.amethyst.commons.service.uploads.VideoTrim
import com.vitorpamplona.amethyst.commons.service.uploads.nip96.HttpPortNip96
import com.vitorpamplona.amethyst.commons.service.uploads.uploadAccount
import com.vitorpamplona.amethyst.commons.service.uploads.video.VideoHdrInfo
import com.vitorpamplona.amethyst.commons.service.uploads.video.VideoInfo
import com.vitorpamplona.amethyst.commons.ui.uploads.uploadFailureText
import com.vitorpamplona.crypto.SymmetricCipher
import com.vitorpamplona.crypto.sha2.sha256StreamWithCount
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException

/**
 * Android's [MediaUploader]: compresses with LightCompressor/Compressor, strips metadata, encrypts,
 * and uploads over the app's upload-role OkHttp clients. Reads files through the application
 * [appContext]'s content resolver, so it needs no Activity. Every entry point moves to
 * [Dispatchers.IO] itself: hashing, bitmap decoding and stripping block, and shared callers may
 * launch from a Main-bound scope.
 */
class AndroidMediaUploader(
    private val appContext: Context,
) : MediaUploader {
    override val videoCompression: VideoCompressionSupport get() = VideoCompressionSupport.Supported

    /** Every request on the app's upload-role OkHttp clients, each URL on its own route (Tor or not). */
    private val uploadPort by lazy { OkHttpPort(Amethyst.instance.roleBasedHttpClientBuilder::okHttpClientForUploads) }

    private val servers by lazy {
        ServerUploader(
            blossomFor = { BlossomClient(uploadPort) },
            nip96 = HttpPortNip96(uploadPort, ::androidExtensionFor),
            describeImage = { bytes, mime -> withContext(Dispatchers.IO) { PreviewMetadataCalculator.computeFromBytes(bytes, mime ?: "image/*", null) } },
            failureText = ::uploadFailureText,
        )
    }

    /** The temp files this uploader wrote already sanitized, which its metadata strip leaves alone. */
    internal val sanitizedTempFiles = SanitizedTempFiles()

    /** [MetadataStripper.strip], except for a file [sanitizedTempFiles] marks: that one is already clean. */
    internal suspend fun strip(
        uri: Uri,
        mimeType: String?,
    ): StrippingResult = if (sanitizedTempFiles.isSanitized(uri)) StrippingResult(uri, true) else MetadataStripper.strip(uri, mimeType, appContext)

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
    ): UploadingFinalState = withContext(Dispatchers.IO) { Job(progress, ::strip, servers).upload(uri, mimeType, alt, contentWarningReason, compressionQuality, server, account, appContext, useH265, stripMetadata, onStrippingFailed, convertGifToMp4, forcedSigner) }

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
    ): UploadingFinalState = withContext(Dispatchers.IO) { Job(progress, ::strip, servers).uploadEncrypted(uri, mimeType, alt, contentWarningReason, compressionQuality, encrypt, server, account, appContext, useH265, stripMetadata, onStrippingFailed, convertGifToMp4, forcedSigner) }

    override suspend fun compressIfNeeded(
        progress: UploadOrchestrator,
        uri: MediaUri,
        mimeType: String?,
        compressionQuality: CompressorQuality,
        useH265: Boolean,
        convertGifToMp4: Boolean,
    ): MediaCompressorResult = withContext(Dispatchers.IO) { Job(progress, ::strip, servers).compressIfNeeded(uri, mimeType, compressionQuality, appContext, useH265, convertGifToMp4) }

    /** One upload's run: the pipeline, reporting into [progress]. */
    private class Job(
        val progress: UploadOrchestrator,
        /** The metadata strip: [AndroidMediaUploader.strip]. */
        val strip: suspend (Uri, String?) -> StrippingResult,
        /** The shared upload orchestration, the one iOS, the desktop and amy run too. */
        val servers: ServerUploader,
    ) {
        fun error(
            error: UploadError,
            vararg params: String,
        ) = progress.error(error, *params)

        fun finish(result: UploadOrchestrator.OrchestratorResult) = progress.finish(result)

        fun updateState(
            newProgress: Double,
            newState: UploadingState,
        ) = progress.updateState(newProgress, newState)

        fun uploadProgress(
            from: Double,
            to: Double,
        ) = progress.uploadProgress(from, to)

        /**
         * [uri] as the shared [ServerUploader] sends it: streamed from the content resolver on every
         * attempt, its preview hashes read once, whichever servers it goes to. It is hashed once, and
         * only when a Blossom token asks: NIP-96 hashes what the server serves instead.
         */
        private fun blobOf(
            uri: Uri,
            contentType: String?,
            context: Context,
            local: PreviewHashes? = null,
            plainMimeType: String? = null,
            plainHash: String? = null,
        ): UploadBlob {
            val resolver = context.contentResolver
            val type = contentType ?: resolver.getType(uri)
            val open = { checkNotNull(resolver.openInputStream(uri)) { "Can't open the image input stream" } }
            // A file's length without reading it (a provider's SIZE column can be off, and the body
            // must send exactly that many bytes); else one counting pass, which hashes on the way so
            // a Blossom upload never reads it again.
            var counted: String? = null
            val size =
                uri.takeIf { it.scheme == ContentResolver.SCHEME_FILE }?.let { context.uriByteSize(it) } ?: open().use { stream ->
                    val (hashBytes, totalBytes) = sha256StreamWithCount(stream)
                    counted = hashBytes.toHexKey()
                    totalBytes
                }
            val hashOf = { counted ?: open().use { sha256StreamWithCount(it).first.toHexKey() } }
            val body = HttpBody.stream(type, size) { resolver.openInputStream(uri) ?: throw IOException("Can't open the image input stream") }
            return UploadBlob(body, hashOf, context.fileNameOf(uri), local ?: PreviewMetadataCalculator.computeFromUri(context, uri, type), plainMimeType, plainHash)
        }

        private suspend fun send(
            blob: () -> UploadBlob,
            server: ServerName,
            account: Account,
            alt: String?,
            contentWarningReason: String?,
            forcedSigner: NostrSigner?,
        ): UploadingFinalState {
            val ready =
                try {
                    blob()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    return error(UploadError.FAILED_TO_UPLOAD_MEDIA, e.message ?: e.javaClass.simpleName)
                }
            return servers.upload(progress, ready, server, account.uploadAccount(), alt, contentWarningReason, forcedSigner)
        }

        suspend fun compressIfNeeded(
            uri: Uri,
            mimeType: String?,
            compressionQuality: CompressorQuality,
            context: Context,
            useH265: Boolean = false,
            convertGifToMp4: Boolean = false,
        ) = if (compressionQuality != CompressorQuality.UNCOMPRESSED || convertGifToMp4) {
            updateState(0.02, UploadingState.Compressing)
            MediaCompressor().compress(uri, mimeType, compressionQuality, context.applicationContext, useH265, convertGifToMp4)
        } else {
            MediaCompressorResult(uri, mimeType, null)
        }

        private suspend fun stripAfterCompression(
            originalUri: Uri,
            compressed: MediaCompressorResult,
            mimeType: String?,
            compressionQuality: CompressorQuality,
            stripMetadata: Boolean,
            onStrippingFailed: suspend () -> Boolean,
        ): Uri? {
            val effectiveMimeType = compressed.contentType ?: mimeType
            val isVideo = effectiveMimeType?.startsWith("video/", ignoreCase = true) == true
            val compressionRequested = compressionQuality != CompressorQuality.UNCOMPRESSED
            val compressionApplied = compressionRequested && compressed.uri != originalUri

            // A fallback to the original (timeout, not smaller, encoder failure) is not compressionApplied,
            // so it reaches the stripper below.
            if (!StripDecision.shouldStrip(stripMetadata, isVideo, compressionApplied)) return compressed.uri

            // AvifMetadataNotVerifiableException is allowed to propagate so the caller
            // can emit a specific error rather than the generic "Upload cancelled".
            val strippingResult = strip(compressed.uri, effectiveMimeType)

            if (!strippingResult.stripped && !onStrippingFailed()) return null

            return strippingResult.uri
        }

        /**
         * Deletes a temporary file created during the upload pipeline if its URI
         * differs from the original (meaning it's an intermediate temp file, not the user's content).
         */
        internal fun deleteTempUri(
            tempUri: Uri,
            originalUri: Uri,
        ) {
            if (tempUri == originalUri) return
            try {
                val path = tempUri.path ?: return
                val file = File(path)
                if (file.delete()) {
                    Log.d("UploadOrchestrator") { "Deleted temp file: $path" }
                }
            } catch (e: Exception) {
                Log.w("UploadOrchestrator", "Failed to delete temp file: ${tempUri.path}", e)
            }
        }

        suspend fun upload(
            uri: Uri,
            mimeType: String?,
            alt: String?,
            contentWarningReason: String?,
            compressionQuality: CompressorQuality,
            server: ServerName,
            account: Account,
            context: Context,
            useH265: Boolean = false,
            stripMetadata: Boolean = true,
            onStrippingFailed: suspend () -> Boolean = { true },
            convertGifToMp4: Boolean = false,
            forcedSigner: NostrSigner? = null,
        ): UploadingFinalState {
            val compressed = compressIfNeeded(uri, mimeType, compressionQuality, context, useH265, convertGifToMp4)

            val finalUri =
                try {
                    stripAfterCompression(uri, compressed, mimeType, compressionQuality, stripMetadata, onStrippingFailed)
                } catch (e: AvifMetadataNotVerifiableException) {
                    return error(UploadError.AVIF_METADATA_STRIP_FAILED, e.message ?: e.javaClass.simpleName).also {
                        deleteTempUri(compressed.uri, uri)
                    }
                } catch (e: CancellationException) {
                    // Cancelled mid-strip or at the strip-failed prompt: the compressed temp file goes too.
                    deleteTempUri(compressed.uri, uri)
                    throw e
                } ?: return error(UploadError.UPLOAD_CANCELLED).also {
                    deleteTempUri(compressed.uri, uri)
                }

            if (compressed.uri != finalUri) deleteTempUri(compressed.uri, uri)

            try {
                return send({ blobOf(finalUri, compressed.contentType, context) }, server, account, alt, contentWarningReason, forcedSigner)
            } finally {
                deleteTempUri(finalUri, uri)
            }
        }

        suspend fun uploadEncrypted(
            uri: Uri,
            mimeType: String?,
            alt: String?,
            contentWarningReason: String?,
            compressionQuality: CompressorQuality,
            encrypt: SymmetricCipher,
            server: ServerName,
            account: Account,
            context: Context,
            useH265: Boolean = false,
            stripMetadata: Boolean = true,
            onStrippingFailed: suspend () -> Boolean = { true },
            convertGifToMp4: Boolean = false,
            forcedSigner: NostrSigner? = null,
        ): UploadingFinalState {
            val compressed = compressIfNeeded(uri, mimeType, compressionQuality, context, useH265, convertGifToMp4)

            val finalUri =
                try {
                    stripAfterCompression(uri, compressed, mimeType, compressionQuality, stripMetadata, onStrippingFailed)
                } catch (e: AvifMetadataNotVerifiableException) {
                    return error(UploadError.AVIF_METADATA_STRIP_FAILED, e.message ?: e.javaClass.simpleName).also {
                        deleteTempUri(compressed.uri, uri)
                    }
                } catch (e: CancellationException) {
                    // Cancelled mid-strip or at the strip-failed prompt: the compressed temp file goes too.
                    deleteTempUri(compressed.uri, uri)
                    throw e
                } ?: return error(UploadError.UPLOAD_CANCELLED).also {
                    deleteTempUri(compressed.uri, uri)
                }

            if (compressed.uri != finalUri) deleteTempUri(compressed.uri, uri)

            // The plaintext's dimensions and preview hashes, for the imeta: the ciphertext has none.
            val local =
                try {
                    PreviewMetadataCalculator.computeFromUri(context, finalUri, compressed.contentType ?: mimeType)
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    null
                }

            val encrypted =
                try {
                    EncryptFiles().encryptFile(context, finalUri, encrypt)
                } catch (_: OutOfMemoryError) {
                    // The cipher takes the whole file as one array, next to its ciphertext. A file too
                    // big for that fails one large allocation, which is freed as this unwinds: report
                    // it instead of crashing the app.
                    return error(UploadError.FILE_TOO_LARGE_TO_ENCRYPT)
                } finally {
                    deleteTempUri(finalUri, uri)
                }

            // The same encrypted file goes to every server tried, so its key, nonce and hash stay
            // valid whichever one ends up holding it.
            try {
                return send({ blobOf(encrypted.uri, encrypted.contentType, context, local ?: PreviewHashes.EMPTY, compressed.contentType ?: mimeType, encrypted.originalHash) }, server, account, alt, contentWarningReason, forcedSigner)
            } finally {
                deleteTempUri(encrypted.uri, uri)
            }
        }
    }

    override suspend fun previewImageCompression(
        uri: MediaUri,
        mimeType: String?,
        compressionQuality: CompressorQuality,
    ): ImageCompressionPreview? {
        // The caller cancels a preview the slider moved past; its file must not outlive it, even
        // when the cancellation lands as this returns.
        var written: Uri? = null
        return try {
            withContext(Dispatchers.IO) {
                val type = mimeType ?: mimeType(uri)
                if (compressionQuality.imageMaxDimension == null || !MediaCompressor.isReencodableImage(type)) return@withContext null
                val result = MediaCompressor().compress(uri, type, compressionQuality, appContext)
                // The compressor hands the original back when it fails.
                if (result.uri == uri) return@withContext null
                written = result.uri
                ImageCompressionPreview(imageStats(uri), imageStats(result.uri), result.uri)
            }
        } catch (e: CancellationException) {
            written?.let { discardTempFile(it) }
            throw e
        }
    }

    override suspend fun readRange(
        uri: MediaUri,
        offset: Long,
        length: Int,
    ): ByteArray? =
        withContext(Dispatchers.IO) {
            try {
                appContext.contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
                    FileInputStream(descriptor.fileDescriptor).channel.use { channel ->
                        val buffer = ByteBuffer.allocate(length)
                        var position = offset
                        while (buffer.hasRemaining()) {
                            val read = channel.read(buffer, position)
                            if (read <= 0) break
                            position += read
                        }
                        buffer.array().copyOf(buffer.position())
                    }
                }
            } catch (e: Exception) {
                Log.w("AndroidMediaUploader", "Could not read $uri", e)
                null
            }
        }

    override val videoTrim: Boolean get() = true

    // GIFs are edited, timed and drawn by the shared GifEditor, which stays a GIF.
    override val gifCrop: Boolean get() = true

    override val gifTrim: Boolean get() = true

    override suspend fun editGif(
        uri: MediaUri,
        crop: ImageCrop?,
        trim: VideoTrim?,
    ): MediaCompressorResult? {
        val edited =
            withContext(Dispatchers.IO) {
                val active = currentCoroutineContext()
                VideoTrimmer.editGif(appContext, uri, crop, trim) { active.isActive }
            } ?: return null
        // Written past a cancellation, so the caller always gets the file back to keep or delete:
        // cancelled after writing it, a cancellable block would drop the result and leave the file.
        return withContext(Dispatchers.IO + NonCancellable) {
            val file = File.createTempFile("gif_", ".gif", appContext.cacheDir)
            try {
                file.writeBytes(edited)
            } catch (e: Exception) {
                if (!file.delete() && file.exists()) Log.w("AndroidMediaUploader") { "could not delete $file" }
                throw e
            }
            MediaCompressorResult(Uri.fromFile(file), "image/gif", file.length())
        }
    }

    override suspend fun videoDurationMs(uri: MediaUri): Long? = withContext(Dispatchers.IO) { VideoTrimmer.durationMs(appContext, uri) }

    override suspend fun trimVideo(
        uri: MediaUri,
        mimeType: String?,
        trim: VideoTrim,
    ): MediaCompressorResult? =
        withContext(Dispatchers.IO) {
            // The trim deletes the file when it fails or is cancelled.
            val file = File.createTempFile("trim_", ".mp4", appContext.cacheDir)
            if (!VideoTrimmer.trim(appContext, uri, trim.startMs, trim.endMs, file)) return@withContext null
            // The trim stripped it too: the upload's metadata strip sends it as it is.
            sanitizedTempFiles.mark(file)
            MediaCompressorResult(Uri.fromFile(file), "video/mp4", file.length())
        }

    override suspend fun videoFrame(
        uri: MediaUri,
        atMs: Long,
        maxEdge: Int,
    ): ByteArray? = videoFrames(uri, listOf(atMs), maxEdge).firstOrNull()

    override suspend fun videoFrames(
        uri: MediaUri,
        times: List<Long>,
        maxEdge: Int,
    ): List<ByteArray?> =
        withContext(Dispatchers.IO) {
            val active = currentCoroutineContext()
            VideoTrimmer.frames(appContext, uri, times, maxEdge) { active.isActive }
        }

    override suspend fun cropImage(
        uri: MediaUri,
        mimeType: String?,
        crop: ImageCrop,
    ): MediaCompressorResult? =
        withContext(Dispatchers.IO) {
            val resolver = appContext.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            val _ = runCatching { resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null
            val orientation =
                runCatching { resolver.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) } }
                    .getOrNull() ?: ExifInterface.ORIENTATION_NORMAL

            // Only the part kept is decoded, from the picture as stored, at full resolution unless
            // that part alone is over CROP_MAX_PIXELS: a crop of a 50 MP photo keeps its detail.
            val (x, y, w, h) = crop.inStored(orientation).pixels(bounds.outWidth, bounds.outHeight).toList()
            var sample = 1
            while (w.toLong() * h / (sample.toLong() * sample) > CROP_MAX_PIXELS) sample *= 2
            val part = decodeRegion(uri, Rect(x, y, x + w, y + h), sample)
            val cropped =
                if (part != null) {
                    applyExifOrientation(part, orientation).also { if (it !== part) part.recycle() }
                } else {
                    // A format the region decoder can't read: the whole picture, sampled to fit.
                    cropWhole(uri, bounds, orientation, crop) ?: return@withContext null
                }
            // A PNG stays lossless (a screenshot's text stays sharp); a picture with transparency keeps it.
            val png = cropped.hasAlpha() || mimeType.equals("image/png", ignoreCase = true)
            val file = File.createTempFile("crop_", if (png) ".png" else ".jpg", appContext.cacheDir)
            try {
                file.outputStream().use { out ->
                    if (!cropped.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, CROP_JPEG_QUALITY, out)) error("could not encode the crop")
                }
            } catch (e: Exception) {
                if (!file.delete() && file.exists()) Log.w("AndroidMediaUploader") { "could not delete $file" }
                throw e
            } finally {
                cropped.recycle()
            }
            MediaCompressorResult(Uri.fromFile(file), if (png) "image/png" else "image/jpeg", file.length())
        }

    /** [rect] of the stored picture at [uri], sampled by [sample]; null when the region decoder can't read it. */
    private fun decodeRegion(
        uri: Uri,
        rect: Rect,
        sample: Int,
    ): Bitmap? =
        try {
            appContext.contentResolver.openInputStream(uri)?.use { input ->
                val decoder =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        BitmapRegionDecoder.newInstance(input)
                    } else {
                        @Suppress("DEPRECATION")
                        BitmapRegionDecoder.newInstance(input, false)
                    } ?: return@use null
                try {
                    decoder.decodeRegion(rect, BitmapFactory.Options().apply { inSampleSize = sample })
                } finally {
                    decoder.recycle()
                }
            }
        } catch (e: Exception) {
            Log.w("AndroidMediaUploader", "Region decode of $uri failed; decoding all of it", e)
            null
        }

    /** [crop] of the whole picture at [uri], decoded sampled to at most CROP_MAX_PIXELS and turned upright. */
    private fun cropWhole(
        uri: Uri,
        bounds: BitmapFactory.Options,
        orientation: Int,
        crop: ImageCrop,
    ): Bitmap? {
        var sample = 1
        while (bounds.outWidth.toLong() * bounds.outHeight / (sample.toLong() * sample) > CROP_MAX_PIXELS) sample *= 2
        val decoded =
            runCatching {
                appContext.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
            }.getOrNull() ?: return null
        val upright = applyExifOrientation(decoded, orientation)
        if (upright !== decoded) decoded.recycle()
        val (x, y, w, h) = crop.pixels(upright.width, upright.height).toList()
        val cropped = Bitmap.createBitmap(upright, x, y, w, h)
        if (cropped !== upright) upright.recycle()
        return cropped
    }

    /** [bitmap] as it displays under the EXIF [orientation]. */
    private fun applyExifOrientation(
        bitmap: Bitmap,
        orientation: Int,
    ): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> {
                matrix.setScale(-1f, 1f)
            }

            ExifInterface.ORIENTATION_ROTATE_180 -> {
                matrix.setRotate(180f)
            }

            ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                matrix.setScale(1f, -1f)
            }

            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }

            ExifInterface.ORIENTATION_ROTATE_90 -> {
                matrix.setRotate(90f)
            }

            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(-90f)
                matrix.postScale(-1f, 1f)
            }

            ExifInterface.ORIENTATION_ROTATE_270 -> {
                matrix.setRotate(-90f)
            }

            else -> {
                return bitmap
            }
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    /** Pixel size as displayed (EXIF rotation applied) and byte length, without decoding the pixels. */
    private fun imageStats(uri: Uri): ImageFileStats {
        val resolver = appContext.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val _ = runCatching { resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } }
        val width = bounds.outWidth.takeIf { it > 0 }
        val height = bounds.outHeight.takeIf { it > 0 }
        val sideways = runCatching { resolver.openInputStream(uri)?.use { ExifInterface(it).rotationDegrees % 180 != 0 } }.getOrNull() == true
        val bytes = fileSize(uri)
        return if (sideways) ImageFileStats(height, width, bytes) else ImageFileStats(width, height, bytes)
    }

    override suspend fun remoteFileHeader(
        url: String,
        httpClients: IRoleBasedHttpClientBuilder,
    ): FileHeader? =
        withContext(Dispatchers.IO) {
            val fileExtension: String = MimeTypeMap.getFileExtensionFromUrl(url)
            val mimeType = MimeTypeMap.getSingleton().getMimeTypeFromExtension(fileExtension.lowercase(Locale.getDefault()))
            val blob = ImageDownloader().fetch(url, httpClients.okHttpClientForImage(url)) ?: return@withContext null
            FileHeader.prepare(blob.bytes, blob.imageMimeType() ?: mimeType ?: blob.mimeType(), null).getOrNull()
        }

    override suspend fun probeVideo(uri: MediaUri): VideoInfo? = withContext(Dispatchers.IO) { VideoCompressionHelper.probe(appContext, uri) }

    override suspend fun probeHdr(uri: MediaUri): VideoHdrInfo? = withContext(Dispatchers.IO) { VideoCompressionHelper.probeHdr(appContext, uri) }

    override fun displayName(uri: MediaUri): String? = appContext.fileNameOf(uri)

    override fun discardTempFile(uri: MediaUri) {
        sanitizedTempFiles.forget(uri)
        try {
            uri.path?.let { path -> File(path).takeIf { it.exists() }?.delete() }
        } catch (e: Exception) {
            Log.w("AndroidMediaUploader", "Failed to delete temp file", e)
        }
    }

    override fun mimeType(uri: MediaUri): String? = appContext.contentResolver.getType(uri)

    override fun fileSize(uri: MediaUri): Long? = appContext.uriByteSize(uri)

    override suspend fun stripMetadata(
        uri: MediaUri,
        mimeType: String?,
    ): MediaUri = withContext(Dispatchers.IO) { strip(uri, mimeType).uri }

    override suspend fun readBytes(uri: MediaUri): ByteArray? = withContext(Dispatchers.IO) { appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() } }
}

/** The most pixels a crop is decoded at (4096 x 4096, 64 MB as ARGB): more is sampled down. */
private const val CROP_MAX_PIXELS = 4096L * 4096L

private const val CROP_JPEG_QUALITY = 92

/** The picker's name for [uri] (`DISPLAY_NAME`), or a file URI's own name. */
private fun Context.fileNameOf(uri: Uri): String? =
    if (uri.scheme == ContentResolver.SCHEME_CONTENT) {
        runCatching {
            contentResolver.query(uri, null, null, null, null)?.use {
                val idx = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && it.moveToFirst()) it.getString(idx) else null
            }
        }.getOrNull()
    } else {
        uri.path?.let(::File)?.name
    }
