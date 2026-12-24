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
package com.vitorpamplona.amethyst.service.lang

import org.junit.Assert.assertEquals
import org.junit.Test

class OnDeviceTextTranslatorTest {
    private val upper = OnDeviceTextTranslator { it.uppercase() }

    @Test
    fun `keeps line breaks and surrounding spaces`() {
        assertEquals("  HOLA.\n\nADIÓS!  ", upper.translate("  hola.\n\nadiós!  "))
    }

    @Test
    fun `translates sentence by sentence`() {
        val seen = mutableListOf<String>()
        OnDeviceTextTranslator {
            seen.add(it)
            it
        }.translate("Uno. Dos! Tres?")
        assertEquals(listOf("Uno.", "Dos!", "Tres?"), seen)
    }

    @Test
    fun `keeps placeholders when the model preserves them`() {
        assertEquals("MIRA {0} AHORA", upper.translate("mira {0} ahora"))
    }

    @Test
    fun `falls back to pieces when the model drops a placeholder`() {
        val lossy = OnDeviceTextTranslator { s -> if (s.contains("{0}")) "lost it" else "<$s>" }
        assertEquals("<mira> {0} <ahora>", lossy.translate("mira {0} ahora"))
    }

    @Test
    fun `leaves text without letters alone`() {
        val never = OnDeviceTextTranslator { error("should not translate '$it'") }
        assertEquals("{0}\n🎉 123", never.translate("{0}\n🎉 123"))
    }
}
