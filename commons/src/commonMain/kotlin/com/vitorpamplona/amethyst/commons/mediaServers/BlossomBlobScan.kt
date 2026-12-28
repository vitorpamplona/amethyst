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
package com.vitorpamplona.amethyst.commons.mediaServers

import androidx.compose.runtime.Immutable
import com.vitorpamplona.amethyst.commons.service.upload.BlobPresence
import com.vitorpamplona.amethyst.commons.service.upload.BlossomBlobClient
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nipB7Blossom.BlossomServerUrl
import com.vitorpamplona.quartz.nipB7Blossom.BlossomUploadResult
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.coroutines.cancellation.CancellationException

/**
 * A blob found on a source server that at least one of the user's own servers is
 * missing — i.e. something worth importing. [sourceUrl] is the absolute URL the
 * user's servers will mirror (BUD-04) from.
 */
@Immutable
data class ImportCandidate(
    val hash: HexKey,
    val sourceUrl: String,
    val sourceHost: String,
    val url: String?,
    val size: Long?,
    val type: String?,
    val missingTargets: List<String>,
)

/**
 * Which server holds which of [pubkey]'s blobs: the reads behind the "My Blossom data" and import
 * screens and `amy blossom files|sync|import`. A server that implements `GET /list/<pubkey>`
 * (BUD-02) reports all it holds; one that doesn't is asked `HEAD /<sha256>` (BUD-01) for every hash
 * the others named. [listAuth] signs a `t=list` token, and [clientFor] picks a server's client.
 */
