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
package com.vitorpamplona.amethyst.commons.model.nip46Signer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class DerivedTransportKeyTest {
    /** Pinned: a change moves the address of every bunker that is started with a one-off key. */
    @Test
    fun theSameKeyAlwaysHasTheSameAddress() {
        assertEquals("a7a0b2129d4d440e73dea35e1871c5edf93902f1d44d14e30b30f9aae3ff04e2", DerivedTransportKey.of(ByteArray(32) { 1 }))
        assertNotEquals(DerivedTransportKey.of(ByteArray(32) { 1 }), DerivedTransportKey.of(ByteArray(32) { 2 }))
    }
}
