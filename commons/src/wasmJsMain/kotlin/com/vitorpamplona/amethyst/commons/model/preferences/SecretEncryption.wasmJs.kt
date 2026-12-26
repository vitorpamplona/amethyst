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
package com.vitorpamplona.amethyst.commons.model.preferences

import com.vitorpamplona.crypto.aes.AESGCM
import com.vitorpamplona.crypto.random.RandomInstance

/**
 * The browser's [SecretEncryption]: the same AES-256-GCM, in the same layout (12-byte nonce, then
 * ciphertext and tag), as every platform, with the key that [WebSecretKey.open] unlocked. Before that,
 * both calls throw an [IllegalStateException].
 */
actual class SecretEncryption actual constructor() {
    actual fun encrypt(bytes: ByteArray): ByteArray {
        // A fresh nonce per message: AESGCM refuses a second encrypt with the same one.
        val nonce = RandomInstance.bytes(NONCE_SIZE)
        return nonce + AESGCM(WebSecretKey.requireOpen(), nonce).encrypt(bytes)
    }

    actual fun decrypt(bytes: ByteArray): ByteArray? {
        require(bytes.size > NONCE_SIZE) { "Ciphertext of ${bytes.size} bytes is too short" }
        val nonce = bytes.copyOfRange(0, NONCE_SIZE)
        val data = bytes.copyOfRange(NONCE_SIZE, bytes.size)
        return AESGCM(WebSecretKey.requireOpen(), nonce).decryptOrNull(data)
            ?: throw IllegalStateException("decrypt() failed: the data was not encrypted with this browser's key")
    }

    private companion object {
        const val NONCE_SIZE = 12
    }
}
