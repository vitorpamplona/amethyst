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
package com.vitorpamplona.amethyst.commons.napplet.webxdc

import com.vitorpamplona.amethyst.commons.model.nip30CustomEmojis.readZipEntry
import com.vitorpamplona.amethyst.commons.model.nip30CustomEmojis.zipEntries
import com.vitorpamplona.amethyst.commons.napplet.blobs.NappletHttp
import com.vitorpamplona.amethyst.commons.napplet.blobs.NappletHttpRequest
import com.vitorpamplona.amethyst.commons.util.platformFileSystem
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip5aStaticWebsites.resolver.StaticSiteResolver
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.yield
import okio.Buffer
import okio.FileSystem
import okio.Path

/**
 * [OkioWebxdcBundles] for the browser: the same layout, hash check and [WebxdcArchiveRules], but the
 * files of [root] are in the page's memory. So the limits are far lower, and an app nobody has open is
 * dropped when the next one is unpacked.
 */
class BrowserWebxdcBundles(
    private val root: Path,
    private val http: NappletHttp,
    override val fileSystem: FileSystem = platformFileSystem,
) : WebxdcBundleSource {
    private val unpacking = Mutex()
    private val loading = HashMap<Path, Mutex>()

    // How many launches have each directory open. One thread: no lock.
    private val open = HashMap<Path, Int>()

    override suspend fun open(
        url: String,
        hash: HexKey?,
        servers: List<String>,
        cancelled: () -> Boolean,
        onProgress: (bytes: Long, total: Long?) -> Unit,
        retain: Boolean,
    ): Path? {
        val dir = root / (hash?.lowercase() ?: ("u" + sha256(url.encodeToByteArray()).toHexKey()))
        if (isComplete(dir)) return dir.also { if (retain) reserve(it) }
        // Two launches of one app share its download; another app's doesn't wait for it.
        return loading.getOrPut(dir) { Mutex() }.withLock {
            try {
                if (!isComplete(dir)) {
                    val urls = listOf(url) + (hash?.let { StaticSiteResolver.candidateUrls(servers, it) } ?: emptyList())
                    val archive = download(urls.distinct(), hash, cancelled, onProgress) ?: return@withLock null
                    unpacking.withLock {
                        dropUnused()
                        try {
                            if (!unpack(archive, dir, cancelled)) return null
                        } finally {
                            if (fileSystem.exists(dir) && !isComplete(dir)) fileSystem.deleteRecursively(dir)
                        }
                        if (retain) reserve(dir)
                    }
                } else if (retain) {
                    reserve(dir)
                }
                dir
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not unpack $url", e)
                null
            }
        }
    }

    private fun isComplete(dir: Path) = fileSystem.exists(dir / WebxdcArchiveRules.COMPLETE)

    private fun reserve(dir: Path) {
        open[dir] = (open[dir] ?: 0) + 1
    }

    override fun release(dir: Path) {
        val left = (open[dir] ?: return) - 1
        if (left > 0) open[dir] = left else open.remove(dir)
    }

    private fun dropUnused() {
        fileSystem.listOrNull(root)?.filter { it !in open }?.forEach { fileSystem.deleteRecursively(it) }
    }

    private suspend fun download(
        urls: List<String>,
        expectedHash: HexKey?,
        cancelled: () -> Boolean,
        onProgress: (bytes: Long, total: Long?) -> Unit,
    ): ByteArray? {
        for (url in urls) {
            if (cancelled()) return null
            val body = Buffer()
            val response =
                try {
                    http.download(NappletHttpRequest(url, viaTor = false, maxBytes = MAX_ARCHIVE_BYTES, timeoutMs = DOWNLOAD_TIMEOUT_MS), body, onProgress)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Downloading $url failed", e)
                    continue
                }
            if (!response.isSuccessful || response.tooLarge) continue
            val bytes = body.readByteArray()
            if (expectedHash == null || sha256(bytes).toHexKey() == expectedHash.lowercase()) return bytes
            Log.w(TAG) { "$url is not the archive the post names" }
        }
        return null
    }

    private suspend fun unpack(
        archive: ByteArray,
        dir: Path,
        cancelled: () -> Boolean,
    ): Boolean {
        val entries = zipEntries(archive)
        require(entries.size in 1..WebxdcArchiveRules.MAX_ENTRIES) { "${entries.size} entries" }
        fileSystem.createDirectories(dir)
        var compressed = 0L
        var inflated = 0L
        for (entry in entries) {
            if (cancelled()) return false
            // The page draws between files.
            yield()
            val relative = WebxdcArchiveRules.entryPath(entry.name) ?: continue
            if (entry.name.endsWith("/") || relative == WebxdcArchiveRules.COMPLETE) continue
            compressed += entry.compressedSize
            require(compressed <= archive.size) { "The archive's entries overlap" }
            val bytes = readZipEntry(archive, entry, (MAX_UNPACKED_BYTES - inflated).toInt())
            requireNotNull(bytes) { "Unpacks to more than $MAX_UNPACKED_BYTES bytes" }
            inflated += bytes.size
            val file = dir / relative
            file.parent?.let(fileSystem::createDirectories)
            fileSystem.write(file) { write(bytes) }
        }
        if (fileSystem.metadataOrNull(dir / WebxdcArchiveRules.INDEX)?.isRegularFile != true) {
            Log.w(TAG) { "The archive has no ${WebxdcArchiveRules.INDEX}" }
            return false
        }
        fileSystem.write(dir / WebxdcArchiveRules.COMPLETE) { writeUtf8(inflated.toString()) }
        return true
    }

    companion object {
        private const val TAG = "BrowserWebxdcBundles"

        /** The archive and what is in it are in memory at once, twice while a file is handed to its app. */
        const val MAX_ARCHIVE_BYTES = 64L * 1024 * 1024
        const val MAX_UNPACKED_BYTES = 192L * 1024 * 1024

        private const val DOWNLOAD_TIMEOUT_MS = 15L * 60 * 1000

        fun dirFor(cacheDir: Path): Path = cacheDir / "webxdc-apps"
    }
}
