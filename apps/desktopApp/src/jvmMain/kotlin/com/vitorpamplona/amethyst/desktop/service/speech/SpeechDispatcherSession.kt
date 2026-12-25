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
package com.vitorpamplona.amethyst.desktop.service.speech

import com.vitorpamplona.amethyst.commons.speech.SpeechException
import com.vitorpamplona.amethyst.commons.speech.SpeechFailure
import com.vitorpamplona.amethyst.commons.speech.SpeechInterruptedException
import com.vitorpamplona.amethyst.desktop.update.hasCommand
import com.vitorpamplona.amethyst.desktop.update.runQuietly
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.Channels
import java.nio.channels.SocketChannel
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.roundToInt

/**
 * A connection to Speech Dispatcher, the Linux desktops' speech service, in its own protocol (SSIP):
 * it speaks with the voice the user set up for the system. Not through `spd-say`, whose cancel
 * silences every program on the computer, the user's screen reader included. This one's own words
 * are the lowest priority: any other program cuts in, is never cut off, and the passage is said
 * again after it.
 */
internal class SpeechDispatcherSession private constructor(
    private val socket: SocketChannel,
) : OutsideVoice {
    /** The answers to commands, by their code and first line; events don't come here. */
    private val answers = LinkedBlockingQueue<Pair<String, String>>()

    /** What became of each message: true once said, false when it was cut. Whoever comes first makes it. */
    private val ends = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()

    /** The messages that were heard at all: one sent while another program speaks is dropped at once. */
    private val begun: MutableSet<String> = ConcurrentHashMap.newKeySet()

    @Volatile
    private var gone = false

    init {
        thread(isDaemon = true, name = "speech-dispatcher") { listen() }
    }

    private fun end(message: String) = ends.computeIfAbsent(message) { CompletableDeferred() }

    private fun listen() {
        try {
            var first: String? = null
            Channels.newReader(socket, Charsets.UTF_8).buffered().forEachLine { line ->
                if (line.length < 4) return@forEachLine
                val start = first ?: line.substring(4)
                first = start
                // "225-7" goes on; "225 OK MESSAGE QUEUED" ends the answer.
                if (line[3] == '-') return@forEachLine
                first = null
                when (val code = line.substring(0, 3)) {
                    BEGUN -> begun.add(start)
                    SAID -> end(start).complete(true)
                    CUT -> end(start).complete(false)
                    else -> if (!code.startsWith('7')) answers.add(code to start)
                }
            }
        } catch (_: IOException) {
            // Closed, by either side.
        }
        gone = true
        answers.add(NO_ANSWER)
        ends.values.forEach { it.completeExceptionally(SpeechException(SpeechFailure.FAILED)) }
    }

    /** Sends [line] and returns the first line of its answer. One at a time. */
    @Synchronized
    private fun ask(line: String): String {
        try {
            if (gone) throw SpeechException(SpeechFailure.FAILED)
            val bytes = ByteBuffer.wrap("$line\r\n".toByteArray())
            while (bytes.hasRemaining()) socket.write(bytes)
        } catch (e: IOException) {
            throw SpeechException(SpeechFailure.FAILED, e)
        }
        val (code, answer) = answers.poll(ANSWER_TIMEOUT_SEC, TimeUnit.SECONDS) ?: NO_ANSWER
        if (!code.startsWith('2')) throw SpeechException(SpeechFailure.FAILED)
        return answer
    }

    /** Queues [text] and returns its message id. */
    @Synchronized
    private fun speak(text: String): String {
        ask("SPEAK")
        return ask(ssipText(text) + "\r\n.")
    }

    override suspend fun say(
        text: String,
        rate: Float,
    ) {
        ends.clear()
        begun.clear()
        var quiet = false
        try {
            withContext(Dispatchers.IO) { ask("SET SELF RATE ${ssipRate(rate)}") }
            var cuts = 0
            repeat(MOST_TRIES) {
                val message = withContext(Dispatchers.IO) { speak(text) }
                val said = withTimeoutOrNull(DesktopSpeech.longest(text, rate) * 1000) { waitFor(message) } ?: throw SpeechException(SpeechFailure.FAILED)
                if (said) {
                    quiet = true
                    return
                }
                if (message in begun && ++cuts == MOST_CUTS) {
                    quiet = true
                    throw SpeechInterruptedException()
                }
                delay(TRY_AGAIN_MS)
            }
            // Something else has been speaking all along.
            quiet = true
            throw SpeechInterruptedException()
        } finally {
            if (!quiet) withContext(NonCancellable + Dispatchers.IO) { cancel() }
        }
    }

    private suspend fun waitFor(message: String): Boolean {
        val end = end(message)
        if (gone) throw SpeechException(SpeechFailure.FAILED)
        return end.await()
    }

    /** This connection's words only. */
    private fun cancel() {
        val _ = runCatching { ask("CANCEL SELF") }
    }

    override fun silence() {
        cancel()
        close()
    }

    override fun close() {
        gone = true
        val _ = runCatching { socket.close() }
    }

    companion object {
        private const val BEGUN = "701"
        private const val SAID = "702"
        private const val CUT = "703"
        private const val ANSWER_TIMEOUT_SEC = 5L
        private const val START_TRIES = 20
        private val NO_ANSWER = "" to ""

        /** How often a passage is cut before the reading pauses: somebody wants silence. */
        private const val MOST_CUTS = 3

        /** Two minutes of another program speaking, and the reading pauses. */
        private const val MOST_TRIES = 240
        private const val TRY_AGAIN_MS = 500L

        /** Null when the computer has no Speech Dispatcher, or it doesn't answer. */
        fun connect(language: String?): SpeechDispatcherSession? {
            val address = ssipSocket(System.getenv(), System.getProperty("user.home").orEmpty())
            var socket = open(address)
            // Most desktops start it when the first program asks.
            if (socket == null && hasCommand("speech-dispatcher") && runQuietly("speech-dispatcher", "--spawn")) {
                for (i in 1..START_TRIES) {
                    socket = open(address) ?: Thread.sleep(100).let { null }
                    if (socket != null) break
                }
            }
            val session = SpeechDispatcherSession(socket ?: return null)
            return try {
                session.ask("SET SELF CLIENT_NAME user:amethyst:reader")
                session.ask("SET SELF PRIORITY NOTIFICATION")
                session.ask("SET SELF NOTIFICATION BEGIN ON")
                session.ask("SET SELF NOTIFICATION END ON")
                session.ask("SET SELF NOTIFICATION CANCEL ON")
                if (language != null) session.ask("SET SELF LANGUAGE $language")
                session
            } catch (_: SpeechException) {
                session.close()
                null
            }
        }

        private fun open(address: File): SocketChannel? {
            val socket = SocketChannel.open(StandardProtocolFamily.UNIX)
            return try {
                socket.connect(UnixDomainSocketAddress.of(address.toPath()))
                socket
            } catch (_: IOException) {
                socket.close()
                null
            }
        }
    }
}

/** Where Speech Dispatcher listens, found as its own library does. */
internal fun ssipSocket(
    env: Map<String, String>,
    home: String,
): File {
    env["SPEECHD_ADDRESS"]?.removePrefix("unix_socket:")?.takeIf { it.startsWith("/") }?.let { return File(it) }
    val runtime = env["XDG_RUNTIME_DIR"]?.ifEmpty { null } ?: env["XDG_CACHE_HOME"]?.ifEmpty { null } ?: "$home/.cache"
    return File(runtime, "speech-dispatcher/speechd.sock")
}

/** One line, as SSIP takes a text: a line that is a lone dot would end it, so one in front is doubled. */
internal fun ssipText(text: String): String = text.replace(LINE_BREAKS, " ").let { if (it.startsWith('.')) ".$it" else it }

private val LINE_BREAKS = Regex("[\\r\\n]+")

/** Speech Dispatcher's rate runs from -100 to 100 around the normal pace. */
internal fun ssipRate(rate: Float): Int = ((rate - 1) * 50).roundToInt().coerceIn(-100, 100)
