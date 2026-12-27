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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.amethyst.commons.devtools.RelayConsoleViewModel
import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocketListener
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.Volatile

/** One frame of a [RelaySession], either way, or a line about the connection itself. */
class SessionFrame(
    val seq: Long,
    val direction: Direction,
    val text: String,
    val atMillis: Long,
) {
    enum class Direction { SENT, RECEIVED, SYSTEM }

    /** The frame's verb (`EVENT`, `EOSE`, `OK`, `AUTH`…), when it is a JSON array that starts with one. Read once. */
    val label: String? by lazy(LazyThreadSafetyMode.PUBLICATION) { if (direction == Direction.SYSTEM) null else RelayConsoleViewModel.labelOf(text) }
}

/**
 * The frames a [RelaySession] or a [RelayWatch] keeps for the assistant, numbered as they come.
 * [cursor] is how far the assistant has read, so each read hands over only what is new. At most
 * [maxFrames] are kept, holding at most [maxChars] of text together: a relay that floods drops the
 * oldest, and [droppedUnread] says how many the assistant never saw.
 */
class FrameLog(
    private val maxFrames: Int,
    private val maxChars: Long = Long.MAX_VALUE,
) {
    // Frames arrive on socket threads while tools read them: one lock over the buffer, and
    // [latest] (the newest sequence number) for waiters, so neither side copies or rescans it.
    private val lock = KmpLock()
    private val buffer = ArrayDeque<SessionFrame>()
    private var nextSeq = 1L
    private var chars = 0L
    private val latest = MutableStateFlow(0L)

    /** The sequence number of the last frame the assistant has been shown. */
    @Volatile var cursor: Long = 0
        private set

    fun append(
        direction: SessionFrame.Direction,
        text: String,
    ) {
        val seq =
            lock.withLock {
                val frame = SessionFrame(nextSeq++, direction, text, TimeUtils.nowMillis())
                buffer.addLast(frame)
                chars += text.length
                // The newest frame always stays, whatever its size.
                while (buffer.size > 1 && (buffer.size > maxFrames || chars > maxChars)) chars -= buffer.removeFirst().text.length
                frame.seq
            }
        latest.update { maxOf(it, seq) }
    }

    /** Every frame still kept, oldest first. */
    fun frames(): List<SessionFrame> = lock.withLock { buffer.toList() }

    /** The frames after [cursor], oldest first. */
    fun unread(): List<SessionFrame> = after(cursor)

    /** The frames after [seq], oldest first. */
    fun after(seq: Long): List<SessionFrame> =
        lock.withLock {
            // Sequence numbers rise by one, so the first frame after [seq] sits at a known offset.
            val first = buffer.firstOrNull()?.seq ?: return emptyList()
            val from = (seq + 1 - first).coerceAtLeast(0).toInt()
            if (from >= buffer.size) emptyList() else buffer.subList(from, buffer.size).toList()
        }

    /** How many frames after [cursor] fell out of the buffer before the assistant read them. */
    fun droppedUnread(): Long =
        lock.withLock {
            val first = buffer.firstOrNull()?.seq ?: return 0
            (first - 1 - cursor).coerceAtLeast(0)
        }

    /** Marks everything up to [seq] as read. */
    fun markRead(seq: Long) {
        if (seq > cursor) cursor = seq
    }

    /** The sequence number of the newest frame: "everything so far". */
    fun lastSeq(): Long = latest.value

    /**
     * Waits up to [timeoutMs] for a frame after [after] that [stop] accepts, or until [isEnded]
     * (checked again whenever [ended] emits); true when one came.
     */
    suspend fun awaitFrame(
        after: Long,
        timeoutMs: Long,
        ended: Flow<*>,
        isEnded: () -> Boolean,
        stop: (SessionFrame) -> Boolean,
    ): Boolean {
        var checked = after
        return withTimeoutOrNull(timeoutMs) {
            var found = false
            while (!found) {
                // Each frame is looked at once, however many arrive while waiting.
                val fresh = after(checked)
                found = fresh.any(stop)
                fresh.lastOrNull()?.let { checked = it.seq }
                if (!found && isEnded()) break
                if (!found) {
                    val seen = checked
                    merge(latest, ended).first { latest.value > seen || isEnded() }
                }
            }
            found
        } ?: false
    }
}

/**
 * A raw WebSocket to one relay that the assistant drives frame by frame, like the Relay Console
 * ([RelayConsoleViewModel]): nothing automatic (no AUTH, no reconnects, no subscription
 * bookkeeping), so what the assistant reads is exactly what the relay sent. The socket comes
 * from the app's [WebsocketBuilder], so a relay the app routes over Tor goes over Tor here too.
 *
 * Every frame gets a sequence number; [cursor] is how far the assistant has read, so each read
 * hands over only what is new. At most [maxFrames] are kept: a relay that floods drops the oldest.
 */
