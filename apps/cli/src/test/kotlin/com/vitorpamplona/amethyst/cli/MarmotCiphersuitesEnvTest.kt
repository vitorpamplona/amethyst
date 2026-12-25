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
package com.vitorpamplona.amethyst.cli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MarmotCiphersuitesEnvTest {
    @Test
    fun unsetRunsThePostQuantumSuiteBesideTheClassicalOne() {
        assertEquals(listOf(0x0001, 0x0020), Context.ciphersuitesFor(null))
        assertEquals(listOf(0x0001, 0x0020), Context.ciphersuitesFor(""))
        // Unset, the account's post-quantum setting decides; set, the variable wins over it.
        assertEquals(listOf(0x0001), Context.ciphersuitesFor(null, postQuantum = false))
        assertEquals(listOf(0x0001, 0x0020), Context.ciphersuitesFor("0x0001,0x0020", postQuantum = false))
    }

    @Test
    fun theVariableOverridesTheDefault() {
        assertEquals(listOf(0x0001), Context.ciphersuitesFor("0x0001"))
        assertEquals(listOf(0x0001, 0x0020), Context.ciphersuitesFor("0x0001,0x0020"))
    }

    @Test
    fun anUnreadableIdFails() {
        assertFailsWith<IllegalArgumentException> { Context.ciphersuitesFor("0x0001,pq") }
    }
}
