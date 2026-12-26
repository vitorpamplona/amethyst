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

import com.vitorpamplona.amethyst.commons.qrcode.ScanBounds
import com.vitorpamplona.amethyst.commons.qrcode.ScanPoint
import com.vitorpamplona.amethyst.commons.qrcode.ScanResult
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Finds and reads the QR codes in a picture, in plain Kotlin, for a front end without a native
 * decoder: a browser, where only some have one built in. Android uses zxing-cpp and iOS its own.
 *
 * A picture is made black and white, the three corner squares of a code are found by their
 * 1:1:3:1:1 rows, and the corners of those squares give the perspective it is seen in. That is then
 * fitted to everything a code draws in a known place, and the modules are read through it.
 *
 * QrDecoderTest measures it on the damaged codes the Android decoder is measured on.
 */
object QrDecoder {
    /** A picture up to this size on its longer edge is also tried at twice its size: its modules may be under 3 pixels. */
    private const val SMALL_PICTURE_EDGE = 700

    /**
     * Every code in a grayscale picture ([luma], one byte a pixel, 255 is white), with its corners.
     *
     * [thorough] tries the ways that find a hard code: light on dark, other thresholds, a blurred
     * and an enlarged picture. Without it this is one fast pass, for a camera's frames.
     */
    fun decode(
        luma: ByteArray,
        width: Int,
        height: Int,
        thorough: Boolean = true,
    ): List<ScanResult> {
        if (width < 21 || height < 21 || luma.size < width * height) return emptyList()
        val picture = GrayPicture(width, height, luma)
        val found = LinkedHashMap<String, ScanResult>()

        fun search(
            image: BinaryImage,
            scale: Float,
        ) = QrDetector(image, thorough).find().forEach { (symbol, bounds) ->
            // Two parts of a split payload can hold the same text.
            val key = "${symbol.sequenceIndex}:${symbol.text}"
            if (key !in found) found[key] = symbol.toScanResult(bounds.scaled(scale))
        }

        val local = picture.byLocalThreshold()
        search(local, 1f)
        if (!thorough) return found.values.toList()

        search(local.inverted(), 1f)
        if (found.isNotEmpty()) return found.values.toList()

        val global = picture.byGlobalThreshold()
        search(global, 1f)
        search(global.inverted(), 1f)
        if (found.isNotEmpty()) return found.values.toList()

        val smooth = picture.smoothed().byLocalThreshold()
        search(smooth, 1f)
        search(smooth.inverted(), 1f)
        if (found.isNotEmpty() || max(width, height) > SMALL_PICTURE_EDGE) return found.values.toList()

        val enlarged = picture.enlarged()
        for (image in listOf(enlarged.byLocalThreshold(), enlarged.byGlobalThreshold())) {
            search(image, 0.5f)
            search(image.inverted(), 0.5f)
            if (found.isNotEmpty()) break
        }
        return found.values.toList()
    }

    private fun QrSymbol.toScanResult(bounds: ScanBounds) =
        if (sequenceSize > 0) {
            ScanResult(text, bounds, sequenceParity.toString(), sequenceIndex, sequenceSize)
        } else {
            ScanResult(text, bounds)
        }

    private fun ScanBounds.scaled(factor: Float): ScanBounds {
        if (factor == 1f) return this

        fun ScanPoint.scaled() = ScanPoint(x * factor, y * factor)
        return ScanBounds(topLeft.scaled(), topRight.scaled(), bottomRight.scaled(), bottomLeft.scaled())
    }
}

