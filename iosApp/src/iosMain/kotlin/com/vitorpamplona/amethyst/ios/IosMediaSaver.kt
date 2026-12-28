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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.audio_saved_to_files
import com.vitorpamplona.amethyst.commons.resources.failed_to_save_the_audio
import com.vitorpamplona.amethyst.commons.resources.failed_to_save_the_file
import com.vitorpamplona.amethyst.commons.resources.failed_to_save_the_image
import com.vitorpamplona.amethyst.commons.resources.failed_to_save_the_video
import com.vitorpamplona.amethyst.commons.resources.file_saved_to_files
import com.vitorpamplona.amethyst.commons.resources.image_saved_to_the_gallery
import com.vitorpamplona.amethyst.commons.resources.video_saved_to_the_gallery
import com.vitorpamplona.amethyst.commons.service.http.DecryptInformation
import com.vitorpamplona.amethyst.commons.service.http.EncryptionKeyCache
import com.vitorpamplona.amethyst.commons.service.http.MediaFileTypes
import com.vitorpamplona.amethyst.commons.service.http.decryptBlob
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.ios.browser.IosBrowserFiles
import com.vitorpamplona.quartz.utils.Log
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okio.Buffer
import okio.FileSystem
import okio.IOException
import okio.Path.Companion.toPath
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSUUID
import platform.Foundation.dataWithBytesNoCopy
import platform.Foundation.writeToFile
import platform.Photos.PHAssetChangeRequest
import platform.Photos.PHPhotoLibrary
import kotlin.concurrent.Volatile
import kotlin.coroutines.resume

/**
 * Saves a note's media outside of Nostr: pictures and videos to Photos, anything else (audio, a
 * PDF, a zip) to Files. An encrypted attachment (a NIP-17 DM file, Marmot or Cordn media, whose
 * key [keyCache] holds) is decrypted first and saved as what it decrypted to: the type the event
 * declared, or the one its first bytes announce, and a name with that type's extension, never
 * the ciphertext's `.bin` or bare hash. The app's Ktor clients don't decrypt, so this does.
 */
internal object IosMediaSaver {
    private const val TAG = "IosMediaSaver"

    /** Where a save went, the type it was saved as and the file name it was given. */
    class Result(
        val where: Where,
        val mimeType: String?,
        val fileName: String,
    ) {
        val saved: Boolean get() = where != Where.NOWHERE
    }

    enum class Where { PHOTOS, FILES, NOWHERE }

    @Volatile private var keyCache: EncryptionKeyCache? = null

    @Volatile private var downloadImage: suspend (String) -> ByteArray? = { null }

    @Volatile private var downloadVideo: suspend (String) -> ByteArray? = { null }

    @Volatile private var cachedImage: (String) -> ByteArray? = { null }

    private val inFlight = MutableStateFlow<Set<String>>(emptySet())

    fun install(
        keyCache: EncryptionKeyCache,
        downloadImage: suspend (String) -> ByteArray?,
        downloadVideo: suspend (String) -> ByteArray?,
        cachedImage: (String) -> ByteArray? = { null },
    ) {
        this.keyCache = keyCache
        this.downloadImage = downloadImage
        this.downloadVideo = downloadVideo
        this.cachedImage = cachedImage
    }

    /**
     * Saves the picture at [url], declared as [mimeType], from the image loader's disk cache when
     * it has it, else over the image role. Null when [url] is already being saved.
     */
    suspend fun saveImage(
        url: String,
        mimeType: String?,
    ): Result? = once(url) { save(url, mimeType, null) { cachedImage(it) ?: downloadImage(it) } }

    /**
     * Saves the video, audio or other file at [url], declared as [mimeType]. From [decryptedPath],
     * the plaintext the player already wrote, when there is one; else over the video role. Null
     * when [url] is already being saved.
     */
    suspend fun saveMedia(
        url: String,
        mimeType: String?,
        decryptedPath: String? = null,
    ): Result? = once(url) { save(url, mimeType, decryptedPath, downloadVideo) }

