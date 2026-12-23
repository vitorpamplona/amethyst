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

import com.vitorpamplona.amethyst.commons.speech.SpeechEngine
import com.vitorpamplona.amethyst.commons.speech.SpeechException
import com.vitorpamplona.amethyst.commons.speech.SpeechFailure
import com.vitorpamplona.amethyst.commons.speech.SpeechInterruptedException
import com.vitorpamplona.amethyst.commons.speech.SpeechSession
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class PaperReaderTest {
    /** A voice that says a passage only when the test lets it finish. */
    private class FakeVoice : SpeechEngine {
        val said = mutableListOf<String>()
        val languages = mutableListOf<String?>()
        var failure: SpeechFailure? = null
        var speaking: CompletableDeferred<Unit>? = null
        var open = 0
        var mostOpen = 0

        /** Taken by a voice that is slow to go quiet, as a speech service is. */
        var hush: CompletableDeferred<Unit>? = null

        override suspend fun open(language: String?): SpeechSession {
            failure?.let { throw SpeechException(it) }
            languages += language
            open++
            mostOpen = maxOf(mostOpen, open)
            return object : SpeechSession {
                override suspend fun say(
                    text: String,
                    rate: Float,
                ) {
                    said += if (rate == 1f) text else "$text@$rate"
                    try {
                        CompletableDeferred<Unit>().also { speaking = it }.await()
                    } finally {
                        withContext(NonCancellable) { hush?.await() }
                    }
                }

                override fun close() {
                    open--
                }
            }
        }
    }

    private val paper = SpokenPaper(null, listOf(SpokenStory("One", listOf("1a", "1b")), SpokenStory("Two", listOf("2a"))))

    private fun TestScope.finishPassage(voice: FakeVoice) {
        voice.speaking?.complete(Unit)
        runCurrent()
    }

    private fun reading(body: suspend TestScope.(FakeVoice, PaperReader) -> Unit) =
        runTest {
            val voice = FakeVoice()
            val reader = PaperReader(backgroundScope, voice)
            body(voice, reader)
            reader.stop()
        }

    @Test
    fun readsToTheEndAndLeaves() =
        reading { voice, reader ->
            reader.listen("a", paper, "pt-BR")
            runCurrent()
            assertEquals(PaperReading("a", "One", 0, 2, playing = true, speed = 1f), reader.reading.value)
            finishPassage(voice)
            finishPassage(voice)
            assertEquals("Two", reader.reading.value?.title)
            finishPassage(voice)
            assertEquals(listOf("1a", "1b", "2a"), voice.said)
            assertEquals(listOf<String?>("pt-BR"), voice.languages)
            assertNull(reader.reading.value)
            assertEquals(0, voice.open)
        }

    @Test
    fun aPauseKeepsThePlaceAndLetsTheVoiceGo() =
        reading { voice, reader ->
            reader.listen("a", paper, null)
            runCurrent()
            finishPassage(voice)
            reader.pause()
            runCurrent()
            assertEquals(false, reader.reading.value?.playing)
            assertEquals(0, voice.open)
            reader.play()
            runCurrent()
            assertEquals(listOf("1a", "1b", "1b"), voice.said)
        }

    @Test
    fun skippingAndSpeedAreHeardAtOnce() =
        reading { voice, reader ->
            reader.listen("a", paper, null)
            runCurrent()
            reader.skip(1)
            runCurrent()
            reader.skip(1)
            runCurrent()
            reader.setSpeed(1.5f)
            runCurrent()
            reader.skip(-1)
            runCurrent()
            assertEquals(listOf("1a", "2a", "2a", "2a@1.5", "1a@1.5"), voice.said)
            assertEquals(1, voice.open)
            assertEquals(1, voice.languages.size, "one voice, opened once")
        }

    @Test
    fun aSkipAsAPassageEndsDoesNotLoseTheNextOne() =
        reading { voice, reader ->
            reader.listen("a", paper, null)
            runCurrent()
            voice.speaking?.complete(Unit)
            reader.skip(1)
            runCurrent()
            assertEquals(listOf("1a", "2a"), voice.said)
        }

    @Test
    fun quickTapsNeverOpenTwoVoices() =
        reading { voice, reader ->
            val hush = CompletableDeferred<Unit>()
            voice.hush = hush
            reader.listen("a", paper, null)
            runCurrent()
            repeat(2) {
                reader.pause()
                reader.play()
                runCurrent()
            }
            reader.skip(1)
            reader.skip(-1)
            runCurrent()
            assertEquals(listOf("1a"), voice.said, "nothing is said while the first voice goes quiet")
            hush.complete(Unit)
            runCurrent()
            assertEquals(listOf("1a", "1a"), voice.said)
            assertEquals(1, voice.mostOpen)
        }

    @Test
    fun skippingWhilePausedStaysPaused() =
        reading { voice, reader ->
            reader.listen("a", paper, null)
            runCurrent()
            reader.pause()
            reader.skip(1)
            runCurrent()
            assertEquals("Two", reader.reading.value?.title)
            assertEquals(listOf("1a"), voice.said)
        }

    @Test
    fun aFailureIsShownAndPlayTriesAgain() =
        reading { voice, reader ->
            voice.failure = SpeechFailure.NO_LANGUAGE
            reader.listen("a", paper, null)
            runCurrent()
            assertEquals(SpeechFailure.NO_LANGUAGE, reader.reading.value?.failure)
            assertFalse(reader.reading.value!!.playing)
            voice.failure = null
            reader.play()
            runCurrent()
            assertNull(reader.reading.value?.failure)
            assertEquals(listOf("1a"), voice.said)
        }

    @Test
    fun aCallPausesTheReading() =
        reading { voice, reader ->
            reader.listen("a", paper, null)
            runCurrent()
            voice.speaking?.completeExceptionally(SpeechInterruptedException())
            runCurrent()
            assertEquals(false, reader.reading.value?.playing)
            assertNull(reader.reading.value?.failure)
        }

    @Test
    fun onlyOneReaderSpeaks() =
        reading { voice, reader ->
            val other = PaperReader(backgroundScope, voice)
            reader.listen("a", paper, null)
            runCurrent()
            other.listen("b", paper, null)
            runCurrent()
            assertEquals(false, reader.reading.value?.playing)
            assertTrue(other.reading.value!!.playing)
            other.stop()
        }
}
