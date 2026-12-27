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

import com.vitorpamplona.amethyst.commons.tor.TorSettingsFlow
import com.vitorpamplona.amethyst.commons.tor.TorType
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.SurgeDns
import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.EsploraClient
import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.OkHttpEsploraTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The on-chain wallet (the Esplora explorer behind balances, history, withdrawals and on-chain
 * zaps) is wired once at app start, while Tor's port is still unknown. When the wiring picked
 * the money client right then, the wallet dialed the 9050 fallback for the whole session, even
 * with Orbot on another port and the rest of the app reaching it. The transport must pick the
 * client per request, the way the app modules now wire it, so it also follows a port that
 * changes while the app runs.
 */
class MoneyTransportTorPortTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @AfterTest
    fun tearDown() = scope.cancel()

    @Test
    fun explorerDialsTheTorPortSetAfterWiring() {
        val torPort = MutableStateFlow<Int?>(null)
        val manager = DualHttpClientManager("test", torPort, MutableStateFlow(false), EncryptionKeyCache(), scope, SurgeDns(), onionCache = OnionLocationCache())
        val torSettings = TorSettingsFlow(torType = MutableStateFlow(TorType.EXTERNAL), moneyOperationsViaTor = MutableStateFlow(true))
        val builder = RoleBasedHttpClientBuilder(manager, torSettings)

        // Wired before Tor reports a port, as AppModules does at startup.
        val explorer =
            EsploraClient(
                baseUrl = { "https://mempool.space/api" },
                transport = OkHttpEsploraTransport(builder::okHttpClientForMoney),
            )

        // Stands in for Orbot's SOCKS port: it only has to see the connection arrive.
        ServerSocket(0, 50, InetAddress.getLoopbackAddress()).use { first ->
            torPort.value = first.localPort
            assertTrue(explorer.dials(first), "the explorer must dial the Tor port in force now, ${first.localPort}")

            // Tor comes back on another port mid-session (Arti rebinding, the user editing
            // Orbot's port): the next request must take the new one.
            ServerSocket(0, 50, InetAddress.getLoopbackAddress()).use { second ->
                torPort.value = second.localPort
                assertTrue(explorer.dials(second), "after the port moved, the explorer must dial ${second.localPort}")
            }
        }
    }

    /** Runs one explorer request and reports whether it reached [socks]. */
    private fun EsploraClient.dials(socks: ServerSocket): Boolean {
        val dialed = CountDownLatch(1)
        thread(isDaemon = true) {
            try {
                socks.accept().use { dialed.countDown() }
            } catch (_: IOException) {
                // Closed before any dial: the caller's assertion reports it.
            }
        }
        runBlocking { runCatching { tipHeight() } }
        return dialed.await(5, TimeUnit.SECONDS)
    }
}