    // A second tap while a save runs is dropped: it would download it all again.
    private suspend fun once(
        url: String,
        block: suspend () -> Result,
    ): Result? {
        var claimed = false
        inFlight.update { if (url in it) it else it.plus(url).also { claimed = true } }
        if (!claimed) return null
        return try {
            block()
        } finally {
            inFlight.update { it - url }
        }
    }

    private class Plaintext(
        val bytes: ByteArray,
        val type: String?,
    )

    private suspend fun save(
        url: String,
        declared: String?,
        decryptedPath: String?,
        download: suspend (String) -> ByteArray?,
    ): Result {
        val keys = keyCache?.get(url)
        val declaredType = keys?.mimeType ?: declared
        val failed = { Result(Where.NOWHERE, MediaFileTypes.clean(declaredType), MediaFileTypes.fileNameFor(url, declaredType, fallbackBase = "media")) }

        val written: Pair<String, String?> =
            if (decryptedPath != null && FileSystem.SYSTEM.exists(decryptedPath.toPath())) {
                // Copied file to file: the plaintext never comes into memory.
                val type = MediaFileTypes.resolve(declaredType, withContext(Dispatchers.IO) { readHead(decryptedPath) })
                val name = MediaFileTypes.fileNameFor(url, type, fallbackBase = "media")
                val path = withContext(Dispatchers.IO) { copyTemp(decryptedPath, name) } ?: return Result(Where.NOWHERE, type, name)
                path to type
            } else {
                val plain = plaintext(url, keys, declared, download) ?: return failed()
                val name = MediaFileTypes.fileNameFor(url, plain.type, fallbackBase = "media")
                val path = withContext(Dispatchers.IO) { writeTemp(plain.bytes, name) } ?: return Result(Where.NOWHERE, plain.type, name)
                path to plain.type
            }
        val (path, type) = written
        val name = path.substringAfterLast('/')
        try {
            val isPicture = type?.startsWith("image/") == true && type != "image/svg+xml"
            val isVideo = type?.startsWith("video/") == true
            // Photos turns down what it can't show (a WebM, an unusual picture): those go to Files.
            if ((isPicture || isVideo) && addToPhotos(path, isVideo, url)) return Result(Where.PHOTOS, type, name)
            val ok = suspendCancellableCoroutine { cont -> IosBrowserFiles.export(path) { saved -> cont.resume(saved) } }
            return Result(if (ok) Where.FILES else Where.NOWHERE, type, name)
        } finally {
            removeTemp(path)
        }
    }

    /**
     * The bytes to save and their type: decrypted when [keys] holds the blob's key. The ciphertext
     * is only reachable inside this call, so a large video isn't held twice while it is written.
     */
    private suspend fun plaintext(
        url: String,
        keys: DecryptInformation?,
        declared: String?,
        download: suspend (String) -> ByteArray?,
    ): Plaintext? {
        val bytes =
            try {
                download(url)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not download $url", e)
                null
            } ?: return null

        if (keys == null) return Plaintext(bytes, MediaFileTypes.clean(declared) ?: MediaFileTypes.sniff(bytes.head()))
        val plain =
            withContext(Dispatchers.Default) { keys.decryptBlob(bytes) } ?: run {
                Log.w(TAG) { "Could not decrypt $url" }
                return null
            }
        return Plaintext(plain, MediaFileTypes.resolve(keys.mimeType ?: declared, plain.head()))
    }

    private fun ByteArray.head(): ByteArray = if (size <= MediaFileTypes.SNIFF_BYTES) this else copyOfRange(0, MediaFileTypes.SNIFF_BYTES)

    private fun readHead(path: String): ByteArray =
        try {
            FileSystem.SYSTEM.read(path.toPath()) {
                val buffer = Buffer()
                var more = true
                while (more && buffer.size < MediaFileTypes.SNIFF_BYTES) more = read(buffer, MediaFileTypes.SNIFF_BYTES - buffer.size) != -1L
                buffer.readByteArray()
            }
        } catch (e: IOException) {
            Log.w(TAG, "Could not read $path", e)
            ByteArray(0)
        }

