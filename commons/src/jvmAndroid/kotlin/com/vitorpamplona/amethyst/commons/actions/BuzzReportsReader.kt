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
package com.vitorpamplona.amethyst.commons.actions

import com.vitorpamplona.amethyst.commons.model.buzz.BuzzReport
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip98HttpAuth.HTTPAuthorizationEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.coroutines.executeAsync

/**
 * Reads a `block/buzz` workspace's moderation queue: `GET /moderation/reports` on the relay's own
 * host, NIP-98 signed (owners and admins only). Buzz serves reports as queue rows, not events, so
 * this is Buzz-only HTTP beside the relay socket, like [BuzzInviteMinter]. Shared by the app and amy.
 */
object BuzzReportsReader {
    /** The queue's url for [relay]: wss://host → https://host, ws://host → http://host. */
    fun url(
        relay: NormalizedRelayUrl,
        status: String?,
        limit: Int,
    ): String {
        val scheme = if (relay.url.startsWith("wss", ignoreCase = true)) "https" else "http"
        val host = relay.url.substringAfter("://").substringBefore("/")
        val query =
            buildString {
                append("limit=").append(limit)
                if (!status.isNullOrBlank()) append("&status=").append(status)
            }
        return "$scheme://$host${BuzzReport.PATH}?$query"
    }

    suspend fun fetch(
        relay: NormalizedRelayUrl,
        status: String?,
        limit: Int,
        okHttpClient: (String) -> OkHttpClient,
        httpAuth: suspend (url: String, method: String, body: ByteArray?) -> HTTPAuthorizationEvent,
    ): List<BuzzReport> =
        withContext(Dispatchers.IO) {
            // Sign over OkHttp's canonical form of the url, so the NIP-98 `u` tag is what goes out.
            val httpUrl = url(relay, status, limit).toHttpUrl()
            val url = httpUrl.toString()
            val auth = httpAuth(url, "GET", null)
            val request =
                Request
                    .Builder()
                    .url(httpUrl)
                    .addHeader("Authorization", auth.toAuthToken())
                    .get()
                    .build()
            okHttpClient(url).newCall(request).executeAsync().use { response ->
                val body = response.body.string()
                if (!response.isSuccessful) throw IllegalStateException(errorOf(body) ?: "HTTP ${response.code}")
                BuzzReport.parseList(body)
            }
        }

    private fun errorOf(body: String): String? =
        runCatching {
            val obj = Json.parseToJsonElement(body) as? JsonObject
            (obj?.get("error") as? JsonPrimitive)?.content ?: (obj?.get("message") as? JsonPrimitive)?.content
        }.getOrNull()
}
