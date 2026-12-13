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
package com.vitorpamplona.amethyst.commons.ui.components.animated

import androidx.compose.ui.unit.IntSize
import com.vitorpamplona.amethyst.commons.service.image.FrameCacheBudget
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.jetbrains.skia.Bitmap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** [playFrames]: frames kept when they fit, and no playing while nobody draws. */
@OptIn(ExperimentalCoroutinesApi::class)
class FramePlaybackTest {
    /** [frameCount] frames of [size] x [size], 100 ms each, counting the decodes. */
    private class CountingReader(
        override val frameCount: Int,
        private val size: Int = 4,
    ) : FrameReader {
        var reads = 0

        override val width = size
        override val height = size

        override fun duration(frame: Int) = 100

        override fun read(
            frame: Int,
            target: Bitmap,
            onScreen: Bitmap?,
            lastFrame: Int,
        ) {
            reads++
            target.erase(frame)
        }

        override fun close() {}
    }

    /** A screen drawn after every frame, or only when [draw] says so. */
    private class FakeScreen(
        private val drawsByItself: Boolean,
    ) : FrameScreen {
        val shown = mutableListOf<GifFrame>()
        private val drawn = Channel<Unit>(Channel.CONFLATED).also { it.trySend(Unit) }

        fun draw() = drawn.trySend(Unit)

        override fun show(frame: GifFrame) {
            drawn.tryReceive()
            shown += frame
            if (drawsByItself) draw()
        }

        override suspend fun awaitDrawn() = drawn.receive()
    }

    private fun play(
        reader: CountingReader,
        screen: FakeScreen,
        target: FrameTarget = FrameTarget.Native,
        forMs: Long = 2000,
        budget: FrameCacheBudget = FrameCacheBudget(total = 1024 * 1024, perAnimation = 1024 * 1024),
    ) = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val job = launch(dispatcher) { playFrames(GifPlayer(reader), { _, _ -> target }, screen, dispatcher, budget) }
        advanceTimeBy(forMs)
        runCurrent()
        job.cancel()
    }

    @Test
    fun aSmallAnimationDecodesEachFrameOnce() {
        val reader = CountingReader(frameCount = 3)
        val screen = FakeScreen(drawsByItself = true)
        play(reader, screen)
        assertTrue(screen.shown.size >= 15, "showed ${screen.shown.size} frames in 2 s of 100 ms frames")
        assertEquals(3, reader.reads)
    }

    @Test
    fun scaledFramesAreKeptToo() {
        val reader = CountingReader(frameCount = 3)
        val screen = FakeScreen(drawsByItself = true)
        play(reader, screen, FrameTarget.Scaled(FramePlan(IntSize(8, 8))))
        assertTrue(screen.shown.size >= 15, "showed ${screen.shown.size} frames")
        assertEquals(3, reader.reads)
    }

    @Test
    fun aLongAnimationStreams() {
        // 64x64 frames, 16 KB each: 3000 of them don't fit the cache.
        val reader = CountingReader(frameCount = 3000, size = 64)
        val screen = FakeScreen(drawsByItself = true)
        play(reader, screen)
        // Each frame shown decoded for it, and the next one ahead of it.
        assertTrue(screen.shown.size >= 15, "showed ${screen.shown.size} frames")
        assertTrue(reader.reads - screen.shown.size in 0..1, "decoded ${reader.reads} for ${screen.shown.size} shown")
    }

    @Test
    fun framesTheSharedBudgetCantHoldStreamAndThePlayerGivesItsShareBack() {
        val budget = FrameCacheBudget(total = 1024 * 1024, perAnimation = 1024 * 1024)
        // Another animation holds all but a frame's worth.
        assertTrue(budget.reserve(1024 * 1024 - 64))
        val reader = CountingReader(frameCount = 3)
        val screen = FakeScreen(drawsByItself = true)
        play(reader, screen, budget = budget)
        assertTrue(reader.reads - screen.shown.size in 0..1, "decoded ${reader.reads} for ${screen.shown.size} shown")
        budget.release(1024 * 1024 - 64)

        val kept = CountingReader(frameCount = 3)
        play(kept, FakeScreen(drawsByItself = true), budget = budget)
        assertEquals(3, kept.reads)
        assertEquals(0, budget.inUse, "the stopped player still holds its frames' budget")
    }

    @Test
    fun nobodyDrawingParksThePlayerUntilADraw() =
        runTest {
            val reader = CountingReader(frameCount = 3)
            val screen = FakeScreen(drawsByItself = false)
            val dispatcher = StandardTestDispatcher(testScheduler)
            val job = launch(dispatcher) { playFrames(GifPlayer(reader), { _, _ -> FrameTarget.Native }, screen, dispatcher) }
            advanceTimeBy(2000)
            runCurrent()
            // The first frame was drawn before the player started; the one it showed never was.
            assertEquals(1, screen.shown.size)
            assertEquals(2, reader.reads, "decoded one frame ahead and then stopped")

            screen.draw()
            advanceTimeBy(1)
            runCurrent()
            assertEquals(2, screen.shown.size)
            job.cancel()
        }
}
