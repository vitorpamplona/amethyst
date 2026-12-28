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

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.concurrent.Volatile

/**
 * The `t=upload` tokens of a run that sends many blobs to [servers]: one signature per batch of
 * [BlossomAuth.MAX_HASHES_PER_TOKEN] blobs, each token naming its blobs and [servers] and nothing else.
 *
 * Some servers read only the first `x` of a token and refuse the rest of the batch with a 401 or 403.
 * [send] then tries a token for that one blob, once per server: when it works the server gets one per
 * blob from there on, and when it doesn't the server refuses this user, so no more are signed for it.
 */
class BlossomUploadTokens(
    private val signer: NostrSigner,
    private val servers: List<String>,
    private val alt: String,
) {
    /** A signed token and how many blobs it covers. */
    class Batch internal constructor(
        internal val authHeader: String,
        internal val size: Int,
    )

    private enum class Verdict { UNKNOWN, ONE_BLOB, BATCH_ONLY }

    /** What is known of one server. [probe] is held while it is being found out, so blobs refused meanwhile wait for the answer. */
    private class Server {
        val probe = Mutex()

        @Volatile var verdict = Verdict.UNKNOWN
    }

    private val known = mutableMapOf<String, Server>()
    private val lock = Mutex()

    /** Signs for [hashes]: call it right before sending them, since a token lasts an hour. */
    suspend fun batch(hashes: List<HexKey>): Batch = Batch(BlossomAuth.createBatchUploadAuth(hashes.distinct(), alt, signer, servers), hashes.distinct().size)

    /** [put] with the token [server] takes for the blob [hash] of [batch]. */
    suspend fun <T> send(
        batch: Batch,
        hash: HexKey,
        server: String,
        put: suspend (authHeader: String) -> T,
    ): T {
        val state = lock.withLock { known.getOrPut(server, ::Server) }
        if (state.verdict != Verdict.ONE_BLOB) {
            try {
                return put(batch.authHeader)
            } catch (e: BlossomRequestException) {
                if (!e.refusesTheToken() || batch.size == 1) throw e
                Log.d(TAG) { "$server refused a token for ${batch.size} blobs (${e.message})" }
                state.probe.withLock {
                    when (state.verdict) {
                        Verdict.BATCH_ONLY -> throw e
                        Verdict.UNKNOWN -> return probe(state, hash, server, put)
                        Verdict.ONE_BLOB -> Unit
                    }
                }
            }
        }
        return put(oneBlob(hash, server))
    }

    /** Sends the blob with a token of its own. Only an answer about the token settles what the server takes. */
    private suspend fun <T> probe(
        state: Server,
        hash: HexKey,
        server: String,
        put: suspend (authHeader: String) -> T,
    ): T =
        try {
            put(oneBlob(hash, server)).also { state.verdict = Verdict.ONE_BLOB }
        } catch (e: BlossomRequestException) {
            if (e.refusesTheToken()) state.verdict = Verdict.BATCH_ONLY
            throw e
        }

    private fun BlossomRequestException.refusesTheToken() = status == 401 || status == 403

    private suspend fun oneBlob(
        hash: HexKey,
        server: String,
    ) = BlossomAuth.createBatchUploadAuth(listOf(hash), alt, signer, listOf(server))

    private companion object {
        const val TAG = "BlossomUploadTokens"
    }
}
