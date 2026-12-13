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
package com.vitorpamplona.amethyst.desktop.service.images

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import com.vitorpamplona.amethyst.commons.service.image.AnimationDecoder
import com.vitorpamplona.amethyst.commons.service.image.AnimationFrames
import com.vitorpamplona.amethyst.commons.service.image.PixelDecoder
import com.vitorpamplona.amethyst.commons.service.image.RgbaPixels
import com.vitorpamplona.amethyst.desktop.platform.PlatformInfo
import com.vitorpamplona.quartz.utils.Log

/**
 * JPEG XL through the system's libjxl (`libjxl.so` on Linux, `jxl.dll` on Windows, Homebrew's
 * `libjxl.dylib` on a Mac), which most Linux desktops install with their image viewers. The app
 * doesn't ship one: without it [load] throws and desktop JPEG XL needs another decoder.
 *
 * libjxl applies the file's orientation and, for the lossy (XYB) files most JPEG XL is, converts to
 * sRGB. A lossless file in another colour space comes out in its own space, drawn as if sRGB.
 * [decode] gives the first frame; [open] plays an animation ([LibJxlAnimation]). Both run on as
 * many threads as libjxl suggests for the picture's size ([threads], from `libjxl_threads`, which
 * ships with libjxl; single-threaded without it).
 */
