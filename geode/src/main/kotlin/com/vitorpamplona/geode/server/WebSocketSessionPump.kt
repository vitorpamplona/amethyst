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
package com.vitorpamplona.geode.server

import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.EventMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.Message
import com.vitorpamplona.quartz.nip01Core.relay.server.FanoutExecutor
import com.vitorpamplona.quartz.nip01Core.relay.server.NostrServer
import com.vitorpamplona.quartz.nip01Core.relay.server.RelaySession
import com.vitorpamplona.quartz.nip01Core.relay.server.SessionSink
import com.vitorpamplona.quartz.utils.Log
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.websocket.Frame
import io.ktor.websocket.FrameTooBigException
import io.ktor.websocket.ProtocolViolationException
import io.ktor.websocket.readText
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ClosedSendChannelException
import kotlinx.coroutines.channels.consumeEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicLong

/**
 * One websocket: reads its commands into a [RelaySession] and writes the session's frames out,
 * through a queue the frames wait in while the client reads.
 *
 * That queue is the only place a client's unread frames pile up, so Ktor's own channels must be
 * bounded ([MAX_KTOR_FRAMES]): unbounded, they took everything, the queue here never filled, and a
 * client that stopped reading grew until the relay ran out of memory.
 *
 * A client is dropped, never sent a stream with gaps, when
 *  - it takes no frame at all for [SLOW_CLIENT_DEADLINE_MS];
 *  - a stored answer waits for it, and it reads less than [MIN_READ] in a third of that time: the
 *    answer holds a reader that every other client needs;
 *  - [MAX_BACKLOG] is unread.
 *
 * Only the thread reading a stored answer waits for its client ([pace]): it holds one of the store's
 * readers, and nothing else. The threads that write events and deliver live ones never do, as each
 * serves every client.
 */
internal class WebSocketSessionPump(
    private val ws: DefaultWebSocketServerSession,
    /** The thread this connection's live events are delivered on. */
    private val liveExecutor: FanoutExecutor? = null,
    private val slowClientDeadlineMs: Long = SLOW_CLIENT_DEADLINE_MS,
) {
    /** Unlimited, as it then allocates only what it holds; [backlog] is the bound. */
    private val outQueue = Channel<String>(capacity = Channel.UNLIMITED)

    /** What the frames in [outQueue] weigh ([weight]). */
    private val backlog = AtomicLong(0)

    /** What was written to the socket so far, in the same measure. */
    @Volatile private var written = 0L

    /** Set once this client gets nothing more; whoever waits in [pace] then goes. */
    @Volatile private var gone = false

    suspend fun pump(
        server: NostrServer,
        registerSession: (RelaySession) -> Unit,
        unregisterSession: (RelaySession) -> Unit,
        /** Who this socket counts against for per-client limits; see [ClientAddresses]. */
        clientAddress: String? = null,
    ) {
        val writerJob = ws.launch { write() }
        val session = server.connect(Sink(), clientAddress)
        registerSession(session)
        try {
            ws.incoming.consumeEach { frame ->
                if (gone) return@consumeEach
                if (frame is Frame.Text) {
                    session.receive(frame.readText())
                }
            }
        } catch (_: FrameTooBigException) {
            // Ktor has queued the 1009 close already. Rethrowing fails the call, which
            // drops the socket before that frame is written; returning lets Ktor close
            // the session and wait for it.
        } catch (_: ProtocolViolationException) {
            // Same, with the 1002 close.
        } finally {
            gone = true
            outQueue.close()
            writerJob.cancel()
            unregisterSession(session)
            session.close()
        }
    }

    private suspend fun write() {
        try {
            for (json in outQueue) {
                val frame = Frame.Text(json)
                if (!ws.outgoing.trySend(frame).isSuccess) {
                    val sent =
                        withTimeoutOrNull(slowClientDeadlineMs) {
                            ws.outgoing.send(frame)
                            true
                        }
                    if (sent == null) {
                        drop("took no frame in $slowClientDeadlineMs ms")
                        return
                    }
                }
                val weight = weight(json)
                written += weight
                backlog.addAndGet(-weight)
            }
        } catch (_: ClosedSendChannelException) {
            // The socket closed: [pump] ends with it.
        } finally {
            // However this ends, nobody reads the queue again: a stored answer waiting for room
            // held its thread and its reader for the whole deadline after the client had left.
            gone = true
        }
    }

    private inner class Sink : SessionSink {
        override val liveExecutor: FanoutExecutor? = this@WebSocketSessionPump.liveExecutor

        // NegMsgMessage overrides toJson with a direct-build wire path.
        override fun message(message: Message) = offer(message.toJson(), isEvent = message is EventMessage)

        override fun raw(json: String) = offer(json, isEvent = true)
    }

    private fun offer(
        json: String,
        isEvent: Boolean,
    ) {
        if (isEvent && !FanoutThreads.isCurrent()) pace()
        if (gone) return
        val weight = weight(json)
        val queued = backlog.addAndGet(weight)
        // One frame may be larger than the whole allowance, if it is alone.
        if (queued > MAX_BACKLOG && queued > weight) return drop("left $queued unread")
        // Fails only once the queue is closed, and then nobody counts the backlog.
        val _ = outQueue.trySend(json)
    }

    /** Waits, on the thread of a stored answer, for the client to read what it was sent. */
    private fun pace() {
        if (backlog.get() < PACED_BACKLOG) return
        val window = slowClientDeadlineMs / 3
        var windowStart = System.nanoTime()
        var writtenThen = written
        while (backlog.get() >= PACED_BACKLOG && !gone) {
            Thread.sleep(PACE_POLL_MS)
            if ((System.nanoTime() - windowStart) / 1_000_000 < window) continue
            if (written - writtenThen < MIN_READ) return drop("read too slowly")
            windowStart = System.nanoTime()
            writtenThen = written
        }
    }

    /** Ends the connection, so the client sees the failure instead of waiting for what won't come. */
    private fun drop(why: String) {
        if (gone) return
        gone = true
        Log.w("WebSocketSessionPump") { "dropping a slow client: it $why" }
        outQueue.close()
        ws.cancel()
    }

    companion object {
        /** Frames each of Ktor's own channels holds; more of them would hide a slow client from the pump. */
        const val MAX_KTOR_FRAMES: Int = 32

        /** The backlog, in characters, at which a stored answer waits for its client. */
        const val PACED_BACKLOG: Long = 4L * 1024 * 1024

        /**
         * The backlog at which a client is dropped. Room for some 30,000 live events on top of a
         * stored answer.
         */
        const val MAX_BACKLOG: Long = 16L * 1024 * 1024

        const val SLOW_CLIENT_DEADLINE_MS: Long = 30_000

        /** In 10 s, ~10 KB/s: below a poor phone connection, above a client that only means to hold a reader. */
        const val MIN_READ: Long = 96L * 1024

        private const val PACE_POLL_MS: Long = 5

        /** What a queued string takes besides its characters, so a flood of small frames counts too. */
        private const val FRAME_OVERHEAD = 64

        private fun weight(json: String): Long = json.length.toLong() + FRAME_OVERHEAD
    }
}
