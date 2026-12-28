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

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip98HttpAuth.HTTPAuthorizationEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.coroutines.executeAsync
import java.io.IOException

/**
 * NIP-29's audio/video rooms: a group with the `livekit` tag hands its members a LiveKit token at
 * `https://RELAY/.well-known/nip29/livekit/GROUP_ID`, for a NIP-98 signed GET. The token admits
 * whoever holds it, so no message here ever repeats a response that may carry one, and no redirect
 * is followed: it would take the signed header elsewhere.
 */
class RelayGroupLivekit(
    client: OkHttpClient,
) {
    private val http =
        client
            .newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()

    /** [joinUrl] opens the room in LiveKit's public web client: opening it hands the token to that site. */
    class Access(
        val serverUrl: String,
        val token: String,
    ) {
        val joinUrl: String =
            "https://meet.livekit.io/custom"
                .toHttpUrl()
                .newBuilder()
                .addQueryParameter("liveKitUrl", serverUrl)
                .addQueryParameter("token", token)
                .build()
                .toString()

        override fun toString() = "Access($serverUrl)"
    }

    /** The relay did not hand out a token, with its reason. */
    class Refused(
        message: String,
    ) : IOException(message)

    /** Null when [relay] says it runs LiveKit rooms (a 204 at the well-known path), else why not. */
    suspend fun unsupportedReason(relay: NormalizedRelayUrl): String? =
        withContext(Dispatchers.IO) {
            val url = endpoint(relay) ?: return@withContext "${relay.url} has no web address"
            try {
                http.newCall(Request.Builder().url(url).build()).executeAsync().use { response ->
                    if (response.code == 204) null else "$url answered ${response.code}, not 204"
                }
            } catch (e: IOException) {
                "could not reach $url: ${e.message}"
            }
        }

    /** A token for [groupId], asked as [signer]. Throws [Refused], or [IOException] when unreachable. */
    suspend fun access(
        relay: NormalizedRelayUrl,
        groupId: String,
        signer: NostrSigner,
    ): Access =
        withContext(Dispatchers.IO) {
            val url = endpoint(relay)?.newBuilder()?.addPathSegment(groupId)?.build() ?: throw Refused("${relay.url} has no web address")
            // Signed over the very string that is sent, or the relay's `u` check fails.
            val auth = signer.sign(HTTPAuthorizationEvent.build(url.toString(), "GET"))
            val request =
                Request
                    .Builder()
                    .url(url)
                    .header("Authorization", auth.toAuthToken())
                    .build()
            http.newCall(request).executeAsync().use { response ->
                if (response.code != 200) {
                    val said = if (response.code >= 400) response.peekBody(MAX_REASON).string().trim() else ""
                    throw Refused("the relay answered ${response.code}" + if (said.isEmpty()) "" else ": $said")
                }
                val source = response.body.source()
                if (source.request(MAX_BODY + 1)) throw Refused("the relay's answer is too large")
                val json = runCatching { Json.parseToJsonElement(source.buffer.readUtf8()).jsonObject }.getOrNull()
                val server = json?.get("server_url")?.text()
                val token = json?.get("participant_token")?.text()
                if (server == null || token == null) throw Refused("the relay's answer has no server_url and participant_token")
                Access(server, token)
            }
        }

    private fun endpoint(relay: NormalizedRelayUrl): HttpUrl? =
        runCatching {
            // ws:// -> http://, wss:// -> https://
            ("http" + relay.url.trimEnd('/').substring(2))
                .toHttpUrl()
                .newBuilder()
                .addPathSegments(".well-known/nip29/livekit")
                .build()
        }.getOrNull()

    private fun JsonElement.text(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content?.ifBlank { null }

    private companion object {
        const val MAX_REASON = 300L
        const val MAX_BODY = 256L * 1024
    }
}
