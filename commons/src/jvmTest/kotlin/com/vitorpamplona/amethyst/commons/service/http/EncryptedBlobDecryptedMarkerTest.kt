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

import com.sun.net.httpserver.HttpServer
import com.vitorpamplona.crypto.aes.AESGCM
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.InetSocketAddress
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Saving an encrypted DM attachment writes what the client hands it to a file outside of Nostr.
 * [EncryptedBlobInterceptor] passes the ciphertext through when the key doesn't open it, so a save
 * tells the two apart by [EncryptedBlobInterceptor.DECRYPTED_HEADER], and names the file after the
 * type the bytes decrypted to rather than the server's `application/octet-stream`.
 */
class EncryptedBlobDecryptedMarkerTest {
    // A JPEG's first bytes are enough for the type to be found from them.
    private val plaintext = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(200) { it.toByte() }
    private val cipher = AESGCM()
    private val ciphertext = cipher.encrypt(plaintext)
    private lateinit var server: HttpServer

    // What the server calls the ciphertext it stores.
    private var serverType = "application/octet-stream"

    @BeforeTest
    fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            exchange.responseHeaders.add("Content-Type", serverType)
            exchange.sendResponseHeaders(200, ciphertext.size.toLong())
            exchange.responseBody.use { it.write(ciphertext) }
        }
        server.start()
    }

    @AfterTest
    fun stop() = server.stop(0)

    private val url get() = "http://127.0.0.1:${server.address.port}/b1674191a88ec5cdd733e4240a81803105dc412d6c6708d53ab94fc248f4f553.bin"

    private fun client(keys: EncryptionKeyCache) = OkHttpClient.Builder().addNetworkInterceptor(EncryptedBlobInterceptor(keys)).build()

    @Test
    fun aDecryptedBodyIsMarkedAndTypedFromItsBytes() {
        // The event declared no type: only the plaintext knows it is a JPEG.
        val keys = EncryptionKeyCache().apply { add(url, cipher, expectedMimeType = null) }
        client(keys).newCall(Request.Builder().url(url).build()).execute().use { response ->
            assertTrue(EncryptedBlobInterceptor.wasDecrypted(response))
            val body = response.body.bytes()
            assertContentEquals(plaintext, body)
            assertNull(EncryptedBlobInterceptor.declaredType(response))
            val type = MediaFileTypes.resolve(EncryptedBlobInterceptor.declaredType(response), body)
            assertEquals("image/jpeg", type)
            assertEquals("b1674191a88ec5cdd733e4240a81803105dc412d6c6708d53ab94fc248f4f553.jpg", MediaFileTypes.fileNameFor(url, type))
        }
    }

    @Test
    fun theEventsTypeNamesTheFile() {
        val keys = EncryptionKeyCache().apply { add(url, cipher, expectedMimeType = "image/heic") }
        client(keys).newCall(Request.Builder().url(url).build()).execute().use { response ->
            assertTrue(EncryptedBlobInterceptor.wasDecrypted(response))
            assertEquals("image/heic", EncryptedBlobInterceptor.declaredType(response))
            assertEquals("image/heic", MediaFileTypes.resolve(EncryptedBlobInterceptor.declaredType(response), response.body.bytes()))
        }
    }

    @Test
    fun theServersLabelForTheCiphertextIsNotTheDeclaredType() {
        // The event declared no type and the server calls the ciphertext text: the bytes decide.
        serverType = "text/plain"
        val keys = EncryptionKeyCache().apply { add(url, cipher, expectedMimeType = null) }
        client(keys).newCall(Request.Builder().url(url).build()).execute().use { response ->
            assertTrue(EncryptedBlobInterceptor.wasDecrypted(response))
            assertNull(EncryptedBlobInterceptor.declaredType(response))
            assertEquals("image/jpeg", MediaFileTypes.resolve(EncryptedBlobInterceptor.declaredType(response), response.body.bytes()))
        }
    }

    @Test
    fun aKeyThatDoesNotOpenTheBlobLeavesItUnmarked() {
        val keys = EncryptionKeyCache().apply { add(url, AESGCM(), expectedMimeType = "image/jpeg") }
        client(keys).newCall(Request.Builder().url(url).build()).execute().use { response ->
            assertFalse(EncryptedBlobInterceptor.wasDecrypted(response))
            assertNull(EncryptedBlobInterceptor.declaredType(response))
            assertContentEquals(ciphertext, response.body.bytes())
        }
    }

    @Test
    fun anUnencryptedDownloadIsUnmarked() {
        client(EncryptionKeyCache()).newCall(Request.Builder().url(url).build()).execute().use { response ->
            assertFalse(EncryptedBlobInterceptor.wasDecrypted(response))
            assertNull(response.header(EncryptedBlobInterceptor.DECRYPTED_HEADER))
        }
    }
}
