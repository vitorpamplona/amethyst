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
import com.vitorpamplona.amethyst.cli.Input
import com.vitorpamplona.amethyst.cli.JsonSplitter
import com.vitorpamplona.amethyst.cli.Stdin
import com.vitorpamplona.amethyst.commons.relays.eventsync.ByteBoundedQueue
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.EventWithJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import java.io.File
import java.io.InputStream
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.GZIPInputStream

/**
 * The signed events of a file, a fifo, `<(…)` or stdin (`-`), read once and as they come: what has
 * arrived is parsed and verified in one parallel step, so a file goes through in big ones and an event
 * from a live `amy subscribe` goes out at once. One event per line is sent as it was read; other JSON
 * layouts, and amy's own results, are taken apart first.
 */
internal class PublishSource(
    private val path: String,
    private val skip: Long,
    private val take: Long,
    private val verify: Boolean,
) {
    val unparseable = AtomicLong()
    val badSignatures = AtomicLong()
    val bytes = AtomicLong()

    /** What was read and will not be sent. */
    fun dropped() = unparseable.get() + badSignatures.get()

    private val file = if (path == "-") null else File(path)

    init {
        // Not isFile: a fifo is none, and is how a shell passes `<(command)`.
        if (file != null && (!file.exists() || file.isDirectory)) throw BadArgs("no such file: $path")
    }

    /** Whether what was read is gone: a pipe can't be read again by a second run, as a file can. */
    val live = file == null || !file.isFile

    private fun open(): InputStream = file!!.inputStream().let { if (path.endsWith(".gz")) GZIPInputStream(it, 1 shl 16) else it }

    /** The events in order, with [together] called on each group that arrived at once before its first is passed on. */
    fun events(together: suspend (List<EventWithJson>) -> Unit = {}): Flow<EventWithJson> =
        flow {
            val texts = if (file == null) Stdin.lines() else Stdin.linesOf(source = ::open)
            var toSkip = skip
            var left = take
            if (left <= 0) return@flow
            coroutineScope {
                val ready = ByteBoundedQueue<String>(PARSE_CHUNK, READ_AHEAD_BYTES) { it.length.toLong() }
                val reading =
                    launch {
                        values(texts).collect(ready::send)
                        ready.close()
                    }
                try {
                    while (left > 0) {
                        // Waits for one, then takes whatever else is there: no line is held back for the next.
                        val chunk = mutableListOf(ready.receiveOrNull() ?: break)
                        var size = chunk[0].length.toLong()
                        while (chunk.size < PARSE_CHUNK && size < PARSE_BYTES) chunk.add(ready.tryReceive()?.also { size += it.length } ?: break)
                        val skipped = minOf(toSkip, chunk.size.toLong()).toInt()
                        toSkip -= skipped
                        val slice = chunk.subList(skipped, chunk.size).let { if (it.size > left) it.subList(0, left.toInt()) else it }
                        left -= slice.size
                        val events = parse(slice)
                        together(events)
                        for (event in events) emit(event)
                    }
                } finally {
                    reading.cancel()
                }
            }
        }

    /**
     * The JSON values among [lines]. A line that is one by its looks is passed on whole, as the scanner
     * that finds where a value ends would otherwise be the slowest step of a bulk publish. What is no
     * value comes out as an empty text, to be counted with the others that don't parse.
     */
    private fun values(lines: Flow<String>): Flow<String> =
        flow {
            val splitter = JsonSplitter()
            lines.collect { line ->
                val text = line.trim()
                when {
                    splitter.idle && text.isEmpty() -> {}

                    splitter.idle && text.startsWith("{") && text.endsWith("}") -> {
                        emit(text)
                    }

                    else -> {
                        splitter.line(line).forEach { emit((it as? Input.Value)?.text.orEmpty()) }
                    }
                }
            }
            if (splitter.end() != null) emit("")
        }

    private suspend fun parse(texts: List<String>): List<EventWithJson> =
        coroutineScope {
            val parts = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
            texts
                .chunked(((texts.size + parts - 1) / parts).coerceAtLeast(1))
                .map { part -> async(Dispatchers.Default) { part.flatMap(::parse) } }
                .awaitAll()
                .flatten()
        }

    private fun parse(text: String): List<EventWithJson> {
        val event = runCatching { Event.fromJson(text) }.getOrNull()
        if (event == null) {
            // `{"event": {…}}` and `{"events": […]}`, amy's results, are the events in them.
            val inside = JsonSplitter().line(text).mapNotNull { (it as? Input.Value)?.text }
            if (inside.isEmpty() || inside == listOf(text)) {
                unparseable.incrementAndGet()
                return emptyList()
            }
            return inside.flatMap(::parse)
        }
        if (verify && !event.verify()) {
            badSignatures.incrementAndGet()
            return emptyList()
        }
        bytes.addAndGet(text.length.toLong())
        // The line itself is what gets sent: no second serialization.
        return listOf(EventWithJson(event, text))
    }

    private companion object {
        /** Lines parsed and verified per parallel step. */
        const val PARSE_CHUNK = 2_048

        /** The same limit for large events: parsed, one takes several times its size. */
        const val PARSE_BYTES = 8L * 1024 * 1024

        /** Text read and not yet parsed. */
        const val READ_AHEAD_BYTES = 16L * 1024 * 1024
    }
}
