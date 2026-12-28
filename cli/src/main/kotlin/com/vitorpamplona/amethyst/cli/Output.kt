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

import com.vitorpamplona.quartz.nip01Core.core.Event
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import java.io.BufferedOutputStream
import java.io.BufferedWriter
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Stdout/stderr emitter for amy.
 *
 * Default mode is human-readable text. Pass `--json` on the command line
 * to switch to the machine contract: a single JSON object on stdout per
 * successful command, JSON `{"error": ..., "detail": ...}` on stderr for
 * failures. The JSON shape is the public API — the text shape is not.
 *
 * Two shapes hold several objects on stdout, one per line: `subscribe` and a verb given several
 * inputs ([forEachInput]) under `--json`, and `--jsonl`, where a verb whose result is events prints
 * each bare event JSON and nothing else ([event], [events]); the rest of its result goes to stderr as
 * one JSON object. `--jsonl` implies JSON errors.
 *
 * The text renderer:
 *   - aligns sibling keys at each indentation level (YAML-ish columns),
 *   - rewrites unix-second timestamps under `*_at` keys to a readable
 *     ISO + relative form,
 *   - rewrites byte counts under `*_bytes` keys to KiB / MiB / GiB,
 *   - rewrites booleans to yes / no,
 *   - shows control characters in values as U+FFFD ([forTerminal]): most of them come from other people,
 *   - paints the result with ANSI colour when stdout is a TTY (disabled
 *     by `NO_COLOR`, forced on by `CLICOLOR_FORCE`).
 */
private const val EMPTY_LABEL = "(empty)"

object Output {
    enum class Mode { TEXT, JSON, JSONL }

    @Volatile var mode: Mode = Mode.TEXT

    /** `--quiet`: no [warn] and no `--jsonl` summary on stderr. Errors are still reported. */
    @Volatile var quiet = false

    /** `--field PATH`: the one part of each result to print, bare. */
    @Volatile var field: String? = null

    /** The result [field] was not found in, reported once. */
    @Volatile var fieldMissing = false
        private set

    /** Completed once a write to stdout failed: whoever read it is gone (`amy subscribe | head -1`). */
    @Volatile private var closed = CompletableDeferred<Unit>()

    /** True once nobody reads stdout any more. The process then ends with [EXIT_CLOSED], silently. */
    val isClosed: Boolean get() = closed.isCompleted

    /** The shell's code for a process that SIGPIPE ended (128 + 13). */
    const val EXIT_CLOSED = 141

    /** A fresh start for one run of the command line; the JVM tests do several in one process. */
    internal fun reset(mode: Mode) {
        this.mode = mode
        quiet = false
        field = null
        fieldMissing = false
        closed = CompletableDeferred()
    }

    /**
     * Every line of stdout goes through here: a `PrintStream` swallows a write to a closed pipe, so
     * without the check a stream would run on forever with nobody reading.
     */
    @Synchronized
    private fun line(text: String) {
        if (isClosed) return
        System.out.println(text)
        checkOpen()
    }

    /** The real stdout, once [watchStdout] put it there. */
    @Volatile private var stdout: WatchedStream? = null

    /** A `PrintStream` only says that a write failed; this keeps why. */
    private class WatchedStream(
        private val out: OutputStream,
    ) : OutputStream() {
        @Volatile var failure: IOException? = null
            private set

        override fun write(b: Int) = keeping { out.write(b) }

        override fun write(
            b: ByteArray,
            off: Int,
            len: Int,
        ) = keeping { out.write(b, off, len) }

        private inline fun keeping(work: () -> Unit) {
            try {
                work()
            } catch (e: IOException) {
                if (failure == null) failure = e
                throw e
            }
        }
    }

    /** Has [closedCode] know a full disk from a reader that left. Called once, by `main`. */
    fun watchStdout() {
        val watched = WatchedStream(FileOutputStream(FileDescriptor.out)).also { stdout = it }
        System.setOut(PrintStream(BufferedOutputStream(watched, STDOUT_BUFFER), true, System.out.charset()))
    }