class BlossomBlobScan(
    private val pubkey: HexKey,
    private val listAuth: suspend () -> String,
    private val clientFor: (serverBaseUrl: String) -> BlossomBlobClient,
) {
    /** One server's `/list`: its [blobs], or null and the [error] when it did not give one. */
    class Listing(
        val server: String,
        val blobs: List<BlossomUploadResult>?,
        val error: String?,
    )

    /** `/list` on each of [servers] at once, in the order given. [onListed] hears each as it lands. */
    suspend fun list(
        servers: List<String>,
        onListed: (Listing) -> Unit = {},
    ): List<Listing> =
        coroutineScope {
            servers
                .map { server ->
                    async {
                        val listing =
                            try {
                                Listing(server, clientFor(server).list(server, pubkey, listAuth()), null)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Log.w(TAG, "list failed on $server", e)
                                Listing(server, null, e.message?.ifBlank { null } ?: e::class.simpleName ?: "Exception")
                            }
                        onListed(listing)
                        listing
                    }
                }.awaitAll()
        }

    /**
     * Every blob the [servers] list, with each server's presence. [onListed] gets the rows as soon
     * as the lists are in, where a server without `/list` is still [PresenceState.PENDING].
     */
    suspend fun matrix(
        servers: List<String>,
        onListed: (List<BlobRow>) -> Unit = {},
    ): List<BlobRow> = matrix(servers, list(servers), onListed)

    /** [matrix] over [listings] already read with [list]. */
    suspend fun matrix(
        servers: List<String>,
        listings: List<Listing>,
        onListed: (List<BlobRow>) -> Unit = {},
    ): List<BlobRow> {
        val meta = HashMap<HexKey, BlossomUploadResult>()
        val held = HashMap<String, Set<HexKey>>()
        listings.forEach { listing ->
            val blobs = listing.blobs ?: return@forEach
            held[listing.server] = blobs.mapNotNull { it.sha256 }.toSet()
            blobs.forEach { blob -> blob.sha256?.let { hash -> val _ = meta.getOrPut(hash) { blob } } }
        }
        val hashes = meta.keys.toList()
        val unlisted = servers.filter { it !in held }

        fun rows(probed: Map<String, Map<HexKey, BlobPresence>>?): List<BlobRow> =
            hashes
                .map { hash ->
                    val presences =
                        servers.map { server ->
                            val listed = held[server]
                            val state =
                                when {
                                    listed != null -> if (hash in listed) PresenceState.PRESENT else PresenceState.MISSING
                                    probed == null -> PresenceState.PENDING
                                    else -> stateOf(probed[server]?.get(hash))
                                }
                            ServerPresence(server, BlossomServerUrl.domain(server), state)
                        }
                    val blob = meta.getValue(hash)
                    BlobRow(hash, blob.url, blob.size, blob.type, presences)
                }.sortedByDescending { it.presentCount }

        // The lists show right away; the servers without one follow when their probes land.
        val listed = rows(null)
        onListed(listed)
        return if (unlisted.isEmpty() || hashes.isEmpty()) listed else rows(probe(unlisted, hashes))
    }

    /**
     * The blobs [sources] hold that at least one of [targets] (the user's own servers) lacks: one
     * that can't say is not a target, as it could not be sent a copy either. The first source that lists a blob, in the order given, is the one it is copied from.
     */
    suspend fun importCandidates(
        sources: List<String>,
        targets: List<String>,
        onListed: (Listing) -> Unit = {},
    ): List<ImportCandidate> {
        class Found(
            val source: String,
            val blob: BlossomUploadResult,
        )

        val found = LinkedHashMap<HexKey, Found>()
        list(sources, onListed).forEach { listing ->
            listing.blobs.orEmpty().forEach { blob ->
                blob.sha256?.let { hash -> val _ = found.getOrPut(hash) { Found(listing.server, blob) } }
            }
        }
        if (found.isEmpty()) return emptyList()

        val hashes = found.keys.toList()
        val listed =
            list(targets).filter { it.blobs != null }.associate { listing ->
                listing.server to
                    listing.blobs
                        .orEmpty()
                        .mapNotNull { it.sha256 }
                        .toSet()
            }
        val probed = probe(targets.filter { it !in listed }, hashes)

        fun lacks(
            server: String,
            hash: HexKey,
        ) = listed[server]?.let { hash !in it } ?: (probed[server]?.get(hash) == BlobPresence.MISSING)

        return hashes
            .mapNotNull { hash ->
                val missing = targets.filter { lacks(it, hash) }
                if (missing.isEmpty()) return@mapNotNull null
                val from = found.getValue(hash)
                ImportCandidate(
                    hash = hash,
                    sourceUrl = from.blob.url?.takeIf { it.isNotBlank() } ?: BlossomServerUrl.blob(from.source, hash),
                    sourceHost = BlossomServerUrl.domain(from.source),
                    url = from.blob.url,
                    size = from.blob.size,
                    type = from.blob.type,
                    missingTargets = missing,
                )
            }.sortedByDescending { it.missingTargets.size }
    }

    private fun stateOf(presence: BlobPresence?): PresenceState =
        when (presence) {
            BlobPresence.HELD -> PresenceState.PRESENT
            BlobPresence.MISSING -> PresenceState.MISSING
            else -> PresenceState.UNKNOWN
        }

    /**
     * Which of [hashes] each of [servers] holds, by `HEAD`. Bounded per server: a big library on one
     * without `/list` would otherwise spawn hundreds of probes at once. The first goes alone, and a
     * server that did not answer one is not asked the rest, so a dead one costs a single timeout.
     */
    private suspend fun probe(
        servers: List<String>,
        hashes: List<HexKey>,
    ): Map<String, Map<HexKey, BlobPresence>> =
        coroutineScope {
            servers
                .map { server -> async { server to probe(server, hashes) } }
                .awaitAll()
                .toMap()
        }

    private suspend fun probe(
        server: String,
        hashes: List<HexKey>,
    ): Map<HexKey, BlobPresence> {
        val client = clientFor(server)
        val first = hashes.firstOrNull() ?: return emptyMap()
        val answer = client.presence(first, server)
        if (answer == BlobPresence.UNREACHABLE) return emptyMap()

        val limiter = Semaphore(MAX_HEAD_PROBES)
        var gone = false
        return coroutineScope {
            hashes
                .drop(1)
                .map { hash ->
                    async {
                        limiter.withPermit {
                            val presence = if (gone) BlobPresence.UNREACHABLE else client.presence(hash, server)
                            if (presence == BlobPresence.UNREACHABLE) gone = true
                            hash to presence
                        }
                    }
                }.awaitAll()
                .toMap() + (first to answer)
        }
    }

    private companion object {
        const val TAG = "BlossomBlobScan"

        /** Cap on concurrent HEAD probes of one server. */
        const val MAX_HEAD_PROBES = 8
    }
}
