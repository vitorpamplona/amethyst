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
package com.vitorpamplona.amethyst.commons.model.cache

import com.vitorpamplona.amethyst.commons.relays.nip11RelayInfo.Nip11CachedRetriever
import com.vitorpamplona.amethyst.commons.service.UsageCounter
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.stats.RelayStats
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip57Zaps.validate.LnurlEndpointCache
import com.vitorpamplona.quartz.nip57Zaps.validate.LnurlEndpointInfo
import com.vitorpamplona.quartz.nip57Zaps.validate.LnurlEndpointResolver
import kotlinx.coroutines.CoroutineScope
import okio.Path

/**
 * The [LocalCacheHost] every front end installs (Android, the desktop and iOS), so the cache reads
 * relay identities, NIP-11 documents, NIP-95 files and relay stats the same way on each.
 *
 * Each argument is a function, read on every call rather than captured, because the shell builds
 * most of these lazily and long after the cache singleton exists.
 */
class AppLocalCacheHost(
    private val scopeOf: () -> CoroutineScope,
    override val isDebug: Boolean,
    /** Where NIP-95 blobs are spilled, so their bytes can leave memory. Created on the first write. */
    nip95Directory: () -> Path?,
    private val relayStatsOf: () -> RelayStats,
    /** The relays' NIP-11 documents, fetched over each relay's own route (direct or Tor). */
    private val nip11Of: () -> Nip11CachedRetriever,
    override val usageCounter: UsageCounter = UsageCounter.None,
) : LocalCacheHost {
    override val scope: CoroutineScope get() = scopeOf()

    // by lazy, not a getter: the directory function may itself be lazy, and this is read on every
    // NIP-95 event.
    override val nip95Blobs: Nip95BlobStore? by lazy { nip95Directory()?.let { FileSystemNip95BlobStore(it) } }

    override val relayStats: RelayStats get() = relayStatsOf()

    override val nip11Cache: Nip11CachedRetriever get() = nip11Of()

    // peek, not getFromCache: this runs for every relay a relay-signed note was seen on, and a miss
    // must not push an Empty placeholder into the LRU in place of a relay's fetched document.
    override fun relaySelfPubKey(relay: NormalizedRelayUrl): HexKey? = nip11Of().peek(relay)?.self

    override fun relayInfo(relay: NormalizedRelayUrl): Nip11RelayInformation = nip11Of().getFromCache(relay)

    // The zap path's LNURL cache is a quartz-side singleton the resolvers fill.
    override fun lnurlEndpoint(lnurlpUrl: String): LnurlEndpointInfo? = LnurlEndpointCache.get(lnurlpUrl)
}

/**
 * Hands the cache what it needs from the shell before it consumes an event: the [host] (relay
 * identities from NIP-11, NIP-95 storage, stats) and the [lnurlEndpointResolver] that validates
 * zap receipts (NIP-57 Appendix F).
 *
 * Every front end calls this once, next to where it builds the cache. Both are required here, where
 * the fields themselves default to "nothing": without a host, `relaySelfPubKey` is null and any
 * relay-signed NIP-29 event is accepted from anyone; without a resolver, every zap receipt is
 * credited on its signature alone. iOS shipped both ways once because a field left unset fails
 * silently; a missing argument here does not compile.
 */
fun EventCache.attachShell(
    host: LocalCacheHost,
    lnurlEndpointResolver: LnurlEndpointResolver,
) {
    appHost = host
    this.lnurlEndpointResolver = lnurlEndpointResolver
}
