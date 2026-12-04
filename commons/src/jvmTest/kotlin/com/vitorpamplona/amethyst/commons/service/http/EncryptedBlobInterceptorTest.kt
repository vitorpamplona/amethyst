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

import com.vitorpamplona.amethyst.commons.service.http.TinyHttpServer.Companion.endless
import com.vitorpamplona.amethyst.commons.service.http.TinyHttpServer.Companion.head
import com.vitorpamplona.crypto.aes.AESGCM
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.OutputStream
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Anyone can register a decryption key for a URL or a blob hash (any DM or group message carries
 * one). A bogus one must not black the media out: it can't lock the real key out, a blob that
 * doesn't open fails closed instead of handing back a consumed response, a blob named by its hash
 * that hashes right is served as is, and a redirect doesn't file the key under the target URL.
 */
class EncryptedBlobInterceptorTest {
    private val servers = mutableListOf<TinyHttpServer>()

    @AfterTest
    fun tearDown() = servers.forEach { it.close() }

    private val plaintext = Random.nextBytes(4096)
    private val realKey = AESGCM()
    private val ciphertext = realKey.encrypt(plaintext)

    private fun serving(
        bytes: ByteArray,
        type: String = "application/octet-stream",
    ) = TinyHttpServer { _, out -> out.ok(bytes, type) }.also { servers.add(it) }

    private fun OutputStream.ok(
        bytes: ByteArray,
        type: String,
    ) {
        head("200 OK", "Content-Type" to type, "Content-Length" to bytes.size.toString())
        write(bytes)
    }

    private fun client(
        keys: EncryptionKeyCache,
        maxBytes: Long = EncryptedBlobInterceptor.MAX_ENCRYPTED_BYTES,
    ) = OkHttpClient
        .Builder()
        .addInterceptor(EncryptionKeyTagger(keys))
        .addNetworkInterceptor(EncryptedBlobInterceptor(keys, maxBytes))
        .build()

    private fun get(
        client: OkHttpClient,
        url: String,
    ): Pair<Int, ByteArray> = client.newCall(Request.Builder().url(url).build()).execute().use { it.code to it.body.bytes() }

    @Test
    fun aBlobThatDoesNotOpenFailsClosed() {
        val url = serving(Random.nextBytes(4096)).url("/attachment")
        val keys = EncryptionKeyCache().apply { add(url, DecryptInformation(AESGCM(), "image/png")) }

        val (code, body) = get(client(keys), url)
        assertEquals(EncryptedBlobInterceptor.FAILED_CODE, code)
        assertEquals(0, body.size)
    }

    @Test
    fun oneBadAnswerDoesNotCostTheMessagesOwnKey() {
        var served = Random.nextBytes(4096) // a captive portal or broken CDN answering 200 first
        val server = TinyHttpServer { _, out -> out.ok(served, "application/octet-stream") }.also { servers.add(it) }
        val url = server.url("/attachment")
        val keys = EncryptionKeyCache().apply { add(url, realKey, "image/png") }
        val client = client(keys)

        assertEquals(EncryptedBlobInterceptor.FAILED_CODE, get(client, url).first)

        served = ciphertext
        val (code, body) = get(client, url)
        assertEquals(200, code)
        assertContentEquals(plaintext, body)
    }

    @Test
    fun anOversizedBlobIsRefusedUnbuffered() {
        val server =
            TinyHttpServer { _, out ->
                out.head("200 OK", "Content-Type" to "application/octet-stream")
                out.endless(64L * 1024 * 1024)
            }.also { servers.add(it) }
        val url = server.url("/attachment")
        val keys = EncryptionKeyCache().apply { add(url, realKey, "image/png") }

        assertEquals(EncryptedBlobInterceptor.FAILED_CODE, get(client(keys, maxBytes = 64 * 1024), url).first)
    }

    @Test
    fun aBogusFirstKeyDoesNotLockOutTheRealOne() {
        val url = serving(ciphertext).url("/attachment")
        val keys =
            EncryptionKeyCache().apply {
                add(url, AESGCM(), "image/png")
                add(url, realKey, "image/png")
            }

        val (code, body) = get(client(keys), url)
        assertEquals(200, code)
        assertContentEquals(plaintext, body)
    }

    @Test
    fun aBogusKeyForAPublicBlobsHashDoesNotBlackItOut() {
        val public = Random.nextBytes(4096)
        val hash = sha256(public).toHexKey()
        val url = serving(public, "image/png").url("/$hash.png")
        val keys = EncryptionKeyCache().apply { add("blossom:$hash.png", AESGCM(), "image/png") }

        val (code, body) = get(client(keys), url)
        assertEquals(200, code)
        assertContentEquals(public, body)
        // The bogus key is gone: the next load doesn't even buffer the blob.
        assertNull(keys.lookup(url))
    }

    @Test
    fun aRedirectDecryptsWithoutFilingTheKeyUnderItsTarget() {
        val target = serving(ciphertext)
        val targetUrl = target.url("/elsewhere")
        val origin = TinyHttpServer { _, out -> out.head("302 Found", "Location" to targetUrl) }.also { servers.add(it) }
        val url = origin.url("/attachment")
        val keys = EncryptionKeyCache().apply { add(url, realKey, "image/png") }

        val (code, body) = get(client(keys), url)
        assertEquals(200, code)
        assertContentEquals(plaintext, body)
        assertNull(keys.lookup(targetUrl), "the key must stay with the URL the message named")
    }

    @Test
    fun aHeadProbeLeavesTheKeysAlone() {
        val url = serving(ciphertext).url("/attachment")
        val keys = EncryptionKeyCache().apply { add(url, realKey, "image/png") }

        val code =
            client(keys)
                .newCall(
                    Request
                        .Builder()
                        .url(url)
                        .head()
                        .build(),
                ).execute()
                .use { it.code }
        assertEquals(200, code)
        assertEquals(realKey, keys.get(url)?.cipher)
    }
}
