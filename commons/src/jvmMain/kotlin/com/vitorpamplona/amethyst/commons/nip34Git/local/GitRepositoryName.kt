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
package com.vitorpamplona.amethyst.commons.nip34Git.local

import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyAsHexOrNull
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import java.net.URLDecoder

/**
 * A repository as someone wrote it down: `naddr1…` (also at the end of a web page's URL, as
 * gitworkshop's), `30617:<npub|hex>:<id>`, `<npub|hex>:<id>`,
 * `<npub|nprofile|hex|name@domain>/<id>`, or a `nostr://` clone URL. [relays] are the hints it
 * carries. A NIP-05 [owner] still has to be looked up, so its [address] is null until then.
 */
class GitRepositoryName(
    val owner: String,
    val identifier: String,
    val relays: List<NormalizedRelayUrl> = emptyList(),
) {
    val ownerHex: HexKey? = decodePublicKeyAsHexOrNull(owner)?.takeIf { it.length == HEX_KEY }

    val address: Address? get() = ownerHex?.let { Address(GitRepositoryEvent.KIND, it, identifier) }

    companion object {
        private const val HEX_KEY = 64
        private const val CLONE_URL = "nostr://"
        private val WEB_URL = Regex("^https?://", RegexOption.IGNORE_CASE)
        private val HEX = Regex("^[0-9a-fA-F]{64}$")
        private val NIP05 = Regex("^[A-Za-z0-9._-]+@[A-Za-z0-9.-]+\\.[A-Za-z0-9-]+(:\\d+)?$")
        private val DOMAIN = Regex("^[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+$")

        /** The repository [text] names, or null when it is none of the forms, or an address of another kind. */
        fun parse(text: String): GitRepositoryName? {
            val trimmed = text.trim()
            if (trimmed.startsWith(CLONE_URL)) return parseCloneUrl(trimmed.removePrefix(CLONE_URL))
            val name = trimmed.removePrefix("nostr:")
            if (name.startsWith("naddr1")) return ofNaddr(name)
            if (WEB_URL.containsMatchIn(name)) {
                val page =
                    name
                        .substringBefore('?')
                        .substringBefore('#')
                        .trimEnd('/')
                        .substringAfterLast('/')
                return if (page.startsWith("naddr1")) ofNaddr(page) else null
            }

            val coordinate = name.split(':', limit = 3)
            if (coordinate.size == 3 && coordinate[0] == GitRepositoryEvent.KIND.toString() && isKey(coordinate[1])) return of(coordinate[1], coordinate[2])
            if (coordinate.size >= 2 && isKey(coordinate[0])) return of(coordinate[0], name.substringAfter(':'))

            // An identifier may hold a slash: only the first one separates.
            val slash = name.indexOf('/')
            if (slash <= 0) return null
            val owner = name.substring(0, slash)
            return if (isKey(owner) || NIP05.matches(owner)) of(owner, name.substring(slash + 1)) else null
        }

        /**
         * Whether [text], which [parse] could not read, was meant as a repository: a mistyped
         * address must not be taken for something else, such as the body of an issue. [strict] also
         * counts any single word with a separator in it.
         */
        fun looksLikeOne(
            text: String,
            strict: Boolean = false,
        ): Boolean {
            val word = text.trim()
            if (word.isEmpty() || word.any { it.isWhitespace() }) return false
            val lower = word.lowercase().removePrefix("nostr:").removePrefix("//")
            return PREFIXES.any { lower.startsWith(it) } || LONG_HEX.containsMatchIn(lower) || NIP05_PATH.containsMatchIn(lower) || ADDRESS_OF_A_KIND.containsMatchIn(lower) ||
                (strict && word.any { it == '/' || it == ':' })
        }

        private val PREFIXES = listOf("naddr", "npub1", "nprofile1")
        private val LONG_HEX = Regex("^[0-9a-f]{40,}[:/]")
        private val NIP05_PATH = Regex("^[a-z0-9._-]+@[a-z0-9.-]+/")
        private val ADDRESS_OF_A_KIND = Regex("^\\d{4,5}:[0-9a-z]+:")

        private fun ofNaddr(naddr: String): GitRepositoryName? {
            val parsed = NAddress.parse(naddr) ?: return null
            if (parsed.kind != GitRepositoryEvent.KIND || parsed.dTag.isEmpty()) return null
            return GitRepositoryName(parsed.author, parsed.dTag, parsed.relay)
        }

        private fun of(
            owner: String,
            identifier: String,
        ) = if (identifier.isBlank()) null else GitRepositoryName(owner, identifier)

        private fun isKey(text: String) = HEX.matches(text) || ((text.startsWith("npub1") || text.startsWith("nprofile1")) && decodePublicKeyAsHexOrNull(text)?.length == HEX_KEY)

        /**
         * NIP-34's clone URL after `nostr://`: an naddr, `<owner>/<id>` or `<owner>/<relay>/<id>`,
         * each part percent-encoded. The owner may be a NIP-05 name, or a bare domain for `_@domain`.
         */
        private fun parseCloneUrl(rest: String): GitRepositoryName? {
            val parts =
                rest
                    .trimEnd('/')
                    .split('/')
                    .filter { it.isNotEmpty() }
                    .map { percentDecode(it) ?: return null }
            val first = parts.firstOrNull() ?: return null
            if (first.startsWith("naddr1")) return ofNaddr(first)
            if (parts.size !in 2..3) return null
            // ngit's `nostr://<ssh user>@<npub>/…` names the git login beside the owner.
            val owner = first.substringAfter('@').takeIf { '@' in first && it.startsWith("npub1") } ?: first
            val named =
                when {
                    isKey(owner) || NIP05.matches(owner) -> owner
                    DOMAIN.matches(owner) -> "_@$owner"
                    else -> return null
                }
            val hint = if (parts.size == 3) RelayUrlNormalizer.normalizeOrNull(if ("://" in parts[1]) parts[1] else "wss://${parts[1]}") else null
            return GitRepositoryName(named, parts.last(), listOfNotNull(hint))
        }

        /** RFC 3986 decoding; null for a broken escape. `+` stays itself, which the form decoder would make a space. */
        private fun percentDecode(text: String): String? =
            try {
                URLDecoder.decode(text.replace("+", "%2B"), Charsets.UTF_8)
            } catch (_: IllegalArgumentException) {
                null
            }
    }
}
