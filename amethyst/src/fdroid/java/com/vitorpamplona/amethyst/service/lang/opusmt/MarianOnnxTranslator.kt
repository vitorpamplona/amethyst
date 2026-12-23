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

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.Closeable
import java.io.File
import java.nio.LongBuffer

/**
 * Runs one OPUS-MT (Marian) language pair on the device with ONNX Runtime: the encoder once, then
 * greedy decoding with the decoder until `</s>`. Nothing leaves the phone. The model folder holds
 * `source.spm`, `vocab.json`, `encoder_model_quantized.onnx` and `decoder_model_quantized.onnx` exactly as
 * published in the Hugging Face ONNX exports of Helsinki-NLP's OPUS-MT models.
 */
class MarianOnnxTranslator private constructor(
    private val env: OrtEnvironment,
    private val options: OrtSession.SessionOptions,
    private val tokenizer: MarianTokenizer,
    private val encoder: OrtSession,
    private val decoder: OrtSession,
    targetToken: String?,
) : Closeable {
    private val decoderStartId: Int = tokenizer.pad
    private val prefixId: Int? = targetToken?.let { tokenizer.specialPieceId(it) }

    // Inputs past the window are cut into pieces that fit and translated one by one, never truncated.
    private val splitter = LongTextSplitter(MAX_INPUT_TOKENS - SAFETY_MARGIN) { tokenizer.encode(it, prefixId).size }

    /**
     * Translates one sentence or short paragraph. Text longer than the model's window is split at
     * clause, word or, as a last resort, character boundaries and every piece is translated.
     * [beforeEachPiece] runs before each model call, for example to stop when the caller is gone.
     */
    @Synchronized
    fun translate(
        text: String,
        beforeEachPiece: () -> Unit = {},
    ): String {
        if (text.isBlank()) return text
        return splitter.translate(text) { piece ->
            beforeEachPiece()
            translateWindow(piece)
        }
    }

    private fun translateWindow(text: String): String {
        val ids = tokenizer.encode(text, prefixId)
        val srcLen = ids.size
        val mask = LongArray(srcLen) { 1L }
        val shape = longArrayOf(1, srcLen.toLong())

        OnnxTensor.createTensor(env, LongBuffer.wrap(ids), shape).use { inputIds ->
            OnnxTensor.createTensor(env, LongBuffer.wrap(mask), shape).use { attention ->
                encoder.run(mapOf("input_ids" to inputIds, "attention_mask" to attention)).use { encOut ->
                    val hidden = encOut[0] as OnnxTensor
                    return tokenizer.decode(greedyDecode(hidden, attention, srcLen))
                }
            }
        }
    }

    private fun greedyDecode(
        hidden: OnnxTensor,
        attention: OnnxTensor,
        srcLen: Int,
    ): List<Int> {
        val maxNew = minOf(MAX_OUTPUT_TOKENS, srcLen * 2 + 10)
        val generated = ArrayList<Int>()
        generated.add(decoderStartId)

        repeat(maxNew) {
            val dec = LongArray(generated.size) { generated[it].toLong() }
            val next =
                OnnxTensor.createTensor(env, LongBuffer.wrap(dec), longArrayOf(1, dec.size.toLong())).use { decIds ->
                    decoder
                        .run(
                            mapOf(
                                "input_ids" to decIds,
                                "encoder_attention_mask" to attention,
                                "encoder_hidden_states" to hidden,
                            ),
                        ).use { out ->
                            argmaxLast(out[0] as OnnxTensor, dec.size)
                        }
                }
            if (next == tokenizer.eos) return generated.drop(1)
            generated.add(next)
        }
        return generated.drop(1)
    }

    private fun argmaxLast(
        logits: OnnxTensor,
        steps: Int,
    ): Int {
        val buffer = logits.floatBuffer
        val vocab = buffer.capacity() / steps
        val offset = (steps - 1) * vocab
        var best = -1
        var bestScore = Float.NEGATIVE_INFINITY
        for (i in 0 until vocab) {
            // The pad token is never a valid output (bad_words_ids in the model config).
            if (i == tokenizer.pad) continue
            val s = buffer.get(offset + i)
            if (s > bestScore) {
                bestScore = s
                best = i
            }
        }
        return best
    }

    override fun close() {
        decoder.close()
        encoder.close()
        options.close()
    }

    companion object {
        /**
         * Loads the model in [modelDir]. If any part fails (a truncated decoder, a bad tokenizer
         * file), whatever native sessions were already created are closed before the error goes
         * on: each holds tens of MB outside the Java heap.
         */
        fun open(
            modelDir: File,
            targetToken: String? = null,
            threads: Int = 2,
        ): MarianOnnxTranslator =
            OpenedResources.build { opened ->
                val env = OrtEnvironment.getEnvironment()
                val tokenizer = MarianTokenizer.load(File(modelDir, OpusMtCatalog.SOURCE_SPM), File(modelDir, OpusMtCatalog.VOCAB))
                val options =
                    opened.add(
                        OrtSession.SessionOptions().apply {
                            setIntraOpNumThreads(threads)
                            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                        },
                    )
                val encoder = opened.add(env.createSession(File(modelDir, OpusMtCatalog.ENCODER).path, options))
                val decoder = opened.add(env.createSession(File(modelDir, OpusMtCatalog.DECODER).path, options))
                MarianOnnxTranslator(env, options, tokenizer, encoder, decoder, targetToken)
            }

        const val MAX_INPUT_TOKENS = 256

        // Room for the target token and </s>, and for pieces a little longer than measured.
        const val SAFETY_MARGIN = 16
        const val MAX_OUTPUT_TOKENS = 320
    }
}