/** One byte a pixel, row by row. */
private class GrayPicture(
    val width: Int,
    val height: Int,
    val luma: ByteArray,
) {
    private fun at(index: Int) = luma[index].toInt() and 0xFF

    /**
     * Dark is darker than the blocks around it, so a shadow or a highlight over part of the code
     * doesn't swallow it. A flat block takes its threshold from its neighbours above and to the
     * left: it is the inside of something, not an edge. (ZXing's hybrid binarizer.)
     */
    fun byLocalThreshold(): BinaryImage {
        val across = (width + BLOCK - 1) / BLOCK
        val down = (height + BLOCK - 1) / BLOCK
        if (across < WINDOW || down < WINDOW) return byGlobalThreshold()
        val levels = IntArray(across * down)
        for (row in 0 until down) {
            val top = min(row * BLOCK, height - BLOCK)
            for (column in 0 until across) {
                val left = min(column * BLOCK, width - BLOCK)
                var sum = 0
                var lowest = 255
                var highest = 0
                for (y in top until top + BLOCK) {
                    val start = y * width + left
                    for (i in start until start + BLOCK) {
                        val value = at(i)
                        sum += value
                        if (value < lowest) lowest = value
                        if (value > highest) highest = value
                    }
                }
                var level = sum / (BLOCK * BLOCK)
                if (highest - lowest <= MIN_CONTRAST) {
                    level = lowest / 2
                    if (row > 0 && column > 0) {
                        val above = levels[(row - 1) * across + column]
                        val before = levels[row * across + column - 1]
                        val corner = levels[(row - 1) * across + column - 1]
                        val around = (above + 2 * before + corner) / 4
                        if (lowest < around) level = around
                    }
                }
                levels[row * across + column] = level
            }
        }
        val dark = ByteArray(width * height)
        for (row in 0 until down) {
            val top = min(row * BLOCK, height - BLOCK)
            val middleRow = row.coerceIn(2, down - 3)
            for (column in 0 until across) {
                val left = min(column * BLOCK, width - BLOCK)
                val middleColumn = column.coerceIn(2, across - 3)
                var sum = 0
                for (r in middleRow - 2..middleRow + 2) {
                    for (c in middleColumn - 2..middleColumn + 2) sum += levels[r * across + c]
                }
                val threshold = sum / (WINDOW * WINDOW)
                for (y in top until top + BLOCK) {
                    val start = y * width + left
                    for (i in start until start + BLOCK) dark[i] = if (at(i) <= threshold) 1 else 0
                }
            }
        }
        return BinaryImage(width, height, dark)
    }

    /** One threshold for the whole picture, the one that splits its pixels best in two (Otsu's). */
    fun byGlobalThreshold(): BinaryImage {
        val counts = IntArray(256)
        val total = width * height
        for (i in 0 until total) counts[at(i)]++
        var sum = 0.0
        for (value in 0 until 256) sum += value.toDouble() * counts[value]
        var below = 0
        var sumBelow = 0.0
        var best = -1.0
        var threshold = 127
        for (value in 0 until 256) {
            below += counts[value]
            if (below == 0) continue
            val above = total - below
            if (above == 0) break
            sumBelow += value.toDouble() * counts[value]
            val apart = sumBelow / below - (sum - sumBelow) / above
            val score = below.toDouble() * above * apart * apart
            if (score > best) {
                best = score
                threshold = value
            }
        }
        return BinaryImage(width, height, ByteArray(total) { if (at(it) <= threshold) 1 else 0 })
    }

    /** Each pixel averaged with its neighbours: noise and scan lines fade, modules don't. */
    fun smoothed(): GrayPicture {
        val out = ByteArray(width * height)
        for (y in 0 until height) {
            val above = max(y - 1, 0) * width
            val here = y * width
            val below = min(y + 1, height - 1) * width
            for (x in 0 until width) {
                val before = max(x - 1, 0)
                val after = min(x + 1, width - 1)
                val sum =
                    at(above + before) + 2 * at(above + x) + at(above + after) +
                        2 * at(here + before) + 4 * at(here + x) + 2 * at(here + after) +
                        at(below + before) + 2 * at(below + x) + at(below + after)
                out[here + x] = (sum shr 4).toByte()
            }
        }
        return GrayPicture(width, height, out)
    }

    /** Twice the size, with the pixels between two others halfway between them. */
    fun enlarged(): GrayPicture {
        val newWidth = width * 2
        val newHeight = height * 2
        val out = ByteArray(newWidth * newHeight)
        for (y in 0 until newHeight) {
            // Pixel centres stay in place: the new ones are a quarter pixel off the old.
            val sourceY = (y - 0.5f) / 2
            val y0 = floor(sourceY).toInt().coerceIn(0, height - 1)
            val y1 = min(y0 + 1, height - 1)
            val wy = (sourceY - y0).coerceIn(0f, 1f)
            for (x in 0 until newWidth) {
                val sourceX = (x - 0.5f) / 2
                val x0 = floor(sourceX).toInt().coerceIn(0, width - 1)
                val x1 = min(x0 + 1, width - 1)
                val wx = (sourceX - x0).coerceIn(0f, 1f)
                val top = at(y0 * width + x0) * (1 - wx) + at(y0 * width + x1) * wx
                val bottom = at(y1 * width + x0) * (1 - wx) + at(y1 * width + x1) * wx
                out[y * newWidth + x] = (top * (1 - wy) + bottom * wy).roundToInt().toByte()
            }
        }
        return GrayPicture(newWidth, newHeight, out)
    }

    private companion object {
        const val BLOCK = 8

        /** The blocks averaged into one threshold, each way. */
        const val WINDOW = 5

        /** A block whose values are closer than this holds no edge. */
        const val MIN_CONTRAST = 24
    }
}