internal class LibJxlDecoder private constructor(
    private val jxl: LibJxl,
    private val threads: Threads?,
) : PixelDecoder,
    AnimationDecoder {
    override fun decode(bytes: ByteArray): RgbaPixels? {
        if (bytes.isEmpty()) return null
        val decoder = jxl.JxlDecoderCreate(null) ?: return null
        // One runner per decode: libjxl allows a runner one decode at a time.
        val pool = threads
        val runner = pool?.lib?.JxlResizableParallelRunnerCreate(null)
        val input = Memory(bytes.size.toLong()).apply { write(0, bytes, 0, bytes.size) }
        val basicInfo = Memory(BASIC_INFO_BYTES).apply { clear() }
        val format = pixelFormat()
        val srgb = Memory(COLOR_ENCODING_BYTES).apply { clear() }
        var output: Memory? = null
        try {
            if (jxl.JxlDecoderSubscribeEvents(decoder, JXL_DEC_BASIC_INFO or JXL_DEC_COLOR_ENCODING or JXL_DEC_FULL_IMAGE) != JXL_DEC_SUCCESS) return null
            if (pool != null && runner != null && jxl.JxlDecoderSetParallelRunner(decoder, pool.runnerFunction, runner) != JXL_DEC_SUCCESS) return null
            if (jxl.JxlDecoderSetUnpremultiplyAlpha(decoder, 1) != JXL_DEC_SUCCESS) return null
            if (jxl.JxlDecoderSetInput(decoder, input, bytes.size.toLong()) != JXL_DEC_SUCCESS) return null
            jxl.JxlDecoderCloseInput(decoder)

            var width = 0
            var height = 0
            while (true) {
                when (jxl.JxlDecoderProcessInput(decoder)) {
                    JXL_DEC_BASIC_INFO -> {
                        if (jxl.JxlDecoderGetBasicInfo(decoder, basicInfo) != JXL_DEC_SUCCESS) return null
                        // Sizes as stored; an orientation that turns the picture a quarter swaps them.
                        val storedWidth = basicInfo.getInt(BASIC_INFO_XSIZE)
                        val storedHeight = basicInfo.getInt(BASIC_INFO_YSIZE)
                        val quarterTurn = basicInfo.getInt(BASIC_INFO_ORIENTATION) >= JXL_ORIENT_TRANSPOSE
                        width = if (quarterTurn) storedHeight else storedWidth
                        height = if (quarterTurn) storedWidth else storedHeight
                        if (width <= 0 || height <= 0 || width.toLong() * height > MAX_PIXELS) return null
                        if (pool != null && runner != null) {
                            val threadCount = pool.lib.JxlResizableParallelRunnerSuggestThreads(storedWidth.toLong(), storedHeight.toLong())
                            pool.lib.JxlResizableParallelRunnerSetThreads(runner, threadCount.toLong())
                        }
                    }

                    JXL_DEC_COLOR_ENCODING -> {
                        preferSrgb(decoder, srgb)
                    }

                    JXL_DEC_NEED_IMAGE_OUT_BUFFER -> {
                        val size = width.toLong() * height * 4
                        val buffer = Memory(size).also { output = it }
                        if (jxl.JxlDecoderSetImageOutBuffer(decoder, format, buffer, size) != JXL_DEC_SUCCESS) return null
                    }

                    // The first frame is in: an animation's later frames are not needed.
                    JXL_DEC_FULL_IMAGE -> {
                        val pixels = output ?: return null
                        return RgbaPixels(width, height, pixels.getByteArray(0, (width.toLong() * height * 4).toInt()), premultiplied = false)
                    }

                    else -> {
                        // An error, input that ended early, or success without a full image.
                        return null
                    }
                }
            }
        } finally {
            jxl.JxlDecoderDestroy(decoder)
            if (pool != null && runner != null) pool.lib.JxlResizableParallelRunnerDestroy(runner)
            output?.close()
            input.close()
            basicInfo.close()
            format.close()
            srgb.close()
        }
    }

    override fun open(bytes: ByteArray): AnimationFrames? {
        if (bytes.isEmpty()) return null
        val timeline = readTimeline(bytes) ?: return null
        return LibJxlAnimation(bytes, timeline)
    }

    /** An animation's size and how long each frame shows. */
    private class Timeline(
        val width: Int,
        val height: Int,
        val durationsMs: IntArray,
    )

    /**
     * Reads every frame's header, skipping the pixels (libjxl jumps over a frame it has no event to
     * give for): the frame count and durations the player needs before it shows the first.
     */
    private fun readTimeline(bytes: ByteArray): Timeline? {
        val decoder = jxl.JxlDecoderCreate(null) ?: return null
        val input = Memory(bytes.size.toLong()).apply { write(0, bytes, 0, bytes.size) }
        val basicInfo = Memory(BASIC_INFO_BYTES).apply { clear() }
        val frameHeader = Memory(FRAME_HEADER_BYTES).apply { clear() }
        try {
            if (jxl.JxlDecoderSubscribeEvents(decoder, JXL_DEC_BASIC_INFO or JXL_DEC_FRAME) != JXL_DEC_SUCCESS) return null
            if (jxl.JxlDecoderSetInput(decoder, input, bytes.size.toLong()) != JXL_DEC_SUCCESS) return null
            jxl.JxlDecoderCloseInput(decoder)

            var width = 0
            var height = 0
            var msPerTick = 0.0
            val durations = ArrayList<Int>()
            while (true) {
                when (jxl.JxlDecoderProcessInput(decoder)) {
                    JXL_DEC_BASIC_INFO -> {
                        if (jxl.JxlDecoderGetBasicInfo(decoder, basicInfo) != JXL_DEC_SUCCESS) return null
                        if (basicInfo.getInt(BASIC_INFO_HAVE_ANIMATION) == 0) return null
                        val storedWidth = basicInfo.getInt(BASIC_INFO_XSIZE)
                        val storedHeight = basicInfo.getInt(BASIC_INFO_YSIZE)
                        val quarterTurn = basicInfo.getInt(BASIC_INFO_ORIENTATION) >= JXL_ORIENT_TRANSPOSE
                        width = if (quarterTurn) storedHeight else storedWidth
                        height = if (quarterTurn) storedWidth else storedHeight
                        if (width <= 0 || height <= 0 || width.toLong() * height > MAX_PIXELS) return null
                        val ticksPerSecond = basicInfo.getInt(BASIC_INFO_TPS_NUMERATOR).toUInt().toDouble()
                        val ticksDenominator = basicInfo.getInt(BASIC_INFO_TPS_DENOMINATOR).toUInt().toDouble()
                        if (ticksPerSecond <= 0.0) return null
                        msPerTick = 1000.0 * ticksDenominator / ticksPerSecond
                    }

                    JXL_DEC_FRAME -> {
                        if (jxl.JxlDecoderGetFrameHeader(decoder, frameHeader) != JXL_DEC_SUCCESS) return null
                        if (durations.size >= MAX_FRAMES) return null
                        val ticks = frameHeader.getInt(FRAME_HEADER_DURATION).toUInt().toDouble()
                        durations.add((ticks * msPerTick).coerceAtMost(Int.MAX_VALUE.toDouble()).toInt())
                    }

                    JXL_DEC_SUCCESS -> {
                        return if (durations.isEmpty()) null else Timeline(width, height, durations.toIntArray())
                    }

                    else -> {
                        return null
                    }
                }
            }
        } finally {
            jxl.JxlDecoderDestroy(decoder)
            input.close()
            basicInfo.close()
            frameHeader.close()
        }
    }

    /**
     * Plays an animation with one decoder kept open: frames come out composited, in order, and after
     * the last it rewinds to the start (skipping to a frame when asked out of order). Holds the file,
     * one frame's buffer and the decoder's state until [close].
     */
    private inner class LibJxlAnimation(
        private val bytes: ByteArray,
        private val timeline: Timeline,
    ) : AnimationFrames {
        override val width = timeline.width
        override val height = timeline.height
        override val frameCount = timeline.durationsMs.size

        private val frameBytes = width.toLong() * height * 4
        private val decoder = jxl.JxlDecoderCreate(null) ?: throw IllegalStateException("libjxl couldn't make a decoder")
        private val pool = threads
        private val runner = pool?.lib?.JxlResizableParallelRunnerCreate(null)
        private val input = Memory(bytes.size.toLong()).apply { write(0, bytes, 0, bytes.size) }
        private val basicInfo = Memory(BASIC_INFO_BYTES).apply { clear() }
        private val format = pixelFormat()
        private val srgb = Memory(COLOR_ENCODING_BYTES).apply { clear() }
        private val output = Memory(frameBytes)

        // The frame the decoder gives next; anything else needs a rewind.
        private var next = 0

        init {
            try {
                check(jxl.JxlDecoderSubscribeEvents(decoder, JXL_DEC_BASIC_INFO or JXL_DEC_COLOR_ENCODING or JXL_DEC_FULL_IMAGE) == JXL_DEC_SUCCESS)
                if (pool != null && runner != null) check(jxl.JxlDecoderSetParallelRunner(decoder, pool.runnerFunction, runner) == JXL_DEC_SUCCESS)
                check(jxl.JxlDecoderSetUnpremultiplyAlpha(decoder, 1) == JXL_DEC_SUCCESS)
                feed()
            } catch (e: Exception) {
                close()
                throw e
            }
        }

        private fun feed() {
            check(jxl.JxlDecoderSetInput(decoder, input, bytes.size.toLong()) == JXL_DEC_SUCCESS)
            jxl.JxlDecoderCloseInput(decoder)
        }

        override fun durationMs(frame: Int): Int = timeline.durationsMs[frame]

        override fun frame(index: Int): RgbaPixels? {
            if (index !in 0 until frameCount) return null
            if (index != next) {
                // Back to the start (the loop), and past the frames before [index].
                jxl.JxlDecoderRewind(decoder)
                feed()
                if (index > 0) jxl.JxlDecoderSkipFrames(decoder, index.toLong())
                next = index
            }
            while (true) {
                when (jxl.JxlDecoderProcessInput(decoder)) {
                    JXL_DEC_BASIC_INFO -> {
                        if (jxl.JxlDecoderGetBasicInfo(decoder, basicInfo) != JXL_DEC_SUCCESS) return null
                        if (pool != null && runner != null) {
                            val threadCount =
                                pool.lib.JxlResizableParallelRunnerSuggestThreads(
                                    basicInfo.getInt(BASIC_INFO_XSIZE).toLong(),
                                    basicInfo.getInt(BASIC_INFO_YSIZE).toLong(),
                                )
                            pool.lib.JxlResizableParallelRunnerSetThreads(runner, threadCount.toLong())
                        }
                    }

                    JXL_DEC_COLOR_ENCODING -> {
                        preferSrgb(decoder, srgb)
                    }

                    JXL_DEC_NEED_IMAGE_OUT_BUFFER -> {
                        if (jxl.JxlDecoderSetImageOutBuffer(decoder, format, output, frameBytes) != JXL_DEC_SUCCESS) return null
                    }

                    JXL_DEC_FULL_IMAGE -> {
                        // After the last one, [frameCount]: the decoder is at the end, and frame 0 rewinds.
                        next = index + 1
                        return RgbaPixels(width, height, output.getByteArray(0, frameBytes.toInt()), premultiplied = false)
                    }

                    else -> {
                        // An error, or the file ended before the frame: next time starts over.
                        next = -1
                        return null
                    }
                }
            }
        }

        override fun close() {
            jxl.JxlDecoderDestroy(decoder)
            if (pool != null && runner != null) pool.lib.JxlResizableParallelRunnerDestroy(runner)
            input.close()
            basicInfo.close()
            format.close()
            srgb.close()
            output.close()
        }
    }

    /**
     * Asks for sRGB, as the picture is drawn. libjxl takes it only once the file's colour encoding
     * is read (this event), and only for XYB (lossy) files: a lossless one keeps its own space.
     */
    private fun preferSrgb(
        decoder: Pointer,
        srgb: Memory,
    ) {
        jxl.JxlColorEncodingSetToSRGB(srgb, 0)
        if (jxl.JxlDecoderSetPreferredColorProfile(decoder, srgb) != JXL_DEC_SUCCESS) {
            Log.d(TAG) { "libjxl keeps this file's own colour space" }
        }
    }

    /** JxlPixelFormat: 4 channels of JXL_TYPE_UINT8, native endianness, rows unaligned. */
    private fun pixelFormat() =
        Memory(PIXEL_FORMAT_BYTES).apply {
            clear()
            setInt(0, 4)
            setInt(4, JXL_TYPE_UINT8)
            setInt(8, JXL_NATIVE_ENDIAN)
            setLong(16, 0) // align, a size_t after 4 bytes of padding
        }

    // The C symbols' own names.
    @Suppress("FunctionName")
    private interface LibJxl : Library {
        fun JxlDecoderCreate(memoryManager: Pointer?): Pointer?

        fun JxlDecoderDestroy(decoder: Pointer)

        fun JxlDecoderSubscribeEvents(
            decoder: Pointer,
            events: Int,
        ): Int

        fun JxlDecoderSetUnpremultiplyAlpha(
            decoder: Pointer,
            unpremultiply: Int,
        ): Int

        fun JxlDecoderSetInput(
            decoder: Pointer,
            data: Pointer,
            size: Long,
        ): Int

        fun JxlDecoderCloseInput(decoder: Pointer)

        fun JxlDecoderProcessInput(decoder: Pointer): Int

        fun JxlDecoderGetBasicInfo(
            decoder: Pointer,
            info: Pointer,
        ): Int

        fun JxlColorEncodingSetToSRGB(
            encoding: Pointer,
            isGray: Int,
        )

        fun JxlDecoderSetPreferredColorProfile(
            decoder: Pointer,
            encoding: Pointer,
        ): Int

        fun JxlDecoderSetParallelRunner(
            decoder: Pointer,
            runner: Pointer,
            runnerOpaque: Pointer,
        ): Int

        fun JxlDecoderSetImageOutBuffer(
            decoder: Pointer,
            format: Pointer,
            buffer: Pointer,
            size: Long,
        ): Int

        fun JxlDecoderGetFrameHeader(
            decoder: Pointer,
            header: Pointer,
        ): Int

        fun JxlDecoderRewind(decoder: Pointer)

        fun JxlDecoderSkipFrames(
            decoder: Pointer,
            amount: Long,
        )
    }

    // The C symbols' own names.
    @Suppress("FunctionName")
    private interface LibJxlThreads : Library {
        fun JxlResizableParallelRunnerCreate(memoryManager: Pointer?): Pointer?

        fun JxlResizableParallelRunnerSuggestThreads(
            xsize: Long,
            ysize: Long,
        ): Int

        fun JxlResizableParallelRunnerSetThreads(
            runner: Pointer,
            threads: Long,
        )

        fun JxlResizableParallelRunnerDestroy(runner: Pointer)
    }

    /** `libjxl_threads`: its calls, and the address of the runner function the decoder calls back. */
    private class Threads(
        val lib: LibJxlThreads,
        val runnerFunction: Pointer,
    )

    companion object {
        private const val TAG = "LibJxlDecoder"

        // decode.h's JxlDecoderStatus.
        private const val JXL_DEC_SUCCESS = 0
        private const val JXL_DEC_NEED_IMAGE_OUT_BUFFER = 5
        private const val JXL_DEC_BASIC_INFO = 0x40
        private const val JXL_DEC_COLOR_ENCODING = 0x100
        private const val JXL_DEC_FRAME = 0x400
        private const val JXL_DEC_FULL_IMAGE = 0x1000

        // types.h and codestream_header.h.
        private const val JXL_TYPE_UINT8 = 2
        private const val JXL_NATIVE_ENDIAN = 0
        private const val JXL_ORIENT_TRANSPOSE = 5

        // JxlBasicInfo is 204 bytes of 4-byte fields (codestream_header.h); the offsets of the ones read here.
        private const val BASIC_INFO_BYTES = 256L
        private const val BASIC_INFO_XSIZE = 4L
        private const val BASIC_INFO_YSIZE = 8L
        private const val BASIC_INFO_HAVE_ANIMATION = 44L
        private const val BASIC_INFO_ORIENTATION = 48L
        private const val BASIC_INFO_TPS_NUMERATOR = 80L
        private const val BASIC_INFO_TPS_DENOMINATOR = 84L

        // JxlFrameHeader starts with its duration in ticks; the layer info after it ends well before 256 bytes.
        private const val FRAME_HEADER_BYTES = 256L
        private const val FRAME_HEADER_DURATION = 0L

        // Past this many frames a file is more likely hostile than an animation.
        private const val MAX_FRAMES = 100_000

        // JxlColorEncoding is 104 bytes on 64-bit; room to spare.
        private const val COLOR_ENCODING_BYTES = 256L
        private const val PIXEL_FORMAT_BYTES = 24L

        // 2^26 pixels (67 MP), a 256 MB RGBA buffer: past that a file is more likely hostile than a photo.
        private const val MAX_PIXELS = 1L shl 26

        /** Throws when no libjxl is installed. */
        fun load(): LibJxlDecoder {
            // Homebrew's prefixes, which JNA doesn't search on its own.
            if (PlatformInfo.isMacOS) listOf("/opt/homebrew/lib", "/usr/local/lib").forEach { NativeLibrary.addSearchPath("jxl", it) }
            if (PlatformInfo.isMacOS) listOf("/opt/homebrew/lib", "/usr/local/lib").forEach { NativeLibrary.addSearchPath("jxl_threads", it) }
            return LibJxlDecoder(Native.load("jxl", LibJxl::class.java), loadThreads())
        }

        private fun loadThreads(): Threads? =
            try {
                Threads(
                    lib = Native.load("jxl_threads", LibJxlThreads::class.java),
                    runnerFunction = NativeLibrary.getInstance("jxl_threads").getFunction("JxlResizableParallelRunner"),
                )
            } catch (e: Throwable) {
                // UnsatisfiedLinkError is an Error: without the thread pool libjxl still decodes, on one thread.
                Log.d(TAG, "No libjxl_threads, decoding on one thread", e)
                null
            }
    }
}
