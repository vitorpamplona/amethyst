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
package com.vitorpamplona.amethyst.commons.service.http

import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.SurgeDns
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import okhttp3.OkHttpClient
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.ExecutorService

class DualHttpClientManagerForRelays(
    userAgent: String,
    private val proxyPortProvider: StateFlow<Int?>,
    private val isMobileDataProvider: StateFlow<Boolean?>,
    scope: CoroutineScope,
    dns: SurgeDns,
    onionCache: OnionLocationCache,
    /**
     * The user chose to go on without Tor (`TorManager.sessionBypass`): with no Tor port, the relays
     * that would go through Tor then go direct. Without that choice they never do: they keep a proxy
     * nothing listens on, and fail instead of leaking.
     */
    private val sessionBypass: StateFlow<Boolean>,
    // See [OkHttpClientFactoryForRelays]; null on Android.
    dispatcherExecutor: ExecutorService? = null,
) : IHttpClientManager {
    val factory = OkHttpClientFactoryForRelays(userAgent, dns, onionCache, dispatcherExecutor)

    // Both flows and the getters below read through these, so a dial sees the client for the route
    // as it is now even before a flow's collector has caught up (see [LatestClient]).
    private val proxiedClients = LatestClient<Pair<Int?, Boolean?>> { (port, mobile) -> factory.buildHttpClient(port, mobile) }
    private val directClients = LatestClient<Boolean?> { mobile -> factory.buildHttpClient(mobile) }

    private fun torRouteClient(
        port: Int?,
        mobile: Boolean?,
        bypass: Boolean,
    ) = if (port == null && bypass) directClients.get(mobile) else proxiedClients.get(port to mobile)

    private fun currentProxiedClient() = torRouteClient(proxyPortProvider.value, isMobileDataProvider.value, sessionBypass.value)

    private fun currentDirectClient() = directClients.get(isMobileDataProvider.value)

    /** Emits when the proxied route changes, for whatever must reconnect on it. */
    val defaultHttpClient: StateFlow<OkHttpClient> =
        combine(proxyPortProvider, isMobileDataProvider, sessionBypass) { proxy, mobile, bypass ->
            torRouteClient(proxy, mobile, bypass)
        }.stateIn(
            scope,
            SharingStarted.WhileSubscribed(1000),
            currentProxiedClient(),
        )

    /** Emits when the direct route changes (the metered flag's timeouts). */
    val defaultHttpClientWithoutProxy: StateFlow<OkHttpClient> =
        isMobileDataProvider
            .map { mobile ->
                directClients.get(mobile)
            }.stateIn(
                scope,
                SharingStarted.WhileSubscribed(1000),
                currentDirectClient(),
            )

    fun getCurrentProxy(): Proxy? = currentProxiedClient().proxy

    override fun getCurrentProxyPort(useProxy: Boolean): Int? =
        if (useProxy) {
            (getCurrentProxy()?.address() as? InetSocketAddress)?.port
        } else {
            null
        }

    override fun getHttpClient(useProxy: Boolean): OkHttpClient =
        if (useProxy) {
            currentProxiedClient()
        } else {
            currentDirectClient()
        }
}