/** A picture in black (1) and white (0). */
private class BinaryImage(
    val width: Int,
    val height: Int,
    val dark: ByteArray,
) {
    fun isDark(
        x: Int,
        y: Int,
    ): Boolean = x in 0 until width && y in 0 until height && dark[y * width + x] == 1.toByte()

    fun inverted() = BinaryImage(width, height, ByteArray(dark.size) { (1 - dark[it]).toByte() })
}

private class Point(
    val x: Double,
    val y: Double,
) {
    fun distanceTo(other: Point) = sqrt((x - other.x) * (x - other.x) + (y - other.y) * (y - other.y))
}

/** The middle of one of a code's three corner squares, and how wide a module looked on the row that found it. */
private class Finder(
    var x: Double,
    var y: Double,
    var module: Double,
) {
    /** How many rows crossed it. */
    var sightings = 1

    val center get() = Point(x, y)

    fun isSame(
        otherX: Double,
        otherY: Double,
        otherModule: Double,
    ) = abs(otherX - x) <= module * 2 && abs(otherY - y) <= module * 2 && otherModule < module * 2 && module < otherModule * 2

    fun add(
        otherX: Double,
        otherY: Double,
        otherModule: Double,
    ) {
        x = (x * sightings + otherX) / (sightings + 1)
        y = (y * sightings + otherY) / (sightings + 1)
        module = (module * sightings + otherModule) / (sightings + 1)
        sightings++
    }
}

private class Corner(
    val topLeft: Finder,
    val topRight: Finder,
    val bottomLeft: Finder,
    val score: Double,
)

/** The way from module coordinates (0 to the code's size) to the picture's pixels, perspective included. */
private class Perspective(
    val terms: DoubleArray,
) {
    fun x(
        u: Double,
        v: Double,
    ) = (terms[0] * u + terms[1] * v + terms[2]) / (terms[6] * u + terms[7] * v + 1)

    fun y(
        u: Double,
        v: Double,
    ) = (terms[3] * u + terms[4] * v + terms[5]) / (terms[6] * u + terms[7] * v + 1)

    fun at(
        u: Double,
        v: Double,
    ) = Point(x(u, v), y(u, v))
}

