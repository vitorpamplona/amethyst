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
package com.vitorpamplona.amethyst.service.lang.opusmt

import com.vitorpamplona.amethyst.service.lang.TranslationModelUnavailableException
import com.vitorpamplona.quartz.utils.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest

/** A downloaded file is not the one the catalog pinned (size, range or SHA-256). Never retried as is. */
class ModelVerificationException(
    message: String,
) : Exception(message)

/**
 * Downloads one pinned model file through a `.part` file and keeps it only when its size and
 * SHA-256 match [OpusMtCatalog.ModelFile]. Model files are 50+ MB and mobile links drop streams,
 * so a failed attempt resumes from the bytes already on disk (HTTP Range), up to [attempts]
 * times, but only from a `206` whose `Content-Range` starts exactly there and covers the
 * expected size; anything else starts over. A body longer than the expected size is cut off.
 *
 * [mayContinue] is asked before every attempt and on every read; when it says no (the download
 * setting changed, or nobody waits for the result any more), the call is cancelled, the `.part`
 * stays for a later resume, and [TranslationModelUnavailableException] is thrown.
 */
class ModelDownloader(
    private val clientFor: (String) -> OkHttpClient,
    private val attempts: Int = 5,
) {
    fun download(
        url: String,
        dest: File,
        expected: OpusMtCatalog.ModelFile,
        mayContinue: () -> Boolean,
    ) {
        val partial = File(dest.parentFile, dest.name + ".part")
        var lastError: IOException? = null

        repeat(attempts) {
            if (!mayContinue()) throw TranslationModelUnavailableException()
            try {
                fetch(url, partial, expected, mayContinue)
                verify(partial, expected)
                if (!partial.renameTo(dest)) {
                    partial.delete()
                    throw IOException("Could not move ${partial.name} into place")
                }
                return
            } catch (e: IOException) {
                lastError = e
                Log.w(TAG, "Model download interrupted (${partial.length()} bytes kept): ${e.message}")
            }
        }
        throw lastError ?: IOException("Download failed: $url")
    }

    private fun fetch(
        url: String,
        partial: File,
        expected: OpusMtCatalog.ModelFile,
        mayContinue: () -> Boolean,
    ) {
        var have = if (partial.exists()) partial.length() else 0L
        if (have > expected.size) {
            partial.delete()
            have = 0L
        }
        if (have == expected.size) return

        val request = Request.Builder().url(url)
        if (have > 0) request.header("Range", "bytes=$have-")

        val call = clientFor(url).newCall(request.build())
        call.execute().use { response ->
            val offset =
                when {
                    response.code == 416 -> {
                        partial.delete()
                        throw IOException("Range not satisfiable for $url")
                    }

                    response.code == 206 && have > 0 -> {
                        if (!rangeContinues(response.header("Content-Range"), have, expected.size)) {
                            // Not the continuation of what is on disk: start over.
                            partial.delete()
                            throw IOException("Unexpected Content-Range ${response.header("Content-Range")} for $url")
                        }
                        have
                    }

                    response.code == 200 -> {
                        0L
                    }

                    else -> {
                        throw TranslationModelUnavailableException()
                    }
                }

            val declared = response.body.contentLength()
            if (declared >= 0 && offset + declared != expected.size) {
                partial.delete()
                throw ModelVerificationException("${expected.path}: server sends ${offset + declared} bytes, expected ${expected.size}")
            }

            var written = offset
            FileOutputStream(partial, offset > 0).use { output ->
                response.body.byteStream().use { input ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        if (!mayContinue()) {
                            call.cancel()
                            throw TranslationModelUnavailableException()
                        }
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (written + read > expected.size) {
                            call.cancel()
                            output.close()
                            partial.delete()
                            throw ModelVerificationException("${expected.path}: larger than the expected ${expected.size} bytes")
                        }
                        output.write(buffer, 0, read)
                        written += read
                    }
                }
            }
            if (written < expected.size) throw IOException("${expected.path}: stream ended at $written of ${expected.size} bytes")
        }
    }

    private fun verify(
        partial: File,
        expected: OpusMtCatalog.ModelFile,
    ) {
        val size = partial.length()
        val hash = if (size == expected.size) sha256(partial) else null
        if (hash == null || !hash.equals(expected.sha256, ignoreCase = true)) {
            partial.delete()
            throw ModelVerificationException("${expected.path}: $size bytes, SHA-256 ${hash ?: "not computed"}, expected ${expected.size} bytes, ${expected.sha256}")
        }
    }

    companion object {
        private const val TAG = "ModelDownloader"
        private const val BUFFER_SIZE = 64 * 1024
        private val CONTENT_RANGE = Regex("""bytes (\d+)-(\d+)/(\d+)""")

        /** Whether a 206's [contentRange] is exactly the bytes from [have] to the end of a [size]-byte file. */
        fun rangeContinues(
            contentRange: String?,
            have: Long,
            size: Long,
        ): Boolean {
            val match = CONTENT_RANGE.matchEntire(contentRange?.trim() ?: return false) ?: return false
            val (start, end, total) = match.destructured
            return start.toLongOrNull() == have && end.toLongOrNull() == size - 1 && total.toLongOrNull() == size
        }

        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { input ->
                val buffer = ByteArray(BUFFER_SIZE)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}

/**
 * The models on disk, one folder each under [root]. A model counts as installed only once every
 * pinned file passed [ModelDownloader]'s checks and the `.complete` marker names the pinned
 * commit; a folder from another commit, or one whose files fail verification, is deleted.
 */
class ModelStore(
    private val root: File,
    private val downloader: ModelDownloader,
    private val host: String = OpusMtCatalog.HOST,
    private val pinOf: (OpusMtCatalog.Model) -> OpusMtCatalog.Pin = { it.pin },
) {
    fun dir(model: OpusMtCatalog.Model) = File(root, model.dirName)

    fun isInstalled(model: OpusMtCatalog.Model): Boolean {
        val marker = File(dir(model), COMPLETE_MARKER)
        return marker.exists() && runCatching { marker.readText().trim() }.getOrNull() == pinOf(model).marker
    }

    /** Downloads and verifies every file of [model]; on a failed check the whole folder goes. */
    fun install(
        model: OpusMtCatalog.Model,
        mayContinue: () -> Boolean,
    ) {
        if (isInstalled(model)) return
        val dir = dir(model)
        val marker = File(dir, COMPLETE_MARKER)
        val pin = pinOf(model)
        // Installed for another pin (another commit, or another set of files): files the new pin
        // still names are kept only if they pass its size and SHA-256 check below, so an upgrade
        // that only swaps one file downloads only that file.
        if (marker.exists() && !marker.delete()) throw IOException("Could not reset ${marker.path}")
        // Anything the pin doesn't name goes, such as the decoder an older build used, also when
        // that build's install was interrupted and never wrote a marker. Resumable parts stay.
        val wanted = pin.files.flatMapTo(HashSet()) { listOf(it.localName, it.localName + ".part") }
        dir.listFiles()?.forEach { file ->
            if (file.name !in wanted && !file.deleteRecursively()) Log.w(TAG) { "Could not delete ${file.path}" }
        }
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Could not create ${dir.path}")
        try {
            for (file in pin.files) {
                val dest = File(dir, file.localName)
                // A file already in place (from an interrupted install, or from a build that didn't
                // verify downloads) is kept only if it still has the pinned size and SHA-256.
                if (dest.exists()) {
                    if (dest.length() == file.size && ModelDownloader.sha256(dest).equals(file.sha256, ignoreCase = true)) continue
                    dest.delete()
                }
                downloader.download("$host/${model.repo}/resolve/${pin.commit}/${file.path}", dest, file, mayContinue)
            }
        } catch (e: ModelVerificationException) {
            delete(model)
            throw e
        }
        marker.writeText(pin.marker)
    }

    fun delete(model: OpusMtCatalog.Model): Boolean = dir(model).deleteRecursively()

    companion object {
        private const val TAG = "ModelStore"
        const val COMPLETE_MARKER = ".complete"
    }
}
