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
package com.vitorpamplona.amethyst.commons.keystorage

/**
 * A browser has no OS keychain, and a private key is never written to web storage in plaintext, so
 * none is ever kept: saving throws, and every lookup truthfully finds nothing. Web logins sign
 * through NIP-07 or NIP-46, or enter their key again (plans/2026-10-09-web-app.md, W3).
 *
 * It throws [KeyNotKeptException], not a failure to report: the login works for this visit and its
 * account is saved as one that asks for its key at the next.
 */
actual class SecureKeyStorage private actual constructor() {
    actual companion object {
        actual fun create(context: Any?): SecureKeyStorage = SecureKeyStorage()
    }

    actual suspend fun savePrivateKey(
        npub: String,
        privKeyHex: String,
    ): Unit = throw KeyNotKeptException("Private keys are not kept in a browser")

    actual suspend fun getPrivateKey(npub: String): String? = null

    actual suspend fun getPrivateKeyOrThrow(npub: String): String? = null

    actual suspend fun deletePrivateKey(npub: String): Boolean = false

    actual suspend fun hasPrivateKey(npub: String): Boolean = false
}
