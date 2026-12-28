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
package com.vitorpamplona.amethyst.commons.service.webaddress

import com.vitorpamplona.quartz.nip01Core.core.OptimizedJsonMapper
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05FetchException
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05Fetcher
import com.vitorpamplona.quartz.nip34Git.repository.NostrCloneUrl
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The draft NIP-AD web address: `HOST/PATH` stands for whatever `HOST` says it does in
 * `/.well-known/nostr.json?path=/PATH`, a filter and the relays to ask. In commons and not quartz
 * until the NIP is merged, as its shape may still change.
 *
 * It is read over https, or over plain http only from this machine: whoever can change the answer
 * chooses where the next command writes.
 */
data class WebAddress(
    val origin: String,
    val path: String,
) {
    /** What an address stands for. */
    class Target(
        val filter: Filter,
        val relays: List<NormalizedRelayUrl>,
    )

    sealed interface Lookup {
        class Found(
            val target: Target,
        ) : Lookup

        class Failed(
            val message: String,
        ) : Lookup
    }

    val lookupUrl: String get() = "$origin/.well-known/nostr.json?path=${NostrCloneUrl.percentEncode(path)}"

    override fun toString() = origin.substringAfter("://") + path

    /** Asks the host. [fetcher] is the NIP-05 one: no redirects followed, and the body is capped. */
    suspend fun resolve(fetcher: Nip05Fetcher): Lookup {
        val body =
            try {
                fetcher.fetch(lookupUrl)
            } catch (e: Nip05FetchException) {
                return Lookup.Failed("could not look up $this: ${e.message}")
            }
        val entry =
            runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull()?.get(path) as? JsonObject
                ?: return Lookup.Failed("${origin.substringAfter("://")} lists nothing at $path")
        val filter =
            (entry["filter"] as? JsonObject)
                ?.let { runCatching { OptimizedJsonMapper.fromJsonTo<Filter>(it.toString()) }.getOrNull() }
                ?.takeUnless { it.isEmpty() }
                ?: return Lookup.Failed("$this has no usable filter")
        val relays =
            (entry["relays"] as? JsonArray)
                .orEmpty()
                .mapNotNull { (it as? JsonPrimitive)?.takeIf { url -> url.isString }?.content?.let(RelayUrlNormalizer::normalizeOrNull) }
                .distinct()
        return Lookup.Found(Target(filter, relays))
    }

    companion object {
        private val HOST = Regex("""([a-zA-Z0-9.-]+|\[[0-9a-fA-F:.]+\])(:\d{1,5})?""")
        private val LOCAL = setOf("localhost", "127.0.0.1", "[::1]")

        /** `HOST/PATH`, with or without its scheme; the query and fragment are dropped. Null when it is not one. */
        fun parse(text: String): WebAddress? {
            val typed = text.trim()
            val scheme = typed.substringBefore("://", "").lowercase()
            val rest = if (scheme.isEmpty()) typed else typed.substringAfter("://")
            val host = rest.takeWhile { it != '/' && it != '?' && it != '#' }.lowercase()
            if (!HOST.matches(host)) return null
            val local = (if (host.startsWith("[")) host.substringBefore(']') + "]" else host.substringBefore(':')) in LOCAL
            val used =
                when (scheme) {
                    "https" -> "https"
                    "http" -> if (local) "http" else return null
                    "" -> if (local) "http" else "https"
                    else -> return null
                }
            val path = rest.drop(host.length).takeWhile { it != '?' && it != '#' }
            return WebAddress("$used://$host", path.ifEmpty { "/" })
        }
    }
}
