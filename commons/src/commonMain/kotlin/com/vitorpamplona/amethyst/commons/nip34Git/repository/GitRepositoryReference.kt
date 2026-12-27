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
package com.vitorpamplona.amethyst.commons.nip34Git.repository

import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyOnlyAsHexOrNull
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent

/** A NIP-34 repository as a person or a tool names it: its [address], and the [relays] the name says to ask. */
class GitRepositoryReference(
    val address: Address,
    val relays: List<NormalizedRelayUrl> = emptyList(),
) {
    companion object {
        /**
         * The repository [text] names, or null when it names none. Reads every form in use:
         *
         *  - an `naddr1…`, alone, after `nostr:` or at the end of a web URL (gitworkshop's), with its relays;
         *  - ngit's clone URLs: `nostr://<npub>/<relay>/<identifier>`, `nostr://<npub>/<identifier>` and
         *    `nostr://<naddr>`, whose relay and identifier are percent-encoded;
         *  - `30617:<pubkey>:<identifier>` and `<pubkey>:<identifier>`, the key as hex or npub.
         */
        fun parse(text: String): GitRepositoryReference? {
            val trimmed = text.trim()
            if (trimmed.startsWith(CLONE_SCHEME)) return fromCloneUrl(trimmed)
            val path = trimmed.substringBefore('?').substringBefore('#')
            val last = path.removePrefix("nostr:").trimEnd('/').substringAfterLast('/')
            if (last.startsWith("naddr1")) return fromNAddr(last)
            return fromCoordinate(trimmed.removePrefix("nostr:"))
        }

        private fun fromNAddr(bech32: String): GitRepositoryReference? {
            val naddr = NAddress.parse(bech32) ?: return null
            if (naddr.kind != GitRepositoryEvent.KIND || naddr.dTag.isBlank()) return null
            return GitRepositoryReference(Address(naddr.kind, naddr.author, naddr.dTag), naddr.relay)
        }

        private fun fromCloneUrl(url: String): GitRepositoryReference? {
            val parts = url.removePrefix(CLONE_SCHEME).split('/').filter { it.isNotBlank() }
            val first = parts.firstOrNull() ?: return null
            if (first.startsWith("naddr1")) return fromNAddr(first)
            if (parts.size !in 2..3) return null
            val owner = decodePublicKeyOnlyAsHexOrNull(first) ?: return null
            val identifier = percentDecode(parts.last()).removeSuffix(".git")
            if (identifier.isBlank()) return null
            val relay = if (parts.size == 3) relayOf(percentDecode(parts[1])) else null
            return GitRepositoryReference(Address(GitRepositoryEvent.KIND, owner, identifier), listOfNotNull(relay))
        }

        /** The host of a clone URL is a wss relay, unless it says otherwise (`ws://` for a local one). */
        private fun relayOf(host: String): NormalizedRelayUrl? = RelayUrlNormalizer.normalizeOrNull(if ("://" in host) host else "wss://$host")

        private fun fromCoordinate(text: String): GitRepositoryReference? {
            val prefix = "${GitRepositoryEvent.KIND}:"
            // An identifier may hold a colon of its own: only the key ends at the first one.
            val rest = text.removePrefix(prefix)
            val key = rest.substringBefore(':', "")
            val identifier = rest.substringAfter(':', "")
            if (key.isEmpty() || identifier.isBlank()) return null
            val owner = decodePublicKeyOnlyAsHexOrNull(key) ?: return null
            return GitRepositoryReference(Address(GitRepositoryEvent.KIND, owner, identifier))
        }

        /** RFC 3986 percent-decoding; a `%` that starts no escape stays as it is. */
        private fun percentDecode(value: String): String {
            if ('%' !in value) return value
            val source = value.encodeToByteArray()
            val out = ByteArray(source.size)
            var read = 0
            var written = 0
            while (read < source.size) {
                val decoded = if (source[read] == PERCENT && read + 2 < source.size) hexPair(source[read + 1], source[read + 2]) else null
                if (decoded != null) {
                    out[written++] = decoded
                    read += 3
                } else {
                    out[written++] = source[read++]
                }
            }
            return out.decodeToString(0, written)
        }

        private fun hexPair(
            high: Byte,
            low: Byte,
        ): Byte? {
            val h = high.toInt().toChar().digitToIntOrNull(16) ?: return null
            val l = low.toInt().toChar().digitToIntOrNull(16) ?: return null
            return (h * 16 + l).toByte()
        }

        private const val CLONE_SCHEME = "nostr://"
        private val PERCENT = '%'.code.toByte()
    }
}