private class QrDetector(
    private val image: BinaryImage,
    private val thorough: Boolean,
) {
    private val width = image.width
    private val height = image.height

    /** The pixels a square's outline already took, by the number of the search that took them. */
    private val visited by lazy(LazyThreadSafetyMode.NONE) {
        // Large, and most camera frames have no code to follow.
        IntArray(width * height)
    }
    private var search = 0
    private val outlines = HashMap<Finder, List<Point>?>()

    fun find(): List<Pair<QrSymbol, ScanBounds>> {
        val finders = findFinders()
        if (finders.size < 3) return emptyList()
        val found = ArrayList<Pair<QrSymbol, ScanBounds>>()
        val taken = HashSet<Finder>()
        var tries = 0
        for (corner in corners(finders)) {
            if (corner.topLeft in taken || corner.topRight in taken || corner.bottomLeft in taken) continue
            if (++tries > if (thorough) MAX_TRIES else MAX_FAST_TRIES) break
            val read = read(corner) ?: continue
            found.add(read)
            taken += listOf(corner.topLeft, corner.topRight, corner.bottomLeft)
        }
        return found
    }

    // ---- the three corner squares ---------------------------------------------------------

    private fun findFinders(): List<Finder> {
        val finders = ArrayList<Finder>()
        val runs = IntArray(5)
        val step = if (thorough) 1 else 2
        for (y in 0 until height step step) {
            val row = y * width
            runs.fill(0)
            var dark = false
            // The runs end with the row, as if a light pixel followed: a code can touch the edge.
            for (x in 0..width) {
                val isDark = x < width && image.dark[row + x] == 1.toByte()
                if (isDark == dark) {
                    runs[4]++
                    continue
                }
                if (dark && isFinder(runs)) addFinder(x, y, runs, finders)
                for (i in 0 until 4) runs[i] = runs[i + 1]
                runs[4] = 1
                dark = isDark
            }
        }
        return finders.filter { it.sightings >= 2 }.sortedByDescending { it.sightings }.take(MAX_FINDERS)
    }

    /** Whether five runs, dark first, are as 1:1:3:1:1 as a blurred or tilted square's are. */
    private fun isFinder(runs: IntArray): Boolean {
        var total = 0
        for (run in runs) {
            if (run == 0) return false
            total += run
        }
        if (total < 7) return false
        val module = total / 7.0
        val slack = max(module / 2, 0.7)
        return abs(runs[0] - module) <= slack && abs(runs[1] - module) <= slack &&
            abs(runs[2] - 3 * module) <= 3 * slack &&
            abs(runs[3] - module) <= slack && abs(runs[4] - module) <= slack
    }

    private fun addFinder(
        end: Int,
        y: Int,
        runs: IntArray,
        finders: MutableList<Finder>,
    ) {
        val total = runs.sum()
        val centerX = end - runs[4] - runs[3] - runs[2] / 2.0
        val column = crossCheck(centerX.toInt(), y, 0, 1, total) ?: return
        val centerY = y + 0.5 + column.offset
        val row = crossCheck(centerX.toInt(), centerY.toInt(), 1, 0, total) ?: return
        val x = centerX.toInt() + 0.5 + row.offset
        val module = (row.length + column.length) / 14.0
        val known = finders.firstOrNull { it.isSame(x, centerY, module) }
        if (known != null) known.add(x, centerY, module) else finders.add(Finder(x, centerY, module))
    }

    private class Crossing(
        /** From the pixel the check started at to the middle of the square. */
        val offset: Double,
        val length: Int,
    )

    /** The five runs through a dark pixel in direction ([dx], [dy]), when they are a square's too. */
    private fun crossCheck(
        startX: Int,
        startY: Int,
        dx: Int,
        dy: Int,
        expected: Int,
    ): Crossing? {
        if (!image.isDark(startX, startY)) return null
        val runs = IntArray(5)

        // Out from the start: the rest of the middle, then the ring's light and dark sides.
        fun walk(direction: Int) {
            var step = if (direction < 0) 0 else 1
            for (part in 0..2) {
                val run = 2 + direction * part
                val dark = part != 1
                while (runs[run] <= expected * 2) {
                    val x = startX + direction * step * dx
                    val y = startY + direction * step * dy
                    if (x !in 0 until width || y !in 0 until height || image.isDark(x, y) != dark) break
                    runs[run]++
                    step++
                }
            }
        }
        walk(-1)
        val before = runs[2]
        walk(1)
        val total = runs.sum()
        // Seen from the side a square is narrower one way, but not by more than half.
        if (total * 2 < expected || total > expected * 2 || !isFinder(runs)) return null
        return Crossing(offset = (runs[2] - 2 * before + 1) / 2.0, length = total)
    }

    /** The triples of squares that could be one code's, the likeliest first. */
    private fun corners(finders: List<Finder>): List<Corner> {
        val corners = ArrayList<Corner>()
        for (i in finders.indices) {
            for (j in i + 1 until finders.size) {
                for (k in j + 1 until finders.size) corner(finders[i], finders[j], finders[k])?.let { corners.add(it) }
            }
        }
        return corners.sortedBy { it.score }
    }

    private fun corner(
        a: Finder,
        b: Finder,
        c: Finder,
    ): Corner? {
        val smallest = min(a.module, min(b.module, c.module))
        val largest = max(a.module, max(b.module, c.module))
        if (largest > smallest * 2) return null
        val ab = a.center.distanceTo(b.center)
        val bc = b.center.distanceTo(c.center)
        val ac = a.center.distanceTo(c.center)
        // The top-left square is across from the longest side.
        val (corner, first, second) =
            when (max(ab, max(bc, ac))) {
                ab -> Triple(c, a, b)
                bc -> Triple(a, b, c)
                else -> Triple(b, a, c)
            }
        val ux = first.x - corner.x
        val uy = first.y - corner.y
        val vx = second.x - corner.x
        val vy = second.y - corner.y
        val u = sqrt(ux * ux + uy * uy)
        val v = sqrt(vx * vx + vy * vy)
        // The nearest two squares can be is 14 modules apart; the module width is overstated on a tilt.
        if (min(u, v) < smallest * 7) return null
        val sides = max(u, v) / min(u, v)
        val angle = abs(ux * vx + uy * vy) / (u * v)
        if (sides > MAX_SIDE_RATIO || angle > MAX_COSINE) return null
        val score = (sides - 1) + angle + (largest / smallest - 1)
        // On a screen, where y grows downwards, the way from the right square to the lower one is clockwise.
        return if (ux * vy - uy * vx > 0) Corner(corner, first, second, score) else Corner(corner, second, first, score)
    }

    // ---- one code -------------------------------------------------------------------------

    private fun read(corner: Corner): Pair<QrSymbol, ScanBounds>? {
        val across = moduleAlong(corner.topLeft, corner.topRight)
        val down = moduleAlong(corner.topLeft, corner.bottomLeft)
        if (across <= 0 || down <= 0) return null
        val modules = (corner.topLeft.center.distanceTo(corner.topRight.center) / across + corner.topLeft.center.distanceTo(corner.bottomLeft.center) / down) / 2 + 7
        val nearest = ((modules - 17) / 4).roundToInt()
        val fits =
            (nearest - VERSION_SLACK..nearest + VERSION_SLACK)
                .filter { it in 1..40 }
                .mapNotNull { version -> firstLook(corner, version)?.let { Fit(version, it, score(version, it)) } }
                .sortedByDescending { it.score }
                .take(if (thorough) 3 else 2)
        for (fit in fits) {
            if (fit.score < MIN_SCORE) break
            val perspective = refine(fit.version, fit.perspective)
            for (whole in listOf(false, true)) {
                val matrix = sample(fit.version, perspective, whole)
                // A code seen in a mirror has its rows and columns swapped.
                val symbol = QrSymbolReader.read(matrix) ?: QrSymbolReader.read(matrix.transposed()) ?: continue
                return symbol to boundsOf(fit.version, perspective)
            }
        }
        return null
    }

    private class Fit(
        val version: Int,
        val perspective: Perspective,
        val score: Double,
    )

    /** How wide a module is on the line between two squares: both squares' sizes on it, by 14. */
    private fun moduleAlong(
        from: Finder,
        to: Finder,
    ): Double {
        val first = lengthAlong(from.center, to.center)
        val second = lengthAlong(to.center, from.center)
        return when {
            first <= 0 -> second / 7
            second <= 0 -> first / 7
            else -> (first + second) / 14
        }
    }

    /** The square's size on the line to [towards]: dark, light, dark, both ways from its middle. */
    private fun lengthAlong(
        center: Point,
        towards: Point,
    ): Double {
        val distance = center.distanceTo(towards)
        val dx = (towards.x - center.x) / distance
        val dy = (towards.y - center.y) / distance
        var length = 0.0
        for (direction in intArrayOf(1, -1)) {
            var changes = 0
            var walked = 0.0
            while (changes < 3 && walked < distance) {
                walked += LINE_STEP
                val x = floor(center.x + direction * dx * walked).toInt()
                val y = floor(center.y + direction * dy * walked).toInt()
                val inside = x in 0 until width && y in 0 until height
                if (!inside && changes == 2) break
                if (!inside) return 0.0
                if (image.isDark(x, y) != (changes != 1)) changes++
            }
            if (walked >= distance) return 0.0
            length += walked - LINE_STEP / 2
        }
        return length
    }

    /** The perspective by the twelve corners of the three squares, or by their middles when those can't be told. */
    private fun firstLook(
        corner: Corner,
        version: Int,
    ): Perspective? {
        val size = 17.0 + 4 * version
        val a = corner.topLeft
        val right = Point(corner.topRight.x - a.x, corner.topRight.y - a.y)
        val down = Point(corner.bottomLeft.x - a.x, corner.bottomLeft.y - a.y)
        val points = ArrayList<DoubleArray>(16)
        for ((finder, u, v) in listOf(Triple(a, 0.0, 0.0), Triple(corner.topRight, size - 7, 0.0), Triple(corner.bottomLeft, 0.0, size - 7))) {
            points.add(doubleArrayOf(u + 3.5, v + 3.5, finder.x, finder.y))
            val outline = outlines.getOrPut(finder) { outline(finder) } ?: continue
            // Each corner by where it lies from the middle, in the code's own directions.
            val determinant = right.x * down.y - right.y * down.x
            val seen = HashSet<Pair<Boolean, Boolean>>()
            val placed =
                outline.map { point ->
                    val dx = point.x - finder.x
                    val dy = point.y - finder.y
                    val isRight = dx * down.y - dy * down.x > 0 == determinant > 0
                    val isDown = right.x * dy - right.y * dx > 0 == determinant > 0
                    seen.add(isRight to isDown)
                    doubleArrayOf(if (isRight) u + 7 else u, if (isDown) v + 7 else v, point.x, point.y)
                }
            if (seen.size == 4) points += placed
        }
        if (points.size < 7) return flat(corner, size)
        return solve(points) ?: flat(corner, size)
    }

    /** As if seen from straight ahead: all that three middles can tell. */
    private fun flat(
        corner: Corner,
        size: Double,
    ): Perspective {
        val span = size - 7
        val ax = (corner.topRight.x - corner.topLeft.x) / span
        val ay = (corner.topRight.y - corner.topLeft.y) / span
        val bx = (corner.bottomLeft.x - corner.topLeft.x) / span
        val by = (corner.bottomLeft.y - corner.topLeft.y) / span
        val x = corner.topLeft.x - 3.5 * (ax + bx)
        val y = corner.topLeft.y - 3.5 * (ay + by)
        return Perspective(doubleArrayOf(ax, bx, x, ay, by, y, 0.0, 0.0))
    }

    /** The four corners of a square's outer ring, or null when the ring runs into something else. */
    private fun outline(finder: Finder): List<Point>? {
        // From the middle to the right: out of the inner square, over the light ring, onto the dark one.
        val y = finder.y.toInt()
        var x = finder.x.toInt()
        while (x < width && image.isDark(x, y)) x++
        while (x < width && !image.isDark(x, y)) x++
        if (x >= width || x - finder.x > finder.module * 6) return null
        val ring = fill(x, y, limit = (finder.module * finder.module * 24 * 2.5).toInt() + 40) ?: return null

        // The farthest pixel is one corner. The others are the farthest along its direction turned by 90 degrees.
        val cx = finder.x
        val cy = finder.y
        var farthest = -1.0
        var rx = 0.0
        var ry = 0.0
        for (pixel in ring) {
            val dx = pixel % width + 0.5 - cx
            val dy = pixel / width + 0.5 - cy
            val distance = dx * dx + dy * dy
            if (distance > farthest) {
                farthest = distance
                rx = dx
                ry = dy
            }
        }
        val best = DoubleArray(4) { Double.NEGATIVE_INFINITY }
        val corners = arrayOfNulls<Point>(4)
        for (pixel in ring) {
            val dx = pixel % width + 0.5 - cx
            val dy = pixel / width + 0.5 - cy
            val along = dx * rx + dy * ry
            val turned = -dx * ry + dy * rx
            for (i in 0 until 4) {
                val reach =
                    when (i) {
                        0 -> along
                        1 -> turned
                        2 -> -along
                        else -> -turned
                    }
                if (reach > best[i]) {
                    best[i] = reach
                    // The pixel's own far corner, not its middle.
                    val length = sqrt(dx * dx + dy * dy)
                    corners[i] = Point(cx + dx * (1 + 0.6 / length), cy + dy * (1 + 0.6 / length))
                }
            }
        }
        return corners.filterNotNull()
    }

    /** The dark pixels joined to this one, or null past [limit]. */
    private fun fill(
        startX: Int,
        startY: Int,
        limit: Int,
    ): IntArray? {
        search++
        var pixels = IntArray(min(limit, 1024) + 4)
        var count = 0
        var next = 0

        fun visit(index: Int) {
            if (visited[index] == search || image.dark[index] != 1.toByte()) return
            visited[index] = search
            if (count == pixels.size) pixels = pixels.copyOf(count * 2)
            pixels[count++] = index
        }
        visit(startY * width + startX)
        while (next < count) {
            if (count > limit) return null
            val index = pixels[next++]
            val x = index % width
            if (x > 0) visit(index - 1)
            if (x < width - 1) visit(index + 1)
            if (index >= width) visit(index - width)
            if (index < width * (height - 1)) visit(index + width)
        }
        return pixels.copyOf(count)
    }

    /** The perspective nearest to all of [points] (module u, v, then pixel x, y), by least squares. */
    private fun solve(points: List<DoubleArray>): Perspective? {
        // Both sides near 1, or the sums mix numbers a million times apart.
        val originX = points[0][2]
        val originY = points[0][3]
        val pixels = points.maxOf { max(abs(it[2] - originX), abs(it[3] - originY)) }.coerceAtLeast(1.0)
        val modules = points.maxOf { max(it[0], it[1]) }
        val sums = Array(8) { DoubleArray(9) }

        fun add(row: DoubleArray) {
            for (i in 0 until 8) for (j in 0 until 9) sums[i][j] += row[i] * row[j]
        }
        for (point in points) {
            val u = point[0] / modules
            val v = point[1] / modules
            val x = (point[2] - originX) / pixels
            val y = (point[3] - originY) / pixels
            add(doubleArrayOf(u, v, 1.0, 0.0, 0.0, 0.0, -u * x, -v * x, x))
            add(doubleArrayOf(0.0, 0.0, 0.0, u, v, 1.0, -u * y, -v * y, y))
        }
        for (column in 0 until 8) {
            var pivot = column
            for (row in column + 1 until 8) if (abs(sums[row][column]) > abs(sums[pivot][column])) pivot = row
            if (abs(sums[pivot][column]) < 1e-12) return null
            val swapped = sums[pivot]
            sums[pivot] = sums[column]
            sums[column] = swapped
            for (row in 0 until 8) {
                if (row == column) continue
                val factor = sums[row][column] / swapped[column]
                if (factor != 0.0) for (i in column until 9) sums[row][i] -= factor * swapped[i]
            }
        }
        val t = DoubleArray(8) { sums[it][8] / sums[it][it] }
        // Back to modules and pixels.
        val g = t[6] / modules
        val h = t[7] / modules
        return Perspective(
            doubleArrayOf(
                t[0] / modules * pixels + originX * g,
                t[1] / modules * pixels + originX * h,
                t[2] * pixels + originX,
                t[3] / modules * pixels + originY * g,
                t[4] / modules * pixels + originY * h,
                t[5] * pixels + originY,
                g,
                h,
            ),
        )
    }

    // ---- fitting --------------------------------------------------------------------------

    /**
     * Moves [first] until what every code of this version draws in a known place lies over the same
     * in the picture: the small squares between the corners say where the far side is.
     */
    private fun refine(
        version: Int,
        first: Perspective,
    ): Perspective {
        val points = anchor(version, first)
        var terms = (points ?: first).terms.copyOf()
        val known = KnownModules.of(version)
        var best = fitness(known, Perspective(terms))
        val steps = DoubleArray(8) { terms[it] * REFINE_STEP }
        val size = 17.0 + 4 * version
        // A term near zero still has to be able to move: by a third of a module at the far side.
        val module = first.at(0.0, 0.0).distanceTo(first.at(size, 0.0)) / size
        for (i in intArrayOf(0, 1, 3, 4)) steps[i] = module / size / 3
        for (i in intArrayOf(2, 5)) steps[i] = module / 3
        for (i in intArrayOf(6, 7)) steps[i] = 1 / size / size / 3
        repeat(REFINE_PASSES) {
            for (i in 0 until 16) {
                val term = i / 2
                val trial = terms.copyOf()
                trial[term] += if (i % 2 == 0) steps[term] else -steps[term]
                val fitness = fitness(known, Perspective(trial))
                if (fitness > best) {
                    best = fitness
                    terms = trial
                }
            }
            for (i in steps.indices) steps[i] /= 2
        }
        return Perspective(terms)
    }

    /**
     * [first] corrected by the small square nearest the far corner, looked for around where [first]
     * puts it; null when the version has none or it isn't clear in the picture.
     */
    private fun anchor(
        version: Int,
        first: Perspective,
    ): Perspective? {
        if (version < 2) return null
        val size = 17.0 + 4 * version
        val middle = size - 6.5
        val center = first.at(middle, middle)
        val ax = first.x(middle + 1, middle) - center.x
        val ay = first.y(middle + 1, middle) - center.y
        val bx = first.x(middle, middle + 1) - center.x
        val by = first.y(middle, middle + 1) - center.y
        val module = (sqrt(ax * ax + ay * ay) + sqrt(bx * bx + by * by)) / 2
        val reach = ceil(module * ANCHOR_REACH).toInt()
        var bestScore = 0
        var bestDistance = Double.MAX_VALUE
        var found: Point? = null
        val step = max(module / 3, 0.5)
        var dy = -reach.toDouble()
        while (dy <= reach) {
            var dx = -reach.toDouble()
            while (dx <= reach) {
                var score = 0
                for (v in -2..2) {
                    for (u in -2..2) {
                        val dark = max(abs(u), abs(v)) != 1
                        val x = floor(center.x + dx + u * ax + v * bx).toInt()
                        val y = floor(center.y + dy + u * ay + v * by).toInt()
                        if (image.isDark(x, y) == dark) score++
                    }
                }
                val distance = dx * dx + dy * dy
                if (score > bestScore || (score == bestScore && distance < bestDistance)) {
                    bestScore = score
                    bestDistance = distance
                    found = Point(center.x + dx, center.y + dy)
                }
                dx += step
            }
            dy += step
        }
        if (bestScore < MIN_ANCHOR_SCORE || found == null) return null
        // The three squares' middles and this one: four points are a whole perspective.
        val points =
            listOf(3.5 to 3.5, size - 3.5 to 3.5, 3.5 to size - 3.5).map { (u, v) ->
                val point = first.at(u, v)
                doubleArrayOf(u, v, point.x, point.y)
            } + doubleArrayOf(middle, middle, found.x, found.y)
        val moved = solve(points) ?: return null
        return moved.takeIf { fitness(KnownModules.of(version), it) >= fitness(KnownModules.of(version), first) }
    }

    /** How much of what must be there is, from 0 (as by chance) to 1. */
    private fun score(
        version: Int,
        perspective: Perspective,
    ): Double {
        val known = KnownModules.of(version)
        return fitness(known, perspective).toDouble() / (known.dark.size * SPOTS.size * SPOTS.size)
    }

    private fun fitness(
        known: KnownModules,
        perspective: Perspective,
    ): Int {
        var fitness = 0
        for (i in known.dark.indices) {
            for (dv in SPOTS) {
                for (du in SPOTS) {
                    val u = known.u[i] + du
                    val v = known.v[i] + dv
                    if (isDarkAt(perspective, u, v) == known.dark[i]) fitness++ else fitness--
                }
            }
        }
        return fitness
    }

    private fun isDarkAt(
        perspective: Perspective,
        u: Double,
        v: Double,
    ) = image.isDark(floor(perspective.x(u, v)).toInt(), floor(perspective.y(u, v)).toInt())

    /** The modules, each by its middle, or by most of nine spots in it when [whole]. */
    private fun sample(
        version: Int,
        perspective: Perspective,
        whole: Boolean,
    ): QrMatrix {
        val size = 17 + 4 * version
        return QrMatrix(
            size,
            size,
            BooleanArray(size * size) { index ->
                val u = (index % size).toDouble()
                val v = (index / size).toDouble()
                if (whole) {
                    var dark = 0
                    for (dv in SPOTS) for (du in SPOTS) if (isDarkAt(perspective, u + du, v + dv)) dark++
                    dark * 2 > SPOTS.size * SPOTS.size
                } else {
                    isDarkAt(perspective, u + 0.5, v + 0.5)
                }
            },
        )
    }

    private fun QrMatrix.transposed() = QrMatrix(height, width, BooleanArray(width * height) { this[it / width, it % width] })

    private fun boundsOf(
        version: Int,
        perspective: Perspective,
    ): ScanBounds {
        val size = 17.0 + 4 * version

        fun at(
            u: Double,
            v: Double,
        ) = perspective.at(u, v).let { ScanPoint(it.x.toFloat(), it.y.toFloat()) }
        return ScanBounds(at(0.0, 0.0), at(size, 0.0), at(size, size), at(0.0, size))
    }

    /** What a version draws in a fixed place: the three squares with their margins, the small ones, the timing lines. */
    private class KnownModules(
        val u: IntArray,
        val v: IntArray,
        val dark: BooleanArray,
    ) {
        companion object {
            private val byVersion = arrayOfNulls<KnownModules>(41)

            fun of(version: Int): KnownModules = byVersion[version] ?: build(version).also { byVersion[version] = it }

            private fun build(version: Int): KnownModules {
                val size = 17 + 4 * version
                val modules = LinkedHashMap<Int, Boolean>()

                fun square(
                    middleU: Int,
                    middleV: Int,
                    radius: Int,
                    light: Int,
                ) {
                    for (dv in -radius..radius) {
                        for (du in -radius..radius) {
                            val u = middleU + du
                            val v = middleV + dv
                            val ring = max(abs(du), abs(dv))
                            if (u in 0 until size && v in 0 until size) modules[v * size + u] = ring != light && ring < 4
                        }
                    }
                }
                square(3, 3, 4, 2)
                square(size - 4, 3, 4, 2)
                square(3, size - 4, 4, 2)
                for (i in 8 until size - 8) {
                    modules[6 * size + i] = i % 2 == 0
                    modules[i * size + 6] = i % 2 == 0
                }
                if (version >= 2) {
                    val centers = QrEncoder.ALIGNMENT_CENTERS[version - 1]
                    val last = centers.last()
                    for (v in centers) {
                        for (u in centers) {
                            val isUnderFinder = (u == 6 && v == 6) || (u == 6 && v == last) || (u == last && v == 6)
                            if (!isUnderFinder) square(u, v, 2, 1)
                        }
                    }
                }
                val places = modules.keys.toIntArray()
                return KnownModules(
                    IntArray(places.size) { places[it] % size },
                    IntArray(places.size) { places[it] / size },
                    modules.values.toBooleanArray(),
                )
            }
        }
    }

    private companion object {
        /** The squares worth combining: a busy picture has many false ones, seen on fewer rows. */
        const val MAX_FINDERS = 24
        const val MAX_TRIES = 60
        const val MAX_FAST_TRIES = 8

        /** How unequal a code's sides, and how far from square its corner, may look from an angle. */
        const val MAX_SIDE_RATIO = 1.7
        const val MAX_COSINE = 0.5

        /** The size read off the squares can be this many versions out. */
        const val VERSION_SLACK = 2
        const val MIN_SCORE = 0.3

        const val LINE_STEP = 0.25
        const val REFINE_STEP = 0.02
        const val REFINE_PASSES = 5

        /** How far from its expected place, in modules, the small square is looked for. */
        const val ANCHOR_REACH = 4.0
        const val MIN_ANCHOR_SCORE = 21

        /** Where a module is looked at, each way: clear of its edges, which blur into the next. */
        val SPOTS = doubleArrayOf(0.3, 0.5, 0.7)
    }
}
