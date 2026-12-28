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

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FrontPageParamsAcceptsTest {
    private fun accepts(
        name: String,
        vararg values: String,
    ) = FrontPageParams.accepts(name, values.asList())

    @Test
    fun whatTheAppWritesIsAccepted() {
        assertTrue(accepts("model", "anthropic/some-model"))
        assertTrue(accepts("key", "https://openrouter.ai/api/v1", "wxyz"))
        assertTrue(accepts("key", "http://localhost:11434/v1"))
        assertTrue(accepts("effort", "deep"))
        assertTrue(accepts("publish", "no"))
        assertTrue(accepts("place", "Lisbon", "38.72", "-9.14", "metric"))
    }

    @Test
    fun whatNobodyWouldUnderstandIsRefused() {
        assertFalse(accepts("size", "large"))
        assertFalse(accepts("effort", "max"))
        assertFalse(accepts("publish", "maybe"))
        assertFalse(accepts("place", "Lisbon"))
        assertFalse(accepts("place", "Nowhere", "91", "0"))
        assertFalse(accepts("model", " "))
        // The whole key where its last four characters go.
        assertFalse(accepts("key", "https://openrouter.ai/api/v1", "sk-or-v1-0123456789"))
    }
}
