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
package com.vitorpamplona.amethyst.commons.service.image

import coil3.Uri
import coil3.intercept.Interceptor
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.request.SuccessResult
import com.vitorpamplona.amethyst.commons.ui.components.ProfilePictureUrl
import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.quartz.utils.concurrent.ConcurrentMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred

/**
 * Two requests for the same picture at the same time decode it once: the second waits for the first
 * and takes the picture from the memory cache.
 *
 * A feed asks for each picture twice within a frame or two, once to warm the notes below the screen
 * and once from the card the list composes ahead of the scroll, and an avatar as often as its author
 * shows up. Neither finds the picture in the memory cache yet, so both decoded it, at 20 to 150 ms
 * of CPU for a photo. Coil shares only the download.
 *
 * It never makes a request wait for a picture it could draw now: with any copy of the picture in
 * memory the request goes straight on, and Coil decides whether that copy is big enough. When the first
 * request finished with a copy too small for the second, or failed, the second one loads as it always
 * did; when the first was cancelled (its card scrolled away), another waiting one takes its place.
 */
class OneDecodeAtATimeInterceptor(
    private val memoryCache: () -> MemoryCache?,
) : Interceptor {
    // Completed with whether the request ran to its end, as opposed to being cancelled.
    private val inFlight = ConcurrentMap<String, CompletableDeferred<Boolean>>()

    // Pictures one request can't share with another (Android's animated ones): never kept in memory,
    // so waiting for one would only delay the decode the second request needs anyway.
    private val unshareable = LinkedHashSet<String>()
    private val unshareableLock = KmpLock()

    private fun isUnshareable(key: String) = unshareableLock.withLock { key in unshareable }

    private fun rememberUnshareable(key: String) =
        unshareableLock.withLock {
            unshareable.add(key)
            if (unshareable.size > MAX_UNSHAREABLE) unshareable.remove(unshareable.first())
        }

    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val key = sharedKey(chain.request) ?: return chain.proceed()
        val cache = memoryCache() ?: return chain.proceed()
        if (isUnshareable(key)) return chain.proceed()

        while (true) {
            if (cache[MemoryCache.Key(key)] != null) return chain.proceed()

            val mine = CompletableDeferred<Boolean>()
            val first = inFlight.putIfAbsent(key, mine)
            if (first == null) {
                var cancelled = false
                try {
                    return chain.proceed().also { if (it is SuccessResult && !it.image.shareable) rememberUnshareable(key) }
                } catch (e: CancellationException) {
                    cancelled = true
                    throw e
                } finally {
                    inFlight.remove(key, mine)
                    mine.complete(!cancelled)
                }
            }
            if (first.await()) return chain.proceed()
        }
    }

    private companion object {
        const val MAX_UNSHAREABLE = 500
    }
}

/** The memory cache key of a picture that comes from the network, null when the result would not land there. */
private fun sharedKey(request: ImageRequest): String? {
    val policy = request.memoryCachePolicy
    if (!policy.readEnabled || !policy.writeEnabled) return null
    val url =
        when (val data = request.data) {
            is String -> data
            is Uri -> data.toString()
            is ProfilePictureUrl -> return request.memoryCacheKey ?: data.thumbnailMemoryKey
            else -> return null
        }
    if (!url.startsWith("http", ignoreCase = true) && !url.startsWith("blossom:", ignoreCase = true)) return null
    return request.memoryCacheKey ?: url
}
