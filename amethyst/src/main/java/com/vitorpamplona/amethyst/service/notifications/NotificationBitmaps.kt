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
package com.vitorpamplona.amethyst.service.notifications

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import coil3.asDrawable
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.size.Scale
import com.vitorpamplona.amethyst.Amethyst
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min

/**
 * Loads the bitmaps notifications show, decoded at the size the tray draws them.
 *
 * A notification only ever shows an avatar at the large-icon size and a big picture at about
 * the screen's width, so decoding the original (a 4000px photo, a 2000px avatar) costs memory
 * and CPU for nothing, and every later step ([NotificationUtils]' circle crop and badge overlay)
 * copies whatever size it gets. The requests read Coil's memory cache (the UI may already hold
 * the image) but never write to it: the background loads would otherwise evict what the feed
 * is showing.
 */
object NotificationBitmaps {
    /** The largest big-picture side we decode; the expanded notification is never wider. */
    private const val MAX_BIG_PICTURE_PX = 1440

    /** An avatar (or badge) at the notification large-icon size, filled so it can be circle-cropped. */
    suspend fun loadAvatar(
        url: String,
        context: Context,
    ): Bitmap? = load(url, context, largeIconSizePx(context), Scale.FILL)

    /** A big-picture attachment, fitted inside a square of about the screen's width. */
    suspend fun loadBigPicture(
        url: String,
        context: Context,
    ): Bitmap? = load(url, context, bigPictureSizePx(context), Scale.FIT)

    private fun largeIconSizePx(context: Context): Int {
        val res = context.resources
        val w = res.getDimensionPixelSize(android.R.dimen.notification_large_icon_width)
        val h = res.getDimensionPixelSize(android.R.dimen.notification_large_icon_height)
        return max(w, h).coerceAtLeast(1)
    }

    private fun bigPictureSizePx(context: Context): Int {
        val metrics = context.resources.displayMetrics
        return min(max(metrics.widthPixels, metrics.heightPixels), MAX_BIG_PICTURE_PX).coerceAtLeast(1)
    }

    private suspend fun load(
        url: String,
        context: Context,
        sizePx: Int,
        scale: Scale,
    ): Bitmap? =
        withContext(Dispatchers.IO) {
            try {
                val request =
                    ImageRequest
                        .Builder(context)
                        .data(url)
                        .size(sizePx)
                        .scale(scale)
                        .memoryCachePolicy(CachePolicy.READ_ONLY)
                        .allowHardware(false)
                        .build()
                // The app's loader, whose image client follows the Tor setting. It waits for startup
                // to install it: before that, Coil hands out a direct, Tor-blind loader.
                val result = Amethyst.instance.imageLoader().execute(request)
                (result.image?.asDrawable(context.resources) as? BitmapDrawable)?.bitmap
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                null
            }
        }
}
