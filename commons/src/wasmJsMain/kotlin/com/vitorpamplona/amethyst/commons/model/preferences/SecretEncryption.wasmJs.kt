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

/**
 * Unsupported in a browser, so both calls throw. This API is synchronous and WebCrypto, the one
 * place a page can keep a key that scripts can't read out, is not; the key would have to sit in
 * web storage in plaintext, beside the data it protects.
 */
actual class SecretEncryption actual constructor() {
    actual fun encrypt(bytes: ByteArray): ByteArray = throw IllegalStateException(UNSUPPORTED)

    actual fun decrypt(bytes: ByteArray): ByteArray? = throw IllegalStateException(UNSUPPORTED)

    private companion object {
        const val UNSUPPORTED = "This browser has nowhere safe to keep an encryption key"
    }
}
