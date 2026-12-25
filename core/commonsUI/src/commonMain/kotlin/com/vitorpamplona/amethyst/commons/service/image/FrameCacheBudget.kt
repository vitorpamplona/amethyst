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
package com.vitorpamplona.amethyst.commons.service.image

import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.minusAssign

/**
 * The memory every playing animation may spend keeping its decoded frames, so a feed of them
 * doesn't add up past it: an animation reserves all its frames' bytes before keeping any, and one
 * that doesn't fit, alone ([perAnimation]) or with the others ([total]), decodes frame by frame.
 */
@OptIn(ExperimentalAtomicApi::class)
class FrameCacheBudget(
    val total: Long,
    val perAnimation: Long,
) {
    private val used = AtomicLong(0)

    /** The bytes in use now. */
    val inUse: Long get() = used.load()

    /** Reserves [bytes]; false when they don't fit, and nothing is reserved. */
    fun reserve(bytes: Long): Boolean {
        if (bytes <= 0 || bytes > perAnimation) return false
        while (true) {
            val now = used.load()
            if (now + bytes > total) return false
            if (used.compareAndSet(now, now + bytes)) return true
        }
    }

    /** Gives back [bytes] a [reserve] took. */
    fun release(bytes: Long) {
        used -= bytes
    }

    companion object {
        // Android: two animations of 24 MB, or many small stickers. Frames there are GPU bitmaps.
        val android = FrameCacheBudget(total = 48L * 1024 * 1024, perAnimation = 24L * 1024 * 1024)

        // Desktop and iOS, whose frames are in process memory: 400x500 x 40 frames, twice.
        val skia = FrameCacheBudget(total = 64L * 1024 * 1024, perAnimation = 32L * 1024 * 1024)
    }
}
