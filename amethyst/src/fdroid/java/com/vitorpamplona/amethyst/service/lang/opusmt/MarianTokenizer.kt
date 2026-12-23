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

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/**
 * A minimal SentencePiece-Unigram tokenizer for the Marian / OPUS-MT models, reading the
 * Hugging Face `tokenizer.json` that ships next to each ONNX export. It reproduces the pipeline
 * those files declare: whitespace split, Metaspace ("▁" prefix), Viterbi over the unigram
 * vocabulary, and a trailing `</s>`. Pure Kotlin so it runs (and is tested) off-device.
 */
class MarianTokenizer(
    private val pieces: Array<String>,
    private val scores: FloatArray,
    private val unkId: Int,
    private val eosId: Int,
    private val padId: Int,
    private val specialIds: Set<Int>,
) {
    private val pieceToId = HashMap<String, Int>(pieces.size * 2)
    private val maxPieceLength: Int
    private val unkScore: Float

    init {
        var maxLen = 1
        var minScore = 0f
        pieces.forEachIndexed { id, piece ->
            if (id in specialIds) return@forEachIndexed
            pieceToId.putIfAbsent(piece, id)
            if (piece.length > maxLen) maxLen = piece.length
            if (scores[id] < minScore) minScore = scores[id]
        }
        maxPieceLength = maxLen
        unkScore = minScore - UNK_PENALTY
    }

    val eos: Int get() = eosId
    val pad: Int get() = padId
    val vocabSize: Int get() = pieces.size

    /** The id of a whole-vocabulary token such as `>>pt<<`, or null when the model lacks it. */
    fun specialPieceId(piece: String): Int? = pieceToId[piece]

    /**
     * Token ids for [text], ending with `</s>`. [prefixId] is a target-language token (`>>pt<<`)
     * that multi-target models need first; Marian expects it as one id, not as tokenized text.
     */
    fun encode(
        text: String,
        prefixId: Int? = null,
    ): LongArray {
        val ids = ArrayList<Int>()
        if (prefixId != null) ids.add(prefixId)
        for (word in text.split(WHITESPACE)) {
            if (word.isEmpty()) continue
            viterbi(META + word, ids)
        }
        ids.add(eosId)
        return LongArray(ids.size) { ids[it].toLong() }
    }

    private fun viterbi(
        word: String,
        out: MutableList<Int>,
    ) {
        val n = word.length
        val best = FloatArray(n + 1) { Float.NEGATIVE_INFINITY }
        val backLen = IntArray(n + 1)
        val backId = IntArray(n + 1)
        best[0] = 0f

        for (start in 0 until n) {
            if (best[start] == Float.NEGATIVE_INFINITY) continue
            val limit = minOf(n, start + maxPieceLength)
            var matched = false
            for (end in start + 1..limit) {
                val id = pieceToId[word.substring(start, end)] ?: continue
                matched = matched || end == start + 1
                val score = best[start] + scores[id]
                if (score > best[end]) {
                    best[end] = score
                    backLen[end] = end - start
                    backId[end] = id
                }
            }
            if (!matched) {
                // No single-character piece: one <unk> covering this character (or surrogate pair).
                val step = if (Character.isHighSurrogate(word[start]) && start + 1 < n) 2 else 1
                val score = best[start] + unkScore
                if (score > best[start + step]) {
                    best[start + step] = score
                    backLen[start + step] = step
                    backId[start + step] = unkId
                }
            }
        }

        val reversed = ArrayList<Int>()
        var pos = n
        while (pos > 0) {
            val len = backLen[pos]
            if (len == 0) {
                // Unreachable position (should not happen); fall back to <unk> for the rest.
                reversed.add(unkId)
                break
            }
            val id = backId[pos]
            // Fuse consecutive <unk>s, like SentencePiece does.
            if (!(id == unkId && reversed.lastOrNull() == unkId)) reversed.add(id)
            pos -= len
        }
        for (i in reversed.indices.reversed()) out.add(reversed[i])
    }

    /** Text for generated [ids], dropping special tokens and undoing the Metaspace marker. */
    fun decode(ids: List<Int>): String {
        val sb = StringBuilder()
        for (id in ids) {
            if (id in specialIds || id < 0 || id >= pieces.size) continue
            sb.append(pieces[id])
        }
        return sb.toString().replace(META, " ").trim()
    }

    companion object {
        private const val META = "\u2581"
        private const val UNK_PENALTY = 10f
        private val WHITESPACE = Regex("\\s+")
        private val json = Json { ignoreUnknownKeys = true }

        fun load(tokenizerJson: File): MarianTokenizer = parse(tokenizerJson.readText())

        fun parse(text: String): MarianTokenizer {
            val root = json.parseToJsonElement(text).jsonObject
            val model = root["model"]!!.jsonObject
            require(model["type"]?.jsonPrimitive?.content == "Unigram") { "Only Unigram tokenizers are supported" }

            val vocab = model["vocab"]!!.jsonArray
            val pieces = Array(vocab.size) { "" }
            val scores = FloatArray(vocab.size)
            vocab.forEachIndexed { i, entry ->
                val pair = entry as JsonArray
                pieces[i] = pair[0].jsonPrimitive.content
                scores[i] = pair[1].jsonPrimitive.double.toFloat()
            }

            val specials = HashSet<Int>()
            var eos = 0
            var pad = vocab.size - 1
            var unk: Int? = null
            (root["added_tokens"] as? JsonArray)?.forEach { el ->
                val t = el as JsonObject
                val id = t["id"]!!.jsonPrimitive.int
                val content = t["content"]!!.jsonPrimitive.content
                if (t["special"]?.jsonPrimitive?.booleanOrNull != false) specials.add(id)
                when (content) {
                    "</s>" -> eos = id
                    "<pad>" -> pad = id
                    "<unk>" -> unk = id
                }
            }
            // The OPUS-MT exports declare "unk_id": 2, which is "," (or ".") in their vocabularies,
            // so the id of the <unk> added token wins over it.
            val unkId = unk ?: model["unk_id"]?.jsonPrimitive?.int ?: 1
            return MarianTokenizer(pieces, scores, unkId, eos, pad, specials)
        }
    }
}
