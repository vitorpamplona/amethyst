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
import com.vitorpamplona.amethyst.commons.service.upload.AmethystTempDir
import com.vitorpamplona.amethyst.commons.ui.platform.DesktopFileChooser
import com.vitorpamplona.amethyst.desktop.service.images.DesktopImageLoaderSetup
import com.vitorpamplona.amethyst.desktop.service.media.DecryptedMediaFiles
import com.vitorpamplona.amethyst.desktop.service.media.MediaHttp
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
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

    // Saves outlive the button that started them: a player scrolled away must not cancel one.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val inFlight = MutableStateFlow<Set<String>>(emptySet())

    /** The URLs being saved, so a save button can show it is busy. */
    val saving: StateFlow<Set<String>> = inFlight.asStateFlow()

    /**
     * Saves [url] on the app's scope, not the caller's, so leaving the screen does not cancel it.
     * A second tap while that URL is still saving is ignored.
     */
    fun launchSave(
        url: String,
        suggestedFilename: String? = null,
    ) {
        if (url in inFlight.value) return
        scope.launch { saveMedia(url, suggestedFilename) }
    }

    /**
     * Opens a save dialog and downloads the media URL to the chosen file.
     * Returns the saved file path or null if cancelled/failed, or when [url] is already saving.
     *
     * An encrypted blob (a NIP-17 DM file, Marmot or Cordn media) is saved decrypted, under the
     * type it decrypts to: see [saveDecrypted].
     */
    suspend fun saveMedia(
        url: String,
        suggestedFilename: String? = null,
        onProgress: ((downloaded: Long, total: Long) -> Unit)? = null,
    ): File? {
        var claimed = false
        inFlight.update { if (url in it) it else it.plus(url).also { claimed = true } }
        if (!claimed) return null
        return try {
            save(url, suggestedFilename, onProgress)
        } finally {
            inFlight.update { it - url }
        }
    }

    private suspend fun save(
        url: String,
        suggestedFilename: String?,
        onProgress: ((downloaded: Long, total: Long) -> Unit)?,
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
     * type the event declared, or the one its first bytes announce when it declared none (never
     * the server's, which typed the ciphertext). The URL's own name is the ciphertext's (a Blossom
     * hash, a `.bin`). Nothing is saved when the key doesn't open the blob.
     *
     * A blob the player already decrypted is saved from that copy, not fetched again. Otherwise the
     * plaintext waits in the owner-only [AmethystTempDir] while the dialog is open, and goes when
     * the save ends (or when the app exits, or at the next start's sweep after a crash).
     */
    internal suspend fun saveDecrypted(
        url: String,
        onProgress: ((downloaded: Long, total: Long) -> Unit)?,
        alreadyDecrypted: (String) -> File? = DecryptedMediaFiles::cachedFile,
        chooseFile: suspend (suggestedName: String) -> File? = { DesktopFileChooser.saveFile("Save Media", it) },
    ): File? {
        val cached = alreadyDecrypted(url)
        val staged =
            if (cached != null) {
                null
            } else {
                withContext(Dispatchers.IO) { AmethystTempDir.createTempFile("amethyst_save_", ".part").also { it.deleteOnExit() } }
            }
        try {
            // The server's Content-Type labels the ciphertext: the last guess, after the bytes.
            val serverType =
                if (staged != null) {
                    try {
                        withContext(Dispatchers.IO) { download(url, staged, mustDecrypt = true, onProgress) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Could not download $url", e)
                        null
                    } ?: return null
                } else {
                    null
                }
            val plaintext = cached ?: staged!!

            val head =
                try {
                    withContext(Dispatchers.IO) { plaintext.inputStream().use { it.readNBytes(MediaFileTypes.SNIFF_BYTES) } }
                } catch (e: IOException) {
                    // The player's copy was evicted meanwhile.
                    Log.w(TAG, "Could not read the decrypted $url", e)
                    return null
                }
            val type = MediaFileTypes.resolve(MediaHttp.encryptedMimeType(url), head) ?: MediaFileTypes.clean(serverType)
            val name = MediaFileTypes.fileNameFor(url, type, fallbackBase = "media")
            Log.d(TAG) { "Decrypted $url as ${type ?: "an unknown type"}; offering $name" }

            val file = chooseFile(name) ?: return null
            return withContext(Dispatchers.IO) {
                try {
                    copyInto(plaintext, file)
                    file
                } catch (e: IOException) {
                    Log.w(TAG, "Could not save $url to $file", e)
                    null
                }
            }
        } finally {
            if (staged != null) withContext(NonCancellable + Dispatchers.IO) { if (staged.exists()) deleteStaging(staged) }
        }
    }

    /**
     * Copies [source] to [target]. Through a `.part` file beside it when its folder allows one, so
     * an existing file is only replaced by a complete copy; else (a folder the portal granted holds
     * only the chosen file) in place, and a copy that fails halfway is deleted, not left truncated.
     */
    private fun copyInto(
        source: File,
        target: File,
    ) {
        val sibling = File(target.parentFile, ".${target.name}.part")
        val besideTarget =
            try {
                sibling.outputStream().use { out -> source.inputStream().use { it.copyTo(out) } }
                true
            } catch (e: IOException) {
                if (sibling.exists()) deleteStaging(sibling)
                Log.d(TAG) { "Writing ${target.name} in place: ${e.message}" }
                false
            }
        if (besideTarget) {
            Files.move(sibling.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            return
        }
        try {
            source.inputStream().use { input -> target.outputStream().use { input.copyTo(it) } }
        } catch (e: IOException) {
            if (target.exists()) deleteStaging(target)
            throw e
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
            // Staged elsewhere: written over the target in place, the one file we may touch. A
            // copy that fails halfway is deleted rather than left truncated.
            try {
                staged.inputStream().use { input -> target.outputStream().use { input.copyTo(it) } }
            } catch (e: IOException) {
                if (target.exists()) deleteStaging(target)
                throw e
            }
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
