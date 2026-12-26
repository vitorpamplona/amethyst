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

/** What one symbol said. The sequence fields are set for one part of a payload split over several codes. */
internal class QrSymbol(
    val text: String,
    val sequenceIndex: Int = -1,
    val sequenceSize: Int = -1,
    val sequenceParity: Int = -1,
)

/**
 * Reads the text out of a QR code's modules (ISO/IEC 18004), the way back from [QrEncoder] and on
 * its tables: format information, mask, block interleaving, Reed-Solomon, then the segments.
 *
 * Kanji segments are not read: they need a Shift_JIS table, and no code this app handles uses them.
 */
internal object QrSymbolReader {
    private const val FORMAT_BITS = 15
    private const val MAX_FORMAT_ERRORS = 3
    private const val ALPHANUMERIC = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ \$%*+-./:"

    private val TEN_TO = intArrayOf(1, 10, 100, 1000)

    // Latin-1 and its two older numbers: the only ones where a byte is its own character.
    private val LATIN1_ECIS = setOf(1, 3)

    /** The symbol in [matrix], or null when it isn't one or is too damaged to correct. */
    fun read(matrix: QrMatrix): QrSymbol? {
        val size = matrix.width
        if (size != matrix.height || size < 21 || size > 177 || (size - 17) % 4 != 0) return null
        val version = (size - 17) / 4
        val typeInfo = readTypeInfo(matrix) ?: return null
        val level = QrEncoder.Level.entries.first { it.bits == typeInfo shr 3 }
        val codewords = readCodewords(matrix, version, mask = typeInfo and 7)
        return correct(codewords, version, level)?.let { readSegments(it, version) }
    }

    /** The better of the two copies, corrected to the nearest valid value. */
    private fun readTypeInfo(matrix: QrMatrix): Int? {
        val size = matrix.width
        var first = 0
        var second = 0
        for (i in 0 until FORMAT_BITS) {
            if (matrix[QrEncoder.TYPE_INFO_X[i], QrEncoder.TYPE_INFO_Y[i]]) first = first or (1 shl i)
            val dark = if (i < 8) matrix[size - i - 1, 8] else matrix[8, size - 7 + (i - 8)]
            if (dark) second = second or (1 shl i)
        }
        var best = -1
        var bestErrors = MAX_FORMAT_ERRORS + 1
        for (typeInfo in 0 until 32) {
            val bits = QrEncoder.typeInfoBits(typeInfo)
            val errors = minOf((bits xor first).countOneBits(), (bits xor second).countOneBits())
            if (errors < bestErrors) {
                best = typeInfo
                bestErrors = errors
            }
        }
        return best.takeIf { it >= 0 }
    }

    /** The codewords in the order they are drawn: two columns at a time from the right, up then down. */
    private fun readCodewords(
        matrix: QrMatrix,
        version: Int,
        mask: Int,
    ): IntArray {
        val size = matrix.width
        val fixed = QrEncoder.fixedModules(version)
        val codewords = IntArray(QrEncoder.TOTAL_CODEWORDS[version - 1])
        var bit = 0
        var upwards = true
        var right = size - 1
        while (right > 0) {
            // The vertical timing pattern takes a whole column.
            if (right == 6) right--
            for (step in 0 until size) {
                val y = if (upwards) size - 1 - step else step
                for (x in right downTo right - 1) {
                    if (fixed[y * size + x] || bit >= codewords.size * 8) continue
                    if (matrix[x, y] != QrEncoder.dataMaskBit(mask, x, y)) codewords[bit shr 3] = codewords[bit shr 3] or (0x80 shr (bit and 7))
                    bit++
                }
            }
            upwards = !upwards
            right -= 2
        }
        return codewords
    }

