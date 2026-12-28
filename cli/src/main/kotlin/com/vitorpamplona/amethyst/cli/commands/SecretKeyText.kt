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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip19Bech32.Bech32Transcription
import com.vitorpamplona.quartz.nip19Bech32.bech32.bechToBytes
import com.vitorpamplona.quartz.utils.Secp256k1Instance

/** Private keys as people type them: an nsec, or 64 hex digits. */
object SecretKeyText {
    /** The key in [text], or null when it is not one secp256k1 accepts. Callers must not repeat [text] in an error. */
    fun parseOrNull(text: String): ByteArray? {
        val typed = text.trim()
        val bytes =
            when {
                isHex(typed) && typed.length == 64 -> typed.lowercase().hexToByteArray()
                else -> Bech32Transcription.normalize(typed).takeIf { it.startsWith("nsec1") }?.let { nsec -> runCatching { nsec.bechToBytes() }.getOrNull() }
            }
        return bytes?.takeIf { it.size == 32 && Secp256k1Instance.isPrivateKeyValid(it) }
    }

    fun isHex(text: String): Boolean = text.isNotEmpty() && text.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
}
