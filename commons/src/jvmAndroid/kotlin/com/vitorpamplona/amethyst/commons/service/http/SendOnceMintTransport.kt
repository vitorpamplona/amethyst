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
package com.vitorpamplona.amethyst.commons.service.http

import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpResponse
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpTransport
import com.vitorpamplona.quartz.nip60Cashu.mintApi.OkHttpMintTransport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.coroutines.executeAsync
import okio.BufferedSink
import java.io.IOException

/**
 * [OkHttpMintTransport] that sends a request that changes something at the mint once.
 *
 * OkHttp sends a POST again when its connection drops. A mint that had carried out the first then
 * answers "already spent", so a lost answer reads as a refusal: the wallet forgets a swap whose proofs
 * only the mint has, and takes a melt that paid the invoice for one that did not, and pays again.
 * Sent once, the failure is what it is: no answer. Other addresses are still tried until the
 * request starts to leave; when it never did, [MintNotReachedException] says so.
 */
class SendOnceMintTransport(
    private val okHttpClient: (String) -> OkHttpClient,
) : MintHttpTransport {
    private val resending = OkHttpMintTransport(okHttpClient)

    override suspend fun get(url: String): MintHttpResponse = resending.get(url)

    override suspend fun postJson(
        url: String,
        json: String,
    ): MintHttpResponse {
        if (READS.any { url.endsWith(it) }) return resending.postJson(url, json)
        val body = SentOnce(json.encodeToByteArray())
        val request =
            Request
                .Builder()
                .url(url)
                .post(body)
                .build()
        return withContext(Dispatchers.IO) {
            try {
                okHttpClient(url).newCall(request).executeAsync().use { MintHttpResponse(it.code, it.body.string()) }
            } catch (e: IOException) {
                throw if (body.started) e else MintNotReachedException(e)
            }
        }
    }

    private class SentOnce(
        private val json: ByteArray,
    ) : RequestBody() {
        @Volatile var started = false

        override fun contentType(): MediaType = JSON

        override fun contentLength() = json.size.toLong()

        override fun isOneShot() = true

        override fun writeTo(sink: BufferedSink) {
            started = true
            sink.write(json)
        }
    }

    private companion object {
        val JSON = "application/json; charset=utf-8".toMediaType()

        /** The POSTs that only ask: sending them again is harmless. */
        val READS = listOf("/v1/checkstate", "/v1/restore")
    }
}