    /** Separates the interleaved blocks and corrects each; the data codewords in order, or null. */
    private fun correct(
        codewords: IntArray,
        version: Int,
        level: QrEncoder.Level,
    ): IntArray? {
        val index = (version - 1) * 4 + level.ordinal
        val blocks = QrEncoder.EC_BLOCKS[index]
        val ecSize = QrEncoder.EC_CODEWORDS_PER_BLOCK[index]
        val shortData = codewords.size / blocks - ecSize
        val shortBlocks = blocks - codewords.size % blocks
        val dataSize = codewords.size - blocks * ecSize
        val data = IntArray(dataSize)
        var out = 0
        for (block in 0 until blocks) {
            val size = if (block < shortBlocks) shortData else shortData + 1
            val words =
                IntArray(size + ecSize) { i ->
                    when {
                        i < shortData -> codewords[i * blocks + block]

                        // The one codeword only the longer blocks have, after every block's others.
                        i < size -> codewords[shortData * blocks + block - shortBlocks]

                        else -> codewords[dataSize + (i - size) * blocks + block]
                    }
                }
            if (!correctBlock(words, ecSize)) return null
            words.copyInto(data, out, 0, size)
            out += size
        }
        return data
    }

    /** Reed-Solomon: Berlekamp-Massey for the error locator, a search for its roots, Forney for the values. */
    private fun correctBlock(
        words: IntArray,
        ecSize: Int,
    ): Boolean {
        val rs = QrEncoder.ReedSolomon
        val syndromes = syndromes(words, ecSize)
        if (syndromes.all { it == 0 }) return true

        var locator = IntArray(ecSize + 1).also { it[0] = 1 }
        var previous = locator.copyOf()
        var errors = 0
        var shift = 1
        var previousDiscrepancy = 1
        for (n in 0 until ecSize) {
            var discrepancy = syndromes[n]
            for (i in 1..errors) discrepancy = discrepancy xor rs.multiply(locator[i], syndromes[n - i])
            if (discrepancy == 0) {
                shift++
                continue
            }
            val factor = rs.multiply(discrepancy, inverse(previousDiscrepancy))
            val updated = locator.copyOf()
            for (i in 0..ecSize - shift) updated[i + shift] = updated[i + shift] xor rs.multiply(factor, previous[i])
            if (2 * errors <= n) {
                previous = locator
                errors = n + 1 - errors
                previousDiscrepancy = discrepancy
                shift = 1
            } else {
                shift++
            }
            locator = updated
        }
        if (errors * 2 > ecSize) return false

        // The evaluator: syndromes times the locator, the terms below ecSize.
        val evaluator =
            IntArray(ecSize) { i ->
                var sum = 0
                for (j in 0..minOf(i, errors)) sum = sum xor rs.multiply(locator[j], syndromes[i - j])
                sum
            }
        var found = 0
        for (position in words.indices) {
            // The word's power of x, and that power's inverse, where the locator is zero for an error.
            val power = words.size - 1 - position
            val inverseX = rs.exp[(255 - power) % 255]
            if (evaluate(locator, inverseX) != 0) continue
            found++
            // The locator's derivative: only the odd terms stay, one power lower.
            var derivative = 0
            for (i in 1..errors step 2) derivative = derivative xor rs.multiply(locator[i], rs.exp[(rs.log[inverseX] * (i - 1)) % 255])
            if (derivative == 0) return false
            val value = rs.multiply(evaluate(evaluator, inverseX), inverse(derivative))
            words[position] = words[position] xor rs.multiply(value, rs.exp[power])
        }
        // Too many errors can still give a locator, and even its roots: the block must check now.
        return found == errors && syndromes(words, ecSize).all { it == 0 }
    }

    private fun syndromes(
        words: IntArray,
        ecSize: Int,
    ): IntArray {
        val rs = QrEncoder.ReedSolomon
        return IntArray(ecSize) { i ->
            var value = 0
            for (word in words) value = rs.multiply(value, rs.exp[i]) xor word
            value
        }
    }

    /** The polynomial, lowest power first, at [x]. */
    private fun evaluate(
        polynomial: IntArray,
        x: Int,
    ): Int {
        var value = 0
        for (i in polynomial.indices.reversed()) value = QrEncoder.ReedSolomon.multiply(value, x) xor polynomial[i]
        return value
    }

    private fun inverse(value: Int): Int = QrEncoder.ReedSolomon.exp[255 - QrEncoder.ReedSolomon.log[value]]

    private class BitReader(
        private val words: IntArray,
    ) {
        private var position = 0
        val left: Int get() = words.size * 8 - position

        /** The next [count] bits, or -1 when fewer are left. */
        fun read(count: Int): Int {
            if (count > left) return -1
            var value = 0
            repeat(count) {
                value = (value shl 1) or ((words[position shr 3] shr (7 - (position and 7))) and 1)
                position++
            }
            return value
        }
    }

