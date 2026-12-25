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
package com.vitorpamplona.amethyst.commons.frontpage

import androidx.compose.runtime.Immutable
import com.vitorpamplona.amethyst.commons.speech.SpeechEngine
import com.vitorpamplona.amethyst.commons.speech.SpeechException
import com.vitorpamplona.amethyst.commons.speech.SpeechFailure
import com.vitorpamplona.amethyst.commons.speech.SpeechInterruptedException
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A paper being read aloud, or paused, as the player bar shows it. */
@Immutable
data class PaperReading(
    /** Which edition it is, so another one on screen isn't taken for it. */
    val edition: String,
    /** The headline of the story being read; null before the first one. */
    val title: String?,
    /** Zero-based. */
    val story: Int,
    val stories: Int,
    val playing: Boolean,
    val speed: Float,
    val failure: SpeechFailure? = null,
)

/**
 * Reads one paper aloud with the device's voice, story by story. Pausing stops the voice and
 * keeps the place: an engine can't be trusted to pause mid-sentence on every platform, so playing
 * again repeats the passage it stopped in (a sentence or two).
 *
 * Every call comes from [scope]'s thread (the main one). Only one reader in the app speaks at a
 * time: The Observer can be open both as a screen and in the dock.
 */
class PaperReader(
    private val scope: CoroutineScope,
    private val engine: SpeechEngine,
) {
    private val _reading = MutableStateFlow<PaperReading?>(null)

    /** Null while nothing is being read. */
    val reading: StateFlow<PaperReading?> = _reading.asStateFlow()

    private var paper = SpokenPaper(null, emptyList())
    private var story = 0
    private var passage = 0
    private var job: Job? = null

    /** The passage being said, inside [job]. */
    private var saying: Job? = null

    /** Counts the times the reader jumped: what was being said when it did isn't the place to go on from. */
    private var jumps = 0

    /** Reads [paper] from the top. Its own language wins over [language], the reader's. */
    fun listen(
        edition: String,
        paper: SpokenPaper,
        language: String?,
    ) {
        val speed = _reading.value?.speed ?: 1f
        stop()
        if (paper.stories.isEmpty()) return
        this.paper = if (paper.language == null) paper.copy(language = language) else paper
        story = 0
        passage = 0
        _reading.value = PaperReading(edition, paper.stories[0].title, 0, paper.stories.size, playing = false, speed = speed)
        play()
    }

    fun play() {
        if (_reading.value == null) return
        if (speaking !== this) speaking?.pause()
        speaking = this
        job?.cancel()
        _reading.update { it?.copy(playing = true, failure = null) }
        job =
            scope.launch {
                // The voice before this one, this reader's or another's, lets go of the audio first.
                voice.withLock { read() }
            }
    }

    fun pause() {
        job?.cancel()
        _reading.update { it?.copy(playing = false) }
    }

    /** The story after this one, or the one before; the first and last stay where they are. */
    fun skip(by: Int) {
        val now = _reading.value ?: return
        moveTo((story + by).coerceIn(paper.stories.indices), 0)
        if (now.playing) jump()
    }

    /** Heard at once: the passage being read starts over at the new pace. */
    fun setSpeed(speed: Float) {
        _reading.update { it?.copy(speed = speed) }
        if (_reading.value?.playing == true) jump()
    }

    /** Leaves the passage being said for the one the reader is at now, with the same voice: opening one is slow. */
    private fun jump() {
        jumps++
        saying?.cancel()
    }

    fun stop() {
        job?.cancel()
        if (speaking === this) speaking = null
        _reading.value = null
    }

    private fun moveTo(
        toStory: Int,
        toPassage: Int,
    ) {
        story = toStory
        passage = toPassage
        _reading.update { it?.copy(story = toStory, title = paper.stories[toStory].title, failure = null) }
    }

    private suspend fun read() {
        try {
            engine.open(paper.language).use { session ->
                while (true) {
                    val speed = _reading.value?.speed ?: return
                    val jumpsBefore = jumps
                    val text = paper.stories[story].passages[passage]
                    coroutineScope { saying = launch { session.say(text, speed) } }
                    when {
                        jumps != jumpsBefore -> {}

                        passage + 1 < paper.stories[story].passages.size -> {
                            passage++
                        }

                        story + 1 < paper.stories.size -> {
                            moveTo(story + 1, 0)
                        }

                        else -> {
                            break
                        }
                    }
                }
            }
            // The last word is said: the bar goes.
            stop()
        } catch (e: CancellationException) {
            throw e
        } catch (_: SpeechInterruptedException) {
            _reading.update { it?.copy(playing = false) }
        } catch (e: Exception) {
            Log.w("PaperReader", "Could not read the paper aloud", e)
            val failure = (e as? SpeechException)?.failure ?: SpeechFailure.FAILED
            _reading.update { it?.copy(playing = false, failure = failure) }
        }
    }

    private companion object {
        var speaking: PaperReader? = null

        /** Held while a voice is open. */
        val voice = Mutex()
    }
}
