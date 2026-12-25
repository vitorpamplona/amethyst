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
package com.vitorpamplona.amethyst.commons.relays.nip11RelayInfo

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.toHttp
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.utils.Log
import kotlin.coroutines.cancellation.CancellationException

/**
 * The one GET a NIP-11 fetch needs, over the platform's HTTP stack (OkHttp on Android and the
 * desktop, Ktor on iOS). It sends [accept] as the `Accept` header, reads the whole body, and picks
 * the relay's own route (direct or Tor) from [relay].
 *
 * It throws [Nip11InvalidUrlException] when the stack refuses to build a request for [url], and any
 * other exception when the server can't be reached.
 */
fun interface Nip11HttpTransport {
    suspend fun get(
        relay: NormalizedRelayUrl,
        url: String,
        accept: String,
    ): Nip11HttpResponse
}

/** One NIP-11 answer: the HTTP status and the body as text. */
class Nip11HttpResponse(
    val status: Int,
    val body: String,
)

/** The HTTP stack could not build a request for the relay's URL. */
class Nip11InvalidUrlException(
    message: String?,
    cause: Throwable? = null,
) : IllegalArgumentException(message, cause)

/**
 * The [Nip11Fetcher] every front end uses: the relay's `http(s)` URL with the NIP-11 `Accept`
 * header, then the answer sorted into a document or a [Nip11ErrorCode]. Only the [transport] is
 * platform code, so a relay's document, and every error the relay screens show, come out the same
 * on each platform.
 */
class HttpNip11Fetcher(
    private val transport: Nip11HttpTransport,
) : Nip11Fetcher {
    override suspend fun loadRelayInfo(
        relay: NormalizedRelayUrl,
        onInfo: (Nip11RelayInformation) -> Unit,
        onError: (NormalizedRelayUrl, Nip11ErrorCode, String?) -> Unit,
    ) {
        val response =
            try {
                transport.get(relay, relay.toHttp(), ACCEPT)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Nip11InvalidUrlException) {
                Log.e(TAG, "Invalid URL ${relay.url}", e)
                onError(relay, Nip11ErrorCode.FAIL_TO_ASSEMBLE_URL, e.message)
                return
            } catch (e: Exception) {
                Log.e(TAG, "Failed to fetch NIP-11 from ${relay.url}", e)
                onError(relay, Nip11ErrorCode.FAIL_TO_REACH_SERVER, e.message ?: e::class.simpleName)
                return
            }

        if (response.status !in 200..299) {
            onError(relay, Nip11ErrorCode.FAIL_WITH_HTTP_STATUS, response.status.toString())
            return
        }

        val body = response.body
        if (!body.startsWith("{")) {
            onError(relay, Nip11ErrorCode.FAIL_TO_PARSE_RESULT, body)
            return
        }

        // onInfo runs inside the try, as it always has: a document the caller can't take counts as
        // one that did not parse.
        try {
            onInfo(Nip11RelayInformation.fromJson(body))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Resulting Message from Relay ${relay.url} in not parseable: $body", e)
            onError(relay, Nip11ErrorCode.FAIL_TO_PARSE_RESULT, e.message)
        }
    }

    companion object {
        /** The media type NIP-11 asks clients to request. */
        const val ACCEPT = "application/nostr+json"

        private const val TAG = "RelayInfoFail"
    }
}
