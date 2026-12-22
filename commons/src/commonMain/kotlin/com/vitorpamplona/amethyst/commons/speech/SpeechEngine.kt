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
package com.vitorpamplona.amethyst.commons.speech

/** Why text could not be read aloud. */
enum class SpeechFailure {
    /** The device has no text-to-speech program, or it didn't start. */
    NO_ENGINE,

    /** The program has no voice for the language asked for. */
    NO_LANGUAGE,

    /** It started and then failed. */
    FAILED,
}

class SpeechException(
    val failure: SpeechFailure,
    cause: Throwable? = null,
) : Exception(failure.name, cause)

/** Another player took over, or the headphones came out: the reading pauses, nothing failed. */
class SpeechInterruptedException : Exception("Speech interrupted")

/** The device's own text-to-speech, as each front end has it. Nothing leaves the device through this port. */
interface SpeechEngine {
    /**
     * Takes the audio output and a voice for [language] (a BCP 47 tag; null for the device's own).
     * Throws [SpeechException] when there is none. The caller closes the session.
     */
    suspend fun open(language: String?): SpeechSession
}

interface SpeechSession : AutoCloseable {
    /**
     * Says [text] at [rate] (1 is the voice's normal pace) and returns once it has been said.
     * Cancelling the call stops the voice, and another passage may follow. A short sound (a
     * notification, a call) is waited out and the passage said again. Throws [SpeechException], or
     * [SpeechInterruptedException] when another sound took over for good.
     */
    suspend fun say(
        text: String,
        rate: Float,
    )

    override fun close()
}
