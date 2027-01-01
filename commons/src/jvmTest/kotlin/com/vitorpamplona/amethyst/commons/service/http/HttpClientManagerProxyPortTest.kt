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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import java.net.InetSocketAddress
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

/**
 * A caller that dials the moment Tor's SOCKS port appears must get a client routed through that
 * port. The relay pool waits for [DualHttpClientManagerForRelays.defaultHttpClient] to emit, but a
 * side client (the trust network's sync) asks [IHttpClientManager.getHttpClient] directly. When
 * that read the flow's last value, it got the client built before the port existed, pointed at the
 * 9050 fallback where nothing listens: "Connection refused (connect failed)" on every desktop
 * cold start that synced the trust network while Tor bootstrapped.
 */
class HttpClientManagerProxyPortTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @AfterTest
    fun tearDown() = scope.cancel()

    private val torPort = MutableStateFlow<Int?>(null)
    private val mobile = MutableStateFlow<Boolean?>(false)

    private val bypass = MutableStateFlow(false)

    private fun relayManager() = DualHttpClientManagerForRelays("test", torPort, mobile, scope, SurgeDns(), OnionLocationCache(), bypass)

    private fun OkHttpClient.proxyPort() = (proxy?.address() as? InetSocketAddress)?.port

    @Test
    fun relayClientsFollowTheTorPortAtOnce() {
        val manager = relayManager()
        assertEquals(OkHttpClientFactoryForRelays.DEFAULT_SOCKS_PORT, manager.getHttpClient(true).proxyPort(), "no port yet: the dead fallback")

        torPort.value = 17392
        assertEquals(17392, manager.getHttpClient(true).proxyPort(), "a dial right after Tor's port appears")
        assertEquals(17392, manager.getCurrentProxyPort(true))

        torPort.value = 17393
        assertEquals(17393, manager.getHttpClient(true).proxyPort(), "a dial right after Tor moved port")
        assertSame(manager.getHttpClient(true), manager.getHttpClient(true), "one client per port, not one per call")
    }

    @Test
    fun relaysGoDirectOnlyWhenTheUserChoseToGoOnWithoutTor() {
        val manager = relayManager()

        // "Use regular connection" in the "Tor isn't connecting" prompt. The relays used to keep the
        // dead fallback proxy, so the button changed nothing.
        bypass.value = true
        assertNull(manager.getHttpClient(true).proxy, "Tor is down and the user agreed to go without it")
        assertSame(manager.getHttpClient(false), manager.getHttpClient(true))

        torPort.value = 17392
        assertEquals(17392, manager.getHttpClient(true).proxyPort(), "a Tor that works is used")

        torPort.value = null
        bypass.value = false
        assertEquals(OkHttpClientFactoryForRelays.DEFAULT_SOCKS_PORT, manager.getHttpClient(true).proxyPort(), "never direct without the user's word")
    }

    @Test
    fun choosingToGoWithoutTorChangesTheRouteRelaysWaitOn() =
        runBlocking {
            val manager = relayManager()
            val before = manager.defaultHttpClient.first()

            bypass.value = true

            // RelayProxyClientConnector re-dials the held relays when this emits a new client.
            val after = withTimeout(5_000) { manager.defaultHttpClient.first { it !== before } }
            assertNull(after.proxy)
        }

    @Test
    fun generalClientsFollowTheTorPortAtOnce() {
        val manager = DualHttpClientManager("test", torPort, mobile, EncryptionKeyCache(), scope, SurgeDns(), onionCache = OnionLocationCache())

        torPort.value = 17392
        assertEquals(17392, manager.getHttpClient(true).proxyPort(), "a request right after Tor's port appears")
        assertEquals(17392, manager.getCurrentProxyPort(true))
        assertSame(manager.getHttpClient(true), manager.getHttpClient(true), "one client per port, not one per call")
    }
}
