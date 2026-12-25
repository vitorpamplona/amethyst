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
package com.vitorpamplona.amethyst.service.tts

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.front_page_listen
import com.vitorpamplona.amethyst.commons.resources.front_page_title
import com.vitorpamplona.amethyst.commons.resources.pause
import com.vitorpamplona.amethyst.commons.speech.SpeechEngine
import com.vitorpamplona.amethyst.commons.speech.SpeechException
import com.vitorpamplona.amethyst.commons.speech.SpeechFailure
import com.vitorpamplona.amethyst.commons.speech.SpeechInterruptedException
import com.vitorpamplona.amethyst.commons.speech.SpeechSession
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference

/** Reads aloud with the phone's text-to-speech engine, as the media the user is listening to: it holds the audio focus. */
class AndroidSpeech(
    private val context: Context,
) : SpeechEngine {
    override suspend fun open(language: String?): SpeechSession =
        withContext(Dispatchers.Main.immediate) {
            val started = CompletableDeferred<Int>()
            val tts = TextToSpeech(context) { started.complete(it) }
            var session: AndroidSpeechSession? = null
            try {
                if (withTimeoutOrNull(START_TIMEOUT_MS) { started.await() } != TextToSpeech.SUCCESS) throw SpeechException(SpeechFailure.NO_ENGINE)
                if (language != null && withContext(Dispatchers.IO) { tts.setLanguage(Locale.forLanguageTag(language)) } < TextToSpeech.LANG_AVAILABLE) {
                    throw SpeechException(SpeechFailure.NO_LANGUAGE)
                }
                val words = SpeechNotice(loadStringRes(Res.string.front_page_title), loadStringRes(Res.string.front_page_listen), loadStringRes(Res.string.pause))
                AndroidSpeechSession(context, tts, words).also {
                    it.takeAudio()
                    session = it
                }
            } finally {
                if (session == null) tts.shutdown()
            }
        }

    private companion object {
        const val START_TIMEOUT_MS = 10_000L
    }
}

private class AndroidSpeechSession(
    private val context: Context,
    private val tts: TextToSpeech,
    private val notice: SpeechNotice,
) : SpeechSession {
    private class Passage(
        val id: String,
        /** False when a short sound cut it: it is said again. */
        val said: CompletableDeferred<Boolean> = CompletableDeferred(),
    )

    private val current = AtomicReference<Passage?>(null)

    @Volatile
    private var interrupted = false
    private var count = 0

    /** A short sound (a notification, a call) has the audio: the reading waits for it to end. */
    private val held = MutableStateFlow(false)

    private val audio = context.getSystemService<AudioManager>()
    private val attributes =
        AudioAttributes
            .Builder()
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .build()

    private val focus =
        AudioFocusRequest
            .Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes)
            // Speech under a notification's sound is lost speech: wait instead of ducking.
            .setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener { change ->
                when (change) {
                    AudioManager.AUDIOFOCUS_GAIN -> held.value = false
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> hold()
                    AudioManager.AUDIOFOCUS_LOSS -> interrupt()
                }
            }.build()

    /** The headphones came out: never go on reading through the speaker. */
    private val unplugged =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) = interrupt()
        }

    /** The engine's own audio keeps the phone awake only while it plays: this covers the gap between passages. */
    private val wakeLock =
        context
            .getSystemService<PowerManager>()
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "amethyst:speech")
            ?.apply { setReferenceCounted(false) }

    init {
        tts.setAudioAttributes(attributes)
        tts.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}

                override fun onDone(id: String?) {
                    passage(id)?.said?.complete(true)
                }

                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) {
                    passage(id)?.said?.completeExceptionally(SpeechException(SpeechFailure.FAILED))
                }

                override fun onError(
                    id: String?,
                    errorCode: Int,
                ) {
                    val failure = if (errorCode == TextToSpeech.ERROR_NOT_INSTALLED_YET) SpeechFailure.NO_LANGUAGE else SpeechFailure.FAILED
                    passage(id)?.said?.completeExceptionally(SpeechException(failure))
                }

                // Stopped from outside this session.
                override fun onStop(
                    id: String?,
                    interrupted: Boolean,
                ) {
                    passage(id)?.said?.completeExceptionally(SpeechInterruptedException())
                }
            },
        )
    }

    private fun passage(id: String?): Passage? = current.get()?.takeIf { it.id == id }

    /** Throws [SpeechInterruptedException] when something more important holds the sound (a call). */
    fun takeAudio() {
        if (audio != null && audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) throw SpeechInterruptedException()
        ContextCompat.registerReceiver(context, unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED)
        SpeechForegroundService.start(context, notice, ::interrupt)
    }

    private fun hold() {
        held.value = true
        current.get()?.said?.complete(false)
        tts.stop()
        letSleep()
    }

    private fun letSleep() {
        if (wakeLock?.isHeld == true) wakeLock.release()
    }

    private fun interrupt() {
        interrupted = true
        held.value = false
        current.get()?.said?.completeExceptionally(SpeechInterruptedException())
        tts.stop()
    }

    override suspend fun say(
        text: String,
        rate: Float,
    ) {
        do {
            held.first { !it }
        } while (!sayOnce(text, rate))
    }

    /** False when a short sound cut in. */
    private suspend fun sayOnce(
        text: String,
        rate: Float,
    ): Boolean {
        val passage = Passage((++count).toString())
        current.set(passage)
        try {
            if (interrupted) throw SpeechInterruptedException()
            wakeLock?.acquire(LONGEST_PASSAGE_MS)
            // The engine is another process, and answers when it can: never on the main thread.
            val taken =
                withContext(Dispatchers.IO) {
                    tts.setSpeechRate(rate)
                    tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, passage.id)
                }
            if (taken != TextToSpeech.SUCCESS) throw SpeechException(SpeechFailure.FAILED)
            // Cut while the engine was taking it, too early for the stop to reach it.
            if (passage.said.isCompleted) tts.stop()
            // An engine that died mid-passage calls back nobody.
            return withTimeoutOrNull(LONGEST_PASSAGE_MS) { passage.said.await() } ?: throw SpeechException(SpeechFailure.FAILED)
        } finally {
            current.compareAndSet(passage, null)
            if (!passage.said.isCompleted) tts.stop()
        }
    }

    override fun close() {
        current.set(null)
        tts.stop()
        tts.shutdown()
        val _ = runCatching { context.unregisterReceiver(unplugged) }
        audio?.abandonAudioFocusRequest(focus)
        letSleep()
        SpeechForegroundService.stop(context)
    }

    private companion object {
        const val LONGEST_PASSAGE_MS = 3 * 60_000L
    }
}
