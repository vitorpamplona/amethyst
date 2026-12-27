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
package com.vitorpamplona.geode

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.toHttp
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.Inet6Address
import java.net.InetAddress
import java.net.NetworkInterface

/**
 * Every address a relay answers at, [primary] (the one it advertises) first. A client signs the
 * address it dialed into its NIP-42 AUTH and NIP-98 tokens, so a relay reached as `localhost` that
 * only knows itself as `127.0.0.1` refuses every sign-in.
 *
 * The set is decided from where the relay listens and what its operator names. It is never read
 * from a request's `Host` header: that would accept a token signed for any other relay.
 */
class ServedAddresses(
    val primary: NormalizedRelayUrl,
    alternates: Collection<NormalizedRelayUrl> = emptyList(),
) {
    val all: Set<NormalizedRelayUrl> = linkedSetOf(primary) + alternates

    val alternates: List<NormalizedRelayUrl> = all.drop(1)

    /**
     * `scheme://host:port` of each address, with no path: where the routes at the server's root
     * live (a git host), whatever path the relay itself takes.
     */
    val httpRoots: Set<String> = all.mapTo(LinkedHashSet()) { rootOf(it.toHttp()) }

    companion object {
        private const val WILDCARD_V4 = "0.0.0.0"
        private const val WILDCARD_V6 = "::"

        /**
         * The addresses of a relay bound to [host] and [port]: loopback in its three spellings, the
         * host itself, every address of this machine when [host] is a wildcard, and the [named]
         * ones (a proxy's domain, a .onion). A wildcard is not an address anyone dials, so such a
         * relay advertises loopback.
         */
        fun of(
            host: String,
            port: Int,
            path: String,
            named: List<NormalizedRelayUrl> = emptyList(),
        ): ServedAddresses {
            val bare = bareHost(host)
            val wildcard = bare == WILDCARD_V4 || bare == WILDCARD_V6
            val hosts =
                buildList {
                    if (!wildcard) add(bare)
                    addAll(LOOPBACK)
                    if (wildcard) addAll(interfaceHosts())
                }
            val urls = hosts.distinct().mapNotNull { RelayUrlNormalizer.normalizeOrNull("ws://${urlHost(it)}:$port$path") }
            require(urls.isNotEmpty()) { "not an address a relay can listen on: $host" }
            return ServedAddresses(urls.first(), urls.drop(1) + named)
        }

        private val LOOPBACK = listOf("127.0.0.1", "localhost", "::1")

        /** `[::1]` as a socket takes it: `::1`. */
        fun bareHost(host: String): String = host.removePrefix("[").removeSuffix("]")

        /** [host] as a URL writes it: an IPv6 address in brackets. */
        fun urlHost(host: String): String = bareHost(host).let { if (':' in it) "[$it]" else it }

        /**
         * Both spellings of each URL's end, for matching a signed `u` tag: clients sign
         * `http://host:port` as often as `http://host:port/`.
         */
        fun httpSpellings(relays: Collection<NormalizedRelayUrl>): Set<String> =
            relays.flatMapTo(LinkedHashSet()) { relay ->
                val url = relay.toHttp()
                val bare = url.trimEnd('/')
                listOf(url, bare, "$bare/")
            }

        private fun rootOf(httpUrl: String): String {
            val scheme = httpUrl.substringBefore("://")
            return "$scheme://${httpUrl.substringAfter("://").substringBefore('/')}"
        }

        /** This machine's addresses. A link-local IPv6 one names an interface (`fe80::1%eth0`), which no URL can. */
        private fun interfaceHosts(): List<String> =
            NetworkInterface
                .getNetworkInterfaces()
                .asSequence()
                .filter { runCatching { it.isUp }.getOrDefault(false) }
                .flatMap { it.inetAddresses.asSequence() }
                .filterNot { it.isLoopbackAddress || (it is Inet6Address && it.isLinkLocalAddress) }
                .mapNotNull(::asDialed)
                .toList()

        /** The one text form of [address] a client's URL carries: Java writes `2001:db8:0:0:0:0:0:1`. */
        private fun asDialed(address: InetAddress): String? {
            val text = address.hostAddress.substringBefore('%')
            return if (address is Inet6Address) "http://[$text]/".toHttpUrlOrNull()?.host else text
        }
    }
}
