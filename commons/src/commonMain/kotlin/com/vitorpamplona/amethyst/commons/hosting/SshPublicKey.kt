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
package com.vitorpamplona.amethyst.commons.hosting

import kotlin.io.encoding.Base64

/**
 * An OpenSSH public key the owner gives a new server, so they (or an assistant they trust) can
 * sign in over SSH without Amethyst: the one way into the machine besides the host's own console.
 * The setup writes it to root's `authorized_keys`, turns password sign-in off and opens port 22.
 *
 * [line] is `<type> <base64> [comment]`, checked so nothing in it can reach the shell: one line of
 * printable ASCII, a known type, and a body that decodes to a key of that type (a truncated paste
 * fails here, not on the machine).
 */
class SshPublicKey private constructor(
    val line: String,
) {
    /** The key's type, `ssh-ed25519` and the like. */
    val type: String get() = line.substringBefore(' ')

    /** What follows the key, often `user@host`; empty when there is none. */
    val comment: String get() = line.split(' ', limit = 3).getOrNull(2).orEmpty()

    override fun equals(other: Any?) = other is SshPublicKey && other.line == line

    override fun hashCode() = line.hashCode()

    override fun toString() = line

    companion object {
        val TYPES =
            setOf(
                "ssh-ed25519",
                "ssh-rsa",
                "ecdsa-sha2-nistp256",
                "ecdsa-sha2-nistp384",
                "ecdsa-sha2-nistp521",
                "sk-ssh-ed25519@openssh.com",
                "sk-ecdsa-sha2-nistp256@openssh.com",
            )

        /** Longer than a 4096-bit RSA key with a comment: the setup has little room to spare. */
        const val MAX_LENGTH = 1000

        private val BODY = Regex("^[A-Za-z0-9+/]+={0,2}$")
        private val COMMENT = Regex("^[\\x21-\\x7E][\\x20-\\x7E]*$")

        /** [raw] as a key, or null when it isn't one. Surrounding spaces and a line break are dropped. */
        fun parse(raw: String): SshPublicKey? {
            val text = raw.trim()
            if (text.isEmpty() || text.length > MAX_LENGTH) return null
            val parts = text.split(Regex(" +"), limit = 3)
            if (parts.size < 2) return null
            val (type, body) = parts
            if (type !in TYPES || !BODY.matches(body)) return null
            val comment = parts.getOrNull(2)?.trim().orEmpty()
            if (comment.isNotEmpty() && !COMMENT.matches(comment)) return null
            if (embeddedType(body) != type) return null
            return SshPublicKey(if (comment.isEmpty()) "$type $body" else "$type $body $comment")
        }

        /** The type string the key's wire format starts with (RFC 4253 §6.6): a 4-byte length, then the name. */
        private fun embeddedType(body: String): String? {
            val bytes = runCatching { Base64.decode(body) }.getOrNull() ?: return null
            if (bytes.size < 4) return null
            val length = ((bytes[0].toInt() and 0xFF) shl 24) or ((bytes[1].toInt() and 0xFF) shl 16) or ((bytes[2].toInt() and 0xFF) shl 8) or (bytes[3].toInt() and 0xFF)
            if (length <= 0 || length > 64 || bytes.size < 4 + length) return null
            return bytes.decodeToString(4, 4 + length)
        }
    }
}
