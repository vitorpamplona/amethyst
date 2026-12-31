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
@file:OptIn(ExperimentalWasmJsInterop::class)

package com.vitorpamplona.amethyst.web

import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.vitorpamplona.amethyst.commons.speech.SpeechEngine
import com.vitorpamplona.amethyst.commons.speech.SpeechException
import com.vitorpamplona.amethyst.commons.speech.SpeechFailure
import com.vitorpamplona.amethyst.commons.speech.SpeechInterruptedException
import com.vitorpamplona.amethyst.commons.speech.SpeechSession
import com.vitorpamplona.amethyst.commons.speech.SpeechVoice
import com.vitorpamplona.amethyst.commons.speech.chooseVoice
import com.vitorpamplona.amethyst.commons.speech.speechPieces
import com.vitorpamplona.amethyst.commons.ui.note.SpeakNameIcon
import com.vitorpamplona.amethyst.commons.ui.theme.StdButtonSizeModifier
import com.vitorpamplona.amethyst.commons.ui.theme.placeholderText
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny

/** Whether this browser can read aloud at all. Which voices it has comes later, see [WebSpeech]. */
internal fun canSpeak(): Boolean = js("typeof globalThis.speechSynthesis === 'object' && typeof globalThis.SpeechSynthesisUtterance === 'function'")

/**
 * Reads aloud with the browser's `speechSynthesis`, and only with voices on the device: Chrome's own
 * "Google" voices would send the text to Google. As Android's holds the audio focus, a reading silences
 * the page's players, and stops when one starts to sound.
 */
internal object WebSpeech : SpeechEngine {
    private const val VOICES_TIMEOUT_MS = 3_000L
    private const val VOICES_POLL_MS = 100L

    private var active: WebSpeechSession? = null

    /** One voice at a time: a name read out stops the paper being read, and the other way round. */
    override suspend fun open(language: String?): SpeechSession {
        val voice = chooseVoice(voices(), language, deviceLanguages().split(','))
        active?.interrupt()
        return WebSpeechSession(voice.index, voice.language).also { active = it }
    }

    fun close(session: WebSpeechSession) {
        if (active !== session) return
        active = null
        cancelSpeech()
    }

    /** Whether the device has any voice of its own. */
    suspend fun hasVoice(): Boolean = canSpeak() && voices().any { it.isLocal }

    /** The browser reads its voices in the background after the first question. Some have none, so it gives up. */
    private suspend fun voices(): List<SpeechVoice> {
        withTimeoutOrNull(VOICES_TIMEOUT_MS) {
            while (voiceCount() == 0) delay(VOICES_POLL_MS)
        }
        return List(voiceCount()) { SpeechVoice(it, voiceLanguage(it), isVoiceLocal(it), isVoiceDefault(it)) }
    }
}

internal class WebSpeechSession(
    private val voice: Int,
    private val language: String,
) : SpeechSession {
    private var said: CompletableDeferred<Unit>? = null
    private var interrupted = false

    /** Anything else that sounds in the page takes over. */
    private val listening = silencePlayersUntilOnePlays(::interrupt)

    fun interrupt() {
        if (interrupted) return
        interrupted = true
        said?.completeExceptionally(SpeechInterruptedException())
        cancelSpeech()
    }

    override suspend fun say(
        text: String,
        rate: Float,
    ) = speechPieces(text).forEach { sayPiece(it, rate) }

    private suspend fun sayPiece(
        text: String,
        rate: Float,
    ) {
        if (interrupted) throw SpeechInterruptedException()
        val current = CompletableDeferred<Unit>()
        said = current
        try {
            speak(text, voice, language, rate.toDouble(), onEnd = { current.complete(Unit) }) { error ->
                val failure =
                    when (error) {
                        // Stopped from outside this session: another tab, or the system.
                        "interrupted", "canceled" -> SpeechInterruptedException()

                        "language-unavailable", "voice-unavailable" -> SpeechException(SpeechFailure.NO_LANGUAGE)

                        "synthesis-unavailable" -> SpeechException(SpeechFailure.NO_ENGINE)

                        // Among them "not-allowed": the user has not clicked anywhere in the page yet.
                        else -> SpeechException(SpeechFailure.FAILED, IllegalStateException(error))
                    }
                current.completeExceptionally(failure)
            }
            // A voice that died mid-passage calls back nobody.
            withTimeoutOrNull(longestMs(text, rate)) { current.await() } ?: throw SpeechException(SpeechFailure.FAILED)
        } finally {
            said = null
            if (!current.isCompleted && !interrupted) cancelSpeech()
        }
    }

    override fun close() {
        stopListeningToPlayers(listening)
        WebSpeech.close(this)
    }

    /** Slower than any voice reads, plus its start. */
    private fun longestMs(
        text: String,
        rate: Float,
    ): Long = 20_000 + (text.length * 250 / rate).toLong()
}

