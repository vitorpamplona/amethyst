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

import com.vitorpamplona.amethyst.commons.relays.checkup.Nip11Answer
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckupSubject
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.eventsync.EventCopier
import com.vitorpamplona.geode.InProcessRelays
import com.vitorpamplona.geode.RelayEngine
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.auth.RelayAuthenticator
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.EventCmd
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.IRelayPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.PassThroughPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.PolicyResult
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocketListener
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip57Zaps.PrivateZapEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.nip77Negentropy.NegentropySettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/*
 * Shared rig of the relay tools' live tests (Move, the Checkup holder, the engine paths): geode
 * relays in-process, one hub per relay when it needs its own policy, and relays that are down or
 * never answer. No test here touches the network.
 */

fun relayUrl(port: Int): NormalizedRelayUrl = RelayUrlNormalizer.normalize("ws://127.0.0.1:$port/")

/** How the rig answers a dial to one relay. */
enum class RelayMode {
    /** Geode answers. */
    UP,

    /** The connection is refused right away. */
    DEAD,

    /** The socket never opens and never fails: a relay that hangs. */
    HANGING,
}

class RelayRig : AutoCloseable {
    val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val hubs = ConcurrentHashMap<NormalizedRelayUrl, InProcessRelays>()
    private val defaultHub = InProcessRelays()
    val modes = ConcurrentHashMap<NormalizedRelayUrl, RelayMode>()

    val router =
        object : WebsocketBuilder {
            override fun build(
                url: NormalizedRelayUrl,
                out: WebSocketListener,
            ): WebSocket =
                when (modes[url] ?: RelayMode.UP) {
                    RelayMode.UP -> hubOf(url).build(url, out)
                    RelayMode.DEAD -> DeadSocket(out)
                    RelayMode.HANGING -> HangingSocket()
                }
        }

    fun hubOf(url: NormalizedRelayUrl) = hubs[url] ?: defaultHub

    /** Gives [relay] its own policy, built per connection. Call before anything connects to it. */
    fun policy(
        relay: NormalizedRelayUrl,
        policy: () -> IRelayPolicy,
    ) {
        hubs[relay] = InProcessRelays(defaultPolicy = policy)
    }

    /** [relay] refuses every NEG-OPEN, as a relay without NIP-77 does. */
    fun withoutNip77(relay: NormalizedRelayUrl) {
        hubs[relay] = InProcessRelays(negentropySettings = NegentropySettings(maxSessionsPerConnection = 0))
    }

    fun engine(relay: NormalizedRelayUrl): RelayEngine = hubOf(relay).getOrCreate(relay)

    suspend fun seed(
        relay: NormalizedRelayUrl,
        events: List<Event>,
    ) = events.forEach { engine(relay).store.insert(it) }

    suspend fun count(
        relay: NormalizedRelayUrl,
        filter: Filter,
    ): Int = engine(relay).store.count(filter)

    /** Waits up to [timeoutMs] for [relay] to hold [expected] events of [filter]; returns what it holds. */
    suspend fun awaitCount(
        relay: NormalizedRelayUrl,
        filter: Filter,
        expected: Int,
        timeoutMs: Long = 20_000,
    ): Int =
        withTimeoutOrNull(timeoutMs) {
            while (count(relay, filter) < expected) delay(25)
            count(relay, filter)
        } ?: count(relay, filter)

    fun client(): INostrClient = NostrClient(router, scope)

    override fun close() {
        scope.cancel()
        hubs.values.forEach { it.close() }
        defaultHub.close()
    }

    private class DeadSocket(
        private val out: WebSocketListener,
    ) : WebSocket {
        override fun needsReconnect() = true

        override fun connect() = out.onFailure(IOException("Connection refused"), null, "Connection refused")

        override fun disconnect() {}

        override fun send(msg: String) = false
    }

    private class HangingSocket : WebSocket {
        override fun needsReconnect() = false

        override fun connect() {}

        override fun disconnect() {}

        override fun send(msg: String) = false
    }
}

/** A relay that refuses every EVENT with [reason]. */
class RefuseWrites(
    private val reason: String,
    private val kinds: Set<Int>? = null,
) : PassThroughPolicy() {
    override fun accept(cmd: EventCmd): PolicyResult<EventCmd> = if (kinds == null || cmd.event.kind in kinds) PolicyResult.Rejected(reason) else PolicyResult.Accepted(cmd)
}