    // Its own folder, so Files offers the file under the name it is saved as.
    @OptIn(ExperimentalForeignApi::class)
    private fun newTempPath(name: String): String? {
        val folder = NSTemporaryDirectory() + "saving/" + NSUUID().UUIDString
        if (!NSFileManager.defaultManager.createDirectoryAtPath(folder, withIntermediateDirectories = true, attributes = null, error = null)) return null
        return "$folder/$name"
    }

    @OptIn(ExperimentalForeignApi::class)
    private fun writeTemp(
        bytes: ByteArray,
        name: String,
    ): String? {
        val path = newTempPath(name) ?: return null
        // Over the array itself: NSData.create would copy a video once more.
        val ok = bytes.usePinned { NSData.dataWithBytesNoCopy(it.addressOf(0), bytes.size.toULong(), freeWhenDone = false).writeToFile(path, atomically = true) }
        if (!ok) {
            Log.w(TAG) { "Could not write $path" }
            removeTemp(path)
            return null
        }
        return path
    }

    private fun copyTemp(
        source: String,
        name: String,
    ): String? {
        val path = newTempPath(name) ?: return null
        return try {
            FileSystem.SYSTEM.copy(source.toPath(), path.toPath())
            path
        } catch (e: IOException) {
            Log.w(TAG, "Could not copy $source", e)
            removeTemp(path)
            null
        }
    }

    @OptIn(ExperimentalForeignApi::class)
    private fun removeTemp(path: String) {
        NSFileManager.defaultManager.removeItemAtPath(path.substringBeforeLast('/'), error = null)
    }

    private suspend fun addToPhotos(
        path: String,
        isVideo: Boolean,
        url: String,
    ): Boolean {
        val fileUrl = NSURL.fileURLWithPath(path)
        return suspendCancellableCoroutine { cont ->
            PHPhotoLibrary.sharedPhotoLibrary().performChanges(
                {
                    if (isVideo) {
                        PHAssetChangeRequest.creationRequestForAssetFromVideoAtFileURL(fileUrl)
                    } else {
                        PHAssetChangeRequest.creationRequestForAssetFromImageAtFileURL(fileUrl)
                    }
                },
                completionHandler = { success, error ->
                    if (!success) Log.w(TAG) { "Photos refused $url: ${error?.localizedDescription}" }
                    cont.resume(success)
                },
            )
        }
    }
}

/** What the toast after a save says, by where it went and what it turned out to be. */
internal class SaveMessages(
    private val imageSaved: String,
    private val videoSaved: String,
    private val audioSaved: String,
    private val fileSaved: String,
    private val imageFailed: String,
    private val videoFailed: String,
    private val audioFailed: String,
    private val fileFailed: String,
) {
    fun textFor(result: IosMediaSaver.Result): String {
        val type = result.mimeType.orEmpty()
        return when (result.where) {
            IosMediaSaver.Where.PHOTOS -> {
                if (type.startsWith("video/")) videoSaved else imageSaved
            }

            IosMediaSaver.Where.FILES -> {
                if (type.startsWith("audio/")) audioSaved else fileSaved
            }

            IosMediaSaver.Where.NOWHERE -> {
                when {
                    type.startsWith("image/") -> imageFailed
                    type.startsWith("video/") -> videoFailed
                    type.startsWith("audio/") -> audioFailed
                    else -> fileFailed
                }
            }
        }
    }
}

@Composable
internal fun rememberSaveMessages(): SaveMessages {
    val imageSaved = stringRes(Res.string.image_saved_to_the_gallery)
    val videoSaved = stringRes(Res.string.video_saved_to_the_gallery)
    val audioSaved = stringRes(Res.string.audio_saved_to_files)
    val fileSaved = stringRes(Res.string.file_saved_to_files)
    val imageFailed = stringRes(Res.string.failed_to_save_the_image)
    val videoFailed = stringRes(Res.string.failed_to_save_the_video)
    val audioFailed = stringRes(Res.string.failed_to_save_the_audio)
    val fileFailed = stringRes(Res.string.failed_to_save_the_file)
    return remember(imageSaved, videoSaved, audioSaved, fileSaved, imageFailed, videoFailed, audioFailed, fileFailed) {
        SaveMessages(imageSaved, videoSaved, audioSaved, fileSaved, imageFailed, videoFailed, audioFailed, fileFailed)
    }
}
