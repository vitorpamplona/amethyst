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
import com.awxkee.jxlcoder.JxlAnimatedImage
import com.awxkee.jxlcoder.JxlResizeFilter
import com.awxkee.jxlcoder.PreferredColorConfig
import com.awxkee.jxlcoder.ScaleMode
import com.vitorpamplona.amethyst.commons.service.image.ImageSignatures
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
 * on the main thread. Two frames in memory however many the file has, like `AnimatedImageDrawable`.
 *
 * libjxl's decoder for the file (a [JxlAnimatedImage]) is opened when the drawable starts and
 * closed when it stops, which Compose's painter does when the image leaves the screen, so an image
 * scrolled away holds no native memory and no thread. Not the library's own `AnimatedDrawable`,
 * which keeps a thread per image until the garbage collector finalizes it.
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

    override fun draw(canvas: Canvas) {
        canvas.drawBitmap(shown, null, bounds, paint)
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
        playing.launch { play() }
    }

    override fun stop() {
        scope?.cancel()
        scope = null
    }

    private suspend fun play() {
        try {
            JxlAnimatedImage(bytes, colorConfig, ScaleMode.FIT, JxlResizeFilter.BILINEAR).use { image ->
                val frames = image.numberOfFrames
                if (frames <= 1) return
                var current = 0
                var showing = TimeSource.Monotonic.markNow()
                while (currentCoroutineContext().isActive) {
                    val next = (current + 1) % frames
                    val bitmap = image.getFrame(next, width, height).onGpu(hardware)
                    // What is left of the frame on screen's time, after the decode it overlapped.
                    delay((duration(image, current) - showing.elapsedNow().inWholeMilliseconds).coerceAtLeast(MIN_FRAME_GAP_MS))
                    withContext(Dispatchers.Main) {
                        // stop() ran meanwhile: leave the frame it stopped on.
                        if (isActive) {
                            shown = bitmap
                            invalidateSelf()
                        }
                    }
                    showing = TimeSource.Monotonic.markNow()
                    current = next
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A file broken halfway through stays on the last frame it showed.
            Log.w(TAG, "Stopped playing a JPEG XL animation", e)
        }
    }

    private fun duration(
        image: JxlAnimatedImage,
        frame: Int,
    ): Long = image.getFrameDuration(frame).toLong().coerceAtLeast(MIN_FRAME_DURATION_MS)

    companion object {
        private const val TAG = "JxlAnimatedDrawable"

        // The floor the desktop GIF player keeps, so a frame claiming 0 ms doesn't spin the decoder.
        private const val MIN_FRAME_DURATION_MS = 20L

        // Shortest wait between two frames even when the decode ate a frame's whole time.
        private const val MIN_FRAME_GAP_MS = 10L
    }
}
