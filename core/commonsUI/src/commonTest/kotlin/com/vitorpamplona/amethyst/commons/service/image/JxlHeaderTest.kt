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

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The first bytes of files cjxl 0.12 wrote; jxlinfo says which are animations. */
class JxlHeaderTest {
    // 16x8, five frames: a small SizeHeader.
    private val smallAnimation = "ff0ac1050158505c120800a082000044004b188b".hexToByteArray()
    private val smallAnimationContainer =
        "0000000c4a584c200d0a870a00000014667479706a786c20000000006a786c200000002e6a786c7000000000ff0ac1050158505c120800a082000044004b188b".hexToByteArray()

    // 1001x601: a SizeHeader with a U32 height and width.
    private val largeAnimation = "ff0ac212087d0802b0a1b82400940015040500981079167c".hexToByteArray()

    private val smallStill = "ff0ac1414071210800010068004b188b1500d488".hexToByteArray()
    private val smallStillContainer =
        "0000000c4a584c200d0a870a00000014667479706a786c20000000006a786c200000002f6a786c63ff0ac1414071210800010068004b188b".hexToByteArray()
    private val largeStill = "ff0ac212087d0c002588020070d09ad43250c7805c5055fc".hexToByteArray()
    private val allDefaultStill = "ff0afa7f0109c58500130801006ca0f106602a08".hexToByteArray()

    @Test
    fun findsTheAnimationFlag() {
        assertTrue(ImageSignatures.isAnimatedJxl(smallAnimation))
        assertTrue(ImageSignatures.isAnimatedJxl(largeAnimation))
    }

    @Test
    fun findsItInTheContainersPartialCodestream() {
        assertTrue(ImageSignatures.isAnimatedJxl(smallAnimationContainer))
    }

    @Test
    fun walksPastMetadataBoxesBeforeTheCodestream() {
        val signatureAndFtyp = smallAnimationContainer.copyOfRange(0, 32)
        val exif = "0000001045786966".hexToByteArray() + ByteArray(8)
        val rest = smallAnimationContainer.copyOfRange(32, smallAnimationContainer.size)
        assertTrue(ImageSignatures.isAnimatedJxl(signatureAndFtyp + exif + rest))
    }

    @Test
    fun stillsAreNotAnimations() {
        assertFalse(ImageSignatures.isAnimatedJxl(smallStill))
        assertFalse(ImageSignatures.isAnimatedJxl(smallStillContainer))
        assertFalse(ImageSignatures.isAnimatedJxl(largeStill))
        assertFalse(ImageSignatures.isAnimatedJxl(allDefaultStill))
    }

    @Test
    fun cannotTellFromTooFewBytes() {
        assertFalse(ImageSignatures.isAnimatedJxl(smallAnimation.copyOfRange(0, 3)))
        assertFalse(ImageSignatures.isAnimatedJxl(smallAnimationContainer.copyOfRange(0, 40)))
        assertFalse(ImageSignatures.isAnimatedJxl(ByteArray(0)))
    }

    @Test
    fun otherFormatsAreNotAnimations() {
        assertFalse(ImageSignatures.isAnimatedJxl("474946383961".hexToByteArray())) // GIF89a
    }

    @Test
    fun recognisesJxlBytes() {
        assertTrue(ImageSignatures.isJxl(smallStill))
        assertTrue(ImageSignatures.isJxl(smallStillContainer))
        assertFalse(ImageSignatures.isJxl("474946383961".hexToByteArray()))
        assertFalse(ImageSignatures.isJxl(ByteArray(1)))
    }
}
