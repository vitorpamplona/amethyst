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
package com.vitorpamplona.amethyst.ios

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.annotation.ExperimentalCoilApi
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.NetworkClient
import coil3.network.NetworkFetcher
import coil3.network.NetworkRequest
import coil3.network.NetworkResponse
import coil3.network.ktor3.asNetworkClient
import coil3.size.Precision
import com.vitorpamplona.amethyst.commons.service.http.EncryptionKeyCache
import com.vitorpamplona.amethyst.commons.service.image.Base64Fetcher
import com.vitorpamplona.amethyst.commons.service.image.BlurHashFetcher
import com.vitorpamplona.amethyst.commons.service.image.EncryptedBlobFetcher
import com.vitorpamplona.amethyst.commons.service.image.ImageIoDecoder
import com.vitorpamplona.amethyst.commons.service.image.LocalOnlyImageInterceptor
import com.vitorpamplona.amethyst.commons.service.image.OneDecodeAtATimeInterceptor
import com.vitorpamplona.amethyst.commons.service.image.SkiaDownsamplingDecoder
import com.vitorpamplona.amethyst.commons.service.image.SkiaGifDecoder
import com.vitorpamplona.amethyst.commons.service.image.ThumbHashFetcher
import com.vitorpamplona.quartz.utils.Log
import io.ktor.client.HttpClient
import okio.IOException
import okio.Path
import platform.Foundation.NSProcessInfo

/**
 * iOS's image loader: Coil over the app's Ktor clients (the Darwin engine), with Skia's decoders and
 * the shared placeholder fetchers. The JVM and Android build theirs on OkHttp
 * (`buildAmethystImageLoader`), which iOS cannot link. Each image's request goes out on the client
 * [setup]'s `httpClient` picks for its URL (the image role), so the Tor settings decide per image.
 * `blossom:` URIs come with Blossom on iOS (A2).
 */
internal object IosImageLoaderSetup {
    @OptIn(DelicateCoilApi::class, ExperimentalCoilApi::class)
    fun setup(
        httpClient: (url: String) -> HttpClient,
        cacheDir: Path,
        keyCache: EncryptionKeyCache,
        download: suspend (String) -> ByteArray?,
    ) {
        val context = PlatformContext.INSTANCE
        val memory =
            lazy {
                MemoryCache
                    .Builder()
                    .maxSizeBytes(memoryCacheBytes(NSProcessInfo.processInfo.physicalMemory.toLong()))
                    .build()
            }
        val loader =
            ImageLoader
                .Builder(context)
                .memoryCache { memory.value }
                .diskCache {
                    DiskCache
                        .Builder()
                        .directory(cacheDir)
                        .maxSizeBytes(MAX_DISK_CACHE_BYTES)
                        .build()
                }.precision(Precision.INEXACT)
                .components {
                    // A local-only run asks no public host for an image at all.
                    add(LocalOnlyImageInterceptor)
                    add(OneDecodeAtATimeInterceptor { memory.value })
                    // JPEG XL and AVIF, by signature, before the decoders that would hand the bytes to Skia.
                    add(ImageIoDecoder.Factory())
                    add(SkiaGifDecoder.Factory())
                    // After the GIF decoder: it takes any format, so it must come last.
                    add(SkiaDownsamplingDecoder.Factory())
                    add(Base64Fetcher.Factory)
                    add(BlurHashFetcher.Factory)
                    add(ThumbHashFetcher.Factory)
                    add(Base64Fetcher.BKeyer)
                    add(BlurHashFetcher.BKeyer)
                    add(ThumbHashFetcher.TKeyer)
                    // Before the network fetcher: an encrypted picture's URL must not reach Coil raw.
                    add(EncryptedBlobFetcher.Factory(keyCache, download))
                    add(NetworkFetcher.Factory(networkClient = { PerUrlNetworkClient(httpClient) }))
                }.build()
        SingletonImageLoader.setUnsafe(loader)
    }

    /**
     * What Coil does by itself on Android from `onTrimMemory`, which iOS has no counterpart of:
     * [underPressure] (a memory warning, or near the limit) empties the decoded images, and going to
     * the background halves them. Each costs only a decode (from the disk cache) on its next draw, and
     * a smaller footprint makes iOS less likely to end the app while it is suspended.
     */
    @OptIn(DelicateCoilApi::class)
    fun trimMemory(underPressure: Boolean) {
        val cache = SingletonImageLoader.get(PlatformContext.INSTANCE).memoryCache ?: return
        if (underPressure) cache.clear() else cache.trimToSize(cache.maxSize / 2)
    }

    /**
     * The bytes the image loader keeps on disk for [url], without fetching them: a plain picture as
     * the server sent it, an encrypted one as its ciphertext ([EncryptedBlobFetcher]).
     */
    @OptIn(DelicateCoilApi::class)
    fun cachedBytes(url: String): ByteArray? {
        val cache = SingletonImageLoader.get(PlatformContext.INSTANCE).diskCache ?: return null
        return try {
            cache.openSnapshot(url)?.use { cache.fileSystem.read(it.data) { readByteArray() } }
        } catch (e: IOException) {
            Log.w("IosImageLoaderSetup", "Could not read the cached $url", e)
            null
        }
    }

    /**
     * Coil's network client, over the Ktor client [clientFor] picks for each request's URL. Coil's
     * own `KtorNetworkFetcherFactory` takes one client for every image, which would put every
     * image on one route.
     */
    private class PerUrlNetworkClient(
        private val clientFor: (url: String) -> HttpClient,
    ) : NetworkClient {
        override suspend fun <T> executeRequest(
            request: NetworkRequest,
            block: suspend (response: NetworkResponse) -> T,
        ): T = clientFor(request.url).asNetworkClient().executeRequest(request, block)
    }

    /**
     * The decoded images kept in memory: 15% of the phone's RAM, at most [MAX_MEMORY_CACHE_BYTES].
     * Coil's own `maxSizePercent` takes the share of the whole RAM on iOS (`physicalMemory`), not of
     * an app heap as on Android, so uncapped it would keep about 900 MB of pictures on a 6 GB iPhone,
     * a third of what iOS lets the app use. The cap is the desktop's (DesktopImageLoaderSetup).
     */
    internal fun memoryCacheBytes(physicalMemory: Long): Long = (physicalMemory * MEMORY_CACHE_PERCENT).toLong().coerceAtMost(MAX_MEMORY_CACHE_BYTES)

    private const val MEMORY_CACHE_PERCENT = 0.15
    private const val MAX_MEMORY_CACHE_BYTES = 256L * 1024 * 1024

    // Android's ceiling (ImageCacheFactory). iOS may purge the Caches folder when space runs low.
    private const val MAX_DISK_CACHE_BYTES = 1024L * 1024 * 1024
}
