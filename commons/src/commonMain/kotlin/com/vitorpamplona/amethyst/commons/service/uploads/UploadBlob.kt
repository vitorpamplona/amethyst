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
package com.vitorpamplona.amethyst.commons.service.uploads

import com.vitorpamplona.amethyst.commons.service.http.HttpBody
import com.vitorpamplona.crypto.SymmetricCipher
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip98HttpAuth.HTTPAuthorizationEvent

/**
 * One file ready for a server, after the platform compressed, stripped and (for a DM or a group)
 * encrypted it: [body] streams the bytes sent, [hash] is their sha256 and [local] what the
 * platform read of the picture (dimensions, preview hashes). For an encrypted blob, [plainMimeType]
 * and [plainHash] describe the plaintext.
 *
 * A blob built from `hashOf` hashes its bytes only when something reads [hash] (a Blossom token),
 * so a NIP-96 upload, which hashes what the server serves instead, never reads a big file twice.
 */
class UploadBlob(
    val body: HttpBody,
    hashOf: () -> HexKey,
    val fileName: String? = null,
    val local: PreviewHashes? = null,
    val plainMimeType: String? = null,
    val plainHash: HexKey? = null,
) {
    constructor(
        body: HttpBody,
        hash: HexKey,
        fileName: String? = null,
        local: PreviewHashes? = null,
        plainMimeType: String? = null,
        plainHash: HexKey? = null,
    ) : this(body, { hash }, fileName, local, plainMimeType, plainHash)

    val hash: HexKey by lazy(hashOf)

    val size: Long get() = body.length

    /** The type declared to the server: `application/octet-stream` for an encrypted blob. */
    val contentType: String? get() = body.contentType

    val encrypted: Boolean get() = plainHash != null

    companion object {
        const val OCTET_STREAM = "application/octet-stream"

        /** [bytes] as they are. */
        fun of(
            bytes: ByteArray,
            contentType: String?,
            local: PreviewHashes? = null,
            fileName: String? = null,
        ) = UploadBlob(HttpBody.of(bytes, contentType), sha256(bytes).toHexKey(), fileName, local)

        /**
         * [plain] encrypted with [cipher], sent as an opaque octet stream so the server can't tell
         * what it holds. The same ciphertext goes to every server tried, so the key and the hash stay
         * valid wherever it lands. [local] describes the plaintext.
         */
        fun encrypted(
            plain: ByteArray,
            plainMimeType: String?,
            cipher: SymmetricCipher,
            local: PreviewHashes? = null,
        ): UploadBlob {
            val encrypted = cipher.encrypt(plain)
            return UploadBlob(HttpBody.of(encrypted, OCTET_STREAM), sha256(encrypted).toHexKey(), null, local, plainMimeType, sha256(plain).toHexKey())
        }
    }
}

/**
 * A NIP-96 client for [ServerUploader]: commonsUI's `Nip96Client` on the same [HttpPort], whose
 * failures read in the user's language. Null where a front end has no NIP-96 (amy).
 */
interface Nip96Port {
    suspend fun upload(
        blob: UploadBlob,
        alt: String?,
        sensitiveContent: String?,
        serverBaseUrl: String,
        httpAuth: suspend (url: String, method: String, body: ByteArray?) -> HTTPAuthorizationEvent?,
        onUploadProgress: (bytesWritten: Long, totalBytes: Long) -> Unit,
        onProcessing: (percentage: Float) -> Unit,
    ): MediaUploadResult
}
