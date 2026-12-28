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

import okhttp3.Authenticator
import okhttp3.Credentials
import okhttp3.OkHttpClient
import java.io.IOException
import java.math.BigInteger
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.PasswordAuthentication
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.net.URLDecoder

/** One proxy, from a flag or an environment variable. Its password is never printed. */
internal class ProxyServer(
    val type: Proxy.Type,
    val host: String,
    val port: Int,
    val user: String?,
    val password: String?,
) {
    // Unresolved: the HTTP client looks an HTTP proxy up itself, and a SOCKS one when it dials.
    val proxy = Proxy(type, if (type == Proxy.Type.SOCKS) InetSocketAddress(host, port) else InetSocketAddress.createUnresolved(host, port))

    companion object {
        /**
         * `http://[user:pass@]host[:port]`, `socks5://…` or `socks5h://…`; a bare `host:port` is http.
         * With either SOCKS scheme the proxy resolves the names, so none leaks to the local resolver.
         * [source] names the flag or variable in the error, which never repeats the value.
         */
        fun parse(
            raw: String,
            source: String,
        ): ProxyServer {
            fun invalid(why: String = "expected http://HOST:PORT or socks5://HOST:PORT"): Nothing = throw BadArgs("$source is not a proxy amy can use: $why")
            val text = raw.trim()
            val uri = runCatching { URI(if ("://" in text) text else "http://$text") }.getOrNull() ?: invalid()
            val host = uri.host?.removeSurrounding("[", "]")?.ifEmpty { null } ?: invalid()
            val type =
                when (uri.scheme.lowercase()) {
                    "http" -> Proxy.Type.HTTP
                    "socks5", "socks5h" -> Proxy.Type.SOCKS
                    "https" -> invalid("TLS to the proxy itself is not supported")
                    else -> invalid("its scheme is not http or socks5")
                }
            val port = uri.port.takeIf { it >= 0 } ?: if (type == Proxy.Type.HTTP) 80 else 1080
            if (port !in 1..65535) invalid()
            val login = uri.rawUserInfo?.split(':', limit = 2)
            return ProxyServer(type, host, port, login?.get(0)?.let(::decoded), login?.getOrNull(1)?.let(::decoded))
        }

        /** Percent-decoding alone: `+` is a character of the password, not a space. */
        private fun decoded(text: String): String = runCatching { URLDecoder.decode(text.replace("+", "%2B"), Charsets.UTF_8) }.getOrDefault(text)
    }
}

/**
 * The hosts a `NO_PROXY` list sends direct, by the rules of Go's net/http (nak's): `*`; an IP or a
 * CIDR block; a name, which also covers what is under it; `.name` or `*.name`, which cover only what is
 * under it; any of them with a `:port`.
 */
internal class NoProxy(
    list: String,
) {
    private class Rule(
        val host: String,
        val port: Int?,
        val onlyUnder: Boolean,
        val block: Pair<BigInteger, Int>?,
    )

    private val entries = list.split(',', ' ').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
    private val everything = "*" in entries
    private val rules = entries.filter { it != "*" }.map(::rule)

    private fun rule(entry: String): Rule {
        if ('/' in entry) {
            val address = literal(entry.substringBefore('/'))
            val bits = entry.substringAfter('/').toIntOrNull()
            if (address != null && bits != null && bits in 0..address.address.size * 8) return Rule(entry, null, false, bitsOf(address) to address.address.size * 8 - bits)
        }
        val hasPort = !entry.endsWith("]") && ':' in entry && literal(entry) == null
        val port = if (hasPort) entry.substringAfterLast(':').toIntOrNull() else null
        val host = (if (port != null) entry.substringBeforeLast(':') else entry).removeSurrounding("[", "]").removePrefix("*")
        val address = literal(host)
        return Rule(host.removePrefix("."), port, host.startsWith("."), address?.let { bitsOf(it) to 0 })
    }

    fun covers(
        host: String,
        port: Int,
    ): Boolean {
        if (everything) return true
        val address = literal(host)
        return rules.any { rule ->
            (rule.port == null || rule.port == port) &&
                when {
                    rule.block != null -> address != null && sameSize(address, rule) && bitsOf(address).shiftRight(rule.block.second) == rule.block.first.shiftRight(rule.block.second)
                    address != null -> false
                    else -> host.endsWith("." + rule.host) || (!rule.onlyUnder && host == rule.host)
                }
        }
    }

    private fun sameSize(
        address: InetAddress,
        rule: Rule,
    ) = (address.address.size == 4) == (':' !in rule.host)

    private fun bitsOf(address: InetAddress) = BigInteger(1, address.address)

    companion object {
        private val IPV4 = Regex("[0-9]{1,3}(\\.[0-9]{1,3}){3}")

        /** [text] as an address when it is written as one: a name is never looked up here. */
        fun literal(text: String): InetAddress? {
            val bare = text.removeSurrounding("[", "]")
            if (!IPV4.matches(bare) && !(bare.count { it == ':' } >= 2 && bare.all { it in "0123456789abcdef:." })) return null
            return runCatching { InetAddress.getByName(bare) }.getOrNull()
        }
    }
}

