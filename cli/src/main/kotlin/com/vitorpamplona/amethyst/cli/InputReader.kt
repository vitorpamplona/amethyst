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

import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.flow.transformWhile
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

private const val TAG = "Stdin"

/** Standard input. Every read of it goes through here, so that none blocks on a keyboard by surprise. */
object Stdin {
    private const val PROBE_SECS = 5L
    private val DESCRIPTOR = Path.of("/proc/self/fd/0")

    /**
     * Started with stdin closed (`<&-`, some supervisors), the JVM opens its own files on descriptor 0,
     * and reading it would read those. Then stdin is empty, as under `</dev/null`. Called once, by `main`.
     */
    fun ignoreIfClosed() {
        val target = runCatching { Files.readSymbolicLink(DESCRIPTOR) }.getOrNull() ?: return
        val own = System.getProperty("java.class.path").split(File.pathSeparator).mapNotNull { File(it).absoluteFile.parentFile?.toPath() } + Path.of(System.getProperty("java.home"))
        if (own.toSet().any { target.startsWith(it) || target.startsWith(runCatching { it.toRealPath() }.getOrDefault(it)) }) System.setIn(InputStream.nullInputStream())
    }

    /**
     * Whether a person is typing on stdin, as opposed to a pipe, a file or `/dev/null`. `System.console()`
     * can't say: it is null as soon as either stdin or stdout is redirected, so `amy decode | jq` at a
     * prompt looks like piped input. This asks about file descriptor 0 itself.
     */
    fun isTerminal(): Boolean {
        val descriptor = File("/proc/self/fd/0")
        return when {
            descriptor.exists() -> descriptor.canonicalPath.let { it.startsWith("/dev/pts/") || it.startsWith("/dev/tty") || it == "/dev/console" }
            File("/bin/sh").exists() -> askShell()
            else -> System.console() != null
        }
    }

    private fun askShell(): Boolean =
        try {
            val probe = ProcessBuilder("/bin/sh", "-c", "test -t 0").withoutKeys().redirectInput(ProcessBuilder.Redirect.INHERIT).start()
            probe.waitFor(PROBE_SECS, TimeUnit.SECONDS) && probe.exitValue() == 0
        } catch (e: IOException) {
            Log.w(TAG, "could not ask whether stdin is a terminal", e)
            false
        }

    /** All of stdin as text, exactly as piped. */
    fun readText(): String = System.`in`.readBytes().decodeToString()

    /** [readText] for a verb that was given nothing else: on a terminal it fails with what was [missing] instead of waiting for typing. */
    fun readTextInsteadOf(missing: String): String {
        requirePiped(missing)
        return readText()
    }

    fun requirePiped(missing: String) {
        if (isTerminal()) throw BadArgs("missing $missing: give it as an argument or pipe it to stdin")
    }

    /** Stdin as raw bytes, for a verb that was told to read a file from it. */
    fun bytes(): InputStream = System.`in`

    /**
     * Warns when a pipe holds data that this run will not read, and [hint] says how to have it read. A
     * verb with something else to work on never waits for a pipe (an agent often holds an empty one open
     * for good), so this only sees what has already arrived.
     */
    fun warnUnread(hint: String) {
        // A redirected file is mostly some loop's input: `while read id; do amy fetch --id $id; done < ids`.
        val target = runCatching { Files.readSymbolicLink(DESCRIPTOR).toString() }.getOrNull()
        if (target != null && !target.startsWith("pipe:")) return
        val waiting =
            try {
                System.`in`.available() > 0
            } catch (e: IOException) {
                Log.w(TAG, "could not look at stdin", e)
                false
            }
        if (waiting) Output.warn("what is piped to stdin was not read: $hint")
    }

    /**
     * Stdin line by line, as it arrives. A thread of its own does the reading, because a blocked read
     * can't be cancelled: it is a daemon, so a verb that stops early (stdout closed, `--timeout`) ends.
     */
    fun lines(ahead: Int = LINES_AHEAD): Flow<String> = linesOf(ahead) { System.`in` }

    /** [lines] of any [source] whose reads can block for as long: a fifo, `<(…)`, a file on a slow mount. It is never closed. */
    fun linesOf(
        ahead: Int = LINES_AHEAD,
        source: () -> InputStream,
    ): Flow<String> =
        flow {
            val input = source()
            val lines = Channel<String>(ahead)
            thread(isDaemon = true, name = "stdin") {
                try {
                    // Not closed: a second `-`, or the next run in the same process, still needs it.
                    val _ = input.bufferedReader().lineSequence().all { lines.trySendBlocking(it).isSuccess }
                    lines.close()
                } catch (e: IOException) {
                    lines.close(e)
                }
            }
            try {
                for (line in lines) emit(line)
            } finally {
                lines.cancel()
            }
        }

    private const val LINES_AHEAD = 64
}

/** One input of a verb that takes several. */
sealed interface Input {
    /** [text] as given; for [InputReader.jsonValues], one complete JSON value. */
    class Value(
        val text: String,
    ) : Input

    /** Something that is not an input the verb can use, and why. Never repeats the input itself. */
    class Broken(
        val reason: String,
    ) : Input
}

