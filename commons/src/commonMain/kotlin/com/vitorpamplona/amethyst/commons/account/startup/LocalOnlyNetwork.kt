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
package com.vitorpamplona.amethyst.commons.account.startup

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.utils.Log
import kotlin.concurrent.Volatile

/**
 * The process-wide gate of a local-only test run ([StartupAccountOptions.localOnly]): once
 * [restrictTo] is called, only the hosts of the given relays and loopback are reachable. Every
 * front end consults it where its connections start: the relay socket builder's `canDial`, the
 * HTTP clients (OkHttp's [allowsHost] interceptor on JVM and Android, the Ktor plugin on iOS), and
 * the Tor choice ([forcesTorOff]). Off (everything allowed) unless a debug build turned it on.
 */
object LocalOnlyNetwork {
    private const val TAG = "LocalOnlyNetwork"

    /**
     * The hosts of the current gate, and what [reachable] already filtered under it: the defaults
     * are read on every subscription plan, so each is filtered once per gate, not once per read.
     */
    private class Gate(
        val relays: Set<NormalizedRelayUrl>,
        val hosts: Set<String>,
    ) {
        /** Source collection (by identity) to its filtered copy; small, as only the app's defaults go here. */
        @Volatile
        private var memo: List<Pair<Any, Any>> = emptyList()

        @Suppress("UNCHECKED_CAST")
        fun <T : Any> filtered(
            source: T,
            filter: () -> T,
        ): T {
            memo.firstOrNull { it.first === source }?.let { return it.second as T }
            val result = filter()
            // A caller passing fresh collections would grow this without bound: those just filter.
            if (memo.size < MAX_MEMO) memo = memo + (source to result)
            return result
        }
    }

    private const val MAX_MEMO = 32

    @Volatile
    private var gate: Gate? = null

    private val allowedHosts: Set<String>? get() = gate?.hosts

    /** Whether a local-only run is in force. */
    val isOn: Boolean get() = allowedHosts != null

    /** A local-only run keeps the built-in Tor off: Arti dials the Tor network on its own sockets. */
    val forcesTorOff: Boolean get() = isOn

    /** From now on, only the hosts of [relays] and loopback are reachable. */
    fun restrictTo(relays: Collection<NormalizedRelayUrl>) {
        val hosts = relays.mapNotNull { hostOf(it.url) }.toSet()
        gate = Gate(relays.toCollection(LinkedHashSet()), hosts)
        Log.i(TAG) { "Local-only: reaching only ${hosts.ifEmpty { setOf("nothing") }.joinToString()} and loopback" }
    }

    /** Lifts the gate (tests, and a debug run that turns the option off). */
    fun lift() {
        gate = null
    }

    fun allowsRelay(url: NormalizedRelayUrl): Boolean = allowsUrl(url.url)

    /**
     * [relays] without the ones a local-only run can't reach: the app's built-in relay defaults
     * (bootstrap inbox, event finders, search, indexers) go through it so a local-only run never
     * plans a filter for a public relay, not just never dials one. [relays] itself when the gate
     * is off.
     */
    fun reachable(relays: Set<NormalizedRelayUrl>): Set<NormalizedRelayUrl> {
        val current = gate ?: return relays
        return current.filtered(relays) { relays.filterTo(LinkedHashSet()) { current.allows(it.url) } }
    }

    /**
     * The rule for a bootstrap default (the inbox and outbox an account is assumed to have until its
     * own lists load, and the indexers that find those lists): [reachable], and when that leaves
     * nothing, the relays the run may reach ([restrictTo]'s, that is its local and reachable relays).
     * Without it, a fresh account on a local-only run with no local relays dials nothing and never
     * finds its own lists. Other defaults (search, share, trust services) keep [reachable]: a service
     * the run can't reach stays absent instead of becoming the lab relay. [relays] when the gate is off.
     */
    fun bootstrap(relays: Set<NormalizedRelayUrl>): Set<NormalizedRelayUrl> {
        val current = gate ?: return relays
        return current.filtered(relays) { relays.filterTo(LinkedHashSet()) { current.allows(it.url) }.ifEmpty { current.relays } }
    }

    /** The [List] form of [reachable]. */
    fun reachable(relays: List<NormalizedRelayUrl>): List<NormalizedRelayUrl> {
        val current = gate ?: return relays
        return current.filtered(relays) { relays.filter { current.allows(it.url) } }
    }

    /** [allowsUrl] under this gate, so a filter started under one gate never reads the next. */
    private fun Gate.allows(url: String): Boolean {
        val host = hostOf(url) ?: return false
        return allowsHost(host, hosts)
    }

    /** Whether a request to [url] (any scheme) may go out. */
    fun allowsUrl(url: String): Boolean {
        if (allowedHosts == null) return true
        val host = hostOf(url) ?: return false
        return allowsHost(host)
    }

    /** Whether [host] (a name or an IP literal, IPv6 with or without brackets) may be reached. */
    fun allowsHost(host: String): Boolean {
        val allowed = allowedHosts ?: return true
        return allowsHost(host, allowed)
    }

    private fun allowsHost(
        host: String,
        allowed: Set<String>,
    ): Boolean {
        val clean =
            host
                .trim()
                .removePrefix("[")
                .removeSuffix("]")
                .lowercase()
                .removeSuffix(".")
        return clean in allowed || isLoopback(clean)
    }

    internal fun isLoopback(host: String): Boolean =
        host == "localhost" ||
            host.endsWith(".localhost") ||
            host == "::1" ||
            host == "0:0:0:0:0:0:0:1" ||
            (host.startsWith("127.") && host.count { it == '.' } == 3 && host.all { it.isDigit() || it == '.' })

    /** The host of a `scheme://host[:port]/…` URL, lower case and without brackets; null if it has none. */
    internal fun hostOf(url: String): String? {
        val afterScheme = url.substringAfter("://", missingDelimiterValue = url)
        val authority =
            afterScheme
                .substringBefore('/')
                .substringBefore('?')
                .substringBefore('#')
                .substringAfterLast('@')
        val host =
            if (authority.startsWith("[")) {
                authority.substringAfter('[').substringBefore(']')
            } else {
                authority.substringBefore(':')
            }
        return host.lowercase().removeSuffix(".").ifEmpty { null }
    }
}
