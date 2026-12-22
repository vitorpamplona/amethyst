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
package com.vitorpamplona.geode.personal

import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.LogLevel
import com.vitorpamplona.quartz.utils.LogSink
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.io.RandomAccessFile
import java.time.Instant

/**
 * What the owner reads to see why the server misbehaves, over the owner-only `logs` NIP-86 method:
 * geode's own recent log lines (info and up, kept in memory, so a restart starts them over), and
 * the reports the host leaves in [shared], the folder it shares with the container: `host.log`
 * (uptime, a pending reboot, memory, disk, the containers, the last security updates, Caddy's and
 * geode's recent output, rewritten every few minutes), `update.log` (image switches) and
 * `setup.log` (the first boot). Nothing here reaches the host: it only reads.
 */
class PersonalLogs(
    private val shared: File?,
    private val capacity: Int = CAPACITY,
) : LogSink {
    private val lines = ArrayDeque<String>()

    /** Keeps geode's log lines here too, still sending them where they went before. */
    fun install() {
        val previous = Log.sink
        Log.sink =
            LogSink { level, tag, message, throwable ->
                previous.log(level, tag, message, throwable)
                log(level, tag, message, throwable)
            }
    }

    override fun log(
        level: LogLevel,
        tag: String,
        message: String,
        throwable: Throwable?,
    ) {
        if (level < LogLevel.INFO) return
        val cause = throwable?.let { ": ${it::class.simpleName}: ${it.message}" }.orEmpty()
        val line = shorten("${Instant.now()} ${level.name.first()} $tag: $message$cause")
        synchronized(lines) {
            lines.addLast(line)
            while (lines.size > capacity) lines.removeFirst()
        }
    }

    /** `[lines?]` → `{geode: [...], host: [...], updates: [...], setup: [...]}`, newest last; the host's are null when it left none. */
    fun read(params: JsonArray): JsonElement {
        val asked = params.firstOrNull()?.jsonPrimitive?.intOrNull ?: DEFAULT_LINES
        val count = asked.coerceIn(1, capacity)
        return buildJsonObject {
            put("geode", JsonArray(synchronized(lines) { lines.takeLast(count) }.map(::JsonPrimitive)))
            put("host", tail(HOST, count))
            put("updates", tail(UPDATES, count))
            put("setup", tail(SETUP, count))
        }
    }

    private fun tail(
        name: String,
        count: Int,
    ): JsonElement {
        val file = shared?.let { File(it, name) }?.takeIf { it.isFile } ?: return JsonNull
        return JsonArray(lastLines(file, count).map { JsonPrimitive(shorten(it)) })
    }

    companion object {
        const val METHOD = "logs"
        const val HOST = "host.log"
        const val UPDATES = "update.log"
        const val SETUP = "setup.log"
        const val CAPACITY = 500
        const val DEFAULT_LINES = 100
        private const val MAX_LINE = 500

        /** The host's files are read from their end only: a long log costs one block, not its size. */
        private const val TAIL_BYTES = 64 * 1024L

        private fun shorten(line: String) = if (line.length <= MAX_LINE) line else line.take(MAX_LINE) + "…"

        fun lastLines(
            file: File,
            count: Int,
        ): List<String> =
            RandomAccessFile(file, "r").use { raf ->
                val start = (raf.length() - TAIL_BYTES).coerceAtLeast(0)
                val bytes = ByteArray((raf.length() - start).toInt())
                raf.seek(start)
                raf.readFully(bytes)
                val text = bytes.decodeToString()
                // A cut in the middle of the first line drops that line.
                val whole = if (start > 0) text.substringAfter('\n') else text
                whole.lines().filter { it.isNotBlank() }.takeLast(count)
            }
    }
}