    /**
     * How a run whose stdout stopped taking writes ends: silently with [EXIT_CLOSED] when the reader
     * left, which is how pipes end, and as an error when the output was lost (a full disk).
     */
    fun closedCode(): Int {
        val why = stdout?.failure?.message ?: return EXIT_CLOSED
        val target = runCatching { Files.readSymbolicLink(Path.of("/proc/self/fd/1")).toString() }.getOrNull()
        val readerLeft = target?.let { it.startsWith("pipe:") || it.startsWith("socket:") } == true || "pipe" in why.lowercase()
        return if (readerLeft) EXIT_CLOSED else error("runtime", "could not write to stdout, the output is not complete: $why")
    }

    private const val STDOUT_BUFFER = 8_192

    private fun checkOpen() {
        if (System.out.checkError()) closed.complete(Unit)
    }

    /**
     * Runs [work] until it ends or stdout closes, whichever is first; null in the second case, with
     * [work] cancelled. Wrap every loop that streams to stdout in it. An idle stream only notices at
     * its next write, as any program in a pipe does.
     */
    suspend fun <T : Any> whileOpen(work: suspend () -> T): T? =
        coroutineScope {
            val running = async { work() }
            select {
                running.onAwait { it }
                closed.onAwait {
                    running.cancel()
                    null
                }
            }
        }

    /**
     * [text] as a line of its own in every mode, `--json` included: for a result that is itself one
     * complete value, such as an event passed on as it was read, a code or a websocket message.
     */
    fun bare(text: String) {
        val path = field
        if (path == null) line(text) else printField(path, CliJson.parseOrNull(text) ?: text)
    }

    /** One `warning: …` line on stderr, for something the user should know that is not a failure. Silent under `--quiet`. */
    fun warn(text: String) {
        if (!quiet) System.err.println("warning: ${text.forTerminal()}")
    }

    /**
     * `--field`: the value at [path] of [result], strings unquoted, a list one line per element and an
     * object as JSON, so `$(amy … --field event_id)` needs no `jq`. A result without it is an error that
     * names what there is, never an empty line; the run then exits 1.
     */
    private fun printField(
        path: String,
        result: Any?,
    ) {
        val found = FieldPath.find(CliJson.toJsonElement(result), path)
        if (found == null) {
            if (fieldMissing) return
            fieldMissing = true
            val _ = error("no_such_field", "the result has no $path; it has: ${FieldPath.names(CliJson.toJsonElement(result)).joinToString(", ")}")
            return
        }
        found.forEach { value ->
            val items = if (value is JsonArray) value else listOf(value)
            items.forEach { line(if (it is JsonPrimitive) it.content else it.toString()) }
        }
    }

    fun emit(result: Any?) {
        field?.let { return printField(it, result) }
        when (mode) {
            Mode.JSON, Mode.JSONL -> line(CliJson.encode(result))
            Mode.TEXT -> line(renderText(result))
        }
    }

    /** The one field of a result the caller asked for: its value alone, for `$(…)`, or an object of it under `--json`. */
    fun field(
        name: String,
        value: Any,
    ) {
        if (mode == Mode.TEXT) line(value.toString()) else emit(mapOf(name to value))
    }

    /**
     * A result that is one event: `{"[key]": {…}, …[rest]}`, or under `--jsonl` the bare event on
     * stdout, as it was signed or received, and [rest] on stderr.
     */
    fun event(
        event: Event,
        rest: Map<String, Any?> = emptyMap(),
        key: String = "event",
        /** The event's own JSON, when it is passed on as it was read or has no signature to show. */
        json: String = event.toJson(),
    ) {
        if (mode == Mode.JSONL) {
            line(oneLine(json))
            note(rest)
        } else {
            emit(mapOf(key to CliJson.parse(json)) + rest)
        }
    }

    /** A result that is a list of events, between the keys of [head] and [tail]; `--jsonl` as in [event]. */
    fun events(
        head: Map<String, Any?>,
        events: List<Event>,
        tail: Map<String, Any?> = emptyMap(),
        key: String = "events",
    ) {
        if (mode == Mode.JSONL) {
            events.forEach { line(it.toJson()) }
            note(head + tail)
        } else {
            emit(head + mapOf(key to events.map { CliJson.parse(it.toJson()) }) + tail)
        }
    }

    /** [json] as it is, or without its line breaks when it was pretty-printed. */
    fun oneLine(json: String): String = if ('\n' in json) CliJson.parse(json).toString() else json.trim()

    /** One event of a live stream: the bare event in every mode, never wrapped. */
    fun streamed(event: Event) {
        if (mode == Mode.JSONL) line(event.toJson()) else emit(CliJson.parse(event.toJson()))
    }

