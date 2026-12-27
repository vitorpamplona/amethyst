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
package com.vitorpamplona.amethyst.commons.service.upload

import com.vitorpamplona.amethyst.commons.util.platformFileSystem
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip5aStaticWebsites.resolver.GENERIC_CONTENT_TYPE
import com.vitorpamplona.quartz.nip5aStaticWebsites.resolver.StaticSiteResolver
import com.vitorpamplona.quartz.nip5aStaticWebsites.resolver.guessStaticContentType
import com.vitorpamplona.quartz.nip5aStaticWebsites.resolver.resolvePath
import com.vitorpamplona.quartz.nip5aStaticWebsites.resolver.sniffContentType
import com.vitorpamplona.quartz.nip5aStaticWebsites.tags.PathTag
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okio.Path
import okio.buffer
import okio.use
import kotlin.concurrent.Volatile
import kotlin.coroutines.cancellation.CancellationException

/** What a site has at one request path. */
sealed interface SiteFileResult {
    /** The file at [path] of the manifest, verified, now in [file]. [contentType] is a guess from its name or first bytes. */
    class Found(
        val path: String,
        val hash: HexKey,
        val file: Path,
        val size: Long,
        val contentType: String,
        val server: String,
    ) : SiteFileResult

    data object PathNotInManifest : SiteFileResult

    /** No server returned a blob that hashes to the [hash] the manifest pins. */
    class Unresolvable(
        val hash: HexKey,
    ) : SiteFileResult
}

/**
 * The Blossom servers a site's files are looked for on: the ones its manifest [named] first, and only
 * when a file is on none of them the [others] (the author's kind 10063 list, then what the caller
 * adds), asked for once. A manifest needs no `server` tag at all.
 */
class SiteBlobServers(
    val named: List<String>,
    private val others: suspend () -> List<String> = { emptyList() },
) {
    /** A blob, and which server had it. */
    class Fetched(
        val server: String,
        val size: Long,
    )

    private val lock = Mutex()

    @Volatile private var found: List<String>? = null

    private suspend fun others(): List<String> = lock.withLock { found ?: (others.invoke() - named.toSet()).distinct().also { found = it } }

    /** Every server there is to ask, once [others] had to be looked up; before that, the [named] ones. */
    val known: List<String> get() = named + found.orEmpty()

    /** Whether there is no server to ask at all. */
    suspend fun isEmpty(): Boolean = named.isEmpty() && others().isEmpty()

    /** [attempt] on the named servers, then on the others, until one gives an answer. */
    suspend fun <T : Any> firstOf(attempt: suspend (servers: List<String>) -> T?): T? {
        if (named.isNotEmpty()) attempt(named)?.let { return it }
        val more = others()
        return if (more.isEmpty()) null else attempt(more)
    }

    /**
     * The blob [hash] into the file [target], from the first server whose copy hashes to it. Null when none
     * has one, or only one of more than [maxBytes]. Not being able to write [target] is no server's fault:
     * that throws a [BlossomSaveException].
     */
    suspend fun fetch(
        client: BlossomClient,
        hash: HexKey,
        target: Path,
        maxBytes: Long = MAX_FILE_BYTES,
    ): Fetched? =
        firstOf { servers ->
            servers.firstNotNullOfOrNull { server -> fetchFrom(client, server, hash, target, maxBytes)?.let { Fetched(server, it) } }
        }

    private suspend fun fetchFrom(
        client: BlossomClient,
        server: String,
        hash: HexKey,
        target: Path,
        maxBytes: Long,
    ): Long? {
        val url = StaticSiteResolver.candidateUrls(listOf(server), hash).single()
        return try {
            client.downloadInto(url, target.parent!!, expectedHash = hash, maxBytes = maxBytes) { target.name }.blob?.size
        } catch (e: CancellationException) {
            throw e
        } catch (e: BlossomSaveException) {
            throw e
        } catch (e: BlossomTooLargeException) {
            Log.w(TAG) { "${e.message}" }
            null
        } catch (e: Exception) {
            Log.d(TAG) { "$url: ${e.message}" }
            null
        }
    }

    /** What the manifest's [paths] have at [requestPath], saved as [target]. */
    suspend fun resolveInto(
        client: BlossomClient,
        requestPath: String,
        paths: List<PathTag>,
        target: Path,
    ): SiteFileResult {
        val match = paths.resolvePath(requestPath) ?: return SiteFileResult.PathNotInManifest
        val fetched = fetch(client, match.hash, target) ?: return SiteFileResult.Unresolvable(match.hash)
        return SiteFileResult.Found(match.path, match.hash, target, fetched.size, contentTypeOf(match.path, target), fetched.server.trimEnd('/'))
    }

    /** By the extension, as `StaticSiteResolver` does; only a name that says nothing is judged by its first bytes. */
    private fun contentTypeOf(
        path: String,
        file: Path,
    ): String {
        val byExtension = guessStaticContentType(path)
        if (byExtension != GENERIC_CONTENT_TYPE) return byExtension
        val start =
            platformFileSystem.source(file).buffer().use { source ->
                val _ = source.request(SNIFFED_BYTES)
                source.buffer.readByteArray(minOf(SNIFFED_BYTES, source.buffer.size))
            }
        return sniffContentType(start) ?: byExtension
    }

    companion object {
        private const val TAG = "SiteBlobServers"
        private const val SNIFFED_BYTES = 64L

        /**
         * The most one file of a site may weigh, 1 GiB. The manifest and its servers are someone else's, and a
         * server that never ends its answer would otherwise fill the disk.
         */
        const val MAX_FILE_BYTES = 1L shl 30
    }
}
