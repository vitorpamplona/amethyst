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
package com.vitorpamplona.amethyst.commons.model.nip46Signer

import com.vitorpamplona.amethyst.commons.connectedApps.nip46.InMemoryNip46ClientStore
import com.vitorpamplona.amethyst.commons.connectedApps.nip46.Nip46ClientStore
import com.vitorpamplona.amethyst.commons.connectedApps.signers.InMemoryNostrSignerPermissionStore
import com.vitorpamplona.amethyst.commons.connectedApps.signers.NostrSignerPermissionLedger
import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.listeners.RelayConnectionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.IRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.Message
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.Command
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.ReqCmd
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.server.NostrServer
import com.vitorpamplona.quartz.nip01Core.relay.server.inprocess.InProcessWebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocketListener
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.store.sqlite.EventStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.test.fail
import kotlin.time.TimeSource

/**
 * In-process relays (one server per url, anything else never connects) and the stores an account's
 * [Nip46SignerState] needs, for tests that pair Amethyst's own client with Amethyst's own signer.
 */
internal class Nip46SignerTestNet(
    relays: List<NormalizedRelayUrl>,
    val acceptsSignerTraffic: Boolean = true,
    val clientStore: Nip46ClientStore = InMemoryNip46ClientStore(),
) {
    private object NeverConnects : WebSocket {
        override fun needsReconnect() = false

        override fun connect() {}

        override fun disconnect() {}

        override fun send(msg: String) = false
    }

    val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    val servers = relays.associateWith { NostrServer(EventStore(null)) }
    val client =
        NostrClient(
            object : WebsocketBuilder {
                override fun build(
                    url: NormalizedRelayUrl,
                    out: WebSocketListener,
                ) = servers[url]?.let { InProcessWebSocket(it, out) } ?: NeverConnects
            },
            scope,
        )
    val identity = NostrSignerInternal(KeyPair())
    val ledger = NostrSignerPermissionLedger(InMemoryNostrSignerPermissionStore())

    /** What the client sent each relay, in order. */
    private val sent = ConcurrentHashMap<NormalizedRelayUrl, ConcurrentLinkedQueue<Command>>()

    /** Everything the client did on the wire, both ways, for [withinOrWireLog]. */
    private val wire = ConcurrentLinkedQueue<String>()
    private val started = TimeSource.Monotonic.markNow()

    private fun note(
        relay: IRelayClient,
        what: String,
    ) {
        wire.add("${started.elapsedNow().inWholeMilliseconds} ms ${relay.url.url} ${what.take(200)}")
    }

    init {
        client.addConnectionListener(
            object : RelayConnectionListener {
                override fun onConnecting(relay: IRelayClient) = note(relay, "connecting")

                override fun onDisconnected(relay: IRelayClient) = note(relay, "disconnected")

                override suspend fun onIncomingMessage(
                    relay: IRelayClient,
                    msgStr: String,
                    msg: Message,
                ) = note(relay, "<- $msgStr")

                override fun onSent(
                    relay: IRelayClient,
                    cmdStr: String,
                    cmd: Command,
                    success: Boolean,
                ) {
                    note(relay, "${if (success) "->" else "-> (not sent)"} $cmdStr")
                    if (success) sent.getOrPut(relay.url) { ConcurrentLinkedQueue() }.add(cmd)
                }
            },
        )
    }

    /** Every command the client sent [relay] so far, in order; failed sends are left out. */
    fun sentTo(relay: NormalizedRelayUrl): List<Command> = sent[relay]?.toList().orEmpty()

    /**
     * [block]'s result, failing with everything that crossed the wire when it takes over [timeoutMs]: these
     * messages are ephemeral, so a timeout alone never says which of them was lost, or where.
     */
    suspend fun <T : Any> withinOrWireLog(
        timeoutMs: Long,
        block: suspend () -> T,
    ): T = withTimeoutOrNull(timeoutMs) { block() } ?: fail("Nothing after $timeoutMs ms. The wire:\n" + wire.joinToString("\n"))

    /**
     * Waits until the client has sent [relay] a REQ for events p-tagging [pubKey], as a
     * `nostrconnect://` app's subscription to its code. The app and the signer share [client] and
     * so one connection per relay, whose relay reads it in order: whatever the signer sends there
     * afterwards reaches the relay after that REQ.
     */
    suspend fun awaitSubscribed(
        relay: NormalizedRelayUrl,
        pubKey: HexKey,
    ) = withTimeout(10_000) {
        while (sentTo(relay).none { cmd -> cmd is ReqCmd && cmd.filters.any { pubKey in it.tags?.get("p").orEmpty() } }) delay(10)
    }

    fun signerState(
        inbox: Set<NormalizedRelayUrl>,
        settings: AccountSettings = AccountSettings(identity.keyPair),
        consent: Nip46ConsentPrompter = Nip46ConsentPrompter.Unanswered,
    ) = Nip46SignerState(
        signer = identity,
        client = client,
        ledger = ledger,
        clientStore = clientStore,
        inboxRelays = MutableStateFlow(inbox),
        scope = scope,
        settings = settings,
        consent = consent,
        relayAcceptsSignerTraffic = { acceptsSignerTraffic },
    )

    fun close() {
        scope.cancel()
        servers.values.forEach { it.close() }
    }
}
