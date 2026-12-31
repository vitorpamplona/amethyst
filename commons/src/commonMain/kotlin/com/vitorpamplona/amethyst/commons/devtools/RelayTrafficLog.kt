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
package com.vitorpamplona.amethyst.commons.devtools

import androidx.compose.runtime.Stable
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.listeners.RelayConnectionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.IRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.Message
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.Command
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * The frames the app's own relay pool exchanges with one relay, both ways, as they happen: what
 * the Relay Console shows for its private socket, but for the app's real connection. Listens only
 * between [start] and [stop], since a listener that reads messages takes the client off its fast
 * path for every EVENT; a screen starts it when it shows and stops it when it leaves.
 *
 * Keeps the last [maxFrames]. While [paused], frames are dropped instead of recorded, so a reader
 * looking at one holds the log still.
 */
@Stable
@OptIn(ExperimentalAtomicApi::class)
class RelayTrafficLog(
    val relay: NormalizedRelayUrl,
    private val maxFrames: Int = RelayConsoleViewModel.MAX_FRAMES,
) : RelayConnectionListener {
    private val _frames = MutableStateFlow<PersistentList<ConsoleFrame>>(persistentListOf())
    val frames: StateFlow<ImmutableList<ConsoleFrame>> = _frames

    private val _paused = MutableStateFlow(false)
    val paused: StateFlow<Boolean> = _paused

    private val nextId = AtomicLong(0)
    private var client: INostrClient? = null

    fun start(client: INostrClient) {
        if (this.client === client) return
        stop()
        this.client = client
        client.addConnectionListener(this)
    }

    fun stop() {
        client?.removeConnectionListener(this)
        client = null
    }

    fun setPaused(paused: Boolean) {
        _paused.value = paused
    }

    fun clear() {
        _frames.value = persistentListOf()
    }

    override fun onConnecting(relay: IRelayClient) {
        if (relay.url == this.relay) append(FrameDirection.SYSTEM, relay.url.url, null, ConsoleSystemEvent.CONNECTING)
    }

    override fun onConnected(
        relay: IRelayClient,
        pingMillis: Int,
        compressed: Boolean,
    ) {
        if (relay.url == this.relay) {
            append(FrameDirection.SYSTEM, "${pingMillis}ms" + if (compressed) ", deflate" else "", null, ConsoleSystemEvent.CONNECTED)
        }
    }

    override fun onSent(
        relay: IRelayClient,
        cmdStr: String,
        cmd: Command,
        success: Boolean,
    ) {
        if (relay.url != this.relay) return
        if (success) {
            append(FrameDirection.SENT, cmdStr, RelayConsoleViewModel.labelOf(cmdStr))
        } else {
            append(FrameDirection.SYSTEM, cmdStr.take(80), null, ConsoleSystemEvent.SEND_FAILED)
        }
    }

    override suspend fun onIncomingMessage(
        relay: IRelayClient,
        msgStr: String,
        msg: Message,
    ) {
        if (relay.url == this.relay) append(FrameDirection.RECEIVED, msgStr, RelayConsoleViewModel.labelOf(msgStr))
    }

    override fun onDisconnected(relay: IRelayClient) {
        if (relay.url == this.relay) append(FrameDirection.SYSTEM, "", null, ConsoleSystemEvent.CLOSED)
    }

    override fun onCannotConnect(
        relay: IRelayClient,
        errorMessage: String,
    ) {
        if (relay.url == this.relay) append(FrameDirection.SYSTEM, errorMessage, null, ConsoleSystemEvent.FAILED)
    }

    private fun append(
        direction: FrameDirection,
        text: String,
        label: String?,
        system: ConsoleSystemEvent? = null,
    ) {
        if (_paused.value) return
        val frame = ConsoleFrame(nextId.fetchAndAdd(1), direction, text, TimeUtils.nowMillis(), label, system)
        _frames.update { current ->
            val next = current.adding(frame)
            if (next.size > maxFrames) next.removingAt(0) else next
        }
    }
}
