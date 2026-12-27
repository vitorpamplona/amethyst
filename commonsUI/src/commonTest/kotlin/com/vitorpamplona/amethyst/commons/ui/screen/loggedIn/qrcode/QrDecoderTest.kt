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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.qrcode

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** [QrDecoder] and [QrSymbolReader] on what [QrEncoder] draws, in every size, and on codes damaged by hand. */
class QrDecoderTest {
    private val npub = "nostr:npub1gcxzte5zlkncx26j68ez60fzkvtkm9e0vrwdcvsjakxf9mu9qewqlfnj5z"

    private fun QrMatrix.modules() = BooleanArray(width * height) { this[it % width, it / width] }

    /** The code drawn [scale] pixels a module, with its four modules of margin. */
    private fun draw(
        matrix: QrMatrix,
        scale: Int,
    ): Pair<ByteArray, Int> {
        val side = (matrix.width + 8) * scale
        val luma =
            ByteArray(side * side) {
                val x = it % side / scale - 4
                val y = it / side / scale - 4
                if (x in 0 until matrix.width && y in 0 until matrix.height && matrix[x, y]) 0 else 255.toByte()
            }
        return luma to side
    }

    private fun roundTrip(
        text: String,
        level: QrEncoder.Level,
        scale: Int = 3,
    ): String? {
        val (luma, side) = draw(assertNotNull(QrEncoder.encode(text, level)), scale)
        return QrDecoder.decode(luma, side, side).singleOrNull()?.text
    }

    @Test
    fun readsEveryVersionAndLevel() {
        val random = Random(7)
        val seen = HashSet<Int>()
        for (level in QrEncoder.Level.entries) {
            var length = 1
            while (true) {
                val text = CharArray(length) { 'a' + random.nextInt(26) }.concatToString()
                val matrix = QrEncoder.encode(text, level) ?: break
                seen.add((matrix.width - 17) / 4)
                assertEquals(text, QrSymbolReader.read(matrix)?.text, "$length letters at $level")
                length += 1 + length / 12
            }
        }
        assertEquals((1..40).toSet(), seen)
    }

    @Test
    fun findsSmallAndLargeCodes() {
        assertEquals("1", roundTrip("1", QrEncoder.Level.L))
        assertEquals(npub, roundTrip(npub, QrEncoder.Level.Q))
        val long = "nostr:nprofile1" + "qpzry9x8gf2tvdw0s3jn54khce6mua7l".repeat(20)
        assertEquals(long, roundTrip(long, QrEncoder.Level.Q))
        assertEquals(long.repeat(3), roundTrip(long.repeat(3), QrEncoder.Level.L))
    }

    @Test
    fun readsEveryModeOfText() {
        for (text in listOf("0123456789012345", "12", "007", "LNBC1500N1PJ9NR6MPP5 $%*+-./:", "A", "Olá, 世界 🌍", "é")) {
            assertEquals(text, roundTrip(text, QrEncoder.Level.M), text)
        }
    }

    @Test
    fun correctsDamagedModules() {
        val matrix = assertNotNull(QrEncoder.encode(npub, QrEncoder.Level.Q))
        val modules = matrix.modules()
        // A stain over the middle: about a tenth of the code.
        val middle = matrix.width / 2
        for (y in middle - 5..middle + 5) for (x in middle - 5..middle + 5) modules[y * matrix.width + x] = true
        assertEquals(npub, QrSymbolReader.read(QrMatrix(matrix.width, matrix.height, modules))?.text)
    }

    @Test
    fun neverReadsAWrongTextFromAHopelessCode() {
        val matrix = assertNotNull(QrEncoder.encode(npub, QrEncoder.Level.Q))
        val random = Random(3)
        repeat(200) {
            val modules = matrix.modules()
            repeat(modules.size / 3) { modules[random.nextInt(modules.size)] = random.nextBoolean() }
            val read = QrSymbolReader.read(QrMatrix(matrix.width, matrix.height, modules))?.text
            assertTrue(read == null || read == npub, "read $read")
        }
    }

    @Test
    fun readsACodeInAMirror() {
        val matrix = assertNotNull(QrEncoder.encode(npub, QrEncoder.Level.Q))
        val mirrored = QrMatrix(matrix.width, matrix.height, BooleanArray(matrix.width * matrix.height) { matrix[matrix.width - 1 - it % matrix.width, it / matrix.width] })
        val (luma, side) = draw(mirrored, 4)
        assertEquals(npub, QrDecoder.decode(luma, side, side).singleOrNull()?.text)
    }

    @Test
    fun saysWhereTheCodeIs() {
        val (luma, side) = draw(assertNotNull(QrEncoder.encode(npub, QrEncoder.Level.Q)), 5)
        val bounds = assertNotNull(QrDecoder.decode(luma, side, side).single().bounds)
        assertEquals(20f, bounds.topLeft.x, 2f)
        assertEquals(20f, bounds.topLeft.y, 2f)
        assertEquals(side - 20f, bounds.bottomRight.x, 2f)
        assertEquals(side - 20f, bounds.bottomRight.y, 2f)
    }

    @Test
    fun findsNothingInAPictureWithoutACode() {
        assertTrue(QrDecoder.decode(ByteArray(300 * 200) { 90 }, 300, 200).isEmpty())
        val random = Random(1)
        assertTrue(QrDecoder.decode(random.nextBytes(320 * 240), 320, 240).isEmpty())
        assertTrue(QrDecoder.decode(ByteArray(10), 640, 480).isEmpty())
        assertNull(QrSymbolReader.read(QrMatrix(21, 21, BooleanArray(441))))
    }
}