/** The inputs of one run, for [forEachInput]. [what] names one of them in errors. */
class Inputs internal constructor(
    val what: String,
    /** One argument and nothing else: its error needs no index to say which input it is about. */
    internal val single: Boolean,
    internal val each: Flow<Input>,
) {
    /** These inputs up to the one after which [done] is true: a stream then ends there, without waiting for its next one. */
    fun until(done: () -> Boolean): Inputs =
        Inputs(
            what,
            single,
            each.transformWhile {
                emit(it)
                !done()
            },
        )

    /** These inputs with each JSON array among them taken apart, for a verb that reads objects. */
    fun elements(): Inputs =
        Inputs(
            what,
            single,
            each.transform { input ->
                val array = (input as? Input.Value)?.let { CliJson.parseOrNull(it.text) as? JsonArray }.orEmpty()
                if (array.isEmpty()) emit(input) else array.forEach { emit(Input.Value(it.toString())) }
            },
        )
}

/**
 * The inputs of a verb that works on a list: its positional arguments, or stdin when it was given none.
 * A `-` stands for stdin among the arguments. Call before [Args.rejectUnknown] (it claims every
 * positional), and collect with [forEachInput].
 *
 * A verb that has something else to do without input must not call these unless a `-` was given: stdin
 * is read because the verb needs it, never because something happens to be piped (an agent or a CI job
 * often holds a pipe open that never ends).
 */
object InputReader {
    /** One input per argument, or per non-blank line of stdin. [what] names it in errors ("entity"). */
    fun lines(
        args: Args,
        what: String,
    ): Inputs = lines(args.positional, what)

    /** The same for a verb whose inputs stand elsewhere than in its positionals. */
    fun lines(
        given: List<String>,
        what: String,
    ): Inputs =
        read(given, what) { source ->
            source.collect { line -> line.trim().takeIf { it.isNotEmpty() }?.let { emit(Input.Value(it)) } }
        }

    /**
     * One input per JSON value, wherever its lines break: NDJSON, pretty-printed objects, or both mixed.
     * amy's own `{"event": {…}}` and `{"events": […]}` results count as the events in them, so
     * `amy --json fetch … | amy verify` works. A broken value costs only itself: reading picks up at the
     * next line that starts a whole one.
     */
    fun jsonValues(
        args: Args,
        what: String,
    ): Inputs = jsonValues(args.positional, what)

    /** The same for a verb whose inputs stand elsewhere than in its positionals: in a repeatable flag, or after a word. */
    fun jsonValues(
        given: List<String>,
        what: String,
    ): Inputs = read(given, what) { source -> source.collectJson { emit(it) } }

    private fun read(
        given: List<String>,
        what: String,
        split: suspend FlowCollector<Input>.(Flow<String>) -> Unit,
    ): Inputs {
        val each =
            flow {
                if (given.isEmpty()) Stdin.requirePiped(what)
                for (argument in given.ifEmpty { listOf(STDIN) }) {
                    split(if (argument == STDIN) Stdin.lines() else argument.lines().asFlow())
                }
            }
        return Inputs(what, single = given.size == 1 && given[0] != STDIN, each)
    }

    private const val STDIN = "-"
}

/** The JSON values of a text that arrives line by line, as [InputReader.jsonValues] finds them. */
internal suspend fun Flow<String>.collectJson(each: suspend (Input) -> Unit) {
    val splitter = JsonSplitter()
    collect { line -> splitter.line(line).forEach { each(it) } }
    splitter.end()?.let { each(it) }
}

/** Cuts text that arrives line by line into complete JSON values. */
internal class JsonSplitter {
    private val buffer = StringBuilder()
    private val open = ArrayDeque<Char>()
    private var inString = false
    private var escaped = false
    private var last = ' '

    /** The buffer can no longer become a value; it is dropped as one when the next whole one starts. */
    private var broken = false

    /** No value has begun: the next line starts one. */
    val idle get() = buffer.isEmpty()

    fun line(text: String): List<Input> {
        // NDJSON: the line is a whole value, and is only looked at character by character when it isn't.
        if (idle && text.startsWith("{")) {
            val whole = text.trimEnd()
            CliJson.parseOrNull(whole)?.let { return unwrap(whole, it) }
        }
        val found = mutableListOf<Input>()
        if (buffer.isNotEmpty() && text.startsWith("{") && (broken || !expectsValue()) && parses(text)) {
            found.add(giveUp())
        }
        if (broken) {
            buffer.append(text)
            return found
        }
        text.forEach { char -> next(char)?.let(found::addAll) }
        // JSON has no line break inside a string, and nothing but an open bracket continues on the next line.
        if (inString || (buffer.isNotEmpty() && open.isEmpty())) broken = true
        if (buffer.isNotEmpty()) buffer.append('\n')
        return found
    }

    /** What is left when the input ends: null, or the value that was cut short. */
    fun end(): Input? = if (buffer.isEmpty()) null else giveUp()

    private fun giveUp(): Input {
        reset()
        return Input.Broken("not a complete JSON value")
    }

