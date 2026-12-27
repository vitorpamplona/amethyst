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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.SeenIds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.util.zip.GZIPOutputStream

/**
 * Where a fetch writes its events one at a time, as they arrive: stdout under `--jsonl`, or the file
 * of `--out` (gzipped for `.gz`; a fifo works). One line per event, each id once over the whole run,
 * in the order they came. A [round] counts one filter's events against its limits.
 */
class EventSink private constructor(
    /** The file, or null for stdout. */
    val path: String?,
    private val write: (Event) -> Unit,
    /** Whether an interrupted run still has to end what it wrote: a file, which is cut off otherwise. */
    endOnInterrupt: Boolean = false,
    private val end: () -> Unit = {},
) : Closeable {
    private val seen = SeenIds()
    private var closed = false

    // Ctrl-C or a kill: a .gz without its last block is not a .gz, and the end of the buffer is lost.
    private val onShutdown = if (endOnInterrupt) Thread(::endInterrupted).also { Runtime.getRuntime().addShutdownHook(it) } else null

    /** Set when the file could not be written: the walk is over, and this is why. */
    @Volatile
    var failure: IOException? = null
        private set

    /** One filter's share: at most [limit] events in all and [perRelay] from each relay. */
    inner class Round(
        private val limit: Int?,
        private val perRelay: Int?,
    ) {
        private val byRelay = HashMap<NormalizedRelayUrl, Int>()
        private val done = CompletableDeferred<Unit>()

        var count = 0
            private set

        init {
            if (limit == 0) done.complete(Unit)
        }

        /** Writes a verified [event] unless it was written before or is one too many. */
        fun offer(
            relay: NormalizedRelayUrl,
            event: Event,
        ) = synchronized(this@EventSink) {
            if (closed || done.isCompleted || (perRelay != null && (byRelay[relay] ?: 0) >= perRelay) || !seen.add(event.id)) return@synchronized
            try {
                write(event)
            } catch (e: IOException) {
                failure = e
                done.complete(Unit)
                return@synchronized
            }
            byRelay.merge(relay, 1, Int::plus)
            if (++count == limit) done.complete(Unit)
        }

        /** Runs [walk] until it ends or [limit] is reached, whichever is first; null in the second case, with [walk] cancelled. */
        suspend fun <T : Any> untilFull(walk: suspend () -> T): T? =
            coroutineScope {
                val running = async { walk() }
                select {
                    running.onAwait { it }
                    done.onAwait {
                        running.cancel()
                        null
                    }
                }
            }
    }

    fun round(
        limit: Int?,
        perRelay: Int?,
    ) = Round(limit, perRelay)

    override fun close() {
        try {
            onShutdown?.let { val _ = Runtime.getRuntime().removeShutdownHook(it) }
        } catch (e: IllegalStateException) {
            // Shutting down already: the hook has closed the file or is about to.
        }
        endOnce()
    }

    private fun endInterrupted() =
        try {
            endOnce()
        } catch (e: IOException) {
            Log.w("EventSink", "could not finish $path", e)
        }

    private fun endOnce() =
        synchronized(this) {
            if (closed) return@synchronized
            closed = true
            end()
        }

    companion object {
        private val STDOUT = setOf("-", "/dev/stdout", "/dev/fd/1", "/proc/self/fd/1")

        /**
         * Whether `--out` names stdout. The events then own it, as under `--jsonl`, and the summary has
         * to go to stderr: opened as a file, stdout would get the summary in the middle of the events.
         */
        fun isStdout(out: String): Boolean = out in STDOUT

        /** Keeps them in [list], for a result that is one JSON object. */
        fun into(list: MutableList<Event>) = EventSink(null, { list.add(it) })

        fun stdout() = EventSink(null, Output::streamed)

        fun file(path: String): EventSink {
            val file = File(path)
            val raw =
                try {
                    file.outputStream().buffered(1 shl 16)
                } catch (e: IOException) {
                    throw BadArgs("cannot write --out $path: ${e.message}")
                }
            val writer = (if (file.name.endsWith(".gz")) GZIPOutputStream(raw, 1 shl 16) else raw).bufferedWriter()
            // Somebody is reading a fifo as it fills.
            val live = !file.isFile
            // Not ended on an interrupt then: closing a fifo with nobody reading would keep the process from exiting.
            return EventSink(path, { event ->
                writer.write(event.toJson())
                writer.write('\n'.code)
                if (live) writer.flush()
            }, endOnInterrupt = !live, end = writer::close)
        }
    }
}
