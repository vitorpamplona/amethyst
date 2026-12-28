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

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip98HttpAuth.HTTPAuthorizationEvent
import com.vitorpamplona.quartz.nip98HttpAuth.payloadHash

/**
 * NIP-98 HTTP auth, signed one way for every caller: the account, a forced signer (a NIP-46
 * draft), amy's Buzz verbs. [HTTPAuthorizationEvent.toAuthToken] is the `Authorization` value.
 */
object Nip98Auth {
    /** The kind 27235 event authorizing [method] on [url], with [body]'s hash when there is one. */
    suspend fun sign(
        signer: NostrSigner,
        url: String,
        method: String,
        body: ByteArray? = null,
    ): HTTPAuthorizationEvent = signer.sign(HTTPAuthorizationEvent.build(url, method, body))

    /** [sign] for a body that is not in memory: [payloadSha256] is its hash. */
    suspend fun signHashed(
        signer: NostrSigner,
        url: String,
        method: String,
        payloadSha256: HexKey?,
    ): HTTPAuthorizationEvent = signer.sign(HTTPAuthorizationEvent.build(url, method) { payloadSha256?.let { payloadHash(it) } })

    /** The `Authorization` header value (`Nostr <base64>`) for [method] on [url]. */
    suspend fun header(
        signer: NostrSigner,
        url: String,
        method: String,
        body: ByteArray? = null,
    ): String = sign(signer, url, method, body).toAuthToken()

    /** [sign] bound to [signer], in the shape the NIP-96 and Buzz clients take. */
    fun signerOf(signer: NostrSigner): suspend (url: String, method: String, body: ByteArray?) -> HTTPAuthorizationEvent = { url, method, body -> sign(signer, url, method, body) }
}