    /** One line of a `--jsonl` list whose items are not events (`blossom list`). */
    fun item(result: Any?) = line(CliJson.encode(result))

    /** A result on stderr, for a verb whose stdout is the bytes it was asked for ([bytes]). Silent under `--quiet`. */
    fun aside(result: Any?) {
        if (!quiet) System.err.println(if (mode == Mode.TEXT) renderText(result) else CliJson.encode(result))
    }

    /** Raw bytes on stdout, for the few verbs whose result is a file. Throws once the reader is gone. */
    fun bytes(
        buffer: ByteArray,
        count: Int,
    ) {
        System.out.write(buffer, 0, count)
        checkOpen()
        if (isClosed) throw IOException("stdout is closed")
    }

    /** A bare event on a line of its own in every mode, text too: for an export, whose reader wants the events. */
    fun bare(event: Event) = line(event.toJson())

    /** The part of a `--jsonl` result that is not an event. */
    private fun note(rest: Map<String, Any?>) {
        if (rest.isNotEmpty() && !quiet) System.err.println(CliJson.encode(rest))
    }

    /**
     * Requested usage text: stdout, exit 0. Under `--json` it is one object, `{"usage": "…"}`. Usage
     * shown because of a mistake is part of the error and goes to stderr instead.
     */
    fun help(text: String): Int {
        when (mode) {
            Mode.JSON, Mode.JSONL -> line(CliJson.encode(mapOf("usage" to text)))
            Mode.TEXT -> line(text)
        }
        return 0
    }

    /**
     * Emit a result that has earned a purpose-built human rendering.
     * [result] is still the `--json` shape (the public contract); [text] is
     * asked for the terminal form only in TEXT mode, and is handed the
     * already-resolved [Ansi] so it paints under the same TTY/`NO_COLOR`
     * rules as everything else.
     *
     * Reach for this only when the generic key/value render genuinely buries
     * the answer — an overview that has to group and prioritise, rather than
     * list. `amy status` is the reference case. Everything else should stay
     * on the plain [emit], so the default text shape keeps being derived from
     * one place.
     */
    internal fun emit(
        result: Any?,
        text: (Ansi) -> String,
    ) {
        field?.let { return printField(it, result) }
        when (mode) {
            Mode.JSON, Mode.JSONL -> line(CliJson.encode(result))
            Mode.TEXT -> line(text(Ansi.forStream(isStderr = false)).forTerminal(keepColor = true))
        }
    }

    /**
     * A result with one list too large to hold in memory (`fetch --paginate --limit 0`):
     * the [head] keys first, then the [listKey] list one item at a time as it arrives,
     * then the tail keys passed to [ListStream.finish]. Under `--json` it is still ONE JSON
     * object on one line — just written incrementally, so nothing but the current item is
     * ever held. Nothing is written until the first [ListStream.item], so a command that
     * ends up with no items can still answer with a plain [emit] or an [error] instead. Under
     * `--jsonl` each item is a line and the head and tail go to stderr at the end.
     */
    internal fun listStream(
        head: Map<String, Any?>,
        listKey: String,
    ): ListStream = ListStream(head, listKey)

