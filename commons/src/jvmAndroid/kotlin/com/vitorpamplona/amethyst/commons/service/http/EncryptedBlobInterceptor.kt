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

import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.utils.Log
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * Decrypts encrypted media (NIP-17 file messages, group media) on its way in. A network
 * interceptor, paired with [EncryptionKeyTagger] on the application side, which looks the keys up
 * once for the URL the app asked for and carries them on the call: a redirect to another host is
 * decrypted with the original URL's keys without filing them under that host's URL for everyone.
 *
 * The whole blob must be in memory to decrypt it (the AEAD tag covers all of it), so at most
 * [maxBytes] of it is read. A key found only through the blob hash in the URL's path must open
 * bytes that hash to that name. A blob that doesn't open fails closed with a [FAILED_CODE] response,
 * never the ciphertext, with two exceptions where nothing was substituted: a blob named by its
 * hash whose bytes hash to that name (so the failing keys were bogus, and are dropped), and one
 * over the cap whose keys all came from that hash (most likely a public file someone filed a key
 * under). Both pass through as served.
 */
class EncryptedBlobInterceptor(
    val cache: EncryptionKeyCache,
    private val maxBytes: Long = MAX_ENCRYPTED_BYTES,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        // Only a GET carries the blob; a HEAD (size and presence probes) has nothing to decrypt.
        if (request.method != "GET") return chain.proceed(request)
        val keys = request.tag(KeyLookup::class.java) ?: cache.lookup(request.url.toString()) ?: return chain.proceed(request)

        // We cannot use Range requests (partial byte arrays) in encrypted payloads because we
        // won't be able to decrypt partial byte arrays.
        val response = chain.proceed(request.newBuilder().removeHeader("Range").build())

        // Redirects are followed by OkHttp with the tag still on the request.
        if (!response.isSuccessful) return response

        return decrypt(response, keys)
    }

    private fun decrypt(
        response: Response,
        keys: KeyLookup,
    ): Response {
        val body = response.body
        val source = body.source()
        if (body.contentLength() > maxBytes || source.request(maxBytes + 1)) {
            if (keys.own.isEmpty()) return response
            response.close()
            return failed(response, "Encrypted blob over $maxBytes bytes")
        }
        val bytes = body.use { source.buffer.readByteArray() }
        val authentic by lazy { keys.hash != null && sha256(bytes).toHexKey() == keys.hash }

        for (info in keys.all) {
            val decrypted = info.decryptBlob(bytes) ?: continue
            // A key filed under a hash speaks for that hash only: anyone can file one under a
            // popular blob's hash and serve their own ciphertext for it from their own server.
            if (keys.own.none { it === info } && !authentic) continue
            cache.confirm(keys.url, info)
            return response
                .newBuilder()
                .apply {
                    body(decrypted.toResponseBody(info.mimeType?.toMediaTypeOrNull() ?: body.contentType()))
                    // removes hints that would make the app requrest partial byte arrays
                    // in videos, which are impossible to decrypt.
                    removeHeader("accept-ranges")
                    // Fixes the size of the body array
                    header("content-length", decrypted.size.toString())
                    // Trusts the mimetype from the event is better than the mimetype from the server
                    info.mimeType?.let { header("content-type", it) }
                }.build()
        }

        if (authentic) {
            // The bytes are the blob the URL names, and no key opens them: the keys are bogus.
            keys.all.forEach { cache.reject(keys.url, it) }
            Log.w("EncryptedBlobInterceptor") { "No key opens ${keys.url}; serving it as is" }
            return response.newBuilder().body(bytes.toResponseBody(body.contentType())).build()
        }
        // Without a hash to check the bytes against, a bogus key and a bogus answer (a captive
        // portal, a CDN error page, a truncated body) look the same: keep the keys, so the next
        // load can still open the real blob. A bogus key can't lock the real one out, as every
        // candidate is tried.
        return failed(response, "Could not decrypt the blob")
    }

    private fun failed(
        response: Response,
        message: String,
    ): Response =
        response
            .newBuilder()
            .code(FAILED_CODE)
            .message(message)
            .removeHeader("content-length")
            .removeHeader("content-type")
            .body(ByteArray(0).toResponseBody(null))
            .build()

    companion object {
        /** An encrypted photo or short video; held in memory twice (cipher and plain text). */
        const val MAX_ENCRYPTED_BYTES = 100L * 1024 * 1024

        /** The status of a blob that didn't decrypt: the server's answer was not the media. */
        const val FAILED_CODE = 502
    }
}

/**
 * The application-side half of [EncryptedBlobInterceptor]: looks the keys up for the URL the app
 * asked for and puts them on the call, so they follow OkHttp's redirects (and a rewrite to the
 * local Blossom cache) without being registered under the redirect's URL.
 */
class EncryptionKeyTagger(
    private val cache: EncryptionKeyCache,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.tag(KeyLookup::class.java) != null) return chain.proceed(request)
        val keys = cache.lookup(request.url.toString()) ?: return chain.proceed(request)
        return chain.proceed(request.newBuilder().tag(KeyLookup::class.java, keys).build())
    }
}
