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
package com.vitorpamplona.amethyst.commons.service.lnurl

import com.vitorpamplona.quartz.nip57Zaps.validate.LnurlEndpointCache
import com.vitorpamplona.quartz.nip57Zaps.validate.LnurlEndpointInfo
import com.vitorpamplona.quartz.nip57Zaps.validate.LnurlEndpointResolver
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.seconds

/** A resolver that can also ask the provider again, whatever is cached: it may have changed its key. */
interface RefreshableLnurlEndpointResolver : LnurlEndpointResolver {
    /** The provider's answer now, which replaces the cached one; null, leaving the cache, if it can't be had. */
    suspend fun refresh(lnurlpUrl: String): LnurlEndpointInfo?
}

/**
 * The [LnurlEndpointResolver] every front end uses. `LocalCache.consume(ZapReceiptEvent)` calls it
 * to look up the recipient's LNURL provider's `nostrPubkey` when it validates an incoming zap
 * receipt (NIP-57 Appendix F).
 *
 * Reads from [LnurlEndpointCache] first. On a miss, it fetches the `/.well-known/lnurlp/<user>`
 * endpoint over [transport], parses `nostrPubkey` and `allowsNostr`, caches the result and returns
 * it. It returns null on an HTTP or parse failure; callers treat that as "validation unavailable",
 * not "invalid".
 *
 * Caching and fetch deduplication both belong to [LnurlEndpointCache]; this class is only the
 * HTTP half. The platform supplies only the [transport] (OkHttp on Android and the desktop, Ktor on
 * iOS), each on the money role so the Tor choice applies, so every platform validates a receipt the
 * same way.
 */
class HttpLnurlEndpointResolver(
    private val transport: LnurlHttpTransport,
) : RefreshableLnurlEndpointResolver {
    override suspend fun resolve(lnurlpUrl: String): LnurlEndpointInfo? = LnurlEndpointCache.getOrFetch(lnurlpUrl, ::fetch)

    override suspend fun refresh(lnurlpUrl: String): LnurlEndpointInfo? = fetch(lnurlpUrl)?.also { LnurlEndpointCache.put(lnurlpUrl, it) }

    private suspend fun fetch(url: String): LnurlEndpointInfo? =
        try {
            // Everyone asking for this URL waits on this one request, so it must end: the HTTP client
            // limits each connect and read, not the time in its queue nor the request as a whole.
            val response = withTimeoutOrNull(FETCH_TIMEOUT) { transport.get(url) }
            if (response == null) Log.w(TAG) { "The LNURL endpoint $url did not answer in $FETCH_TIMEOUT" }
            if (response != null && response.status in 200..299) parse(response.body) else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not fetch the LNURL endpoint $url", e)
            null
        }

    companion object {
        private const val TAG = "HttpLnurlEndpointResolver"

        /** Room for a slow mobile connection over Tor. */
        val FETCH_TIMEOUT = 60.seconds

        /**
         * The endpoint's `nostrPubkey` and `allowsNostr`, or null when [body] is not a JSON object or
         * is an LNURL error (`"status": "ERROR"`, which providers also send with a 200).
         */
        fun parse(body: String): LnurlEndpointInfo? {
            val root =
                try {
                    Json.parseToJsonElement(body) as? JsonObject
                } catch (e: IllegalArgumentException) {
                    null
                } ?: return null
            if (root["status"]?.asText().equals("ERROR", ignoreCase = true)) return null
            return LnurlEndpointInfo(
                nostrPubkey = root["nostrPubkey"]?.asText()?.ifBlank { null },
                allowsNostr = root["allowsNostr"]?.asBoolean() ?: false,
            )
        }
    }
}
