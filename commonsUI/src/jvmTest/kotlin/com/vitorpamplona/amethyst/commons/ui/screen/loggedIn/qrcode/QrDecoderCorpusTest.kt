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

import com.vitorpamplona.amethyst.commons.qrcode.ScanResult
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * [QrDecoder] on the damaged codes in `amethyst/src/androidTest/assets/qr` (drawn by the Android
 * module's `QrCorpus`), which Android's zxing-cpp is held to as well. [expected] is what it reads
 * today, category by category: a change may only add to it.
 */
class QrDecoderCorpusTest {
    private val folder = File("../amethyst/src/androidTest/assets/qr")

    private val expected =
        mapOf(
            "clean" to 3,
            "blur" to 3,
            "blur-heavy" to 3,
            "tilt15" to 3,
            "tilt30" to 3,
            "tilt45" to 3,
            "low-contrast" to 3,
            "very-low-contrast" to 3,
            "inverted" to 3,
            "glare" to 3,
            "noise" to 3,
            "moire" to 3,
            "far-3px" to 3,
            "far-2px" to 3,
            "far-1.5px" to 2,
            // These bend the code as no lens does (a trapezoid with evenly spaced rows); [readsACodeSeenFromTheSide] is the real thing.
            "perspective" to 0,
        )

    private class Fixture(
        val category: String,
        val text: String,
        val image: BufferedImage,
    )

    private val fixtures =
        File(folder, "expected.tsv").readLines().filter { it.isNotBlank() }.map {
            val (name, category, text) = it.split('\t')
            Fixture(category, text, ImageIO.read(File(folder, name)))
        }

    private fun lumaOf(image: BufferedImage) =
        ByteArray(image.width * image.height) {
            val rgb = image.getRGB(it % image.width, it / image.width)
            (((rgb shr 16 and 0xFF) * 306 + (rgb shr 8 and 0xFF) * 601 + (rgb and 0xFF) * 117) shr 10).toByte()
        }

    private fun decode(image: BufferedImage): List<ScanResult> = QrDecoder.decode(lumaOf(image), image.width, image.height)

    @Test
    fun readsTheDamagedCodes() {
        val read = fixtures.groupBy { it.category }.mapValues { (_, all) -> all.count { fixture -> decode(fixture.image).map { it.text } == listOf(fixture.text) } }
        assertEquals(expected.keys, read.keys)
        for ((category, count) in expected) assertTrue(read.getValue(category) >= count, "$category: read ${read[category]}, was $count")
    }

    /** What the scanner this app had before read, on ZXing: no category may be worse. */
    @Test
    fun readsNoFewerThanZxing() {
        for (line in File(folder, "baseline.tsv").readLines().filter { it.isNotBlank() }) {
            val (category, passed) = line.split('\t')
            val read = fixtures.filter { it.category == category }.count { fixture -> decode(fixture.image).any { it.text == fixture.text } }
            assertTrue(read >= passed.toInt(), "$category: ZXing read $passed, this $read")
        }
    }

    @Test
    fun readsEveryCodeInAPictureOfSeveral() {
        val clean = fixtures.filter { it.category == "clean" }
        val gap = 40
        val picture = BufferedImage(clean.sumOf { it.image.width + gap }, clean.maxOf { it.image.height } + gap, BufferedImage.TYPE_INT_RGB)
        val graphics = picture.createGraphics()
        graphics.color = Color.WHITE
        graphics.fillRect(0, 0, picture.width, picture.height)
        var x = 0
        for (fixture in clean) {
            graphics.drawImage(fixture.image, x, gap / 2, null)
            x += fixture.image.width + gap
        }
        graphics.dispose()
        val found = decode(picture)
        assertEquals(clean.map { it.text }.toSet(), found.map { it.text }.toSet())
        // Each outline is around its own code, in reading order.
        assertEquals(clean.map { it.text }, found.sortedBy { it.bounds!!.centerX }.map { it.text })
    }

    /** A code on a wall, photographed from the side or from below: its far edge is up to two fifths shorter. */
    @Test
    fun readsACodeSeenFromTheSide() {
        for (fixture in fixtures.filter { it.category == "clean" }) {
            for (depth in listOf(0.2, 0.4, 0.6)) {
                for (sideways in listOf(true, false)) {
                    val image = tiltedAway(fixture.image, depth, sideways)
                    assertEquals(listOf(fixture.text), decode(image).map { it.text }, "${fixture.text.take(14)} at $depth, sideways=$sideways")
                }
            }
        }
    }

    /** The picture as a camera sees it when its far edge is (1 + [depth]) times as far away as its near one. */
    private fun tiltedAway(
        source: BufferedImage,
        depth: Double,
        sideways: Boolean,
    ): BufferedImage {
        val size = source.width
        val out = BufferedImage(size, size, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until size) {
            for (x in 0 until size) {
                val along = (if (sideways) x else y) + 0.5
                val across = (if (sideways) y else x) + 0.5
                // Along the tilt the picture shrinks with distance, and so does everything across it.
                val t = along / size
                val distance = (1 + depth) / (1 + depth - depth * t)
                val from = t * distance / (1 + depth)
                val scale = 1 + depth * from
                val sourceAlong = (from * size).toInt()
                val sourceAcross = ((across - size / 2.0) * scale + size / 2.0).toInt()
                val inside = sourceAlong in 0 until size && sourceAcross in 0 until size
                val rgb =
                    if (!inside) {
                        WHITE
                    } else if (sideways) {
                        source.getRGB(sourceAlong, sourceAcross)
                    } else {
                        source.getRGB(sourceAcross, sourceAlong)
                    }
                out.setRGB(x, y, rgb)
            }
        }
        return out
    }

    private companion object {
        const val WHITE = 0xFFFFFF
    }
}
