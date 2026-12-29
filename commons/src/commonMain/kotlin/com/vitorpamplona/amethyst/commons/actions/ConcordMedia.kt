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

import com.vitorpamplona.crypto.aes.AESGCM
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.concord.cord02Community.ImagePointer
import com.vitorpamplona.quartz.concord.cord03Channels.ChannelChat
import com.vitorpamplona.quartz.concord.cord03Channels.ConcordImageAttachment
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip92IMeta.IMetaTag

/**
 * A Concord Channel's encrypted attachments (CORD-03 §3): the file is sealed with a fresh
 * AES-256-GCM key and 16-byte nonce, only the ciphertext goes to a Blossom server, and the key,
 * nonce and the plaintext's SHA-256 (`ox`) ride in the rumor's `imeta`, so only the Channel's readers
 * can open it. The shape Armada writes and reads (`encryptedMedia.ts`).
 */
object ConcordMedia {
    /** One sealed file: the [ciphertext] to upload, the [cipher] that sealed it, and both hashes. */
    class Sealed(
        val ciphertext: ByteArray,
        val cipher: AESGCM,
        val plaintextSha256: String,
        val ciphertextSha256: String,
        val size: Int,
    ) {
        /** The `imeta` of this file once uploaded to [url]. */
        fun imeta(
            url: String,
            mimeType: String?,
            dim: String? = null,
            blurhash: String? = null,
        ): IMetaTag = ChannelChat.encryptedImageImeta(url, mimeType, dim, blurhash, cipher, plaintextSha256)

        /** The pointer a community's `icon` or `banner` names this file with once uploaded to [url] (CORD-02 §6). */
        fun imagePointer(url: String): ImagePointer = ImagePointer(url = url, key = cipher.keyBytes.toHexKey(), nonce = cipher.nonce.toHexKey(), hash = plaintextSha256)
    }

    /** Seals [plaintext] under a fresh key and nonce. */
    fun seal(plaintext: ByteArray): Sealed {
        val cipher = AESGCM()
        val ciphertext = cipher.encrypt(plaintext)
        return Sealed(ciphertext, cipher, sha256(plaintext).toHexKey(), sha256(ciphertext).toHexKey(), plaintext.size)
    }

    /**
     * Opens [ciphertext] fetched for [attachment]: decrypted under its key and nonce, and refused
     * (null) when the tag doesn't verify, the algorithm isn't AES-GCM, or the plaintext doesn't hash
     * to the `ox` it names.
     */
    fun open(
        attachment: ConcordImageAttachment,
        ciphertext: ByteArray,
    ): ByteArray? {
        if (!attachment.algo.equals("aes-gcm", ignoreCase = true)) return null
        val plain = runCatching { AESGCM(attachment.key, attachment.nonce).decryptOrNull(ciphertext) }.getOrNull() ?: return null
        val expected = attachment.originalHash ?: return plain
        return plain.takeIf { sha256(it).toHexKey().equals(expected, ignoreCase = true) }
    }
}
