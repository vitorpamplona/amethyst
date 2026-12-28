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
package com.vitorpamplona.amethyst.cli

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.Socket
import java.net.SocketAddress
import java.net.URI
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import javax.net.SocketFactory

/**
 * `AMY_LOCAL_ONLY=1`: amy reaches only hosts on this machine or its private network, whatever a
 * relay list, a default set or a link names. Test harnesses set it so a run can never send its
 * throwaway accounts' events to the public relays Amethyst ships as defaults.
 *
 * A host is allowed when it is named in [Context.BOOTSTRAP_ENV] or `AMY_ALLOW_HOSTS` (comma
 * separated), or when every address it resolves to is loopback, link-local, private (RFC 1918,
 * IPv6 ULA) or carrier-grade NAT (100.64.0.0/10). Anything else fails before the connection
 * opens, with an IOException naming the host, and is reported once per host on stderr.
 *
 * Every OkHttp client amy builds goes through [httpClientBuilder], so the rule covers relay
 * sockets and plain HTTP (Blossom, NIP-05, zaps, mints) alike. It is enforced three times: by [dns],
 * on the very addresses a connection dials (a resolver's cached answer included); by the proxy
 * selector, on every host a connection is opened for, a redirect's and an IP address included; and by
 * an interceptor, before a request does anything. Clients on bare sockets (Namecoin's ElectrumX) take
 * theirs from [socketFactory].
 */
object LocalOnly {
    const val ENV = "AMY_LOCAL_ONLY"
    const val ALLOW_ENV = "AMY_ALLOW_HOSTS"

    val enabled: Boolean by lazy { System.getenv(ENV)?.trim()?.lowercase() in setOf("1", "true", "yes") }

    private val namedHosts: Set<String> by lazy {
        listOfNotNull(System.getenv(Context.BOOTSTRAP_ENV), System.getenv(ALLOW_ENV))
            .flatMap { it.split(',') }
            .mapNotNull { hostOf(it.trim()) }
            .toSet()
    }

    // Host -> whether every address it resolved to is local. A lookup that fails is not cached: the
    // host is refused this once, and asked again next time.
    private val verdicts = ConcurrentHashMap<String, Boolean>()

    // Hosts already reported refused on stderr, so each is named once.
    private val reported: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private fun refuse(host: String): Boolean {
        if (reported.add(host)) System.err.println("[amy] $ENV: refusing $host (not on this machine or its private network)")
        return false
    }

    private fun isNamed(host: String): Boolean = host == "localhost" || host in namedHosts

    /** `wss://relay.example:443/path` or a bare `relay.example` → `relay.example`. */
    internal fun hostOf(entry: String): String? {
        if (entry.isEmpty()) return null
        val afterScheme = entry.substringAfter("://", entry)
        // `?`, `#` and `\` end the host as `/` does: what follows, an `@` too, is not part of it.
        val authority = afterScheme.takeWhile { it !in "/?#\\" }.substringAfterLast('@')
        val host =
            if (authority.startsWith("[")) {
                authority.substringAfter('[').substringBefore(']')
            } else {
                authority.substringBefore(':')
            }
        return host.lowercase().ifEmpty { null }
    }

    internal fun isLocalAddress(address: InetAddress): Boolean {
        if (address.isLoopbackAddress || address.isLinkLocalAddress || address.isSiteLocalAddress || address.isAnyLocalAddress) return true
        val bytes = address.address
        return if (address is Inet4Address) {
            // 100.64.0.0/10, carrier-grade NAT: never the public internet.
            bytes[0].toInt() and 0xff == 100 && (bytes[1].toInt() and 0xc0) == 64
        } else {
            // fc00::/7, unique local addresses.
            (bytes[0].toInt() and 0xfe) == 0xfc
        }
    }

    /**
     * Whether [host] may be reached while [enabled]. Blocks on DNS the first time; the verdict of a
     * lookup that answered is kept for the process, a failed lookup is not.
     */
    fun allows(host: String): Boolean {
        val key = host.lowercase()
        if (isNamed(key)) return true
        verdicts[key]?.let { return it || refuse(key) }
        val addresses = runCatching { InetAddress.getAllByName(key) }.getOrNull()
        if (addresses.isNullOrEmpty()) return refuse(key)
        val allowed = verdicts.computeIfAbsent(key) { addresses.all { isLocalAddress(it) } }
        return allowed || refuse(key)
    }

    /** [allows] for a relay url; always true while [enabled] is off. */
    fun allowsRelay(relay: NormalizedRelayUrl): Boolean = !enabled || hostOf(relay.url)?.let { allows(it) } ?: false

    /**
     * The relays of [relays] that may be dialed: all of them while [guarded] is off. Each distinct
     * host is resolved once, in parallel and off the caller's thread, so a long relay list doesn't
     * wait on its lookups one after another.
     */
    suspend fun dialable(
        relays: Collection<NormalizedRelayUrl>,
        guarded: Boolean = enabled,
    ): Set<NormalizedRelayUrl> {
        if (!guarded) return relays.toSet()
        val byHost = relays.groupBy { hostOf(it.url) }
        val allowedHosts =
            coroutineScope {
                byHost.keys
                    .filterNotNull()
                    .map { host -> async(Dispatchers.IO) { host.takeIf { allows(it) } } }
                    .awaitAll()
                    .filterNotNullTo(HashSet())
            }
        return byHost.filterKeys { it != null && it in allowedHosts }.values.flatMapTo(LinkedHashSet()) { it }
    }

