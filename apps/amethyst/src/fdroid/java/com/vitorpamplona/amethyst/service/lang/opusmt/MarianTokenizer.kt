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
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/**
 * The tokenizer of one OPUS-MT (Marian) model, as Hugging Face's `MarianTokenizer` runs it: the
 * source text is segmented by the model's own `source.spm` ([SentencePieceModel]) and each piece
 * becomes its id in `vocab.json`, `<unk>` when the vocabulary lacks it, then `</s>` closes the
 * input. Output ids map back to pieces through the same `vocab.json`. Pure Kotlin so it runs (and
 * is tested) off-device.
 */
class MarianTokenizer(
    private val sourcePieces: SentencePieceModel,
    private val vocab: Map<String, Int>,
) {
    private val idToPiece: Array<String?>
    private val specialIds: Set<Int>

    val eos: Int = vocab[EOS] ?: error("vocab.json has no $EOS")
    val pad: Int = vocab[PAD] ?: error("vocab.json has no $PAD")
    val unk: Int = vocab[UNK] ?: error("vocab.json has no $UNK")

    init {
        val size = (vocab.values.maxOrNull() ?: -1) + 1
        val pieces = arrayOfNulls<String>(size)
        vocab.forEach { (piece, id) -> if (id >= 0 && pieces[id] == null) pieces[id] = piece }
        idToPiece = pieces
        specialIds = setOf(eos, pad, unk)
    }

    val vocabSize: Int get() = idToPiece.size

    /** The id of a whole-vocabulary token such as `>>pt<<`, or null when the model lacks it. */
    fun specialPieceId(piece: String): Int? = vocab[piece]

    /**
     * Token ids for [text], ending with `</s>`. [prefixId] is a target-language token (`>>pt<<`)
     * that multi-target models need first; Marian expects it as one id, not as tokenized text.
     */
    fun encode(
        text: String,
        prefixId: Int? = null,
    ): LongArray {
        val pieces = sourcePieces.encode(text)
        val start = if (prefixId != null) 1 else 0
        val ids = LongArray(start + pieces.size + 1)
        if (prefixId != null) ids[0] = prefixId.toLong()
        pieces.forEachIndexed { i, piece -> ids[start + i] = (vocab[piece] ?: unk).toLong() }
        ids[ids.size - 1] = eos.toLong()
        return ids
    }

    /** Text for generated [ids], dropping special tokens and undoing the "▁" space marker. */
    fun decode(ids: List<Int>): String {
        val sb = StringBuilder()
        for (id in ids) {
            if (id in specialIds || id < 0 || id >= idToPiece.size) continue
            sb.append(idToPiece[id] ?: continue)
        }
        return sb.toString().replace(SentencePieceModel.META, " ").trim()
    }

    companion object {
        private const val EOS = "</s>"
        private const val PAD = "<pad>"
        private const val UNK = "<unk>"
        private val json = Json { ignoreUnknownKeys = true }

        fun load(
            sourceSpm: File,
            vocabJson: File,
        ): MarianTokenizer = parse(sourceSpm.readBytes(), vocabJson.readText())

        fun parse(
            sourceSpm: ByteArray,
            vocabJson: String,
        ): MarianTokenizer = MarianTokenizer(SentencePieceModel.parse(sourceSpm), parseVocab(vocabJson))

        fun parseVocab(vocabJson: String): Map<String, Int> {
            val root = json.parseToJsonElement(vocabJson).jsonObject
            val vocab = HashMap<String, Int>(root.size * 2)
            root.forEach { (piece, id) -> vocab[piece] = id.jsonPrimitive.int }
            return vocab
        }
    }
}
