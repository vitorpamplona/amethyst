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
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * The frames the app's own relay pool exchanges with one relay, both ways, as they happen: what
 * the Relay Console shows for its private socket, but for the app's real connection.
 *
 * Listens only while [record] runs, since a listener that reads messages takes the client off its
 * fast path for every EVENT, from every relay: a screen records while the log is in view and
 * not [paused], and cancels it otherwise. Frames wait in a bounded queue on the relay's thread and
 * reach [frames] in one batch every [flushMillis], so a burst costs one list copy and one redraw,
 * not one per frame. Keeps the last [maxFrames].
 */
@Stable
@OptIn(ExperimentalAtomicApi::class)
class RelayTrafficLog(
    val relay: NormalizedRelayUrl,
    private val maxFrames: Int = RelayConsoleViewModel.MAX_FRAMES,
    private val flushMillis: Long = FLUSH_MS,
) : RelayConnectionListener {
    private val _frames = MutableStateFlow<PersistentList<ConsoleFrame>>(persistentListOf())
    val frames: StateFlow<ImmutableList<ConsoleFrame>> = _frames

    private val _paused = MutableStateFlow(false)

    /** The reader stopped the log to look at it; the screen stops [record] while it is set. */
    val paused: StateFlow<Boolean> = _paused

    private val nextId = AtomicLong(0)

    /** Where the listener drops frames while [record] runs; null otherwise, and frames are ignored. */
    @Volatile
    private var inbox: Channel<ConsoleFrame>? = null

    /**
     * Listens to [client] and fills [frames] until cancelled, then stops listening. Run it from
     * the composition (a `LaunchedEffect`) so leaving the screen or the tab ends it.
     */
    suspend fun record(client: INostrClient) {
        val queue = Channel<ConsoleFrame>(maxFrames, BufferOverflow.DROP_OLDEST)
        inbox = queue
        client.addConnectionListener(this)
        // Taken off the queue but not shown yet: a pause during the wait below must not lose it.
        var pending: ConsoleFrame? = null
        try {
            while (true) {
                pending = queue.receive()
                // Let the rest of the burst arrive, then publish it in one go.
                delay(flushMillis)
                val first = pending
                pending = null
                publish(first, queue)
            }
        } finally {
            client.removeConnectionListener(this)
            inbox = null
            (pending ?: queue.tryReceive().getOrNull())?.let { publish(it, queue) }
            queue.close()
        }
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

    /** Runs on the relay's thread: no list work here, just a non-blocking hand-off. */
    private fun append(
        direction: FrameDirection,
        text: String,
        label: String?,
        system: ConsoleSystemEvent? = null,
    ) {
        if (_paused.value) return
        val queue = inbox ?: return
        queue.trySend(ConsoleFrame(nextId.fetchAndAdd(1), direction, text, TimeUtils.nowMillis(), label, system))
    }

    private fun publish(
        first: ConsoleFrame,
        queue: Channel<ConsoleFrame>,
    ) {
        val batch = ArrayList<ConsoleFrame>()
        batch.add(first)
        while (true) batch.add(queue.tryReceive().getOrNull() ?: break)
        _frames.update { current ->
            val next = current.addingAll(batch)
            if (next.size > maxFrames) next.subList(next.size - maxFrames, next.size).toPersistentList() else next
        }
    }

    companion object {
        /** How long frames gather before the list updates: fast enough to read as live. */
        const val FLUSH_MS = 150L
    }
}
