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
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import androidx.annotation.VisibleForTesting
import com.awxkee.jxlcoder.JxlAnimatedImage
import com.awxkee.jxlcoder.JxlResizeFilter
import com.awxkee.jxlcoder.PreferredColorConfig
import com.awxkee.jxlcoder.ScaleMode
import com.vitorpamplona.amethyst.commons.service.image.FrameCacheBudget
import com.vitorpamplona.amethyst.commons.service.image.ImageSignatures
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.TimeSource

/**
 * Plays an animated JPEG XL: shows [firstFrame] and, while started, decodes each next frame at the
 * same size on [ImageSignatures.decodeDispatcher] during the current frame's time, then swaps it in
 * on the main thread, where the only work is the swap and the redraw it asks for.
 *
 * - **Frames decode once when they fit.** An animation whose frames fit the budget all playing
 *   animations share ([FrameCacheBudget.android]) keeps each one after its first decode, while it
 *   plays, and closes the decoder after the first loop: later loops cost no decoding, and play at
 *   their own speed even where decoding is slower than the animation. A bigger one streams, two
 *   frames in memory like `AnimatedImageDrawable`.
 * - **It plays only while someone sees it.** A frame nobody drew by the time the next is due (the
 *   app in the background, a screen on top, a list item composed off screen) parks the player
 *   until the drawable is drawn again, so unseen animations decode nothing.
 *
 * libjxl's decoder for the file (a [JxlAnimatedImage]) is opened when the drawable starts and
 * closed when it stops, which Compose's painter does when the image leaves the composition. Not
 * the library's own `AnimatedDrawable`, which keeps a thread per image until the garbage collector
 * finalizes it.
 */
class JxlAnimatedDrawable(
    private val bytes: ByteArray,
    firstFrame: Bitmap,
    private val colorConfig: PreferredColorConfig,
    // Each frame copied to a HARDWARE bitmap on the decoding thread ([onGpu]).
    private val hardware: Boolean,
) : Drawable(),
    Animatable {
    private val width = firstFrame.width
    private val height = firstFrame.height
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    // Read and written on the main thread only.
    private var shown: Bitmap = firstFrame
    private var scope: CoroutineScope? = null

    // The last player, which a new start waits for: a stopped one may still be inside a decode.
    private var player: Job? = null

    // Whether [shown] was drawn since it was swapped in, and what wakes a parked player.
    private var drawnSinceSwap = true
    private var wake: CompletableDeferred<Unit>? = null

    /** The frame on screen. */
    @VisibleForTesting
    @Volatile
    internal var shownIndex = 0
        private set

    /** How many frames libjxl decoded for playback; with every frame cached, it stops growing. */
    @VisibleForTesting
    @Volatile
    internal var decodedFrames = 0
        private set

    // The frames' durations, learned at the first start and kept across stops. Written by the
    // player only; one player runs at a time.
    @Volatile
    private var durationsMs: LongArray? = null

    override fun draw(canvas: Canvas) {
        canvas.drawBitmap(shown, null, bounds, paint)
        drawnSinceSwap = true
        wake?.let {
            wake = null
            it.complete(Unit)
        }
    }

    override fun getIntrinsicWidth() = width

    override fun getIntrinsicHeight() = height

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    override fun isRunning() = scope != null

    override fun start() {
        if (scope != null) return
        val playing = CoroutineScope(SupervisorJob() + ImageSignatures.decodeDispatcher)
        scope = playing
        val previous = player
        player =
            playing.launch {
                previous?.join()
                play()
            }
    }

    override fun stop() {
        scope?.cancel()
        scope = null
        wake = null
    }

    private fun open() = JxlAnimatedImage(bytes, colorConfig, ScaleMode.FIT, JxlResizeFilter.BILINEAR)

    private suspend fun play() {
        var image: JxlAnimatedImage? = null
        // This session's frames, when they fit the budget: given back when it stops.
        var cache: Array<Bitmap?>? = null
        var reserved = 0L
        try {
            val durations =
                durationsMs ?: open().let { opened ->
                    image = opened
                    val count = opened.numberOfFrames
                    if (count <= 1) return
                    LongArray(count) { opened.getFrameDuration(it).toLong().coerceAtLeast(MIN_FRAME_DURATION_MS) }.also { durationsMs = it }
                }
            val count = durations.size
            var current = shownIndex
            val bytes = width.toLong() * height * bytesPerPixel() * count
            if (FrameCacheBudget.android.reserve(bytes)) {
                reserved = bytes
                cache = arrayOfNulls<Bitmap>(count).also { it[current] = withContext(Dispatchers.Main) { shown } }
            }
            var showing = TimeSource.Monotonic.markNow()
            // A frame decoded for a swap the player parked before making.
            var pending: Bitmap? = null
            while (currentCoroutineContext().isActive) {
                val next = (current + 1) % count
                val frames = cache
                val bitmap =
                    pending ?: frames?.get(next) ?: run {
                        val decoder = image ?: open().also { image = it }
                        decoder.getFrame(next, width, height).onGpu(hardware).also {
                            decodedFrames++
                            frames?.set(next, it)
                        }
                    }
                pending = null
                if (frames != null && image != null && frames.all { it != null }) {
                    // Every frame is kept: the decoder has nothing left to do.
                    image.close()
                    image = null
                }
                // What is left of the frame on screen's time, after the decode it overlapped. After a
                // park that time is long gone, so the frame goes up right after the draw that woke it.
                delay((durations[current] - showing.elapsedNow().inWholeMilliseconds).coerceAtLeast(MIN_FRAME_GAP_MS))
                val parked =
                    withContext(Dispatchers.Main) {
                        when {
                            // stop() ran meanwhile: leave the frame it stopped on.
                            !isActive -> {
                                null
                            }

                            // Nobody drew the frame on screen: wait for a draw before going on.
                            // Asking for one means the drawable is drawn as soon as it shows again.
                            !drawnSinceSwap -> {
                                CompletableDeferred<Unit>().also {
                                    wake = it
                                    invalidateSelf()
                                }
                            }

                            else -> {
                                shown = bitmap
                                shownIndex = next
                                drawnSinceSwap = false
                                invalidateSelf()
                                null
                            }
                        }
                    }
                if (parked != null) {
                    parked.await()
                    pending = bitmap
                } else {
                    current = next
                    showing = TimeSource.Monotonic.markNow()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A file broken halfway through stays on the last frame it showed.
            Log.w(TAG, "Stopped playing a JPEG XL animation", e)
        } finally {
            image?.close()
            // The frames go to the collector (the one on screen stays drawn); their budget goes back now.
            FrameCacheBudget.android.release(reserved)
        }
    }

    private fun bytesPerPixel() =
        when (colorConfig) {
            PreferredColorConfig.RGBA_F16 -> 8
            PreferredColorConfig.RGB_565 -> 2
            else -> 4
        }

    companion object {
        private const val TAG = "JxlAnimatedDrawable"

        // The floor the desktop GIF player keeps, so a frame claiming 0 ms doesn't spin the decoder.
        private const val MIN_FRAME_DURATION_MS = 20L

        // Shortest wait between two frames even when the decode ate a frame's whole time.
        private const val MIN_FRAME_GAP_MS = 10L
    }
}
