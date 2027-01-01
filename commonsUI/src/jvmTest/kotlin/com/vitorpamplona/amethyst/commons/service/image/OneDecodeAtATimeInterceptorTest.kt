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

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.Uri
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.memory.MemoryCache
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.size.Dimension
import coil3.size.Precision
import coil3.size.Scale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okio.IOException
import org.jetbrains.skia.Bitmap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** A picture asked for twice at once is decoded once, and nothing waits for what it could draw now. */
class OneDecodeAtATimeInterceptorTest {
    private val loads = AtomicInteger()
    private var gate = CompletableDeferred<Unit>()
    private var fail = false
    private var shareable = true

    /** Stands for the fetch and the decode: a picture of the size asked for, once [gate] opens. */
    private val loader =
        run {
            val memory = lazy { MemoryCache.Builder().maxSizeBytes(10_000_000).build() }
            ImageLoader
                .Builder(PlatformContext.INSTANCE)
                .memoryCache { memory.value }
                .diskCache(null)
                .precision(Precision.INEXACT)
                .coroutineContext(Dispatchers.Default)
                .components {
                    add(OneDecodeAtATimeInterceptor { memory.value })
                    add(
                        Fetcher.Factory<Uri> { _, options, _ ->
                            Fetcher {
                                loads.incrementAndGet()
                                gate.await()
                                if (fail) throw IOException("no such picture")
                                val side = (options.size.width as Dimension.Pixels).px
                                val bitmap = Bitmap().apply { allocN32Pixels(side, side) }
                                ImageFetchResult(bitmap.asImage(shareable), isSampled = true, dataSource = DataSource.NETWORK)
                            }
                        },
                    )
                }.build()
        }

    private fun request(
        side: Int,
        url: String = "https://example.com/a.jpg",
        memory: CachePolicy = CachePolicy.ENABLED,
    ) = ImageRequest
        .Builder(PlatformContext.INSTANCE)
        .data(url)
        .size(side, side)
        .scale(Scale.FIT)
        .memoryCachePolicy(memory)
        .build()

    private suspend fun untilLoads(count: Int) = withTimeout(5_000) { while (loads.get() < count) delay(5) }

    @Test
    fun aPictureAskedForTenTimesAtOnceLoadsOnce() =
        runBlocking {
            val all = List(10) { async { loader.execute(request(100)) } }
            untilLoads(1)
            delay(50)
            gate.complete(Unit)
            val results = all.awaitAll()

            assertEquals(1, loads.get())
            results.forEach { assertEquals(100, assertIs<SuccessResult>(it).image.width) }
        }

    @Test
    fun aSmallerRequestTakesTheBiggerPictureAndABiggerOneLoadsItsOwn() =
        runBlocking {
            val first = async { loader.execute(request(100)) }
            untilLoads(1)
            val smaller = async { loader.execute(request(50)) }
            val bigger = async { loader.execute(request(300)) }
            delay(50)
            gate.complete(Unit)

            awaitAll(first, smaller)
            assertEquals(300, assertIs<SuccessResult>(bigger.await()).image.width)
            assertEquals(2, loads.get())
        }

    @Test
    fun aPictureInMemoryNeverWaitsForABiggerOneOnItsWay() =
        runBlocking {
            gate.complete(Unit)
            loader.execute(request(50))
            assertEquals(1, loads.get())

            val stuck = CompletableDeferred<Unit>()
            val hung =
                async {
                    loader.execute(
                        request(300)
                            .newBuilder()
                            .fetcherFactory(
                                Fetcher.Factory<Uri> { _, _, _ ->
                                    Fetcher {
                                        stuck.await()
                                        null
                                    }
                                },
                            ).build(),
                    )
                }
            delay(50)
            withTimeout(2_000) { assertIs<SuccessResult>(loader.execute(request(50))) }
            assertEquals(1, loads.get())
            hung.cancelAndJoin()
        }

    @Test
    fun whenTheFirstIsCancelledOneOfTheOthersTakesItsPlace() =
        runBlocking {
            val first = async { loader.execute(request(100)) }
            untilLoads(1)
            val others = List(5) { async { loader.execute(request(100)) } }
            delay(50)
            first.cancelAndJoin()
            untilLoads(2)
            delay(50)
            gate.complete(Unit)

            others.awaitAll().forEach { assertIs<SuccessResult>(it) }
            assertEquals(2, loads.get())
        }

    @Test
    fun aFailureReachesEveryRequest() =
        runBlocking {
            fail = true
            val all = List(3) { async { loader.execute(request(100)) } }
            untilLoads(1)
            delay(50)
            gate.complete(Unit)
            all.awaitAll().forEach { assertIs<ErrorResult>(it) }

            // Nothing is left behind: a retry loads.
            fail = false
            assertIs<SuccessResult>(loader.execute(request(100)))
            assertTrue(loads.get() >= 2)
        }

    @Test
    fun requestsThatCannotShareThroughTheMemoryCacheDoNotWait() =
        runBlocking {
            val all = List(3) { async { loader.execute(request(100, memory = CachePolicy.DISABLED)) } }
            untilLoads(3)
            gate.complete(Unit)
            all.awaitAll().forEach { assertIs<SuccessResult>(it) }
        }

    @Test
    fun picturesThatCannotBeSharedWaitForEachOtherOnlyOnce() =
        runBlocking {
            // Android's animated ones: never in the memory cache.
            shareable = false
            val gif = request(100, "https://example.com/a.gif")
            val first = List(2) { async { loader.execute(gif) } }
            untilLoads(1)
            delay(50)
            assertEquals(1, loads.get())
            gate.complete(Unit)
            first.awaitAll().forEach { assertIs<SuccessResult>(it) }
            assertEquals(2, loads.get())

            gate = CompletableDeferred<Unit>()
            val again = List(2) { async { loader.execute(gif) } }
            untilLoads(4)
            gate.complete(Unit)
            again.awaitAll().forEach { assertIs<SuccessResult>(it) }
        }
}
