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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SpeechVoicesTest {
    private fun voice(
        index: Int,
        language: String,
        isLocal: Boolean = true,
        isDefault: Boolean = false,
    ) = SpeechVoice(index, language, isLocal, isDefault)

    private val voices =
        listOf(
            voice(0, "en-GB"),
            voice(1, "en-US", isDefault = true),
            voice(2, "pt-BR"),
            voice(3, "pt_PT"),
            voice(4, "de-DE", isLocal = false),
        )

    private fun choose(
        language: String?,
        vararg device: String,
    ) = chooseVoice(voices, language, device.toList()).index

    @Test
    fun picksTheLanguage() {
        assertEquals(2, choose("pt-BR"))
        assertEquals(3, choose("pt-PT"))
        assertEquals(3, choose("pt", "en-US", "pt-PT"))
        assertEquals(1, choose("en"))
        assertEquals(0, choose("en-AU", "en-GB"))
        assertEquals(1, choose(null, "pt-BR"))
    }

    @Test
    fun neverAVoiceOnAServer() {
        assertEquals(SpeechFailure.NO_LANGUAGE, assertFailsWith<SpeechException> { choose("de-DE") }.failure)
        assertEquals(SpeechFailure.NO_ENGINE, assertFailsWith<SpeechException> { chooseVoice(voices.takeLast(1), "de-DE", emptyList()) }.failure)
        assertEquals(SpeechFailure.NO_ENGINE, assertFailsWith<SpeechException> { chooseVoice(voices.takeLast(1), null, emptyList()) }.failure)
    }

    @Test
    fun withoutADefaultItSpeaksTheDevicesLanguage() {
        assertEquals(2, chooseVoice(voices.filter { !it.isDefault }, null, listOf("pt-BR", "en-US")).index)
        assertEquals(0, chooseVoice(voices.filter { !it.isDefault }, null, listOf("ja")).index)
    }

    @Test
    fun cutsWhereAVoicePauses() {
        assertEquals(listOf("Short."), speechPieces(" Short. "))
        assertEquals(emptyList(), speechPieces("  "))
        assertEquals(listOf("One sentence here.", "And another one."), speechPieces("One sentence here. And another one.", longest = 20))
        assertEquals(listOf("a long clause,", "and one more word"), speechPieces("a long clause, and one more word", longest = 18))
    }

    @Test
    fun keepsEveryWordAndCharacter() {
        val text = "word ".repeat(300).trim()
        assertEquals(text, speechPieces(text).joinToString(" "))
        val faces = "\uD83D\uDE00".repeat(100)
        val pieces = speechPieces(faces, longest = 7)
        assertEquals(faces, pieces.joinToString(""))
        assertTrue(pieces.all { !it.last().isHighSurrogate() && it.length <= 7 })
    }
}
