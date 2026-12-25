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
package com.vitorpamplona.amethyst.service.images

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.os.SystemClock
import androidx.core.net.toUri
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.BitmapImage
import coil3.EventListener
import coil3.ImageLoader
import coil3.asDrawable
import coil3.decode.DecodeResult
import coil3.decode.Decoder
import coil3.request.ImageRequest
import coil3.request.Options
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.request.maxBitmapSize
import coil3.size.Size
import coil3.toBitmap
import com.vitorpamplona.amethyst.AvifInstrumentedTestSupport.appContext
import com.vitorpamplona.amethyst.AvifInstrumentedTestSupport.copyAssetToCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class JxlDecodeInstrumentedTest {
    private fun loader(builder: ImageLoader.Builder.() -> Unit = {}) =
        ImageLoader
            .Builder(appContext)
            .components { add(JxlDecoder.Factory()) }
            .memoryCache(null)
            .diskCache(null)
            .apply(builder)
            .build()

    private fun decodeAsset(path: String) = load(path).toBitmap()

    private fun assertRedLeftBlueRight(path: String) {
        val bitmap = decodeAsset(path)
        assertEquals(16, bitmap.width)
        assertEquals(8, bitmap.height)
        assertEquals(Color.RED, bitmap.getPixel(0, 0))
        assertEquals(Color.RED, bitmap.getPixel(7, 7))
        assertEquals(Color.BLUE, bitmap.getPixel(8, 0))
        assertEquals(Color.BLUE, bitmap.getPixel(15, 7))
    }

    private fun load(path: String) =
        runBlocking {
            val result =
                loader().execute(
                    ImageRequest
                        .Builder(appContext)
                        .data(copyAssetToCache(path).toUri())
                        .size(Size.ORIGINAL)
                        .allowHardware(false)
                        .build(),
                )
            assertTrue("Expected SuccessResult, got $result", result is SuccessResult)
            (result as SuccessResult).image
        }

    private fun Drawable.pixel(): Int {
        val canvas = Bitmap.createBitmap(intrinsicWidth, intrinsicHeight, Bitmap.Config.ARGB_8888)
        setBounds(0, 0, intrinsicWidth, intrinsicHeight)
        draw(Canvas(canvas))
        return canvas.getPixel(0, 0)
    }

    // The animation path converts colour a step differently from decodeSampled: 254 for 255.
    private fun near(
        expected: Int,
        actual: Int,
    ) = listOf(24, 16, 8, 0).all { shift -> abs((expected ushr shift and 0xFF) - (actual ushr shift and 0xFF)) <= 2 }

    private suspend fun Drawable.waitFor(
        color: Int,
        timeoutMs: Long = 2000,
    ) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (!near(color, withContext(Dispatchers.Main) { pixel() })) {
            assertTrue("Never showed ${Integer.toHexString(color)}", SystemClock.uptimeMillis() < deadline)
            delay(10)
        }
    }

    @Test
    fun aStillIsABitmap() = assertTrue(load("jxl/red-blue-16x8.jxl") is BitmapImage)

    /** Red for 100 ms, green for 200, blue for 200, again: cjxl's encoding of a three-colour GIF. */
    @Test
    fun anAnimationPlaysItsFramesAndStops() =
        runBlocking {
            val drawable = load("jxl/red-green-blue-animation.jxl").asDrawable(appContext.resources)
            assertTrue("Expected a JxlAnimatedDrawable, got $drawable", drawable is JxlAnimatedDrawable)
            drawable as JxlAnimatedDrawable
            assertEquals(16, drawable.intrinsicWidth)
            assertEquals(8, drawable.intrinsicHeight)
            val first = withContext(Dispatchers.Main) { drawable.pixel() }
            assertTrue("First frame ${Integer.toHexString(first)} isn't red", near(Color.RED, first))

            withContext(Dispatchers.Main) { drawable.start() }
            assertTrue(drawable.isRunning)
            drawable.waitFor(Color.GREEN)
            drawable.waitFor(Color.BLUE)
            // And loops.
            drawable.waitFor(Color.RED)

            withContext(Dispatchers.Main) { drawable.stop() }
            assertFalse(drawable.isRunning)
            val stoppedOn = withContext(Dispatchers.Main) { drawable.pixel() }
            delay(400)
            assertEquals("Kept playing after stop()", stoppedOn, withContext(Dispatchers.Main) { drawable.pixel() })
        }

    private suspend fun animation() = load("jxl/red-green-blue-animation.jxl").asDrawable(appContext.resources) as JxlAnimatedDrawable

    @Test
    fun aSmallAnimationDecodesEachFrameOnce() =
        runBlocking {
            val drawable = animation()
            withContext(Dispatchers.Main) { drawable.start() }
            // Two loops, drawing all along.
            repeat(2) {
                drawable.waitFor(Color.GREEN)
                drawable.waitFor(Color.BLUE)
                drawable.waitFor(Color.RED)
            }
            val decoded = drawable.decodedFrames
            assertTrue("Decoded nothing", decoded > 0)
            drawable.waitFor(Color.GREEN)
            drawable.waitFor(Color.RED)
            assertEquals("Decoded again after the first loop", decoded, drawable.decodedFrames)
            withContext(Dispatchers.Main) { drawable.stop() }
        }

    @Test
    fun anAnimationNobodyDrawsWaitsForADraw() =
        runBlocking {
            val drawable = animation()
            withContext(Dispatchers.Main) { drawable.start() }
            // Never drawn: it may swap in one frame, which nobody then draws, and parks there.
            delay(1500)
            val parkedOn = drawable.shownIndex
            assertTrue("Kept playing undrawn: frame $parkedOn", parkedOn <= 1)
            assertTrue("Decoded ahead while parked: ${drawable.decodedFrames}", drawable.decodedFrames <= 2)
            // Drawn again, it goes on.
            drawable.waitFor(Color.BLUE)
            withContext(Dispatchers.Main) { drawable.stop() }
        }

    @Test
    fun bareCodestreamDecodes() = assertRedLeftBlueRight("jxl/red-blue-16x8.jxl")

    @Test
    fun containerDecodes() = assertRedLeftBlueRight("jxl/red-blue-16x8-container.jxl")

    @Test
    fun decodesToTheRequestedSize() =
        runBlocking {
            val result =
                loader().execute(
                    ImageRequest
                        .Builder(appContext)
                        .data(copyAssetToCache("jxl/gradient-4096.jxl").toUri())
                        .size(512, 512)
                        .build(),
                )
            val bitmap = (result as SuccessResult).image.toBitmap()
            assertEquals(512, bitmap.width)
            assertEquals(512, bitmap.height)
            // Hardware is allowed by default: copied by the platform, not jxl-coder's own (which leaks its HardwareBuffer).
            assertEquals(Bitmap.Config.HARDWARE, bitmap.config)
        }

    @Test
    fun theOriginalSizeStaysWithinTheMaxBitmapSize() =
        runBlocking {
            val result =
                loader().execute(
                    ImageRequest
                        .Builder(appContext)
                        .data(copyAssetToCache("jxl/gradient-4096.jxl").toUri())
                        .size(Size.ORIGINAL)
                        .maxBitmapSize(Size(1024, 1024))
                        .build(),
                )
            val bitmap = (result as SuccessResult).image.toBitmap()
            assertEquals(1024, bitmap.width)
            assertEquals(1024, bitmap.height)
        }

    /**
     * Coil is told to call the decoder on the main thread; the decode must still leave it free. A
     * heartbeat on the main thread measures its longest stall while a 16 MP image decodes, against
     * the decode's own duration (Coil's decodeStart to decodeEnd): had the decode run there, the
     * stall would last about as long as the decode.
     */
    @Test
    fun decodeLeavesTheMainThreadFreeEvenWhenCoilCallsItThere() =
        runBlocking {
            // Loads libjxl first, so its one-time cost is not part of what is timed.
            decodeAsset("jxl/red-blue-16x8.jxl")

            var decodeStartMs = 0L
            var decodeEndMs = 0L
            val timing =
                object : EventListener() {
                    override fun decodeStart(
                        request: ImageRequest,
                        decoder: Decoder,
                        options: Options,
                    ) {
                        decodeStartMs = SystemClock.uptimeMillis()
                    }

                    override fun decodeEnd(
                        request: ImageRequest,
                        decoder: Decoder,
                        options: Options,
                        result: DecodeResult?,
                    ) {
                        decodeEndMs = SystemClock.uptimeMillis()
                    }
                }
            val mainDecoder = loader { eventListener(timing) }
            val file = copyAssetToCache("jxl/gradient-4096.jxl")

            // Only touched on the main thread.
            var longestStallMs = 0L
            var lastBeat = 0L

            fun beat() {
                val now = SystemClock.uptimeMillis()
                if (lastBeat != 0L) longestStallMs = maxOf(longestStallMs, now - lastBeat)
                lastBeat = now
            }
            val heartbeat =
                launch(Dispatchers.Main) {
                    while (isActive) {
                        beat()
                        delay(5)
                    }
                }
            delay(50)

            val result =
                mainDecoder.execute(
                    ImageRequest
                        .Builder(appContext)
                        .data(file.toUri())
                        .size(Size.ORIGINAL)
                        .allowHardware(false)
                        .decoderCoroutineContext(Dispatchers.Main.immediate)
                        .build(),
                )
            // One last beat, so a stall that ends just before the result arrives is counted
            // before the heartbeat is cancelled out of its delay.
            withContext(Dispatchers.Main) { beat() }
            heartbeat.cancelAndJoin()
            val decodeMs = decodeEndMs - decodeStartMs

            assertTrue("Expected SuccessResult, got $result", result is SuccessResult)
            assertEquals(4096, (result as SuccessResult).image.width)
            assumeTrue("Decode too fast ($decodeMs ms) to tell a stall from jitter", decodeMs >= 100)
            assertTrue(
                "The main thread stalled $longestStallMs ms during a $decodeMs ms decode",
                longestStallMs < decodeMs / 2,
            )
        }
}
