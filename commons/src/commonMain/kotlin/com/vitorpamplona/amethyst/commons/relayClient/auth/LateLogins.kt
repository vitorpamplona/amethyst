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
package com.vitorpamplona.amethyst.commons.relayClient.auth

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.auth.RelayAuthSnapshot
import com.vitorpamplona.quartz.nip01Core.relay.client.listeners.RelayConnectionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.IRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.Message
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.OkMessage
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip42RelayAuth.RelayAuthEvent
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Gets an account that shows up late logged in to its relays: every account shares one connection
 * per relay, and a relay asks for a login only while nobody on the connection has one. After an
 * account switch the new account's DM request is therefore answered with an empty EOSE instead of a
 * challenge, and its inbox stays empty until the relay happens to reconnect.
 *
 * The connection is opened anew rather than given a second login: strfry refuses that ("already
 * authenticated"), and a request the relay already answered would not be sent again. The new
 * connection replays every request.
 */
internal class LateLogins(
    private val client: INostrClient,
    private val isFirstParty: (Account, NormalizedRelayUrl) -> Boolean,
) {
    /** How the accounts fared on a relay's connection, which its [challenge] stands for. */
    private data class ConnectionLogins(
        val challenge: String?,
        /** Accounts registered when the challenge was answered, whether or not they were allowed to log in. */
        val asked: Set<HexKey> = emptySet(),
        /** The account of each AUTH the relay has not answered yet, by event id. */
        val pending: Map<HexKey, HexKey> = emptyMap(),
        /** Accounts the relay let in. */
        val accepted: Set<HexKey> = emptySet(),
    )

    private val connections = MutableStateFlow<Map<NormalizedRelayUrl, ConnectionLogins>>(emptyMap())
    private val registered = MutableStateFlow<List<ScreenAuthAccount>>(emptyList())
    private var job: Job? = null

    private val authAnswers =
        object : RelayConnectionListener {
            override suspend fun onIncomingMessage(
                relay: IRelayClient,
                msgStr: String,
                msg: Message,
            ) {
                if (msg is OkMessage) answered(relay.url, msg)
            }
        }

    init {
        // Before the RelayAuthenticator adds its own listener: listeners run in order, and once its
        // state says a login is over, the record here must already say whose it was.
        client.addConnectionListener(authAnswers)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun start(
        scope: CoroutineScope,
        authStates: StateFlow<Map<NormalizedRelayUrl, RelayAuthSnapshot>>,
    ) {
        job =
            scope.launch {
                registered
                    .flatMapLatest { screens ->
                        // A relay list may load, or change, after its account registered.
                        val relayLists = screens.map { it.account.trustedRelays.flow }
                        combine(relayLists + authStates + connections) { }
                    }.collect {
                        try {
                            reconnectWhereNeeded(authStates.value)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            // One relay's failure must not end this for the rest of the session.
                            Log.w("LateLogins", "Could not reconnect for a late login", e)
                        }
                    }
            }
    }

    fun destroy() {
        client.removeConnectionListener(authAnswers)
        job?.cancel()
    }

    fun register(screen: ScreenAuthAccount) = registered.update { it + screen }

    fun unregister(screen: ScreenAuthAccount) = registered.update { it - screen }

    /** [accounts] have their turn at [challenge]: the start of a connection's record. */
    fun asked(
        relay: NormalizedRelayUrl,
        challenge: String?,
        accounts: List<HexKey>,
    ) = connections.update { all ->
        val current = all[relay]?.takeIf { it.challenge == challenge } ?: ConnectionLogins(challenge)
        all + (relay to current.copy(asked = current.asked + accounts))
    }

    /** [auths], the accounts' answers to [challenge], are about to go out. */
    fun answering(
        relay: NormalizedRelayUrl,
        challenge: String?,
        auths: List<RelayAuthEvent>,
    ) = update(relay, challenge) { logins -> logins.copy(pending = logins.pending + auths.associate { it.id to it.pubKey }) }

    private fun answered(
        relay: NormalizedRelayUrl,
        msg: OkMessage,
    ) {
        val current = connections.value[relay] ?: return
        val account = current.pending[msg.eventId] ?: return
        update(relay, current.challenge) {
            it.copy(pending = it.pending - msg.eventId, accepted = if (msg.success) it.accepted + account else it.accepted)
        }
    }

    /** Changes [relay]'s record if it is still [challenge]'s: a slow signer may answer for a connection that is gone. */
    private fun update(
        relay: NormalizedRelayUrl,
        challenge: String?,
        change: (ConnectionLogins) -> ConnectionLogins,
    ) = connections.update { all ->
        val current = all[relay]?.takeIf { it.challenge == challenge } ?: return@update all
        all + (relay to change(current))
    }

    private fun reconnectWhereNeeded(states: Map<NormalizedRelayUrl, RelayAuthSnapshot>) {
        val screens = registered.value
        val present = screens.mapTo(HashSet()) { it.account.pubKey }
        val onScreen = screens.filter { !it.inBackground && it.account.signer.isWriteable() }.map { it.account }
        connections.value.forEach { (relay, logins) ->
            // Only an account's login is worth replacing. A signer's client key alone may be waiting for
            // a signature on this very connection.
            if (logins.accepted.isEmpty()) return@forEach
            val state = states[relay]
            if (state == null || state.successCount == 0 || state.inFlight) return@forEach
            // Forgotten first, so one connection is given up once; the next challenge starts a new record.
            if (onScreen.any { needsNewConnection(it, relay, logins, present) } && forget(relay, logins)) reconnect(relay)
        }
    }

    /**
     * True when [account] came after the login on [relay]'s connection, or lost it to an account that
     * has left since: screens overlap for a moment during a switch, and strfry lets only the first one
     * in. An account refused while the other one stays is left so, or the two would take turns forever.
     */
    private fun needsNewConnection(
        account: Account,
        relay: NormalizedRelayUrl,
        logins: ConnectionLogins,
        present: Set<HexKey>,
    ): Boolean {
        if (account.pubKey in logins.accepted) return false
        val cameLate = account.pubKey !in logins.asked
        val winnerLeft = logins.accepted.any { it !in present }
        return (cameLate || winnerLeft) && (relay in account.trustedRelays.flow.value || isFirstParty(account, relay))
    }

    /** Drops [relay]'s record, unless it changed since [seen] was read (the change brings us back here). */
    private fun forget(
        relay: NormalizedRelayUrl,
        seen: ConnectionLogins,
    ): Boolean {
        while (true) {
            val all = connections.value
            if (all[relay] != seen) return false
            if (connections.compareAndSet(all, all - relay)) return true
        }
    }

    private fun reconnect(relay: NormalizedRelayUrl) {
        Log.d("LateLogins") { "Reconnecting ${relay.url}: logged in as another account" }
        client.getOrCreateRelay(relay).run {
            disconnect("another account logs in")
            connect()
        }
    }
}