    internal class ListStream(
        private val head: Map<String, Any?>,
        private val listKey: String,
    ) {
        private val out = BufferedWriter(OutputStreamWriter(System.out, Charsets.UTF_8), 1 shl 16)
        private val color = Ansi.forStream(isStderr = false)

        /** True once the head (and so the open list) has been written. */
        var started = false
            private set

        private var first = true
        private var finished = false
        private var items = 0

        // Ctrl-C mid-walk: still end stdout with a complete object instead of a cut-off one.
        private val onShutdown = Thread { abort("interrupted") }

        private fun start() {
            started = true
            try {
                Runtime.getRuntime().addShutdownHook(onShutdown)
            } catch (e: IllegalStateException) {
                // Already shutting down: nothing to guard.
            }
            when (mode) {
                Mode.JSON -> {
                    out.write("{")
                    for ((k, v) in head) {
                        out.write(CliJson.encode(k))
                        out.write(":")
                        out.write(CliJson.encode(v))
                        out.write(",")
                    }
                    out.write(CliJson.encode(listKey))
                    out.write(":[")
                }

                Mode.JSONL -> {}

                Mode.TEXT -> {
                    val body = StringBuilder()
                    renderMapBody(body, unwrap(head) as Map<*, *>, "", color)
                    body.append(color.bold(listKey)).append(":\n")
                    out.write(body.toString())
                }
            }
        }

        /**
         * One list item. [json] is written under `--json`; text mode renders [asMap], so an item
         * is never serialised and parsed back just to be printed.
         */
        @Synchronized
        fun item(
            json: () -> String,
            asMap: () -> Map<*, *>,
        ) {
            if (finished || isClosed) return
            if (!started) start()
            when (mode) {
                Mode.JSON -> {
                    if (!first) out.write(",")
                    out.write(json())
                }

                Mode.JSONL -> {
                    out.write(json())
                    out.write("\n")
                    out.flush()
                }

                Mode.TEXT -> {
                    val body = StringBuilder()
                    renderListBody(body, listOf(asMap()), "  ", color)
                    out.write(body.toString())
                    // A person is watching: show each item as it arrives.
                    out.flush()
                }
            }
            first = false
            items++
            checkOpen()
        }

        /**
         * Ends a stream that cannot [finish]: an exception, a cancellation or Ctrl-C mid-walk.
         * Under `--json` it closes the list and the object with the items written so far plus an
         * `error`, so stdout still holds exactly one complete JSON object. No-op once finished.
         */
        @Synchronized
        fun abort(
            reason: String?,
            extra: Map<String, Any?> = emptyMap(),
        ) {
            if (!started || finished) return
            finished = true
            when (mode) {
                Mode.JSON -> {
                    out.write("],\"count\":")
                    out.write(items.toString())
                    extra.forEach { (key, value) ->
                        out.write(",")
                        out.write(CliJson.encode(key))
                        out.write(":")
                        out.write(CliJson.encode(value))
                    }
                    out.write(",\"error\":")
                    out.write(CliJson.encode(mapOf("code" to "aborted", "detail" to reason)))
                    out.write("}\n")
                }

                Mode.JSONL -> {
                    note(head + mapOf("count" to items) + extra + mapOf("error" to "aborted", "detail" to reason))
                }

                Mode.TEXT -> {
                    out.write("error: aborted${reason?.let { " (${it.forTerminal()})" } ?: ""} after $items items\n")
                }
            }
            out.flush()
        }

        /** Closes the list, writes [tail] and flushes. Only valid once [started]. */
        @Synchronized
        fun finish(tail: Map<String, Any?>) {
            check(started) { "finish() before any item: emit the result instead" }
            if (finished) return
            finished = true
            try {
                Runtime.getRuntime().removeShutdownHook(onShutdown)
            } catch (e: IllegalStateException) {
                // Shutting down already; abort() has run or will no-op.
            }
            when (mode) {
                Mode.JSON -> {
                    out.write("]")
                    for ((k, v) in tail) {
                        out.write(",")
                        out.write(CliJson.encode(k))
                        out.write(":")
                        out.write(CliJson.encode(v))
                    }
                    out.write("}\n")
                }

                Mode.JSONL -> {
                    note(head + tail)
                }

                Mode.TEXT -> {
                    val body = StringBuilder()
                    renderMapBody(body, unwrap(tail) as Map<*, *>, "", color)
                    out.write(body.toString())
                }
            }
            out.flush()
            checkOpen()
        }
    }

    /** Which input of several is being worked on, for its errors. */
    private var inputIndex: Int? = null

    /** Runs [work] with `input_index` added to every error it reports. */
    internal suspend fun <T> forInput(
        index: Int?,
        work: suspend () -> T,
    ): T {
        inputIndex = index
        try {
            return work()
        } finally {
            inputIndex = null
        }
    }

