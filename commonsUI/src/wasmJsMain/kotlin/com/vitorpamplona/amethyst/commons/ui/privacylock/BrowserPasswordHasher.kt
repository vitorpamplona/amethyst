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
@file:OptIn(ExperimentalWasmJsInterop::class)

package com.vitorpamplona.amethyst.commons.ui.privacylock

import com.vitorpamplona.amethyst.commons.ui.platform.JsBytes
import com.vitorpamplona.amethyst.commons.ui.platform.toByteArray
import com.vitorpamplona.amethyst.commons.ui.platform.toJsBytes
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.io.encoding.Base64
import kotlin.js.ExperimentalWasmJsInterop

/**
 * The app password's hash, in the format of the desktop's `PasswordHasher` (`v1$<salt>$<hash>`,
 * PBKDF2-HMAC-SHA256 at 600,000 iterations), computed by the browser's Web Crypto. That one only
 * exists on a page served over HTTPS or from localhost: elsewhere nothing hashes and nothing verifies.
 */
internal object BrowserPasswordHasher {
    private const val VERSION = "v1"
    private const val ITERATIONS = 600_000
    private const val KEY_LENGTH_BITS = 256
    private const val SALT_LENGTH_BYTES = 16
    private const val SEPARATOR = '$'

    /** Null when the browser can't hash. */
    suspend fun hash(password: CharArray): String? {
        val salt = randomJsBytes(SALT_LENGTH_BYTES).toByteArray()
        val hash = pbkdf2(password, salt) ?: return null
        return "$VERSION$SEPARATOR${Base64.encode(salt)}$SEPARATOR${Base64.encode(hash)}"
    }

    /** Null when the browser can't hash, so that isn't counted as a wrong password. */
    suspend fun verify(
        password: CharArray,
        stored: String,
    ): Boolean? {
        val parts = stored.split(SEPARATOR)
        if (parts.size != 3 || parts[0] != VERSION) return false
        val salt = decode(parts[1]) ?: return false
        val expected = decode(parts[2]) ?: return false
        val computed = pbkdf2(password, salt) ?: return null
        return constantTimeEquals(computed, expected)
    }

    private fun decode(base64: String): ByteArray? =
        try {
            Base64.decode(base64)
        } catch (_: IllegalArgumentException) {
            null
        }

    private suspend fun pbkdf2(
        password: CharArray,
        salt: ByteArray,
    ): ByteArray? {
        val passwordBytes = password.concatToString().encodeToByteArray()
        val hash =
            suspendCancellableCoroutine { continuation ->
                derivePbkdf2(passwordBytes.toJsBytes(), salt.toJsBytes(), ITERATIONS, KEY_LENGTH_BITS) {
                    if (continuation.isActive) continuation.resume(it)
                }
            }
        if (hash == null) Log.w("BrowserPasswordHasher") { "Web Crypto is not available: the page needs HTTPS" }
        return hash?.toByteArray()
    }

    private fun constantTimeEquals(
        a: ByteArray,
        b: ByteArray,
    ): Boolean {
        if (a.size != b.size) return false
        var diff = 0
        for (i in a.indices) diff = diff or (a[i].toInt() xor b[i].toInt())
        return diff == 0
    }
}

private fun randomJsBytes(size: Int): JsBytes = js("globalThis.crypto.getRandomValues(new Uint8Array(size))")

private fun derivePbkdf2(
    password: JsBytes,
    salt: JsBytes,
    iterations: Int,
    lengthBits: Int,
    onDone: (JsBytes?) -> Unit,
): Unit =
    js(
        """{
            const subtle = globalThis.crypto && globalThis.crypto.subtle
            if (subtle) {
                subtle.importKey('raw', password, 'PBKDF2', false, ['deriveBits'])
                    .then(key => subtle.deriveBits({ name: 'PBKDF2', hash: 'SHA-256', salt: salt, iterations: iterations }, key, lengthBits))
                    .then(bits => onDone(new Uint8Array(bits)), () => onDone(null))
            } else {
                onDone(null)
            }
        }""",
    )
