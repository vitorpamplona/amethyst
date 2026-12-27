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
package com.vitorpamplona.amethyst.commons.service.upload.blossom.bud10

import androidx.collection.LruCache
import com.vitorpamplona.amethyst.commons.richtext.mimeTypeMap
import com.vitorpamplona.amethyst.commons.service.BlossomServerFinder
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.isValid
import com.vitorpamplona.quartz.nipB7Blossom.BlossomServersEvent
import com.vitorpamplona.quartz.nipB7Blossom.BlossomUri
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.firstNotNullOrNullAsync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Finds a server that holds the blob a BUD-10 `blossom:` URI names: the servers the URI hints at,
 * then the ones its authors and the viewer list (BUD-03, kind 10063), each asked with a `HEAD`.
 * [head] makes that request on the platform's HTTP client.
 */
open class BlossomUriResolver(
    val loggedInUsers: () -> List<HexKey>,
    val blossomServers: (Set<Address>) -> List<Flow<BlossomServersEvent>>,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    head: suspend (url: String, clientMimeType: String?) -> BlobAnswer,
) {
    private val headCache = ServerHeadCache(head)
    private val uriToUrlCache = LruCache<String, BlossomUriServer>(200)

    // Unresolvable URIs, with when they failed. Without this every retry (each ExoPlayer
    // load attempt blocks a loader thread on it) paid the full resolution timeout again.
    private val missCache = LruCache<String, Long>(200)

    // One resolution per URI at a time: the feed preview, Coil and the player asking for the
    // same `blossom:` URI together share it instead of each firing its own HEADs and relay
    // subscriptions. Runs in [scope] so a caller that goes away doesn't cancel it for the rest.
    // Guarded by [lock], as is [generation].
    private val inFlight = HashMap<String, Deferred<BlossomUriServer?>>()
    private val lock = KmpLock()

    class BlossomUriServer(
        val uri: BlossomUri,
        val serverUrl: String,
        /**
         * False when the server answers but a web page may not read its files ([BlobAnswer.Unreadable]),
         * so whether it holds the blob is unknown: good for a link or a media element, not for a download.
         */
        val readable: Boolean = true,
    )

    fun cachedFindServer(uriStr: String): BlossomUriServer? = uriToUrlCache[uriStr]

    // Bumped by [clearCaches]. A resolution that started before a clear (e.g. it picked the
    // local cache just before the cache went down) must not write its stale answer back.
    private var generation = 0

    /** Forgets every resolution, e.g. when the local cache comes up or goes down. */
    fun clearCaches() {
        lock.withLock { generation++ }
        uriToUrlCache.evictAll()
        missCache.evictAll()
        headCache.clear()
    }

    /**
     * The server that holds the blob [uriStr] names, or null when none answers in time.
     *
     * [clientMimeType] picks the HTTP client the probes go through (and so its Tor rule) when the
     * URI's extension says nothing, e.g. an image type for a lookup the image loader makes: a blob
     * named without an extension would otherwise be probed with the preview client.
     */
    suspend fun findServers(
        uriStr: String,
        clientMimeType: String? = null,
    ): BlossomUriServer? {
        val known = uriToUrlCache[uriStr]
        if (known?.readable == true) return known
        missCache[uriStr]?.let { failedAt ->
            // Null, or the server that hides its files, which a better one may replace later.
            if (TimeUtils.nowMillis() - failedAt < MISS_TTL_MS) return known
        }

        val resolution =
            lock.withLock {
                // Confined to Dispatchers.IO: this is reached from Compose
                // `produceState`/`LaunchedEffect` (RichTextViewer, MarmotGroupIconDisplay),
                // which run on the main dispatcher. The pre-suspension work here
                // (BlossomUri parsing, LruCache lookups, the local-cache probe's client
                // build, and the server-list flow setup) must stay off the UI thread.
                inFlight.getOrPut(uriStr) { scope.async(Dispatchers.IO) { resolve(uriStr, clientMimeType) } }
            }

        // It is good enough for now; a better one is found for the next time.
        return known ?: resolution.await()
    }

    private suspend fun resolve(
        uriStr: String,
        clientMimeType: String?,
    ): BlossomUriServer? {
        val startedAt = lock.withLock { generation }
        try {
            val uri = BlossomUri.parse(uriStr)
            // The first server that answered without letting this page read it: used when no other has the blob.
            val unreadable = MutableStateFlow<String?>(null)
            val result =
                uri?.let {
                    withTimeoutOrNull(RESOLVE_TIMEOUT_MS) { search(it, clientMimeType, unreadable) }
                        ?: unreadable.value?.let { url -> BlossomUriServer(it, url, readable = false) }
                }
            // Cleared while resolving: answer the waiting callers, remember nothing.
            if (startedAt == lock.withLock { generation }) {
                if (result != null) uriToUrlCache.put(uriStr, result)
                if (result?.readable != true) missCache.put(uriStr, TimeUtils.nowMillis())
            }
            return result
        } finally {
            lock.withLock { inFlight.remove(uriStr) }
        }
    }

    /** A copy of the blob near this device, tried before any server; the local Blossom cache on the JVM. */
    protected open suspend fun nearbyUrl(
        uri: BlossomUri,
        clientMimeType: String?,
    ): String? = null

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun search(
        uri: BlossomUri,
        clientMimeType: String?,
        unreadable: MutableStateFlow<String?>,
    ): BlossomUriServer? {
        val expectedMimeType = mimeTypeMap[uri.extension]
        val probeMimeType = expectedMimeType ?: clientMimeType

        nearbyUrl(uri, probeMimeType)?.let { return BlossomUriServer(uri, it) }

        val filename = uri.filename()

        suspend fun firstWorkingUrl(
            servers: List<String>,
            timeoutMs: Long,
        ): String? =
            firstNotNullOrNullAsync(servers, timeoutMs) { server ->
                headCache.urlIfServerHasFile(server, filename, expectedMimeType, uri.size, probeMimeType) { url ->
                    unreadable.compareAndSet(null, url)
                }
            }

        if (uri.servers.isNotEmpty()) {
            // Bounded well under RESOLVE_TIMEOUT_MS so a hint server that drops packets
            // leaves time for the author's own server list below.
            firstWorkingUrl(uri.servers, XS_TIMEOUT_MS)?.let { return BlossomUriServer(uri, it) }
        }

        val blossomServerConfigNeeded = mutableSetOf<Address>()

        uri.authors.forEach {
            if (it.isValid()) {
                blossomServerConfigNeeded.add(BlossomServersEvent.createAddress(it))
            }
        }

        loggedInUsers().forEach {
            blossomServerConfigNeeded.add(BlossomServersEvent.createAddress(it))
        }

        val flows =
            blossomServers(blossomServerConfigNeeded).map { blossomServerFlow ->
                blossomServerFlow.transformLatest {
                    val servers = it.servers()
                    if (servers.isNotEmpty()) {
                        firstWorkingUrl(servers, RESOLVE_TIMEOUT_MS)?.let { serverUrl -> emit(serverUrl) }
                    }
                }
            }

        if (flows.isEmpty()) return null
        // Once there is a server to fall back on, a better one gets a few seconds, not the whole wait.
        val patience =
            flow {
                unreadable.first { it != null }
                delay(UNREADABLE_PATIENCE_MS)
                emit(null)
            }
        return merge(patience, *flows.toTypedArray()).first()?.let { BlossomUriServer(uri, it) }
    }

    fun canResolve(scheme: String) = scheme.equals(SCHEME, ignoreCase = true)

    companion object {
        const val SCHEME = "blossom"

        fun isBlossomUri(url: String): Boolean = url.startsWith("$SCHEME:", ignoreCase = true)

        private const val RESOLVE_TIMEOUT_MS = 10_000L
        private const val XS_TIMEOUT_MS = 4_000L
        private const val UNREADABLE_PATIENCE_MS = 3_000L
        private const val MISS_TTL_MS = 30_000L
    }
}

/** The [BlossomServerFinder] the shared UI asks, over this resolver; built lazily, on the first lookup. */
class ResolvingBlossomServerFinder(
    private val resolver: () -> BlossomUriResolver,
) : BlossomServerFinder {
    override fun cachedServerUrl(blossomUri: String): String? = resolver().cachedFindServer(blossomUri)?.serverUrl

    override suspend fun findServerUrl(blossomUri: String): String? = resolver().findServers(blossomUri)?.serverUrl
}
