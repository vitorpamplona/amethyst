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
package com.vitorpamplona.amethyst.desktop.ui.media

import com.vitorpamplona.amethyst.commons.service.http.EncryptedBlobInterceptor
import com.vitorpamplona.amethyst.commons.service.http.MediaFileTypes
import com.vitorpamplona.amethyst.commons.ui.platform.DesktopFileChooser
import com.vitorpamplona.amethyst.desktop.service.images.DesktopImageLoaderSetup
import com.vitorpamplona.amethyst.desktop.service.media.MediaHttp
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import okhttp3.coroutines.executeAsync
import java.io.File
import java.io.IOException
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption

object SaveMediaAction {
    private const val TAG = "SaveMediaAction"

    /**
     * Opens a save dialog and downloads the media URL to the chosen file.
     * Returns the saved file path or null if cancelled/failed.
     *
     * An encrypted blob (a NIP-17 DM file, Marmot or Cordn media) is saved decrypted, under the
     * type it decrypts to: see [saveDecrypted].
     */
    suspend fun saveMedia(
        url: String,
        suggestedFilename: String? = null,
        onProgress: ((downloaded: Long, total: Long) -> Unit)? = null,
    ): File? {
        if (!url.startsWith("file:") && MediaHttp.isEncrypted(url)) return saveDecrypted(url, onProgress)

        val filename = suggestedFilename ?: url.substringAfterLast('/').substringBefore('?').ifBlank { "media" }

        // Through the XDG portal inside a Flatpak, where the target is all the sandbox may write.
        val file = DesktopFileChooser.saveFile("Save Media", filename) ?: return null

        // A file on this computer (an image sent to a coding agent): copied, not downloaded.
        if (url.startsWith("file:")) {
            return withContext(Dispatchers.IO) {
                try {
                    val source = File(URI(url))
                    // Written in place, which would empty a source the user picked as its own target.
                    if (source.canonicalFile != file.canonicalFile) {
                        source.inputStream().use { input -> file.outputStream().use { input.copyTo(it) } }
                    }
                    file
                } catch (e: IOException) {
                    Log.w(TAG, "Could not save $url", e)
                    null
                } catch (e: IllegalArgumentException) {
                    Log.w(TAG, "Not a file URL: $url", e)
                    null
                }
            }
        }

        // Download on IO, beside the target: an existing file there is only replaced once the
        // download is complete, never truncated by one that fails halfway.
        return withContext(Dispatchers.IO) {
            val partial = stagingFile(file)
            try {
                if (download(url, partial, mustDecrypt = false, onProgress) == null) {
                    deleteStaging(partial)
                    return@withContext null
                }
                moveInto(partial, file)
                file
            } catch (e: CancellationException) {
                deleteStaging(partial)
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not save $url", e)
                deleteStaging(partial)
                null
            }
        }
    }

    /**
     * Saves the encrypted blob at [url] decrypted. Downloaded and decrypted before the dialog
     * opens, since the name it offers carries the extension of what the blob decrypts to: the
     * type the event declared, or the one its first bytes announce when it declared none. The
     * URL's own name is the ciphertext's (a Blossom hash, a `.bin`). Nothing is saved when the
     * key doesn't open the blob.
     */
    internal suspend fun saveDecrypted(
        url: String,
        onProgress: ((downloaded: Long, total: Long) -> Unit)?,
        chooseFile: suspend (suggestedName: String) -> File? = { DesktopFileChooser.saveFile("Save Media", it) },
    ): File? {
        val staged = withContext(Dispatchers.IO) { cacheStagingFile() }
        try {
            val headerType =
                try {
                    withContext(Dispatchers.IO) { download(url, staged, mustDecrypt = true, onProgress) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Could not download $url", e)
                    null
                } ?: return null

            val head = withContext(Dispatchers.IO) { staged.inputStream().use { it.readNBytes(MediaFileTypes.SNIFF_BYTES) } }
            val type = MediaFileTypes.resolve(MediaHttp.encryptedMimeType(url) ?: headerType, head)
            val name = MediaFileTypes.fileNameFor(url, type, fallbackBase = "media")
            Log.d(TAG) { "Decrypted $url as ${type ?: "an unknown type"}; offering $name" }

            val file = chooseFile(name) ?: return null
            return withContext(Dispatchers.IO) {
                try {
                    moveInto(staged, file)
                    file
                } catch (e: IOException) {
                    Log.w(TAG, "Could not save $url to $file", e)
                    null
                }
            }
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { if (staged.exists()) deleteStaging(staged) }
        }
    }

    /**
     * Downloads [url] into [into] over the app's media client, which follows the Tor choice and
     * decrypts an encrypted blob. Returns the response's content type ("" when it has none), or
     * null when the server refused. With [mustDecrypt], a body the client did not decrypt (the
     * key didn't open it) fails rather than being written out as ciphertext.
     */
    private suspend fun download(
        url: String,
        into: File,
        mustDecrypt: Boolean,
        onProgress: ((downloaded: Long, total: Long) -> Unit)?,
    ): String? {
        val request = Request.Builder().url(url).build()
        return MediaHttp.client(url).newCall(request).executeAsync().use { resp ->
            if (!resp.isSuccessful) return null
            if (mustDecrypt && !EncryptedBlobInterceptor.wasDecrypted(resp)) throw IOException("Could not decrypt $url")
            val total = resp.body.contentLength()
            resp.body.byteStream().use { input ->
                into.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var downloaded = 0L
                    var reported = 0L
                    var bytesRead: Int
                    while (input.read(buffer).also { bytesRead = it } != -1) {
                        currentCoroutineContext().ensureActive()
                        output.write(buffer, 0, bytesRead)
                        downloaded += bytesRead
                        // Every 256 KiB is plenty for a progress bar.
                        if (downloaded - reported >= 256 * 1024) {
                            reported = downloaded
                            onProgress?.invoke(downloaded, total)
                        }
                    }
                    onProgress?.invoke(downloaded, total)
                }
            }
            resp.header("Content-Type").orEmpty()
        }
    }

    /** Puts the finished [staged] file at [target], replacing what was there. */
    private fun moveInto(
        staged: File,
        target: File,
    ) {
        if (staged.parentFile == target.parentFile) {
            Files.move(staged.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } else {
            // Staged elsewhere: written over the target in place, the one file we may touch.
            staged.inputStream().use { input -> target.outputStream().use { input.copyTo(it) } }
            deleteStaging(staged)
        }
    }

    /**
     * A hidden `.part` file beside [target], or one in the app's cache when its folder takes no other
     * file: a folder the file chooser portal granted holds only the file the user chose. The cache,
     * not the temp folder, which is often in memory (tmpfs) and too small for a video.
     */
    private fun stagingFile(target: File): File {
        val sibling = File(target.parentFile, ".${target.name}.part")
        return try {
            sibling.outputStream().close()
            sibling
        } catch (e: IOException) {
            Log.d(TAG) { "Staging ${target.name} in the cache: ${e.message}" }
            cacheStagingFile()
        }
    }

    private fun cacheStagingFile(): File {
        val folder = DesktopImageLoaderSetup.cacheDir().resolve("AmethystDesktop/saving")
        return if (folder.isDirectory || folder.mkdirs()) {
            File.createTempFile("save-", ".part", folder)
        } else {
            Log.w(TAG) { "Cannot create $folder; staging in the temp folder" }
            File.createTempFile("amethyst-save-", ".part")
        }
    }

    private fun deleteStaging(file: File) {
        if (!file.delete() && file.exists()) Log.w(TAG) { "Could not delete $file" }
    }
}