    private fun readSegments(
        data: IntArray,
        version: Int,
    ): QrSymbol? {
        val bits = BitReader(data)
        val text = StringBuilder()
        var latin1 = false
        var sequenceIndex = -1
        var sequenceSize = -1
        var sequenceParity = -1
        while (bits.left >= 4) {
            when (bits.read(4)) {
                0x0 -> {
                    break
                }

                0x1 -> {
                    if (!readNumeric(bits, countBits(version, 10, 12, 14), text)) return null
                }

                0x2 -> {
                    if (!readAlphanumeric(bits, countBits(version, 9, 11, 13), text)) return null
                }

                0x3 -> {
                    sequenceIndex = bits.read(4)
                    sequenceSize = bits.read(4) + 1
                    sequenceParity = bits.read(8)
                    if (sequenceParity < 0) return null
                }

                0x4 -> {
                    if (!readBytes(bits, countBits(version, 8, 16, 16), latin1, text)) return null
                }

                // GS1 markers: the data after them is ordinary segments.
                0x5 -> {}

                0x9 -> {
                    if (bits.read(8) < 0) return null
                }

                0x7 -> {
                    val eci = readEci(bits)
                    if (eci < 0) return null
                    latin1 = eci in LATIN1_ECIS
                }

                else -> {
                    return null
                }
            }
        }
        if (text.isEmpty()) return null
        return QrSymbol(text.toString(), sequenceIndex, sequenceSize, sequenceParity)
    }

    private fun countBits(
        version: Int,
        small: Int,
        medium: Int,
        large: Int,
    ) = if (version <= 9) {
        small
    } else if (version <= 26) {
        medium
    } else {
        large
    }

    private fun readEci(bits: BitReader): Int {
        val first = bits.read(8)
        return when {
            first < 0 -> -1
            first and 0x80 == 0 -> first
            first and 0xC0 == 0x80 -> bits.read(8).let { if (it < 0) -1 else ((first and 0x3F) shl 8) or it }
            first and 0xE0 == 0xC0 -> bits.read(16).let { if (it < 0) -1 else ((first and 0x1F) shl 16) or it }
            else -> -1
        }
    }

    private fun readNumeric(
        bits: BitReader,
        countBits: Int,
        text: StringBuilder,
    ): Boolean {
        var left = bits.read(countBits)
        if (left < 0) return false
        while (left > 0) {
            val digits = minOf(3, left)
            val value = bits.read(if (digits == 3) 10 else digits * 3 + 1)
            if (value !in 0 until TEN_TO[digits]) return false
            text.append(value.toString().padStart(digits, '0'))
            left -= digits
        }
        return true
    }

    private fun readAlphanumeric(
        bits: BitReader,
        countBits: Int,
        text: StringBuilder,
    ): Boolean {
        var left = bits.read(countBits)
        if (left < 0) return false
        while (left > 1) {
            val value = bits.read(11)
            if (value < 0 || value >= 45 * 45) return false
            text.append(ALPHANUMERIC[value / 45]).append(ALPHANUMERIC[value % 45])
            left -= 2
        }
        if (left == 1) {
            val value = bits.read(6)
            if (value < 0 || value >= 45) return false
            text.append(ALPHANUMERIC[value])
        }
        return true
    }

    private fun readBytes(
        bits: BitReader,
        countBits: Int,
        latin1: Boolean,
        text: StringBuilder,
    ): Boolean {
        val count = bits.read(countBits)
        if (count < 0 || count * 8 > bits.left) return false
        val bytes = ByteArray(count) { bits.read(8).toByte() }
        // Most encoders write UTF-8 without saying so; bytes that aren't valid UTF-8 are Latin-1, the default.
        val decoded = if (latin1) null else runCatching { bytes.decodeToString(throwOnInvalidSequence = true) }.getOrNull()
        if (decoded != null) {
            text.append(decoded)
        } else {
            bytes.forEach { text.append((it.toInt() and 0xFF).toChar()) }
        }
        return true
    }
}