    private fun reset() {
        buffer.clear()
        open.clear()
        inString = false
        escaped = false
        broken = false
        last = ' '
    }

    /** Whether an object may start here: after `[`, after a `,` in an array, or after a `:`. */
    private fun expectsValue(): Boolean =
        when (open.lastOrNull()) {
            '[' -> last == '[' || last == ','
            '{' -> last == ':'
            else -> false
        }

    private fun next(char: Char): List<Input>? {
        if (inString) {
            buffer.append(char)
            when {
                escaped -> escaped = false
                char == '\\' -> escaped = true
                char == '"' -> inString = false
            }
            return null
        }
        if (char.isWhitespace()) {
            if (buffer.isNotEmpty()) buffer.append(char)
            return null
        }
        buffer.append(char)
        last = char
        when (char) {
            '"' -> inString = true
            '{', '[' -> open.addLast(char)
            '}', ']' -> open.removeLastOrNull()
        }
        if (open.isNotEmpty() || (char != '}' && char != ']')) return null
        val whole = buffer.toString()
        reset()
        return unwrap(whole, CliJson.parseOrNull(whole) ?: return listOf(Input.Broken("not valid JSON")))
    }

    private fun parses(text: String): Boolean = CliJson.parseOrNull(text) != null

    private fun unwrap(
        text: String,
        value: JsonElement,
    ): List<Input> {
        val envelope = (value as? JsonObject)?.takeIf { "kind" !in it && "kinds" !in it } ?: return listOf(Input.Value(text))
        (envelope["event"] as? JsonObject)?.let { return listOf(Input.Value(it.toString())) }
        (envelope["events"] as? JsonArray)?.let { events -> return events.map { Input.Value(it.toString()) } }
        return listOf(Input.Value(text))
    }
}

/**
 * Runs [action] once per input, one after the other, and answers with the exit code of the whole. The
 * batch rule every verb shares:
 *
 * - each input that works writes its own result to stdout (one JSON object per line under `--json`);
 * - one that fails writes its error to stderr, with `input_index` (from 0), and the rest still run;
 * - the exit code is 1 when any failed, unless there was only one input: then it is that one's own.
 *
 * [action] is the single-input verb: it emits its result and returns 0, or returns `Output.error(…)`.
 * No input at all is an error.
 */
suspend fun forEachInput(
    inputs: Inputs,
    action: suspend (String) -> Int,
): Int = forEachInput(inputs, whenEmpty = { missing(inputs) }, action = action)

/** The same, with [whenEmpty] answering when there was no input at all, for a verb that has something to do without one. */
suspend fun forEachInput(
    inputs: Inputs,
    whenEmpty: suspend () -> Int,
    action: suspend (String) -> Int,
): Int = runEach(inputs, inputs.each.map<Input, suspend () -> Int> { input -> { run(input, action) } }, whenEmpty)

/**
 * [forEachInput] for a verb whose costly part, [prepare], can be done for several inputs at once: it runs
 * on every core, ahead of [action], which still gets one after the other in the order they came.
 */
suspend fun <T> forEachPrepared(
    inputs: Inputs,
    prepare: suspend (String) -> T,
    action: suspend (T) -> Int,
): Int =
    coroutineScope {
        val prepared =
            inputs.each
                .map<Input, suspend () -> Int> { input ->
                    val ahead = async(Dispatchers.Default) { (input as? Input.Value)?.let { runCatching { prepare(it.text) } } }
                    val next: suspend () -> Int = { run(input) { action(ahead.await()!!.getOrThrow()) } }
                    next
                }.buffer(PREPARED_AHEAD)
        runEach(inputs, prepared, whenEmpty = { missing(inputs) })
    }

private const val PREPARED_AHEAD = 64

private fun missing(inputs: Inputs) = Output.error("bad_args", "missing ${inputs.what}: give it as an argument or pipe it to stdin")

private suspend fun runEach(
    inputs: Inputs,
    each: Flow<suspend () -> Int>,
    whenEmpty: suspend () -> Int,
): Int {
    var count = 0
    var failed = 0
    var code = 0
    val finished =
        Output.whileOpen {
            each.collect { next ->
                val index = count++
                val result = Output.forInput(index.takeUnless { it == 0 && inputs.single }) { next() }
                if (result != 0) {
                    failed++
                    code = result
                }
            }
        }
    return when {
        finished == null -> Output.EXIT_CLOSED
        count == 0 -> whenEmpty()
        count == 1 -> code
        else -> if (failed > 0) 1 else 0
    }
}

private suspend fun run(
    input: Input,
    action: suspend (String) -> Int,
): Int =
    try {
        when (input) {
            is Input.Value -> action(input.text)
            is Input.Broken -> Output.error("bad_args", input.reason)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: IllegalArgumentException) {
        Output.error("bad_args", e.message)
    } catch (e: AwaitTimeout) {
        Output.error("timeout", e.message)
    } catch (e: CliFailure) {
        Output.error(e.code, e.message, e.extra)
    } catch (e: Exception) {
        Output.error("runtime", "${e::class.simpleName}: ${e.message}")
    }