/**
 * Picks the proxy of a connection from `HTTP_PROXY`, `HTTPS_PROXY`, `ALL_PROXY` and `NO_PROXY` (upper or
 * lower case; relay sockets count as http or https), or sends everything through the one of `--proxy`.
 * This machine's own loopback is always reached directly. A proxy that is down is an error: nothing
 * falls back to a direct connection, which would show a Tor user's address.
 */
internal class ProxyEnv(
    private val http: ProxyServer?,
    private val https: ProxyServer?,
    private val noProxy: NoProxy,
) : ProxySelector() {
    val servers: List<ProxyServer> = listOfNotNull(http, https).distinct()

    override fun select(uri: URI): List<Proxy> {
        val secure = uri.scheme.equals("https", ignoreCase = true) || uri.scheme.equals("wss", ignoreCase = true)
        val server = (if (secure) https else http) ?: return DIRECT
        val host = LocalOnly.hostOf(uri.toString()) ?: return DIRECT
        val port = uri.port.takeIf { it >= 0 } ?: if (secure) 443 else 80
        val isLoopback = host == "localhost" || host.endsWith(".localhost") || NoProxy.literal(host)?.isLoopbackAddress == true
        return if (isLoopback || noProxy.covers(host, port)) DIRECT else listOf(server.proxy)
    }

    override fun connectFailed(
        uri: URI,
        address: SocketAddress,
        failure: IOException,
    ) = Unit

    companion object {
        val DIRECT: List<Proxy> = listOf(Proxy.NO_PROXY)

        /** From the environment; null when it names no proxy. */
        fun of(env: (String) -> String?): ProxyEnv? {
            fun value(name: String): Pair<String, String>? = listOf(name.lowercase(), name).firstNotNullOfOrNull { key -> env(key)?.trim()?.takeIf { it.isNotEmpty() }?.let { key to it } }

            fun server(name: String) = (value(name) ?: value("ALL_PROXY"))?.let { (key, raw) -> ProxyServer.parse(raw, key) }
            val http = server("HTTP_PROXY")
            val https = server("HTTPS_PROXY")
            if (http == null && https == null) return null
            return ProxyEnv(http, https, NoProxy(value("NO_PROXY")?.second.orEmpty()))
        }

        /** `--proxy URL`: for everything but loopback, whatever the environment says. */
        fun of(server: ProxyServer) = ProxyEnv(server, server, NoProxy(""))
    }
}

/**
 * How this run reaches the network, for every OkHttp client amy makes ([LocalOnly.httpClientBuilder]):
 * the global `--proxy`, else the JVM's own proxy properties (`-Dhttps.proxyHost`, …), else the
 * environment. QUIC (audio rooms) and Namecoin's raw sockets don't go through any of them.
 */
internal object Proxies {
    private const val NONE = "none"
    private val PROPERTIES = listOf("http.proxyHost", "https.proxyHost", "socksProxyHost")
    private val VARIABLES = listOf("HTTP_PROXY", "HTTPS_PROXY", "ALL_PROXY", "NO_PROXY").flatMap { listOf(it, it.lowercase()) }

