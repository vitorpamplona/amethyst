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
@file:OptIn(ExperimentalWasmJsInterop::class)

package com.vitorpamplona.amethyst.web

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import com.vitorpamplona.amethyst.commons.relayClient.RelayDialParking
import com.vitorpamplona.amethyst.commons.relayClient.connectionlimit.ConnectionLimit
import com.vitorpamplona.amethyst.commons.relayClient.connectionlimit.RelayPriorities
import com.vitorpamplona.amethyst.commons.relayClient.connectionlimit.RelaySocketBudget
import com.vitorpamplona.amethyst.commons.relayClient.connectionlimit.SignInRelays
import com.vitorpamplona.amethyst.commons.relayClient.connectionlimit.SocketGauge
import com.vitorpamplona.amethyst.commons.relayClient.connectionlimit.withSignIns
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.await
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny
import kotlin.js.Promise
import kotlin.js.js

/**
 * The browser's limit on the page's WebSockets: what it is, which relays get them ([budget]), and the
 * notice that tells the user. Brave stops a site at 30 while its Shields block fingerprinting, Firefox at
 * 200 (a setting), Chromium at 255.
 */
class WebConnectionLimit(
    private val scope: CoroutineScope,
    private val store: DataStore<Preferences>,
    parking: RelayDialParking,
    client: () -> INostrClient,
) {
    val budget =
        RelaySocketBudget(
            gauge = PageSockets,
            scope = scope,
            cause = ::causeOf,
            isOnline = ::isOnline,
            isUsable = parking::canDial,
            isProven = parking::isGoodBet,
            answers = { answersWithoutSocket(it.url) },
            isWanted = { it in client().availableRelaysFlow().value },
            hasUnsent = { client().activeOutboxCache(it).isNotEmpty() },
            redial = { relays ->
                val pool = client()
                relays.forEach(pool::resetBackoff)
                pool.reconnect(onlyIfChanged = true, ignoreRetryDelays = false)
            },
        )

    init {
        countPageSockets(budget::placeFreed)
    }

    val limit: StateFlow<ConnectionLimit?> get() = budget.connectionLimit

    private val dismissedNow = MutableStateFlow(false)

    /** True until the choice is read, so that a closed notice doesn't show for a moment. */
    val noticeDismissed: StateFlow<Boolean> =
        combine(store.data.map { it[DISMISSED] ?: false }, dismissedNow) { before, now -> before || now }
            .stateIn(scope, SharingStarted.Eagerly, true)

    fun dismissNotice() {
        dismissedNow.value = true
        scope.launch { store.edit { it[DISMISSED] = true } }
    }

    /** Told of each sign-in with a remote signer, whose relays come before all others. */
    val signIns = SignInRelays()

    /** Keeps the budget told which relays matter to the user, once there is a limit: the lists cost work to follow. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun follow(priorities: Flow<RelayPriorities>) {
        limit
            .map { it != null }
            .distinctUntilChanged()
            .flatMapLatest { limited -> if (limited) combine(priorities, signIns.flow, RelayPriorities::withSignIns) else emptyFlow() }
            .onEach(budget::setPriorities)
            .launchIn(scope)
    }

    private fun causeOf(limit: Int): ConnectionLimit.Cause =
        when {
            isBrave() && limit <= BRAVE_SHIELDS_AT_MOST -> ConnectionLimit.Cause.BRAVE_SHIELDS
            isDesktopFirefox() -> ConnectionLimit.Cause.FIREFOX_SETTING
            else -> ConnectionLimit.Cause.BROWSER
        }

    private companion object {
        val DISMISSED = booleanPreferencesKey("connection_limit_notice_dismissed")

        /** Brave gives a site 30; what is read can be a few more. Past this it is Chromium's own limit. */
        const val BRAVE_SHIELDS_AT_MOST = 60
    }
}

/** Counts every `WebSocket` of the page: the relays', and those of the audio rooms, which take places too. */
private object PageSockets : SocketGauge {
    override fun inUse(): Int = pageSocketsInUse()

    override fun open(): Int = openPageSockets()

    override fun closing(): Int = closingPageSockets()
}

/**
 * Puts a `WebSocket` in place that notes each one made, until it closed. A closed socket holds its place
 * in the browser until the server answered the close, which only the socket itself knows.
 */
private fun countPageSockets(onClosed: () -> Unit): Unit =
    js(
        """{
            const sockets = new Set()
            globalThis.amethystSockets = sockets
            globalThis.WebSocket = class extends globalThis.WebSocket {
                constructor(...args) {
                    super(...args)
                    sockets.add(this)
                    this.addEventListener('close', () => {
                        sockets.delete(this)
                        onClosed()
                    }, { once: true })
                }
                close(...args) {
                    this.amethystClosedAt ??= performance.now()
                    super.close(...args)
                }
            }
        }""",
    )

private fun pageSocketsInUse(): Int =
    js(
        """(() => {
            let count = 0
            for (const socket of globalThis.amethystSockets) if (socket.readyState !== 3) count++
            return count
        })()""",
    )

private fun openPageSockets(): Int =
    js(
        """(() => {
            let count = 0
            for (const socket of globalThis.amethystSockets) if (socket.readyState === 1) count++
            return count
        })()""",
    )

/** Those closed in the last three seconds: a server that ignores the close keeps its place for a minute. */
private fun closingPageSockets(): Int =
    js(
        """(() => {
            let count = 0
            for (const socket of globalThis.amethystSockets) if (socket.readyState === 2 && performance.now() - socket.amethystClosedAt < 3000) count++
            return count
        })()""",
    )

/** Whether the server of the relay [url] answers a plain request. The page can't read the answer, only that one came. */
private suspend fun answersWithoutSocket(url: String): Boolean =
    try {
        fetchAnything(url.replaceFirst("ws", "http")).await<JsAny?>()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        false
    }

private fun fetchAnything(url: String): Promise<JsAny?> = js("fetch(url, { mode: 'no-cors', cache: 'no-store', credentials: 'omit', signal: AbortSignal.timeout(5000) })")

private fun isBrave(): Boolean = js("!!(globalThis.navigator.brave && globalThis.navigator.brave.isBrave)")

/** Firefox for Android has no `about:config`, and Firefox on an iPhone is Safari inside. */
private fun isDesktopFirefox(): Boolean = js("/Firefox\\//.test(globalThis.navigator.userAgent) && !/Android/.test(globalThis.navigator.userAgent)")