class RelaySession(
    val id: String,
    val relay: NormalizedRelayUrl,
    private val builder: WebsocketBuilder,
    private val maxFrames: Int = MAX_FRAMES,
) {
    enum class State { CONNECTING, OPEN, CLOSED }

    private val log = FrameLog(maxFrames)

    private val _state = MutableStateFlow(State.CONNECTING)
    val state: StateFlow<State> = _state

    /** The last NIP-42 challenge the relay sent, until an AUTH answers it. */
    @Volatile var challenge: String? = null
        private set

    /** The sequence number of the last frame the assistant has been shown. */
    val cursor: Long get() = log.cursor

    @Volatile private var socket: WebSocket? = null

    val openedAtMillis: Long = TimeUtils.nowMillis()

    @Volatile var pingMillis: Int? = null
        private set

    fun open() {
        if (!builder.canConnect(relay)) {
            system("Can't connect yet: the app is waiting for Tor to route ${relay.url}.")
            _state.value = State.CLOSED
            return
        }
        system("Connecting to ${relay.url}")
        val listener =
            object : WebSocketListener {
                override fun onOpen(
                    pingMillis: Int,
                    compression: Boolean,
                ) {
                    this@RelaySession.pingMillis = pingMillis
                    _state.value = State.OPEN
                    system("Connected in ${pingMillis}ms" + if (compression) " (compressed)" else "")
                }

                override suspend fun onMessage(text: String) {
                    if (RelayConsoleViewModel.labelOf(text) == "AUTH") challenge = RelayConsoleViewModel.challengeOf(text)
                    append(SessionFrame.Direction.RECEIVED, text)
                }

                override fun onClosed(
                    code: Int,
                    reason: String,
                ) {
                    _state.value = State.CLOSED
                    system("Closed: $code $reason".trim())
                }

                override fun onFailure(
                    t: Throwable,
                    code: Int?,
                    response: String?,
                ) {
                    _state.value = State.CLOSED
                    system("Failed: " + listOfNotNull(code?.toString(), t.message, response).joinToString(" "))
                }
            }
        socket = builder.build(relay, listener).also { it.connect() }
    }

    /** Every frame still kept, oldest first. */
    fun frames(): List<SessionFrame> = log.frames()

    /** Waits up to [timeoutMs] for the socket to open or fail; the state it ended in. */
    suspend fun awaitConnected(timeoutMs: Long): State = withTimeoutOrNull(timeoutMs) { _state.first { it != State.CONNECTING } } ?: _state.value

    /** Writes [text] on the socket as it is. False when the socket isn't open. */
    fun send(text: String): Boolean {
        if (_state.value != State.OPEN) return false
        val sent = socket?.send(text) == true
        if (sent) {
            append(SessionFrame.Direction.SENT, text)
            if (RelayConsoleViewModel.labelOf(text) == "AUTH") challenge = null
        }
        return sent
    }

    fun close() {
        socket?.disconnect()
        socket = null
        if (_state.value != State.CLOSED) {
            _state.value = State.CLOSED
            system("Closed by the assistant")
        }
    }

    /** The frames after [cursor], oldest first. */
    fun unread(): List<SessionFrame> = log.unread()

    /** Marks everything up to [seq] as read. */
    fun markRead(seq: Long) = log.markRead(seq)

    /**
     * Waits up to [timeoutMs] for a frame after [after] that [stop] accepts, or for the socket to
     * close; true when one came.
     */
    suspend fun awaitFrame(
        after: Long,
        timeoutMs: Long,
        stop: (SessionFrame) -> Boolean,
    ): Boolean = log.awaitFrame(after, timeoutMs, _state, { _state.value == State.CLOSED }, stop)

    /** The sequence number of the newest frame: "everything so far". */
    fun lastSeq(): Long = log.lastSeq()

    private fun system(text: String) = log.append(SessionFrame.Direction.SYSTEM, text)

    private fun append(
        direction: SessionFrame.Direction,
        text: String,
    ) = log.append(direction, text)

    companion object {
        const val MAX_FRAMES = 2_000
    }
}

/**
 * The assistant's open [RelaySession]s, by id, at most [max] at a time, and its [watches] on the
 * app's own pool. [closeAll] ends both when the assistant goes away.
 */
class RelaySessions(
    private val max: Int = MAX_SESSIONS,
    val watches: RelayWatches = RelayWatches(),
) {
    /** Guards [sessions] and [counter]. */
    private val opening = KmpLock()
    private val sessions = HashMap<String, RelaySession>()
    private var counter = 0L

    // Tool calls may run in parallel: the limit holds across them.

    fun all(): List<RelaySession> = opening.withLock { sessions.values.toList() }.sortedBy { it.id.drop(1).toLongOrNull() ?: 0 }

    operator fun get(id: String?): RelaySession? = id?.trim()?.let { opening.withLock { sessions[it] } }

    /** Opens a new session to [relay], or null when [max] are open already. */
    fun open(
        relay: NormalizedRelayUrl,
        builder: WebsocketBuilder,
    ): RelaySession? {
        val session =
            opening.withLock {
                // At the limit, sessions that already closed make room (their last frames are lost then).
                if (sessions.size >= max) sessions.values.filter { it.state.value == RelaySession.State.CLOSED }.forEach { sessions.remove(it.id) }
                if (sessions.size >= max) return null
                RelaySession("s" + (++counter), relay, builder).also { sessions[it.id] = it }
            }
        session.open()
        return session
    }

    fun close(id: String): Boolean {
        val session = opening.withLock { sessions.remove(id) } ?: return false
        session.close()
        return true
    }

    /** Closes every raw session; the watches go on. */
    fun closeSessions() {
        opening.withLock { sessions.keys.toList() }.forEach(::close)
    }

    /** Closes every raw session and stops every watch. */
    fun closeAll() {
        closeSessions()
        watches.stopAll()
    }

    companion object {
        const val MAX_SESSIONS = 6
    }
}