    /** The value of `--proxy`, null without it. Set once per run. */
    var flag: String? = null
        set(value) {
            field = value
            // Judged here, so that a bad one is `bad_args` before the command starts.
            fromFlag = value?.takeIf { it != NONE }?.let { ProxyEnv.of(ProxyServer.parse(it, "--proxy")) }
        }
    private var fromFlag: ProxyEnv? = null

    /** Null leaves the client's default, which follows the JVM properties. */
    fun selector(): ProxySelector? =
        when {
            flag == NONE -> ProxyEnv(null, null, NoProxy(""))
            fromFlag != null -> fromFlag
            PROPERTIES.any { !System.getProperty(it).isNullOrBlank() } -> null
            else -> ProxyEnv.of(System::getenv)
        }

    fun install(
        builder: OkHttpClient.Builder,
        selector: ProxySelector? = selector(),
    ) {
        if (selector == null) return
        builder.proxySelector(selector)
        val logins = (selector as? ProxyEnv)?.servers.orEmpty().filter { it.user != null }
        if (logins.isEmpty()) return
        builder.proxyAuthenticator(authenticator(logins))
        logins.filter { it.type == Proxy.Type.SOCKS }.ifEmpty { null }?.let { java.net.Authenticator.setDefault(SocksLogin(it)) }
    }

    /** Basic auth for our own HTTP proxies, once: a proxy that refuses the login is an error, not a loop. */
    private fun authenticator(logins: List<ProxyServer>) =
        Authenticator { route, response ->
            val server = logins.firstOrNull { it.type == Proxy.Type.HTTP && it.proxy == route?.proxy }
            if (server == null || response.request.header(PROXY_AUTHORIZATION) != null) {
                null
            } else {
                response.request
                    .newBuilder()
                    .header(PROXY_AUTHORIZATION, Credentials.basic(server.user.orEmpty(), server.password.orEmpty()))
                    .build()
            }
        }

    /** The JDK asks this for a SOCKS login; it answers for our proxies alone. */
    private class SocksLogin(
        private val servers: List<ProxyServer>,
    ) : java.net.Authenticator() {
        override fun getPasswordAuthentication(): PasswordAuthentication? =
            servers
                .firstOrNull { requestingProtocol.startsWith("SOCKS", ignoreCase = true) && it.port == requestingPort && it.host == requestingHost }
                ?.let { PasswordAuthentication(it.user, it.password.orEmpty().toCharArray()) }
    }

    /**
     * The same proxies for curl, which reads the environment itself but by other rules: it ignores
     * `HTTP_PROXY`, resolves names on its own for `socks5://`, and sends this machine's addresses to the
     * proxy too. `--proxy` replaces what the user has set.
     */
    fun applyTo(environment: MutableMap<String, String>) {
        when (val given = flag) {
            null -> {
                environment["HTTP_PROXY"]?.let { environment.putIfAbsent("http_proxy", it) }
            }

            else -> {
                VARIABLES.forEach { environment.remove(it) }
                if (given != NONE) environment["all_proxy"] = if ("://" in given) given else "http://$given"
            }
        }
        val proxies = VARIABLES.filter { !it.equals("no_proxy", ignoreCase = true) && !environment[it].isNullOrBlank() }
        if (proxies.isEmpty()) return
        proxies.forEach { environment[it] = environment.getValue(it).trim().replaceFirst(SOCKS5, "socks5h://") }
        val direct = (environment["no_proxy"] ?: environment["NO_PROXY"]).orEmpty().trim()
        // "*" is only that when it stands alone.
        if (direct != "*") environment["no_proxy"] = listOf(direct, LOOPBACK).filter { it.isNotEmpty() }.joinToString(",")
    }

    private const val LOOPBACK = "localhost,127.0.0.1,::1"
    private val SOCKS5 = Regex("^socks5://", RegexOption.IGNORE_CASE)
    private const val PROXY_AUTHORIZATION = "Proxy-Authorization"
}
