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
import org.junit.Assert.assertNull
import org.junit.Test

class OnDeviceLanguageIdentifierTest {
    @Test
    fun `identifies common note languages`() {
        assertEquals("es", OnDeviceLanguageIdentifier.identify("Hola a todos, hoy es un gran día para aprender sobre bitcoin y la libertad."))
        assertEquals("de", OnDeviceLanguageIdentifier.identify("Guten Morgen! Ich habe heute einen neuen Relay eingerichtet und alles funktioniert."))
        assertEquals("fr", OnDeviceLanguageIdentifier.identify("Bonjour à tous, je suis très content de rejoindre Nostr aujourd'hui."))
        assertEquals("pt", OnDeviceLanguageIdentifier.identify("Bom dia a todos, estou muito feliz por estar aqui no Nostr."))
        assertEquals("ja", OnDeviceLanguageIdentifier.identify("おはようございます。今日はいい天気ですね。"))
        assertEquals("en", OnDeviceLanguageIdentifier.identify("Good morning everyone, the relays are running smoothly today."))
    }

    @Test
    fun `languages without a model are not taken for a neighbour`() {
        val slovak = "Dobrý deň, dnes som si nastavil nový relé a všetko funguje veľmi dobre, ďakujem vám všetkým."
        val croatian = "Dobro jutro svima, danas sam postavio novi relej i sve radi jako dobro, hvala vam puno."
        val bulgarian = "Днес времето в София е хубаво и аз съм много щастлив, че съм тук с всички вас, приятели. Ъгълът на улицата е пълен с хора, които чакат автобуса."
        assertEquals("sk", OnDeviceLanguageIdentifier.detect(slovak))
        assertEquals("hr", OnDeviceLanguageIdentifier.detect(croatian))
        assertEquals("bg", OnDeviceLanguageIdentifier.detect(bulgarian))
        assertNull(OnDeviceLanguageIdentifier.identify(slovak))
        assertNull(OnDeviceLanguageIdentifier.identify(croatian))
        assertNull(OnDeviceLanguageIdentifier.identify(bulgarian))
    }

    @Test
    fun `neighbours with a model still resolve`() {
        assertEquals("cs", OnDeviceLanguageIdentifier.identify("Dobrý den, dnes jsem si nastavil nové relé a všechno funguje velmi dobře, děkuji vám všem."))
        assertEquals("ru", OnDeviceLanguageIdentifier.identify("Доброе утро всем, сегодня я настроил новое реле и всё работает очень хорошо, спасибо вам."))
    }
}
