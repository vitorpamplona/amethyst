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

import com.vitorpamplona.amethyst.commons.speech.SpeechEngine
import com.vitorpamplona.amethyst.commons.speech.SpeechException
import com.vitorpamplona.amethyst.commons.speech.SpeechFailure
import com.vitorpamplona.amethyst.commons.speech.SpeechSession
import com.vitorpamplona.amethyst.desktop.update.hasCommand
import com.vitorpamplona.amethyst.desktop.update.runCapturing
import com.vitorpamplona.amethyst.desktop.update.runQuietly
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** A session whose voice is outside this process, and goes on without it unless told to stop. */
internal interface OutsideVoice : SpeechSession {
    fun silence()
}

/** Reads aloud with the computer's own text-to-speech: Speech Dispatcher, System.Speech, or a [SpeechProgram]. */
class DesktopSpeech : SpeechEngine {
    override suspend fun open(language: String?): SpeechSession =
        withContext(Dispatchers.IO) {
            val os = System.getProperty("os.name").orEmpty()
            val tag = safeLanguage(language)
            val session =
                when {
                    os.startsWith("Mac", ignoreCase = true) -> program(SpeechProgram.SAY, tag)
                    os.startsWith("Windows", ignoreCase = true) -> WindowsSpeechSession.open(tag)
                    else -> SpeechDispatcherSession.connect(tag) ?: program(SpeechProgram.ESPEAK_NG, tag)
                }
            speaking = session
            if (quitting) session.silence()
            session
        }

    private fun program(
        program: SpeechProgram,
        language: String?,
    ): OutsideVoice {
        if (!hasCommand(program.executable)) throw SpeechException(SpeechFailure.NO_ENGINE)
        if (language == null) return ProgramSession(program, null)
        val voice = voices[program to language] ?: Voice(voiceFor(program, language)).also { voices[program to language] = it }
        return ProgramSession(program, voice.name)
    }

    /** [name] is null for the voice the program picks by itself. */
    private class Voice(
        val name: String?,
    )

    /** The voices found so far: asking a program for them takes it a moment. A missing one is asked for again. */
    private val voices = ConcurrentHashMap<Pair<SpeechProgram, String>, Voice>()

    private fun voiceFor(
        program: SpeechProgram,
        language: String,
    ): String? =
        when (program) {
            SpeechProgram.SAY -> {
                // The user picked their system voice for their own language: it stays.
                if (Locale.forLanguageTag(language).language == Locale.getDefault().language) {
                    null
                } else {
                    macVoice(runCapturing(program.executable, "-v", "?", timeoutSec = 10).second, language) ?: throw SpeechException(SpeechFailure.NO_LANGUAGE)
                }
            }

            // eSpeak names its voices by language, some only without the region ("de", not "de-DE").
            SpeechProgram.ESPEAK_NG -> {
                listOf(language, language.substringBefore('-')).firstOrNull { runQuietly(program.executable, "-q", "-v", it.lowercase(), "a") }
                    ?: throw SpeechException(SpeechFailure.NO_LANGUAGE)
            }
        }

    companion object {
        @Volatile
        private var speaking: OutsideVoice? = null

        @Volatile
        private var quitting = false

        /** The app is going away: the voice would go on reading without it. */
        fun shutdown() {
            quitting = true
            speaking?.silence()
        }

        /** Slower than any voice reads, plus its start, in seconds: past it, it is stuck (no sound device). */
        internal fun longest(
            text: String,
            rate: Float,
        ): Long = 20 + (text.length * 0.25 / rate).toLong()
    }
}

/** One process a passage. */
private class ProgramSession(
    private val program: SpeechProgram,
    private val voice: String?,
) : OutsideVoice {
    @Volatile
    private var process: Process? = null

    @Volatile
    private var silenced = false

    override suspend fun say(
        text: String,
        rate: Float,
    ) {
        val code = runInterruptible(Dispatchers.IO) { run(program.command(voice, rate), text, DesktopSpeech.longest(text, rate)) }
        if (code != 0) throw SpeechException(SpeechFailure.FAILED)
    }

    /** Blocks until the program is done. An interrupt (the reading was paused) kills it. */
    private fun run(
        command: List<String>,
        text: String,
        timeoutSec: Long,
    ): Int {
        if (silenced) throw SpeechException(SpeechFailure.FAILED)
        val process =
            try {
                ProcessBuilder(command)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start()
            } catch (e: IOException) {
                throw SpeechException(SpeechFailure.NO_ENGINE, e)
            }
        this.process = process
        try {
            try {
                process.outputStream.use { it.write(text.toByteArray()) }
            } catch (_: IOException) {
                // It exited without reading: its exit code says why.
            }
            if (silenced || !process.waitFor(timeoutSec, TimeUnit.SECONDS)) throw SpeechException(SpeechFailure.FAILED)
            return process.exitValue()
        } finally {
            process.destroyForcibly()
        }
    }

    override fun silence() {
        silenced = true
        process?.destroyForcibly()
    }

    // Each passage's process ends with its say().
    override fun close() {}
}