    /**
     * Report a failure and return the exit code the process should end with.
     * The code string picks the exit code — `bad_args` → 2, `timeout` → 124,
     * everything else → 1 — so `return Output.error(…)` always honours the
     * documented exit-code contract without per-site bookkeeping.
     */
    fun error(
        code: String,
        detail: String? = null,
        extra: Map<String, Any?> = emptyMap(),
    ): Int {
        val cleanExtra = (extra + mapOf("input_index" to inputIndex)).filterValues { it != null }
        when (mode) {
            Mode.JSON, Mode.JSONL -> {
                val payload = mutableMapOf<String, Any?>("error" to code)
                if (detail != null) payload["detail"] = detail
                payload.putAll(cleanExtra)
                System.err.println(CliJson.encode(payload))
            }

            Mode.TEXT -> {
                val color = Ansi.forStream(isStderr = true)
                val prefix = color.bold(color.red("error"))
                val codePart = color.yellow(code)
                val base = if (detail != null) "$prefix: $codePart: ${detail.forTerminal()}" else "$prefix: $codePart"
                // `did_you_mean` is for scripts: the detail already says it in words.
                // Scalars ride on the error line; structured extras (fetch's per-relay `relay_errors`) get the
                // same indented rendering as normal output underneath, instead of a Kotlin `{a={b=c}}` dump.
                val (structured, scalar) = cleanExtra.entries.filter { it.key != "did_you_mean" }.partition { unwrap(it.value).let { v -> v is Map<*, *> || v is List<*> } }
                val suffix = if (scalar.isEmpty()) "" else scalar.joinToString(", ", " (", ")") { "${it.key}=${it.value.toString().forTerminal()}" }
                System.err.println(base + suffix)
                if (structured.isNotEmpty()) {
                    val body = StringBuilder()
                    renderMapBody(body, structured.associate { it.key to unwrap(it.value) }, "  ", color)
                    System.err.print(body)
                }
            }
        }
        return when (code) {
            "bad_args" -> 2
            "timeout" -> 124
            else -> 1
        }
    }

    /**
     * Shared `bad_args` failure for any command that takes a relay-URL
     * argument, so every command names the offending input the same way.
     */
    fun invalidRelayUrl(raw: String): Int = error("bad_args", "invalid relay url: $raw")

    private fun renderText(value: Any?): String {
        val color = Ansi.forStream(isStderr = false)
        val out = StringBuilder()
        when (val v = unwrap(value)) {
            null -> {}

            is Map<*, *> -> {
                renderMapBody(out, v, "", color)
            }

            is List<*> -> {
                renderListBody(out, v, "", color)
            }

            else -> {
                out.append(v.toString().forTerminal()).append('\n')
            }
        }
        return out.toString().trimEnd('\n')
    }

    /**
     * Convert any embedded [JsonElement] into plain Kotlin values
     * (maps / lists / boxed primitives) so the generic
     * renderer can descend into it. Plain Maps / Lists / scalars are
     * returned unchanged. Walks recursively because callers commonly
     * mix a parsed subtree into a hand-built Map (e.g. profile show
     * stuffing the parsed kind:0 content under a `metadata` key).
     */
    private fun unwrap(value: Any?): Any? =
        when (value) {
            is JsonElement -> CliJson.toPlain(value)
            is Map<*, *> -> value.mapValues { (_, v) -> unwrap(v) }
            is List<*> -> value.map { unwrap(it) }
            else -> value
        }

    private fun renderMapBody(
        out: StringBuilder,
        map: Map<*, *>,
        prefix: String,
        color: Ansi,
    ) {
        val entries = map.entries.filter { it.value != null }
        if (entries.isEmpty()) return
        val keyWidth = entries.maxOf { it.key.toString().length }
        for ((k, v) in entries) {
            val key = k.toString().forTerminal()
            val coloredKey = color.bold(key)
            val padding = " ".repeat(keyWidth - key.length)
            when (v) {
                is Map<*, *> -> {
                    if (v.isEmpty()) {
                        out
                            .append(prefix)
                            .append(coloredKey)
                            .append(":")
                            .append(padding)
                        out.append(' ').append(color.dim(EMPTY_LABEL)).append('\n')
                    } else {
                        out.append(prefix).append(coloredKey).append(":\n")
                        renderMapBody(out, v, "$prefix  ", color)
                    }
                }

                is List<*> -> {
                    if (v.isEmpty()) {
                        out
                            .append(prefix)
                            .append(coloredKey)
                            .append(":")
                            .append(padding)
                        out.append(' ').append(color.dim("(none)")).append('\n')
                    } else {
                        out.append(prefix).append(coloredKey).append(":\n")
                        renderListBody(out, v, "$prefix  ", color)
                    }
                }

                else -> {
                    out
                        .append(prefix)
                        .append(coloredKey)
                        .append(":")
                        .append(padding)
                        .append(' ')
                        .append(formatScalar(key, v, color))
                        .append('\n')
                }
            }
        }
    }

