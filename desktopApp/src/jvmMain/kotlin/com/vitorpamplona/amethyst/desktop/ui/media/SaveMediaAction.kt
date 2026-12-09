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

import com.vitorpamplona.amethyst.commons.ui.platform.DesktopFileChooser
import com.vitorpamplona.amethyst.desktop.service.images.DesktopImageLoaderSetup
import com.vitorpamplona.amethyst.desktop.service.media.MediaHttp
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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
     */
    suspend fun saveMedia(
        url: String,
        suggestedFilename: String? = null,
        onProgress: ((downloaded: Long, total: Long) -> Unit)? = null,
    ): File? {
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
                val request = Request.Builder().url(url).build()
                // The app's media client: follows the Tor choice and decrypts an encrypted blob.
                MediaHttp.client(url).newCall(request).executeAsync().use { resp ->
                    if (!resp.isSuccessful) return@withContext null
                    val total = resp.body.contentLength()
                    resp.body.byteStream().use { input ->
                        partial.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var downloaded = 0L
                            var reported = 0L
                            var bytesRead: Int
                            while (input.read(buffer).also { bytesRead = it } != -1) {
                                ensureActive()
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
                }
                if (partial.parentFile == file.parentFile) {
                    Files.move(partial.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
                } else {
                    // Staged elsewhere: written over the target in place, the one file we may touch.
                    partial.inputStream().use { input -> file.outputStream().use { input.copyTo(it) } }
                    deleteStaging(partial)
                }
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
            val folder = DesktopImageLoaderSetup.cacheDir().resolve("AmethystDesktop/saving")
            if (folder.isDirectory || folder.mkdirs()) {
                File.createTempFile("save-", ".part", folder)
            } else {
                Log.w(TAG) { "Cannot create $folder; staging in the temp folder" }
                File.createTempFile("amethyst-save-", ".part")
            }
        }
    }

    private fun deleteStaging(file: File) {
        if (!file.delete() && file.exists()) Log.w(TAG) { "Could not delete $file" }
    }
}
