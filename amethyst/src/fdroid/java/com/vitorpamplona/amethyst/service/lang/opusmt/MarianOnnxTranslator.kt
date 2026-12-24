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
import ai.onnxruntime.TensorInfo
import java.io.Closeable
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer

/**
 * Runs one OPUS-MT (Marian) language pair on the device with ONNX Runtime: the encoder once, then
 * greedy decoding until `</s>`. Nothing leaves the phone. The model folder holds `source.spm`,
 * `vocab.json`, `encoder_model_quantized.onnx` and `decoder_model_merged_quantized.onnx` exactly
 * as published in the Hugging Face ONNX exports of Helsinki-NLP's OPUS-MT models.
 *
 * The merged decoder keeps a key/value cache: every step after the first feeds only the newest
 * token plus the cache the step before returned, instead of the whole output so far, so a
 * sentence costs one decoder position per token rather than a sum that grows with its square.
 *
 * Sessions are safe to run from several threads at once; the translator holds no state between
 * calls, so callers may translate in parallel. Closing it while a call runs is not safe.
 */
class MarianOnnxTranslator private constructor(
    private val env: OrtEnvironment,
    private val options: OrtSession.SessionOptions,
    private val tokenizer: MarianTokenizer,
    private val encoder: OrtSession,
    private val decoder: OrtSession,
    private val cache: List<CacheSlot>,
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

        // Step 0 runs without a cache (empty past tensors and use_cache_branch = false) and returns
        // the cross-attention keys/values, which stay the same for the whole sentence; every later
        // step takes them from step 0 and the self-attention ones from the step just before.
        val empty = cache.associateWith { OnnxTensor.createTensor(env, FloatBuffer.allocate(0), it.emptyShape) }
        var first: OrtSession.Result? = null
        var previous: OrtSession.Result? = null
        try {
            var token = decoderStartId
            for (step in 0 until maxNew) {
                val inputs = HashMap<String, OnnxTensor>(cache.size + 4)
                inputs["encoder_attention_mask"] = attention
                inputs["encoder_hidden_states"] = hidden
                for (slot in cache) {
                    inputs[slot.input] =
                        when {
                            step == 0 -> empty.getValue(slot)
                            slot.crossAttention -> first!!.tensor(slot.output)
                            else -> previous!!.tensor(slot.output)
                        }
                }
                val result =
                    OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(token.toLong())), SINGLE_TOKEN).use { ids ->
                        OnnxTensor.createTensor(env, booleanArrayOf(step > 0)).use { useCache ->
                            inputs["input_ids"] = ids
                            inputs[USE_CACHE_BRANCH] = useCache
                            decoder.run(inputs)
                        }
                    }
                // The step before is no longer needed once this one has its own cache (step 0
                // stays open: its cross-attention tensors feed every step).
                if (previous !== first) previous?.close()
                if (step == 0) first = result
                previous = result

                val next = argmaxLast(result[0] as OnnxTensor)
                if (next == tokenizer.eos) break
                generated.add(next)
                token = next
            }
        } finally {
            if (previous !== first) previous?.close()
            first?.close()
            empty.values.forEach { it.close() }
        }
        return generated
    }

    private fun OrtSession.Result.tensor(name: String): OnnxTensor = get(name).orElseThrow { IllegalStateException("Decoder returned no $name") } as OnnxTensor

    /** The best next token: the highest logit at the last position, never the pad token. */
    private fun argmaxLast(logits: OnnxTensor): Int {
        val buffer = logits.floatBuffer
        val vocab =
            logits.info.shape
                .last()
                .toInt()
        val offset = buffer.capacity() - vocab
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

    /**
     * One key or value tensor of the decoder's cache: the `past_key_values.*` input it feeds and
     * the `present.*` output that refills it, with the shape of the empty tensor step 0 sends.
     */
    class CacheSlot(
        val input: String,
        val output: String,
        val crossAttention: Boolean,
        val emptyShape: LongArray,
    )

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
            threads: Int = INTRA_OP_THREADS,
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
                MarianOnnxTranslator(env, options, tokenizer, encoder, decoder, cacheSlots(decoder), targetToken)
            }

        /**
         * Reads the cache layout from the decoder's inputs (`past_key_values.<layer>.<decoder|
         * encoder>.<key|value>`, shaped batch x heads x length x head size), so models with other
         * layer or head counts need no code. A decoder without a cache can't be used.
         */
        fun cacheSlots(decoder: OrtSession): List<CacheSlot> {
            require(USE_CACHE_BRANCH in decoder.inputNames) { "Decoder has no $USE_CACHE_BRANCH input; the merged export is needed" }
            val slots =
                decoder.inputInfo.values
                    .filter { it.name.startsWith(PAST_PREFIX) }
                    .map { node ->
                        val shape = (node.info as TensorInfo).shape
                        require(shape.size == 4 && shape[1] > 0 && shape[3] > 0) { "Unexpected cache shape for ${node.name}" }
                        CacheSlot(
                            input = node.name,
                            output = PRESENT_PREFIX + node.name.removePrefix(PAST_PREFIX),
                            crossAttention = ".encoder." in node.name,
                            emptyShape = longArrayOf(1, shape[1], 0, shape[3]),
                        )
                    }
            require(slots.isNotEmpty()) { "Decoder has no cache inputs" }
            val outputs = decoder.outputNames
            slots.forEach { require(it.output in outputs) { "Decoder has no ${it.output} output" } }
            return slots
        }

        private const val USE_CACHE_BRANCH = "use_cache_branch"
        private const val PAST_PREFIX = "past_key_values."
        private const val PRESENT_PREFIX = "present."
        private val SINGLE_TOKEN = longArrayOf(1, 1)

        const val INTRA_OP_THREADS = 2

        const val MAX_INPUT_TOKENS = 256

        // Room for the target token and </s>, and for pieces a little longer than measured.
        const val SAFETY_MARGIN = 16
        const val MAX_OUTPUT_TOKENS = 320
    }
}
