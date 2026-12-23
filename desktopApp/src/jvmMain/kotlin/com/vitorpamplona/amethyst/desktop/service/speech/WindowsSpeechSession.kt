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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.io.IOException
import java.util.Base64
import java.util.Locale
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * Windows PowerShell and .NET's System.Speech, on every Windows. One PowerShell reads the whole
 * paper, a command a passage: starting one takes about a second. Cancelling a passage kills it, the
 * only way to cut a voice that is speaking, and the next passage starts another.
 */
internal class WindowsSpeechSession private constructor(
    private val language: String?,
    private val command: List<String>,
) : OutsideVoice {
    private class Shell(
        val process: Process,
    ) {
        val lines = LinkedBlockingQueue<String>()

        init {
            thread(isDaemon = true, name = "windows-speech") {
                try {
                    process.inputStream.bufferedReader().forEachLine(lines::add)
                } catch (_: IOException) {
                    // Killed.
                }
                lines.add(FAILED)
            }
        }

        /** Runs [script], one line, and returns the mark it printed; [FAILED] when it died or took too long. */
        fun run(
            script: String,
            timeoutSec: Long,
        ): String {
            try {
                process.outputStream.write("$script\n".toByteArray())
                process.outputStream.flush()
            } catch (_: IOException) {
                return FAILED
            }
            val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSec)
            while (true) {
                val line = lines.poll(until - System.nanoTime(), TimeUnit.NANOSECONDS) ?: return FAILED
                MARKS.firstOrNull { it in line }?.let { return it }
            }
        }
    }

    @Volatile
    private var shell: Shell? = null

    @Volatile
    private var silenced = false

    /** Blocks until a PowerShell with the voice is up. */
    private fun start(): Shell {
        if (silenced) throw SpeechException(SpeechFailure.FAILED)
        val process =
            try {
                ProcessBuilder(command).redirectErrorStream(true).start()
            } catch (e: IOException) {
                throw SpeechException(SpeechFailure.NO_ENGINE, e)
            }
        val started = Shell(process)
        shell = started
        var ready = false
        try {
            when (started.run(windowsSetup(language), START_TIMEOUT_SEC)) {
                DONE -> ready = true
                NO_VOICE -> throw SpeechException(SpeechFailure.NO_LANGUAGE)
                else -> throw SpeechException(SpeechFailure.NO_ENGINE)
            }
        } finally {
            if (!ready) kill()
        }
        return started
    }

    override suspend fun say(
        text: String,
        rate: Float,
    ) = runInterruptible(Dispatchers.IO) {
        val shell = shell ?: start()
        var said = false
        try {
            said = shell.run(windowsPassage(text, rate), DesktopSpeech.longest(text, rate)) == DONE
        } finally {
            if (!said) kill()
        }
        if (!said) throw SpeechException(SpeechFailure.FAILED)
    }

    private fun kill() {
        shell?.process?.destroyForcibly()
        shell = null
    }

    override fun silence() {
        silenced = true
        kill()
    }

    override fun close() = kill()

    companion object {
        const val DONE = "amethyst:done"
        const val NO_VOICE = "amethyst:no-voice"
        const val FAILED = "amethyst:failed"
        private val MARKS = listOf(DONE, NO_VOICE, FAILED)
        private const val START_TIMEOUT_SEC = 30L

        /** Its commands come by stdin, so nothing of the page is ever in a command line. */
        private val POWERSHELL = listOf("powershell.exe", "-NoProfile", "-NonInteractive", "-Command", "-")

        suspend fun open(
            language: String?,
            command: List<String> = POWERSHELL,
        ): WindowsSpeechSession = WindowsSpeechSession(language?.let { Locale.forLanguageTag(it).language }, command).also { runInterruptible(Dispatchers.IO) { it.start() } }
    }
}

private fun mark(mark: String) = "[Console]::Out.WriteLine('$mark')"

/** Loads System.Speech with a voice for the two-letter [language]; the user's own voice stays when it already speaks it. */
internal fun windowsSetup(language: String?): String {
    val pick =
        if (language == null) {
            mark(WindowsSpeechSession.DONE)
        } else {
            "\$voices = @(\$speech.GetInstalledVoices() | Where-Object { \$_.Enabled -and \$_.VoiceInfo.Culture.TwoLetterISOLanguageName -eq '$language' }); " +
                "if (\$voices.Count -eq 0) { ${mark(WindowsSpeechSession.NO_VOICE)} } else { " +
                "if (\$speech.Voice.Culture.TwoLetterISOLanguageName -ne '$language') { \$speech.SelectVoice(\$voices[0].VoiceInfo.Name) }; " +
                "${mark(WindowsSpeechSession.DONE)} }"
        }
    return "\$ErrorActionPreference = 'Stop'; try { Add-Type -AssemblyName System.Speech; " +
        "\$speech = New-Object System.Speech.Synthesis.SpeechSynthesizer; $pick } catch { ${mark(WindowsSpeechSession.FAILED)} }"
}

/** Says [text], which goes in as Base64: no quoting or code page stands between the JVM and PowerShell. */
internal fun windowsPassage(
    text: String,
    rate: Float,
): String {
    val encoded = Base64.getEncoder().encodeToString(text.toByteArray())
    return "try { \$speech.Rate = ${windowsRate(rate)}; \$speech.Speak([Text.Encoding]::UTF8.GetString([Convert]::FromBase64String('$encoded'))); " +
        "${mark(WindowsSpeechSession.DONE)} } catch { ${mark(WindowsSpeechSession.FAILED)} }"
}

/** System.Speech's rate runs from -10 to 10, a third of the pace to three times it. */
internal fun windowsRate(rate: Float): Int = (10 * ln(rate.toDouble()) / ln(3.0)).roundToInt().coerceIn(-10, 10)
