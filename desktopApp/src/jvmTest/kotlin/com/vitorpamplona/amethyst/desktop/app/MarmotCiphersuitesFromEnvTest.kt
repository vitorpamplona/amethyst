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
package com.vitorpamplona.amethyst.desktop.app

import kotlin.test.Test
import kotlin.test.assertEquals

class MarmotCiphersuitesFromEnvTest {
    @Test
    fun unsetRunsThePostQuantumSuiteBesideTheClassicalOne() {
        assertEquals(listOf(0x0001, 0x0020), marmotCiphersuitesFromEnv(null))
        assertEquals(listOf(0x0001, 0x0020), marmotCiphersuitesFromEnv(""))
        assertEquals(listOf(0x0001, 0x0020), marmotCiphersuitesFromEnv(" , "))
    }

    @Test
    fun classicalOnlyOptsOut() {
        assertEquals(listOf(0x0001), marmotCiphersuitesFromEnv("0x0001"))
        assertEquals(listOf(0x0001), marmotCiphersuitesFromEnv("1"))
    }

    @Test
    fun hexAndDecimalIdsKeepTheClassicalSuiteFirst() {
        assertEquals(listOf(0x0001, 0x0020), marmotCiphersuitesFromEnv("0x0001,0x0020"))
        assertEquals(listOf(0x0001, 0x0020), marmotCiphersuitesFromEnv(" 0x0020 "))
        assertEquals(listOf(0x0001, 0x0020), marmotCiphersuitesFromEnv("32,1"))
    }

    @Test
    fun anUnreadableListFallsBackToTheDefault() {
        assertEquals(listOf(0x0001, 0x0020), marmotCiphersuitesFromEnv("0x0020,pq"))
    }
}
