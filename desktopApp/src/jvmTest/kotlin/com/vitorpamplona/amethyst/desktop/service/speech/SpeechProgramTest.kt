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

import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SpeechProgramTest {
    @Test
    fun noTextReachesAWindowsCommandAsItself() {
        val passage = windowsPassage("Olá'); Remove-Item \"C:\\\" #", 3f)
        assertFalse("Remove-Item" in passage)
        assertTrue(Base64.getEncoder().encodeToString("Olá'); Remove-Item \"C:\\\" #".toByteArray()) in passage)
        assertTrue("\$speech.Rate = 10;" in passage)
        assertEquals(0, windowsRate(1f))
        // PowerShell runs what it reads a line at a time.
        for (script in listOf(passage, windowsSetup("pt"), windowsSetup(null))) assertFalse('\n' in script)
        assertTrue("-eq 'pt'" in windowsSetup("pt"))
    }

    @Test
    fun aTextCannotEndItselfInSpeechDispatcher() {
        assertEquals("One two", ssipText("One\r\n\ntwo"))
        assertEquals("a . b", ssipText("a\n.\nb"))
        assertEquals("..", ssipText("."))
        assertEquals(listOf(0, 50, 100), listOf(1f, 2f, 9f).map(::ssipRate))
    }

    @Test
    fun speechDispatcherIsFoundWhereItsLibraryLooks() {
        assertEquals("/run/x.sock", ssipSocket(mapOf("SPEECHD_ADDRESS" to "unix_socket:/run/x.sock"), "/home/a").invariantSeparatorsPath)
        assertEquals("/run/user/1/speech-dispatcher/speechd.sock", ssipSocket(mapOf("XDG_RUNTIME_DIR" to "/run/user/1"), "/home/a").invariantSeparatorsPath)
        assertEquals("/home/a/.cache/speech-dispatcher/speechd.sock", ssipSocket(emptyMap(), "/home/a").invariantSeparatorsPath)
    }

    @Test
    fun onlyALanguageTagReachesACommandLine() {
        assertEquals("pt-BR", safeLanguage(" pt_BR "))
        assertEquals("zh-Hant-TW", safeLanguage("zh-Hant-TW"))
        for (bad in listOf(null, "", "en'; exit", "-v", "english language")) assertNull(safeLanguage(bad))
    }

    @Test
    fun aMacVoiceOfTheSameRegionComesFirst() {
        val listing =
            """
            Albert              en_US    # Hello! My name is Albert.
            Eddy (Portuguese (Brazil)) pt_BR    # Olá, meu nome é Eddy.
            Joana               pt_PT    # Olá! Chamo-me Joana.
            """.trimIndent()
        assertEquals("Joana", macVoice(listing, "pt-PT"))
        assertEquals("Eddy (Portuguese (Brazil))", macVoice(listing, "pt"))
        assertNull(macVoice(listing, "ja"))
    }
}