    private fun renderListBody(
        out: StringBuilder,
        list: List<*>,
        prefix: String,
        color: Ansi,
    ) {
        val dash = color.dim("-")
        for (item in list) {
            when (item) {
                null -> {}

                is Map<*, *> -> {
                    val entries = item.entries.filter { it.value != null }
                    if (entries.isEmpty()) {
                        out
                            .append(prefix)
                            .append(dash)
                            .append(' ')
                            .append(color.dim(EMPTY_LABEL))
                            .append('\n')
                        continue
                    }
                    val keyWidth = entries.maxOf { it.key.toString().length }
                    val first = entries.first()
                    val firstV = first.value
                    if (firstV is Map<*, *> || firstV is List<*>) {
                        out.append(prefix).append(dash).append('\n')
                        renderMapBody(out, item, "$prefix  ", color)
                    } else {
                        val firstKey = first.key.toString().forTerminal()
                        out
                            .append(prefix)
                            .append(dash)
                            .append(' ')
                            .append(color.bold(firstKey))
                            .append(':')
                            .append(" ".repeat(keyWidth - firstKey.length))
                            .append(' ')
                            .append(formatScalar(firstKey, firstV, color))
                            .append('\n')
                        for ((rk, rv) in entries.drop(1)) {
                            val rKey = rk.toString().forTerminal()
                            val rPad = " ".repeat(keyWidth - rKey.length)
                            when (rv) {
                                is Map<*, *> -> {
                                    if (rv.isEmpty()) {
                                        out
                                            .append("$prefix  ")
                                            .append(color.bold(rKey))
                                            .append(':')
                                            .append(rPad)
                                            .append(' ')
                                            .append(color.dim(EMPTY_LABEL))
                                            .append('\n')
                                    } else {
                                        out.append("$prefix  ").append(color.bold(rKey)).append(":\n")
                                        renderMapBody(out, rv, "$prefix    ", color)
                                    }
                                }

                                is List<*> -> {
                                    if (rv.isEmpty()) {
                                        out
                                            .append("$prefix  ")
                                            .append(color.bold(rKey))
                                            .append(':')
                                            .append(rPad)
                                            .append(' ')
                                            .append(color.dim("(none)"))
                                            .append('\n')
                                    } else {
                                        out.append("$prefix  ").append(color.bold(rKey)).append(":\n")
                                        renderListBody(out, rv, "$prefix    ", color)
                                    }
                                }

                                else -> {
                                    out
                                        .append("$prefix  ")
                                        .append(color.bold(rKey))
                                        .append(':')
                                        .append(rPad)
                                        .append(' ')
                                        .append(formatScalar(rKey, rv, color))
                                        .append('\n')
                                }
                            }
                        }
                    }
                }

                is List<*> -> {
                    out.append(prefix).append(dash).append('\n')
                    renderListBody(out, item, "$prefix  ", color)
                }

                else -> {
                    out
                        .append(prefix)
                        .append(dash)
                        .append(' ')
                        .append(formatScalar("", item, color))
                        .append('\n')
                }
            }
        }
    }

    /**
     * Generic scalar formatting that's safe for any command:
     *   - `*_at` ints  → `2026-04-25 12:30:45Z (2m ago)`
     *   - `*_bytes` ints → `7.0 KiB`
     *   - bools → `yes` / `no`, coloured.
     * The key is the snake_case name from the result map; an empty key
     * means the scalar is an array element.
     */
    private fun formatScalar(
        key: String,
        value: Any?,
        color: Ansi,
    ): String {
        if (value is Boolean) {
            return if (value) color.green("yes") else color.red("no")
        }
        val asLong = (value as? Number)?.toLong()
        if (asLong != null) {
            if (key.endsWith("_at") && asLong > 1_000_000_000L) {
                return formatTimestamp(asLong, color)
            }
            if (key.endsWith("_bytes")) {
                return formatBytes(asLong)
            }
        }
        return value.toString().forTerminal()
    }

    private fun formatTimestamp(
        epochSeconds: Long,
        color: Ansi,
    ): String {
        val instant = Instant.ofEpochSecond(epochSeconds)
        val iso = ISO_FORMAT.format(instant)
        val rel = relativeTime(Instant.now().epochSecond - epochSeconds)
        return "$iso ${color.dim("($rel)")}"
    }

