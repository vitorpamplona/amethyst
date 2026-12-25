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
package com.vitorpamplona.amethyst.service.lang.opusmt

import java.io.ByteArrayOutputStream

/**
 * A SentencePiece Unigram model read from the `source.spm` each OPUS-MT model was trained with,
 * so the encoder sees the same segmentation Marian saw in training. Pure Kotlin, no native code:
 * it reads the `ModelProto` protobuf directly, applies its normalizer (the precompiled
 * `nmt_nfkc` character map, dummy prefix and whitespace rules) and picks the best segmentation
 * with the same Viterbi search, scores and unknown handling as SentencePiece.
 */
class SentencePieceModel private constructor(
    pieces: List<Piece>,
    private val normalizer: Normalizer,
) {
    class Piece(
        val text: String,
        val score: Float,
        val type: Int,
    )

    private val pieceIds = HashMap<String, Int>(pieces.size * 2)
    private val scores = FloatArray(pieces.size) { pieces[it].score }
    private val userDefined = BooleanArray(pieces.size) { pieces[it].type == TYPE_USER_DEFINED }
    private val maxPieceLength: Int
    private val maxScore: Float
    private val unkScore: Float

    init {
        var maxLen = 1
        var min = Float.MAX_VALUE
        var max = -Float.MAX_VALUE
        pieces.forEachIndexed { id, piece ->
            when (piece.type) {
                TYPE_NORMAL, TYPE_USER_DEFINED -> {
                    pieceIds.putIfAbsent(piece.text, id)
                    if (piece.text.length > maxLen) maxLen = piece.text.length
                }
            }
            if (piece.type == TYPE_NORMAL) {
                if (piece.score < min) min = piece.score
                if (piece.score > max) max = piece.score
            }
        }
        maxPieceLength = maxLen
        maxScore = if (max == -Float.MAX_VALUE) 0f else max
        unkScore = (if (min == Float.MAX_VALUE) 0f else min) - UNK_PENALTY
    }

    /** [text] as SentencePiece normalizes it before segmenting (NFKC map, "▁" for spaces). */
    fun normalize(text: String): String = normalizer.normalize(text)

    /**
     * The pieces of [text], as `SentencePieceProcessor.encode(text, out_type=str)` returns them.
     * A run of characters the model doesn't know comes back as one piece holding that text.
     */
    fun encode(text: String): List<String> {
        val normalized = normalize(text)
        val n = normalized.length
        if (n == 0) return emptyList()

        val best = FloatArray(n + 1)
        val from = IntArray(n + 1) { -1 }
        val pieceAt = IntArray(n + 1) { UNKNOWN }
        from[0] = 0

        var start = 0
        while (start < n) {
            val charLen = if (Character.isHighSurrogate(normalized[start]) && start + 1 < n) 2 else 1
            val base = best[start]
            var hasSingleChar = false
            val limit = minOf(n, start + maxPieceLength)
            for (end in start + 1..limit) {
                val id = pieceIds[normalized.substring(start, end)] ?: continue
                val length = end - start
                val score = if (userDefined[id]) length * maxScore - 0.1f else scores[id]
                val candidate = base + score
                if (from[end] == -1 || candidate > best[end]) {
                    best[end] = candidate
                    from[end] = start
                    pieceAt[end] = id
                }
                if (length == charLen) hasSingleChar = true
            }
            if (!hasSingleChar) {
                val end = start + charLen
                val candidate = base + unkScore
                if (from[end] == -1 || candidate > best[end]) {
                    best[end] = candidate
                    from[end] = start
                    pieceAt[end] = UNKNOWN
                }
            }
            start += charLen
        }

        val reversed = ArrayList<String>()
        var end = n
        var prevUnknown = false
        while (end > 0) {
            val begin = from[end]
            val unknown = pieceAt[end] == UNKNOWN
            val surface = normalized.substring(begin, end)
            if (unknown && prevUnknown) {
                // SentencePiece fuses a run of unknown characters into one piece.
                reversed[reversed.size - 1] = surface + reversed[reversed.size - 1]
            } else {
                reversed.add(surface)
            }
            prevUnknown = unknown
            end = begin
        }
        reversed.reverse()
        return reversed
    }

    /** SentencePiece's normalizer: precompiled character map plus its whitespace rules. */
    private class Normalizer(
        charsMap: ByteArray?,
        private val addDummyPrefix: Boolean,
        private val removeExtraWhitespaces: Boolean,
        private val escapeWhitespaces: Boolean,
    ) {
        private val trie: IntArray
        private val replacements: ByteArray

        init {
            if (charsMap == null || charsMap.size < 4) {
                trie = IntArray(0)
                replacements = ByteArray(0)
            } else {
                val trieSize = readInt32(charsMap, 0)
                require(trieSize >= 0 && 4 + trieSize <= charsMap.size) { "Malformed precompiled_charsmap" }
                trie = IntArray(trieSize / 4) { readInt32(charsMap, 4 + it * 4) }
                replacements = charsMap.copyOfRange(4 + trieSize, charsMap.size)
            }
        }

        fun normalize(text: String): String {
            val input = text.toByteArray(Charsets.UTF_8)
            val out = ByteArrayOutputStream(input.size + 8)
            val span = IntArray(3)
            var pos = 0

            // Leading whitespace is dropped.
            if (removeExtraWhitespaces) {
                while (pos < input.size) {
                    val bytes = normalizePrefix(input, pos, span)
                    if (span[1] - span[0] != 1 || bytes[span[0]] != SPACE) break
                    pos += span[2]
                }
            }
            if (pos >= input.size) return ""

            if (addDummyPrefix) writeSpace(out)

            var prevSpace = removeExtraWhitespaces
            while (pos < input.size) {
                val bytes = normalizePrefix(input, pos, span)
                var from = span[0]
                val to = span[1]
                if (prevSpace) {
                    while (from < to && bytes[from] == SPACE) from++
                }
                if (from < to) {
                    for (i in from until to) {
                        if (bytes[i] == SPACE) writeSpace(out) else out.write(bytes[i].toInt())
                    }
                    prevSpace = bytes[to - 1] == SPACE
                }
                pos += span[2]
                if (!removeExtraWhitespaces) prevSpace = false
            }

            var result = out.toString(Charsets.UTF_8.name())
            if (removeExtraWhitespaces) {
                val space = if (escapeWhitespaces) META else " "
                while (result.endsWith(space)) result = result.dropLast(space.length)
            }
            return result
        }

        private fun writeSpace(out: ByteArrayOutputStream) {
            if (escapeWhitespaces) out.write(META_BYTES, 0, META_BYTES.size) else out.write(SPACE.toInt())
        }

        /**
         * Normalizes the longest prefix of [input] at [pos] the character map has a rule for, or
         * else one UTF-8 character as is. Returns the bytes holding the result; [span] gets its
         * start and end in them, then how many input bytes it consumed.
         */
        private fun normalizePrefix(
            input: ByteArray,
            pos: Int,
            span: IntArray,
        ): ByteArray {
            var longest = 0
            var value = 0
            if (trie.isNotEmpty()) {
                var node = offset(trie[0])
                var i = pos
                while (i < input.size) {
                    val c = input[i].toInt() and 0xFF
                    node = node xor c
                    if (node < 0 || node >= trie.size) break
                    val unit = trie[node]
                    if (label(unit) != c) break
                    node = node xor offset(unit)
                    if (node < 0 || node >= trie.size) break
                    if (hasLeaf(unit)) {
                        longest = i - pos + 1
                        value = trie[node] and 0x7FFFFFFF
                    }
                    i++
                }
            }

            if (longest > 0 && value < replacements.size) {
                var end = value
                while (end < replacements.size && replacements[end] != 0.toByte()) end++
                span[0] = value
                span[1] = end
                span[2] = longest
                return replacements
            }

            val length = utf8Length(input, pos)
            if (length == 0) {
                // Malformed UTF-8: one byte becomes U+FFFD, like SentencePiece.
                span[0] = 0
                span[1] = REPLACEMENT_CHAR.size
                span[2] = 1
                return REPLACEMENT_CHAR
            }
            span[0] = pos
            span[1] = pos + length
            span[2] = length
            return input
        }

        companion object {
            private const val SPACE = ' '.code.toByte()
            private val META_BYTES = META.toByteArray(Charsets.UTF_8)
            private val REPLACEMENT_CHAR = "\uFFFD".toByteArray(Charsets.UTF_8)

            // Darts-clone double-array units, as SentencePiece stores them.
            private fun offset(unit: Int): Int = (unit ushr 10) shl ((unit and (1 shl 9)) ushr 6)

            private fun label(unit: Int): Int = unit and ((1 shl 31) or 0xFF)

            private fun hasLeaf(unit: Int): Boolean = (unit ushr 8) and 1 == 1

            private fun utf8Length(
                input: ByteArray,
                pos: Int,
            ): Int {
                val b = input[pos].toInt() and 0xFF
                val length =
                    when {
                        b < 0x80 -> return 1
                        b in 0xC2..0xDF -> 2
                        b in 0xE0..0xEF -> 3
                        b in 0xF0..0xF4 -> 4
                        else -> return 0
                    }
                if (pos + length > input.size) return 0
                for (i in 1 until length) {
                    if ((input[pos + i].toInt() and 0xC0) != 0x80) return 0
                }
                return length
            }
        }
    }

    companion object {
        const val META = "\u2581"
        const val TYPE_NORMAL = 1
        const val TYPE_UNKNOWN = 2
        const val TYPE_CONTROL = 3
        const val TYPE_USER_DEFINED = 4
        const val TYPE_UNUSED = 5
        const val TYPE_BYTE = 6

        private const val UNKNOWN = -1
        private const val UNK_PENALTY = 10f
        private const val MODEL_TYPE_UNIGRAM = 1

        /** Reads a serialized SentencePiece `ModelProto`, such as an OPUS-MT `source.spm`. */
        fun parse(bytes: ByteArray): SentencePieceModel {
            val pieces = ArrayList<Piece>()
            var charsMap: ByteArray? = null
            var addDummyPrefix = true
            var removeExtraWhitespaces = true
            var escapeWhitespaces = true
            var modelType = MODEL_TYPE_UNIGRAM
            var whitespaceAsSuffix = false

            ProtoReader(bytes, 0, bytes.size).forEachField { field, wire, reader ->
                when {
                    field == 1 && wire == ProtoReader.LEN -> {
                        pieces.add(readPiece(reader.bytesReader()))
                    }

                    field == 2 && wire == ProtoReader.LEN -> {
                        reader.bytesReader().forEachField { f, w, r ->
                            when {
                                f == 3 && w == ProtoReader.VARINT -> modelType = r.varint().toInt()
                                f == 24 && w == ProtoReader.VARINT -> whitespaceAsSuffix = r.varint() != 0L
                                else -> r.skip(w)
                            }
                        }
                    }

                    field == 3 && wire == ProtoReader.LEN -> {
                        reader.bytesReader().forEachField { f, w, r ->
                            when {
                                f == 2 && w == ProtoReader.LEN -> charsMap = r.bytes()
                                f == 3 && w == ProtoReader.VARINT -> addDummyPrefix = r.varint() != 0L
                                f == 4 && w == ProtoReader.VARINT -> removeExtraWhitespaces = r.varint() != 0L
                                f == 5 && w == ProtoReader.VARINT -> escapeWhitespaces = r.varint() != 0L
                                else -> r.skip(w)
                            }
                        }
                    }

                    else -> {
                        reader.skip(wire)
                    }
                }
            }

            require(modelType == MODEL_TYPE_UNIGRAM) { "Only Unigram SentencePiece models are supported" }
            require(!whitespaceAsSuffix) { "treat_whitespace_as_suffix is not supported" }
            require(pieces.isNotEmpty()) { "SentencePiece model has no pieces" }

            return SentencePieceModel(pieces, Normalizer(charsMap, addDummyPrefix, removeExtraWhitespaces, escapeWhitespaces))
        }

        private fun readPiece(reader: ProtoReader): Piece {
            var text = ""
            var score = 0f
            var type = TYPE_NORMAL
            reader.forEachField { f, w, r ->
                when {
                    f == 1 && w == ProtoReader.LEN -> text = String(r.bytes(), Charsets.UTF_8)
                    f == 2 && w == ProtoReader.FIXED32 -> score = Float.fromBits(r.fixed32())
                    f == 3 && w == ProtoReader.VARINT -> type = r.varint().toInt()
                    else -> r.skip(w)
                }
            }
            return Piece(text, score, type)
        }

        private fun readInt32(
            bytes: ByteArray,
            at: Int,
        ): Int =
            (bytes[at].toInt() and 0xFF) or
                ((bytes[at + 1].toInt() and 0xFF) shl 8) or
                ((bytes[at + 2].toInt() and 0xFF) shl 16) or
                ((bytes[at + 3].toInt() and 0xFF) shl 24)
    }

    /** The few protobuf wire-format reads a `ModelProto` needs. */
    private class ProtoReader(
        private val buffer: ByteArray,
        private var pos: Int,
        private val end: Int,
    ) {
        fun forEachField(block: (field: Int, wire: Int, reader: ProtoReader) -> Unit) {
            while (pos < end) {
                val key = varint()
                block((key ushr 3).toInt(), (key and 7).toInt(), this)
            }
        }

        fun varint(): Long {
            var result = 0L
            var shift = 0
            while (true) {
                require(pos < end && shift < 64) { "Malformed protobuf varint" }
                val b = buffer[pos++].toInt()
                result = result or ((b and 0x7F).toLong() shl shift)
                if (b and 0x80 == 0) return result
                shift += 7
            }
        }

        fun fixed32(): Int {
            require(pos + 4 <= end) { "Truncated protobuf field" }
            val v = readInt32(buffer, pos)
            pos += 4
            return v
        }

        private fun length(): Int {
            val length = varint()
            require(length >= 0 && pos + length <= end) { "Truncated protobuf field" }
            return length.toInt()
        }

        fun bytes(): ByteArray {
            val length = length()
            return buffer.copyOfRange(pos, pos + length).also { pos += length }
        }

        fun bytesReader(): ProtoReader {
            val length = length()
            return ProtoReader(buffer, pos, pos + length).also { pos += length }
        }

        fun skip(wire: Int) {
            when (wire) {
                VARINT -> {
                    varint()
                }

                FIXED64 -> {
                    pos += 8
                }

                LEN -> {
                    val length = length()
                    pos += length
                }

                FIXED32 -> {
                    pos += 4
                }

                else -> {
                    throw IllegalArgumentException("Unsupported protobuf wire type $wire")
                }
            }
            require(pos <= end) { "Truncated protobuf field" }
        }

        companion object {
            const val VARINT = 0
            const val FIXED64 = 1
            const val LEN = 2
            const val FIXED32 = 5
        }
    }
}
