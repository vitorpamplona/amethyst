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
package com.vitorpamplona.geode.personal

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.store.IEventStore
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip85TrustedAssertions.users.index.TrustNetworkCodec
import com.vitorpamplona.quartz.nip85TrustedAssertions.users.index.TrustNetworkHeader
import com.vitorpamplona.quartz.nip85TrustedAssertions.users.index.TrustNetworkIds
import com.vitorpamplona.quartz.nip85TrustedAssertions.users.index.TrustNetworkIndex
import com.vitorpamplona.quartz.nip85TrustedAssertions.users.index.TrustNetworkSyncResult
import com.vitorpamplona.quartz.nip85TrustedAssertions.users.index.downloadTrustNetwork
import com.vitorpamplona.quartz.nip85TrustedAssertions.users.index.reconcileTrustNetwork
import com.vitorpamplona.quartz.nip85TrustedAssertions.users.index.updateTrustNetwork
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/**
 * Keeps [trust] current: the owner's follows from their newest kind 3 on the [inbox] store
 * (the owner's client publishes it there, as to any outbox), and the provider's NIP-85 set from
 * [relay]: a cold download once, a small update every [refreshMs], a full reconcile weekly.
 *
 * The set is cached in [cacheDir] (`trust.index`, `trust.ids`) so a restart doesn't download
 * hundreds of thousands of cards again. Use a [client] of its own: these are the provider's cards,
 * not the relay's events, and nothing here stores them.
 */
class PersonalTrustWorker(
    private val trust: PersonalTrust,
    private val inbox: IEventStore,
    private val client: INostrClient?,
    private val provider: HexKey?,
    private val relay: NormalizedRelayUrl?,
    private val cacheDir: File?,
    private val refreshMs: Long,
    private val followsEveryMs: Long = 30_000,
) {
    @Volatile
    private var header: TrustNetworkHeader? = null

    /** The trust network held now, or null until a complete one has arrived. */
    fun header(): TrustNetworkHeader? = header

    private var ids: TrustNetworkIds? = null

    fun start(scope: CoroutineScope): List<Job> {
        loadCache()
        return buildList {
            add(
                scope.launch {
                    while (true) {
                        runCatchingLogged("follows") { refreshFollows() }
                        delay(followsEveryMs)
                    }
                },
            )
            if (client != null && provider != null && relay != null) {
                add(
                    scope.launch {
                        while (true) {
                            runCatchingLogged("trust network") { syncNetwork(client, provider, relay) }
                            delay(refreshMs)
                        }
                    },
                )
            }
        }
    }

    /** Reads the owner's newest follow list from the inbox. */
    suspend fun refreshFollows() {
        val latest = inbox.query<ContactListEvent>(Filter(kinds = listOf(ContactListEvent.KIND), authors = listOf(trust.owner), limit = 1)).maxByOrNull { it.createdAt }
        trust.follows = latest?.verifiedFollowKeySet() ?: emptySet()
    }

    private suspend fun syncNetwork(
        client: INostrClient,
        provider: HexKey,
        relay: NormalizedRelayUrl,
    ) {
        val h = header
        val index = trust.network
        val held = ids
        val result: TrustNetworkSyncResult? =
            when {
                h == null || index == null || held == null || h.provider != provider -> client.downloadTrustNetwork(provider, relay)
                TimeUtils.now() - h.lastFullCheck > WEEK_SECONDS -> client.reconcileTrustNetwork(h, index, held, relay) ?: client.downloadTrustNetwork(provider, relay)
                else -> client.updateTrustNetwork(h, index, held, relay)
            }
        if (result == null || !result.complete) {
            Log.w(TAG) { "Trust network from ${relay.url} is incomplete (${result?.detail}); keeping the previous set" }
            return
        }
        install(result.header, result.index, result.ids)
        if (!result.unchanged) save(result.header, result.index, result.ids)
        Log.i(TAG) { "Trust network: ${result.index.size} people, ${result.index.countAtLeast(trust.minRank)} at rank ${trust.minRank} or above (${result.detail})" }
    }

    private fun install(
        h: TrustNetworkHeader,
        index: TrustNetworkIndex,
        held: TrustNetworkIds,
    ) {
        header = h
        ids = held
        trust.network = index
    }

    /** The set a previous run saved, so a restart filters from its first event. */
    fun loadCache() {
        val dir = cacheDir ?: return
        if (provider == null) return
        val indexFile = File(dir, INDEX_FILE)
        val idsFile = File(dir, IDS_FILE)
        if (!indexFile.exists() || !idsFile.exists()) return
        val (h, index) = TrustNetworkCodec.decodeIndex(indexFile.readBytes()) ?: return
        val held = TrustNetworkCodec.decodeIds(idsFile.readBytes()) ?: return
        if (h.provider != provider) return
        install(h, index, held)
        Log.i(TAG) { "Trust network: ${index.size} people from the cache" }
    }

    private fun save(
        h: TrustNetworkHeader,
        index: TrustNetworkIndex,
        held: TrustNetworkIds,
    ) {
        val dir = cacheDir ?: return
        if (!dir.isDirectory && !dir.mkdirs()) throw IllegalStateException("could not create $dir")
        writeAtomically(File(dir, IDS_FILE), TrustNetworkCodec.encodeIds(held))
        writeAtomically(File(dir, INDEX_FILE), TrustNetworkCodec.encodeIndex(h, index))
    }

    private fun writeAtomically(
        file: File,
        bytes: ByteArray,
    ) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(file)) throw IllegalStateException("could not replace $file")
    }

    private suspend fun runCatchingLogged(
        what: String,
        block: suspend () -> Unit,
    ) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Refreshing the $what failed", e)
        }
    }

    companion object {
        private const val TAG = "PersonalTrust"
        private const val WEEK_SECONDS = 7 * 24 * 3600L
        const val INDEX_FILE = "trust.index"
        const val IDS_FILE = "trust.ids"
    }
}