    /**
     * `2h ago` / `3d ago` / `5m from now` for a delta in seconds. Internal
     * so a command with its own text renderer (see the [emit] overload)
     * words elapsed time exactly the way the generic renderer does.
     */
    internal fun relativeTime(secondsAgo: Long): String {
        val s = if (secondsAgo < 0) -secondsAgo else secondsAgo
        val suffix = if (secondsAgo < 0) "from now" else "ago"
        val unit =
            when {
                s < 60 -> "${s}s"
                s < 3600 -> "${s / 60}m"
                s < 86_400 -> "${s / 3600}h"
                s < 30 * 86_400 -> "${s / 86_400}d"
                s < 365 * 86_400 -> "${s / (30 * 86_400)}mo"
                else -> "${s / (365 * 86_400)}y"
            }
        return "$unit $suffix"
    }

    private fun formatBytes(n: Long): String {
        if (n < 1024) return "$n B"
        val units = arrayOf("KiB", "MiB", "GiB", "TiB", "PiB")
        var v = n.toDouble() / 1024.0
        var i = 0
        while (v >= 1024.0 && i < units.size - 1) {
            v /= 1024.0
            i++
        }
        return "%.1f %s".format(v, units[i])
    }

    private val ISO_FORMAT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss'Z'").withZone(ZoneOffset.UTC)
}

/**
 * This text with every control character but line breaks and tabs shown as U+FFFD, so a note, a name or a
 * relay's message cannot clear the screen, retitle the window or write over the lines above it. For text
 * meant for a person: `--json`, `--jsonl` and `--field` pass values on as they are. [keepColor] leaves
 * colour codes alone, for text amy painted itself.
 */
internal fun String.forTerminal(keepColor: Boolean = false): String {
    if (none { it.isUnsafeOnATerminal() }) return this
    val text = replace("\r\n", "\n")
    val out = StringBuilder(text.length)
    var i = 0
    while (i < text.length) {
        val color = if (keepColor && text[i] == ESCAPE) COLOR_CODE.matchAt(text, i) else null
        if (color != null) {
            out.append(color.value)
            i += color.value.length
        } else {
            out.append(if (text[i].isUnsafeOnATerminal()) REPLACEMENT else text[i])
            i++
        }
    }
    return out.toString()
}

private fun Char.isUnsafeOnATerminal() = this != '\n' && this != '\t' && isISOControl()

private const val ESCAPE = '\u001B'
private const val REPLACEMENT = '\uFFFD'
private val COLOR_CODE = Regex("\\x1B\\[[0-9;]*m")

/**
 * Tiny ANSI helper. The standard contract:
 *   - colour on when stdout (or stderr) is a TTY,
 *   - off when piped or redirected,
 *   - `NO_COLOR=…` (any non-empty value) hard-disables,
 *   - `CLICOLOR_FORCE=1` re-enables even when piped.
 */
internal class Ansi(
    /** Whether escape codes are written at all. */
    val enabled: Boolean,
) {
    fun bold(s: String) = wrap(s, "[1m")

    fun dim(s: String) = wrap(s, "[2m")

    fun red(s: String) = wrap(s, "[31m")

    fun green(s: String) = wrap(s, "[32m")

    fun yellow(s: String) = wrap(s, "[33m")

    private fun wrap(
        s: String,
        code: String,
    ): String = if (enabled && s.isNotEmpty()) "$code$s[0m" else s

    companion object {
        private val noColor: Boolean = !System.getenv("NO_COLOR").isNullOrEmpty()
        private val forceColor: Boolean = System.getenv("CLICOLOR_FORCE") == "1"

        fun forStream(isStderr: Boolean): Ansi {
            if (noColor) return Ansi(false)
            if (forceColor) return Ansi(true)
            // JDK 21 has no per-stream isatty, so the safe rule is: never
            // color unless we positively know a terminal is attached.
            // System.console() != null covers JDK 21 (both stdin and stdout
            // are terminals); on JDK 22+ Console.isTerminal() answers even
            // when a stream is redirected (reflective — the method doesn't
            // exist on 21). A TERM-sniffing heuristic was tried here and
            // reverted: cron/CI capture stderr with TERM exported, and raw
            // escape codes in log files are worse than uncolored progress
            // during `amy … | jq`. CLICOLOR_FORCE remains the escape hatch.
            val console = System.console() ?: return Ansi(false)
            val isTerminal =
                try {
                    console.javaClass.getMethod("isTerminal").invoke(console) as? Boolean ?: true
                } catch (e: Exception) {
                    true // JDK 21: console() non-null already implies both-TTY
                }
            return Ansi(isTerminal)
        }
    }
}
