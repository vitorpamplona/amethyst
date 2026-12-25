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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.agents.ContentBlock
import com.vitorpamplona.quartz.utils.Log
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Base64

/**
 * The images of a saved conversation, as files the chat can show. The agent keeps each image's
 * bytes in its session, not the file it came from (a pasted screenshot is a temporary file, gone
 * after a restart), so a reopened chat writes them out here: one file per image, named by its
 * contents, written once. The folder is only a cache; the session can always fill it again.
 */
class SavedImages(
    private val dir: File = File(System.getProperty("java.io.tmpdir"), "amethyst-agent-images"),
) {
    /** A file showing [image], or null when the conversation kept no image to show. */
    fun file(image: ContentBlock.Image): String? {
        image.path?.let { path -> if (File(path).isFile) return path }
        val base64 = image.base64?.takeIf { it.isNotEmpty() } ?: return null
        return try {
            val bytes = Base64.getMimeDecoder().decode(base64)
            val file = File(dir, hash(bytes) + "." + extension(image.mediaType))
            if (file.isFile && file.length() == bytes.size.toLong()) {
                // Still in use: kept from the sweep.
                if (!file.setLastModified(System.currentTimeMillis())) Log.w(TAG) { "Could not touch $file" }
            } else {
                if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Could not create $dir")
                sweepOnce()
                // Written aside and moved in, so a chat opening at the same time never reads half of it.
                val part = File.createTempFile(file.nameWithoutExtension, ".part", dir)
                part.writeBytes(bytes)
                if (!part.renameTo(file)) {
                    // Another chat may have written the same image first; that one is as good.
                    if (!part.delete() && part.exists()) Log.w(TAG) { "Could not delete $part" }
                    if (!file.isFile) throw IOException("Could not move $part to $file")
                }
            }
            file.absolutePath
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "A saved image is not valid base64", e)
            null
        } catch (e: IOException) {
            Log.w(TAG, "Could not write a saved image", e)
            null
        }
    }

    @Volatile
    private var swept = false

    /** Once a run: removes images no chat has shown in [KEPT_MS], and parts a crash left behind. */
    private fun sweepOnce() {
        if (swept) return
        swept = true
        val cutoff = System.currentTimeMillis() - KEPT_MS
        dir.listFiles().orEmpty().filter { it.isFile && it.lastModified() < cutoff }.forEach { old ->
            if (!old.delete() && old.exists()) Log.w(TAG) { "Could not delete $old" }
        }
    }

    private fun hash(bytes: ByteArray): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest(bytes)
            .take(16)
            .joinToString("") { "%02x".format(it) }

    private fun extension(mediaType: String?): String =
        when (mediaType?.lowercase()) {
            "image/jpeg", "image/jpg" -> "jpg"
            "image/gif" -> "gif"
            "image/webp" -> "webp"
            else -> "png"
        }

    companion object {
        private const val TAG = "SavedImages"

        /** A month: a chat reopened since then writes its images out again. */
        const val KEPT_MS = 30L * 24 * 60 * 60 * 1000

        val DEFAULT = SavedImages()
    }
}