/** A signer that holds a key but refuses to sign anything, as a locked remote signer does. */
open class RefusingSigner(
    private val inner: NostrSignerInternal,
) : NostrSigner(inner.pubKey) {
    override fun isWriteable() = true

    override suspend fun <T : Event> sign(
        createdAt: Long,
        kind: Int,
        tags: Array<Array<String>>,
        content: String,
    ): T = throw IllegalStateException("signer locked")

    override suspend fun nip04Encrypt(
        plaintext: String,
        toPublicKey: HexKey,
    ) = inner.nip04Encrypt(plaintext, toPublicKey)

    override suspend fun nip04Decrypt(
        ciphertext: String,
        fromPublicKey: HexKey,
    ) = inner.nip04Decrypt(ciphertext, fromPublicKey)

    override suspend fun nip44Encrypt(
        plaintext: String,
        toPublicKey: HexKey,
    ) = inner.nip44Encrypt(plaintext, toPublicKey)

    override suspend fun nip44Decrypt(
        ciphertext: String,
        fromPublicKey: HexKey,
    ) = inner.nip44Decrypt(ciphertext, fromPublicKey)

    override suspend fun decryptZapEvent(event: ZapRequestEvent): PrivateZapEvent = inner.decryptZapEvent(event)

    override suspend fun deriveKey(nonce: HexKey) = inner.deriveKey(nonce)

    override suspend fun signPsbt(psbtHex: String) = inner.signPsbt(psbtHex)

    override fun hasForegroundSupport() = true
}

/** Signs, counting how often it was asked: what a user with a remote signer would have to approve. */
class CountingSigner(
    private val inner: NostrSignerInternal,
) : RefusingSigner(inner) {
    val asked = AtomicInteger()

    override suspend fun <T : Event> sign(
        createdAt: Long,
        kind: Int,
        tags: Array<Array<String>>,
        content: String,
    ): T {
        asked.incrementAndGet()
        return inner.sign(createdAt, kind, tags, content)
    }
}

/**
 * The account as the Checkup engine sees it, over a [RelayRig]. Every field is mutable so a test
 * can change the lists or the app's knowledge between runs.
 */
class TestSubject(
    private val rig: RelayRig,
    /** Signs logins; the user's own signer may refuse ([RefusingSigner]) without stopping them. */
    val keys: NostrSignerInternal = NostrSignerInternal(KeyPair()),
    override val signer: NostrSigner = keys,
) : RelayCheckupSubject {
    val lists = ConcurrentHashMap<RelayRole, List<NormalizedRelayUrl>>()
    val latest = ConcurrentHashMap<Int, Event>()
    val nips = ConcurrentHashMap<NormalizedRelayUrl, List<String>>()
    val infos = ConcurrentHashMap<NormalizedRelayUrl, Nip11RelayInformation>()
    val kinds = ConcurrentHashMap<HexKey, Int>()

    @Volatile
    var own: List<Event> = emptyList()

    override val pubKey: HexKey = keys.pubKey

    override fun relaysIn(role: RelayRole) = lists[role].orEmpty()

    /** Lists that refuse to save, as a signer that says no would. */
    val unsaveable = ConcurrentHashMap.newKeySet<RelayRole>()

    override suspend fun saveLists(lists: Map<RelayRole, List<NormalizedRelayUrl>>): Set<RelayRole> = lists.filterKeys { it !in unsaveable }.onEach { (role, relays) -> this.lists[role] = relays }.keys

    override fun isBlocked(relay: NormalizedRelayUrl) = false

    override fun canDial(relay: NormalizedRelayUrl) = true

    override fun crawlClient(): INostrClient {
        val client = rig.client()
        RelayAuthenticator(client, rig.scope) { _, template, _ -> listOf(keys.sign(template)) }
        return client
    }

    override fun anonymousClient(): INostrClient = rig.client()

    override suspend fun relayInfo(relay: NormalizedRelayUrl) = Nip11Answer(infos[relay] ?: Nip11RelayInformation(supported_nips = nips[relay]), null)

    override fun latestOwn(kind: Int): Event? = latest[kind]

    override suspend fun ownCopy(filter: Filter): List<Event> = own.filter { filter.match(it) }

    override suspend fun knownKindOf(id: HexKey): Int? = kinds[id]

    suspend fun note(
        text: String,
        at: Long,
        kind: Int = 1,
        tags: Array<Array<String>> = emptyArray(),
    ): Event = keys.sign(eventTemplate<Event>(kind, text, at) { tags.forEach { add(it) } })
}

/**
 * An [EventCopier] for in-process relays, which answer in milliseconds: a dead source or a relay
 * without NIP-77 is given up after a second instead of the app's real-network 30 s and 20 s.
 */
internal fun fastCopier(clientBuilder: () -> INostrClient) = EventCopier(clientBuilder, relayTimeoutMs = 1_500L, negentropyIdleMs = 1_000L)