    /**
     * [delegate] judged on the addresses it returns: a host that resolves to any address off this
     * machine and its private network fails with an [UnknownHostException], however the resolver
     * came by the answer (SurgeDns serves a persisted one first). Hosts named in [Context.BOOTSTRAP_ENV]
     * or [ALLOW_ENV] pass as they are. [guarded] is a test seam.
     */
    fun dns(
        delegate: Dns,
        guarded: Boolean = enabled,
    ): Dns {
        if (!guarded) return delegate
        return Dns { hostname ->
            if (hostname.endsWith(REFUSED)) throw UnknownHostException("$ENV is set: refusing to reach ${hostname.removeSuffix(REFUSED)}")
            val addresses = delegate.lookup(hostname)
            val key = hostname.lowercase()
            if (isNamed(key) || addresses.all { isLocalAddress(it) }) {
                addresses
            } else {
                refuse(key)
                throw UnknownHostException("$ENV is set: refusing to reach $hostname")
            }
        }
    }

    /** Ends the name of the proxy that stands for a refused host; `.invalid` never resolves (RFC 2606). */
    private const val REFUSED = ".refused.invalid"

    private fun interceptor(named: Set<String>) =
        Interceptor { chain ->
            val host = chain.request().url.host
            if (host !in named && !allows(host)) throw IOException("$ENV is set: refusing to reach $host")
            chain.proceed(chain.request())
        }

    /**
     * Judges every connection the client opens, redirects included, which [interceptor] never sees: a
     * host named by the user goes through [proxies], a local one goes direct whatever they say (so that
     * [dns] judges the address dialed), and any other is refused. A proxy resolves names on its own, so
     * without this a redirect behind one would leave the machine unnoticed. Refusing is a proxy whose
     * name [dns] won't resolve: OkHttp asks a selector that throws again and again, without end.
     */
    private class GuardedProxies(
        private val proxies: ProxySelector?,
        private val named: Set<String>,
    ) : ProxySelector() {
        override fun select(uri: URI): List<Proxy> {
            val host = hostOf(uri.toString())
            return when {
                host == null || (host !in named && !allows(host)) -> listOf(Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved("$host$REFUSED", 1)))
                host in named || isNamed(host) -> proxies?.select(uri) ?: ProxyEnv.DIRECT
                else -> ProxyEnv.DIRECT
            }
        }

        override fun connectFailed(
            uri: URI,
            address: SocketAddress,
            failure: IOException,
        ) {
            proxies?.connectFailed(uri, address, failure)
        }
    }

    /**
     * The one way amy makes an OkHttp client: a builder with this run's proxy ([Proxies]) and
     * certificate authorities ([SystemTrust]), plus the [ENV] guard when it is on. Callers add their own
     * timeouts, socket factory or dispatcher on top. [guarded] is a test seam.
     */
    fun httpClientBuilder(guarded: Boolean = enabled): OkHttpClient.Builder =
        OkHttpClient.Builder().also {
            Proxies.install(it)
            SystemTrust.install(it)
            if (guarded) guard(it, Proxies.selector() ?: ProxySelector.getDefault())
        }

    /**
     * The factory for connections that don't go through OkHttp: the system's, whose sockets refuse to
     * connect off this machine and its private network while [ENV] is on. [guarded] is a test seam.
     */
    fun socketFactory(guarded: Boolean = enabled): SocketFactory = if (guarded) GuardedSocketFactory else SocketFactory.getDefault()

    private object GuardedSocketFactory : SocketFactory() {
        override fun createSocket(): Socket =
            object : Socket() {
                override fun connect(
                    endpoint: SocketAddress?,
                    timeout: Int,
                ) {
                    val host = (endpoint as? InetSocketAddress)?.hostString
                    if (host == null || !allows(host)) throw IOException("$ENV is set: refusing to reach $host")
                    super.connect(endpoint, timeout)
                }

                override fun connect(endpoint: SocketAddress?) = connect(endpoint, 0)
            }

        private fun connected(
            address: InetSocketAddress,
            local: InetSocketAddress? = null,
        ): Socket =
            createSocket().apply {
                local?.let { bind(it) }
                connect(address)
            }

        override fun createSocket(
            host: String?,
            port: Int,
        ): Socket = connected(InetSocketAddress(host, port))

        override fun createSocket(
            host: String?,
            port: Int,
            localHost: InetAddress?,
            localPort: Int,
        ): Socket = connected(InetSocketAddress(host, port), InetSocketAddress(localHost, localPort))

        override fun createSocket(
            host: InetAddress?,
            port: Int,
        ): Socket = connected(InetSocketAddress(host, port))

        override fun createSocket(
            address: InetAddress?,
            port: Int,
            localAddress: InetAddress?,
            localPort: Int,
        ): Socket = connected(InetSocketAddress(address, port), InetSocketAddress(localAddress, localPort))
    }

    /** The guard on a client that would use [proxies]. [named] adds to the hosts the environment names, for tests. */
    internal fun guard(
        builder: OkHttpClient.Builder,
        proxies: ProxySelector?,
        named: Set<String> = emptySet(),
    ) {
        builder.addInterceptor(interceptor(named)).dns(dns(Dns.SYSTEM, guarded = true)).proxySelector(GuardedProxies(proxies, named))
    }

    /** [httpClientBuilder] with nothing else set. */
    fun httpClient(): OkHttpClient = httpClientBuilder().build()
}
