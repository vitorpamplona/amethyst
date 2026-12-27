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
package com.vitorpamplona.amethyst.ios

import kotlin.test.Test
import kotlin.test.assertEquals

class IosImageLoaderSetupTest {
    private val mb = 1024L * 1024
    private val gb = 1024L * mb

    @Test
    fun smallPhonesKeepFifteenPercentOfTheirMemory() {
        assertEquals((1.5 * gb * 0.15).toLong(), IosImageLoaderSetup.memoryCacheBytes((1.5 * gb).toLong()))
    }

    @Test
    fun largerPhonesStopAtTheCap() {
        assertEquals(256 * mb, IosImageLoaderSetup.memoryCacheBytes(6 * gb))
        assertEquals(256 * mb, IosImageLoaderSetup.memoryCacheBytes(12 * gb))
    }
}
