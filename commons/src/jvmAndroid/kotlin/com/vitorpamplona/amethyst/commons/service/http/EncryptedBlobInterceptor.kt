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

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

class EncryptedBlobInterceptor(
    val cache: EncryptionKeyCache,
) : Interceptor {
    companion object {
        /**
         * Set on a response this interceptor decrypted. A blob whose key doesn't open it comes
         * through unchanged, so whoever writes the body to a file checks this first.
         */
        const val DECRYPTED_HEADER = "X-Amethyst-Decrypted"

        fun wasDecrypted(response: Response): Boolean = response.header(DECRYPTED_HEADER) != null

        /** Set on a decrypted response whose event declared a type: the plaintext's type. */
        const val DECLARED_TYPE_HEADER = "X-Amethyst-Declared-Type"

        /**
         * The type the event declared for the plaintext, or null. Unlike the Content-Type, never
         * the server's, which labels the ciphertext it stored.
         */
        fun declaredType(response: Response): String? = if (wasDecrypted(response)) response.header(DECLARED_TYPE_HEADER) else null
    }

    /**
     * The body decrypted or, when [info] doesn't open it, the ciphertext as it came, unmarked
     * ([DECRYPTED_HEADER]). Either way a fresh body: the original is read and closed here.
     */
    private fun Response.decryptWithErrorCorrection(info: DecryptInformation): Response {
        // The whole blob has to be in memory to decrypt it (the AEAD tag covers
        // all of it), but read the body once and close it: peekBody(MAX) used to
        // buffer a second full copy and left the original stream — and its
        // connection-pool slot, since this is a network interceptor — open.
        val body = this.body
        val contentType = body.contentType()
        val bytes = body.use { it.bytes() }

        val decrypted = info.decryptBlob(bytes) ?: return newBuilder().body(bytes.toResponseBody(contentType)).build()

        return newBuilder()
            .apply {
                body(
                    decrypted.toResponseBody(
                        info.mimeType?.toMediaTypeOrNull() ?: contentType,
                    ),
                )
                // removes hints that would make the app requrest partial byte arrays
                // in videos, which are impossible to decrypt.
                removeHeader("accept-ranges")
                // Fixes the size of the body array
                header("content-length", decrypted.size.toString())
                // Trusts the mimetype from the event is better than the mimetype from the server
                info.mimeType?.let {
                    header("content-type", it)
                    header(DECLARED_TYPE_HEADER, it)
                }
                // Tells a save that these are the plain bytes, not the ciphertext the
                // interceptor hands on when the key doesn't open the blob.
                header(DECRYPTED_HEADER, "1")
            }.build()
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val encryptionKeys = cache.get(request.url.toString())

        // We cannot use Range requests (partial byte arrays)
        // in encrypted payloads because we won't be able to
        // decrypt partial byte arrays.
        val newRequest =
            if (encryptionKeys != null) {
                request
                    .newBuilder()
                    .removeHeader("Range")
                    .build()
            } else {
                request
            }

        val response = chain.proceed(newRequest)

        if (encryptionKeys == null) {
            return response
        }

        if (response.isSuccessful) {
            return response.decryptWithErrorCorrection(encryptionKeys)
        } else {
            // Log redirections to be able to use the cipher.
            response.header("Location")?.let {
                cache.add(it, encryptionKeys)
            }
        }
        return response
    }
}
