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
package com.vitorpamplona.amethyst.web

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.annotation.ExperimentalCoilApi
import coil3.memory.MemoryCache
import coil3.size.Precision
import com.vitorpamplona.amethyst.commons.service.http.EncryptionKeyCache
import com.vitorpamplona.amethyst.commons.service.image.Base64Fetcher
import com.vitorpamplona.amethyst.commons.service.image.BlurHashFetcher
import com.vitorpamplona.amethyst.commons.service.image.EncryptedBlobFetcher
import com.vitorpamplona.amethyst.commons.service.image.SkiaDownsamplingDecoder
import com.vitorpamplona.amethyst.commons.service.image.SkiaGifDecoder
import com.vitorpamplona.amethyst.commons.service.image.ThumbHashFetcher
import com.vitorpamplona.amethyst.commons.service.upload.blossom.bud10.BlossomUriResolver
import com.vitorpamplona.amethyst.commons.util.platformFileSystem
import io.ktor.client.HttpClient

/**
 * The web's image loader: Coil over the browser's `fetch`, with Skia's decoders and the shared
 * placeholder fetchers. It keeps no disk cache of its own, since the browser's HTTP cache already
 * holds what it fetched. An image whose server sends no CORS headers can't be read by a page, so it
 * loads only when another Blossom server has the same bytes, although the other apps show it.
 */
object WebImageLoaderSetup {
    @OptIn(DelicateCoilApi::class, ExperimentalCoilApi::class)
    fun setup(
        httpClient: HttpClient,
        keyCache: EncryptionKeyCache,
        download: suspend (String) -> ByteArray?,
        blossomResolver: () -> BlossomUriResolver,
    ) {
        val loader =
            ImageLoader
                .Builder(PlatformContext.INSTANCE)
                .memoryCache { MemoryCache.Builder().maxSizeBytes(MAX_MEMORY_CACHE_BYTES).build() }
                .diskCache(null)
                // Picked and unpacked pictures are files in memory; Coil has no file system of its own in a browser.
                .fileSystem(platformFileSystem)
                .precision(Precision.INEXACT)
                .components {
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
                    add(WebNetworkImageFetcher(httpClient, blossomResolver))
                }.build()
        SingletonImageLoader.setUnsafe(loader)
    }

    private const val MAX_MEMORY_CACHE_BYTES = 128L * 1024 * 1024
}
