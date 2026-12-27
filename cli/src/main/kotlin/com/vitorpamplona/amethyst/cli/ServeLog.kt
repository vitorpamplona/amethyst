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

import com.vitorpamplona.geode.RequestLogEntry
import com.vitorpamplona.geode.grasp.GitAccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * `amy serve --log`: what clients ask, one line each, and every so often how the relay stands. Lines
 * come from connections that must not wait for a terminal, so they go through a queue that one
 * coroutine writes out. When it is full they are dropped, and the log says how many.
 */
class ServeLog(
    private val json: Boolean,
    private val write: (String) -> Unit = System.err::println,
) {
    private val lines = Channel<Map<String, Any?>>(QUEUED)
    private val dropped = AtomicLong()

    fun request(entry: RequestLogEntry) =
        submit(
            linkedMapOf<String, Any?>("at" to now(), "connection" to entry.connection, "verb" to entry.verb) +
                entry.details +
                (if (entry.authenticated.isEmpty()) emptyMap() else mapOf("signed_in" to entry.authenticated.toList())),
        )

    fun git(access: GitAccess) = submit(linkedMapOf("at" to now(), "verb" to "GIT", "method" to access.method, "path" to access.path, "status" to access.status))

    private fun now(): Long = Instant.now().epochSecond

    private fun submit(line: Map<String, Any?>) {
        if (lines.trySend(line).isFailure) dropped.incrementAndGet()
    }

    /** Writes until [scope] ends: the lines as they come, and [status] when it changed, at most every [STATUS_EVERY_MS]. */
    fun startIn(
        scope: CoroutineScope,
        status: suspend () -> Map<String, Any?>,
    ) {
        scope.launch { for (line in lines) write(render(line)) }
        scope.launch {
            var last = emptyMap<String, Any?>()
            while (true) {
                delay(STATUS_EVERY_MS)
                val lost = dropped.getAndSet(0)
                if (lost > 0) lines.send(mapOf("at" to now(), "verb" to "DROPPED", "lines" to lost))
                val current = status()
                if (current != last) {
                    last = current
                    lines.send(mapOf("at" to now(), "verb" to "STATUS") + current)
                }
            }
        }
    }

    /**
     * One line, never more: every value is written as JSON, so nothing a client sent can break out
     * of it. The text form is cut short, since a filter may name a thousand people.
     */
    internal fun render(line: Map<String, Any?>): String {
        if (json) return CliJson.encode(line)
        val time = Instant.ofEpochSecond(line["at"] as Long).truncatedTo(ChronoUnit.SECONDS)
        val rest = line.filterKeys { it != "at" && it != "verb" }.filterValues { it != null }
        return "[serve] $time ${line["verb"]} " +
            rest.entries.joinToString(" ") { (key, value) -> "$key=${shown(CliJson.toJsonElement(value))}" }
    }

    private fun shown(value: JsonElement): String {
        val text = if (value is JsonPrimitive) value.toString().removeSurrounding("\"") else value.toString()
        val visible = text.map { if (it.isISOControl()) '?' else it }.joinToString("")
        return if (visible.length > MAX_SHOWN) "${visible.take(MAX_SHOWN)}… (${visible.length} characters)" else visible
    }

    companion object {
        private const val QUEUED = 1024
        private const val STATUS_EVERY_MS = 2_000L
        private const val MAX_SHOWN = 400
    }
}
