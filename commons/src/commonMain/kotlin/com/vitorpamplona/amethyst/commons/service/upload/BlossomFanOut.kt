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

import com.vitorpamplona.amethyst.commons.service.http.HttpBody
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nipB7Blossom.BlossomUploadResult
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.coroutines.cancellation.CancellationException

/** One blob to send, as [BlossomFanOut] needs it. */
class BlossomBlob(
    val hash: HexKey,
    val size: Long,
    val contentType: String,
    val body: HttpBody,
)

/** What [server] answered to one blob: its descriptor in [stored], or why it has none in [error]. */
class BlossomDelivery(
    val server: String,
    val stored: BlossomUploadResult?,
    val error: Exception?,
) {
    /** The status of a refusal, null when the server took the blob or could not be reached. */
    val status: Int? get() =
        when (error) {
            is BlossomRequestException -> error.status
            is BlossomPaymentException -> 402
            is BlossomIdenticalMediaException -> 409
            else -> null
        }
}

/**
 * Sends the same bytes to every server that was named, each directly: no server is asked to pull from
 * another, so a first server on localhost or behind a login works, and none stands in for one that
 * failed. The app's own upload, which falls back from one server to the next, is `ServerUploader`.
 */
class BlossomFanOut(
    private val clientFor: (serverBaseUrl: String) -> BlossomClient,
) {
    /**
     * Uploads [blob] to all of [servers] at once with the token [batch] of [tokens]. A server that
     * already holds the blob counts as taking it; one that answers with another hash does not.
     */
    suspend fun upload(
        blob: BlossomBlob,
        servers: List<String>,
        tokens: BlossomUploadTokens,
        batch: BlossomUploadTokens.Batch,
    ): List<BlossomDelivery> =
        toEach(servers) { server ->
            val client = clientFor(server)
            val stored =
                client.uploadOrHeld(blob.hash, blob.size, blob.contentType, server) {
                    tokens.send(batch, blob.hash, server) { auth -> client.upload(blob.body, server, auth, sha256 = blob.hash, contentDigest = true) }
                }
            if (stored.sha256?.equals(blob.hash, ignoreCase = true) == false) throw IllegalStateException("$server stored ${stored.sha256}, not the uploaded ${blob.hash}")
            stored
        }

    /** BUD-05 `PUT /media` of [blob] to all of [servers]: each may optimize it its own way. [authHeader] is a `t=media` token naming them. */
    suspend fun media(
        blob: BlossomBlob,
        servers: List<String>,
        authHeader: String,
    ): List<BlossomDelivery> = toEach(servers) { server -> clientFor(server).media(blob.body, server, authHeader) }

    private suspend fun toEach(
        servers: List<String>,
        put: suspend (server: String) -> BlossomUploadResult,
    ): List<BlossomDelivery> =
        coroutineScope {
            servers
                .map { server ->
                    async {
                        try {
                            BlossomDelivery(server, put(server), null)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.d(TAG) { "Upload to $server failed: ${e.message}" }
                            BlossomDelivery(server, null, e)
                        }
                    }
                }.awaitAll()
        }

    private companion object {
        const val TAG = "BlossomFanOut"
    }
}