/** The profile's "how do I say this name" button, as Android's DrawPlayName. Not shown on a device without a voice. */
@Composable
internal fun WebSpeakNameButton(name: String) {
    val hasVoice = produceState(false) { value = WebSpeech.hasVoice() }
    if (!hasVoice.value) return
    val scope = rememberCoroutineScope()
    val speaking = remember { arrayOfNulls<Job>(1) }
    IconButton(
        onClick = {
            val before = speaking[0]
            speaking[0] =
                scope.launch {
                    before?.cancelAndJoin()
                    try {
                        WebSpeech.open(null).use { it.say(name, 1f) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w("WebSpeech", "Could not say the name", e)
                    }
                }
        },
        modifier = StdButtonSizeModifier,
    ) {
        SpeakNameIcon(modifier = StdButtonSizeModifier, tint = MaterialTheme.colorScheme.placeholderText)
    }
}

private fun voiceCount(): Int = js("globalThis.speechSynthesis.getVoices().length")

private fun voiceLanguage(index: Int): String = js("globalThis.speechSynthesis.getVoices()[index].lang || ''")

private fun isVoiceLocal(index: Int): Boolean = js("globalThis.speechSynthesis.getVoices()[index].localService === true")

private fun isVoiceDefault(index: Int): Boolean = js("globalThis.speechSynthesis.getVoices()[index].default === true")

private fun deviceLanguages(): String = js("(globalThis.navigator.languages || [globalThis.navigator.language]).join(',')")

/**
 * Says [text]. The page keeps hold of the utterance, or Chrome may forget it, and its end, halfway. The
 * short wait is for Chrome too: it drops what is said right after a cancel.
 */
private fun speak(
    text: String,
    voice: Int,
    language: String,
    rate: Double,
    onEnd: () -> Unit,
    onError: (String) -> Unit,
): Unit =
    js(
        """{
            const synthesis = globalThis.speechSynthesis
            const utterance = new SpeechSynthesisUtterance(text)
            const chosen = synthesis.getVoices()[voice]
            if (!chosen || chosen.localService !== true) {
                onError('voice-unavailable')
            } else {
                utterance.voice = chosen
                utterance.lang = language.replace('_', '-')
                utterance.rate = rate
                const finish = report => {
                    if (globalThis.amethystSaying !== utterance) return
                    globalThis.amethystSaying = null
                    report()
                }
                utterance.onend = () => finish(onEnd)
                utterance.onerror = event => finish(() => onError(event.error || 'unknown'))
                globalThis.amethystSaying = utterance
                setTimeout(() => {
                    if (globalThis.amethystSaying !== utterance) return
                    // Left paused by another page, nothing would sound.
                    synthesis.resume()
                    synthesis.speak(utterance)
                }, synthesis.speaking || synthesis.pending ? 100 : 0)
            }
        }""",
    )

private fun cancelSpeech(): Unit =
    js(
        """{
            globalThis.amethystSaying = null
            globalThis.speechSynthesis.cancel()
        }""",
    )

private external interface PlayersListening : JsAny

private fun silencePlayersUntilOnePlays(onPlays: () -> Unit): PlayersListening =
    js(
        """(() => {
            const sounds = media => media instanceof HTMLMediaElement && !media.paused && !media.muted && media.volume > 0
            document.querySelectorAll('video, audio').forEach(media => { if (sounds(media)) media.pause() })
            const listener = event => { if (sounds(event.target)) onPlays() }
            // Media events don't bubble, but they are seen on the way down.
            document.addEventListener('playing', listener, true)
            document.addEventListener('volumechange', listener, true)
            // A voice goes on after its page is gone in some browsers.
            const leave = () => globalThis.speechSynthesis.cancel()
            globalThis.addEventListener('pagehide', leave)
            return { listener: listener, leave: leave }
        })()""",
    )

private fun stopListeningToPlayers(listening: PlayersListening): Unit =
    js(
        """{
            document.removeEventListener('playing', listening.listener, true)
            document.removeEventListener('volumechange', listening.listener, true)
            globalThis.removeEventListener('pagehide', listening.leave)
        }""",
    )
