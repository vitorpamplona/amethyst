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

import androidx.compose.runtime.Stable
import coil3.ImageLoader
import coil3.Uri
import coil3.annotation.ExperimentalCoilApi
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.network.CacheStrategy
import coil3.network.ConcurrentRequestStrategy
import coil3.network.NetworkFetcher
import coil3.network.okhttp.asNetworkClient
import coil3.request.Options
import com.vitorpamplona.amethyst.commons.service.http.BlossomReadAuthTokenProvider
import com.vitorpamplona.amethyst.commons.service.upload.blossom.bud10.BlossomServerResolver
import com.vitorpamplona.quartz.nipB7Blossom.BlossomUri
import com.vitorpamplona.quartz.utils.startsWithIgnoreCase
import okhttp3.Call
import okio.IOException
import kotlin.coroutines.cancellation.CancellationException

/**
 * Loads a BUD-10 `blossom:` URI: from the disk cache under the blob's sha256 when it is there,
 * otherwise from the server [blossomServerResolver] finds for it.
 */
@Stable
class BlossomFetcher(
    private val options: Options,
    private val data: Uri,
    private val imageLoader: ImageLoader,
    private val blossomServerResolver: () -> BlossomServerResolver,
    private val networkFetcher: (url: String, diskCacheKey: String) -> Fetcher,
    // Encrypted media is decrypted on its way in, so its bytes can't hash to the ciphertext's
    // name; the decryptor checks that name itself.
    private val isEncrypted: (uri: String) -> Boolean = { false },
    // Whether a server's answer is the blob: anyone can name any server in an `xs` hint, and the
    // answer is filed under the blob's content key, where every later load of the hash finds it.
    private val verify: (result: FetchResult?, sha256: String, diskCacheKey: String) -> Boolean = { result, sha256, key ->
        keepIfItHashesTo(result, sha256, imageLoader, key)
    },
) : Fetcher {
    override suspend fun fetch(): FetchResult? {
        val uri = data.toString()
        val key = options.diskCacheKey ?: diskCacheKey(uri)

        // A blob already on disk is served without resolving: resolution may HEAD
        // servers and wait on relays, and fails outright offline, where the bytes are
        // still sitting in the cache. NetworkFetcher reads the snapshot under [key]
        // before it ever looks at the url.
        val onDisk = options.diskCachePolicy.readEnabled && imageLoader.diskCache?.openSnapshot(key)?.use { true } ?: false
        if (onDisk) {
            try {
                return networkFetcher(uri, key).fetch()
            } catch (e: Exception) {
                // Evicted between the check and the read: the fetcher would try the
                // network with the unresolvable `blossom:` uri, so resolve after all.
                if (e is CancellationException) throw e
            }
        }

        // Errors propagate, so the failure card can say what went wrong; a null here would
        // make Coil report that no fetcher supports the URI, which reads as "not an image".
        val server =
            blossomServerResolver().findServers(uri, clientMimeType = IMAGE)?.serverUrl
                ?: throw IOException("No Blossom server answered for $uri")
        val result = networkFetcher(server, key).fetch()
        val sha256 = BlossomUri.parse(uri)?.sha256
        if (sha256 != null && !isEncrypted(uri) && !verify(result, sha256, key)) {
            throw IOException("$server served bytes that don't hash to $sha256")
        }
        return result
    }

    companion object {
        /**
         * Blossom blobs are content-addressed, so the sha256 names the bytes wherever they
         * were served from. Keying on it (instead of the resolved server URL) finds the
         * blob again after a restart, a probe flip or a different server answering.
         */
        fun diskCacheKey(uri: String): String = BlossomUri.parse(uri)?.let { blobDiskCacheKey(it.sha256) } ?: uri

        /** The disk-cache key of the blob with this [sha256], whichever server or URI it came through. */
        fun blobDiskCacheKey(sha256: String): String = "blossom:$sha256"

        /** Blossom lookups made for the image loader probe through the image client. */
        const val IMAGE = "image/*"
    }

    @OptIn(ExperimentalCoilApi::class)
    class Factory(
        val blossomServerResolver: () -> BlossomServerResolver,
        val networkClient: (url: String) -> Call.Factory,
        // Shared with every other network-backed factory on this ImageLoader --
        // see the note in buildAmethystImageLoader(): the de-dupe only works when
        // all fetchers coordinate through the same instance.
        concurrentRequestStrategy: ConcurrentRequestStrategy,
        private val readAuth: BlossomReadAuthTokenProvider? = null,
        private val isEncrypted: (uri: String) -> Boolean = { false },
        // A platform's wrapper around each network fetch (Android re-homes the cached file
        // for its ImageDecoder); the identity elsewhere.
        private val wrapFetcher: (fetcher: Fetcher, diskCacheKey: String) -> Fetcher = { fetcher, _ -> fetcher },
    ) : Fetcher.Factory<Uri> {
        private val cacheStrategyLazy = lazy { CacheStrategy.DEFAULT }
        private val connectivityCheckers = ConnectivityCheckers()

        private val concurrentRequestStrategyLazy = lazyOf(concurrentRequestStrategy)

        override fun create(
            data: Uri,
            options: Options,
            imageLoader: ImageLoader,
        ): Fetcher? {
            if (!isApplicable(data)) return null
            // Wrapped per resolved url (not per Factory) because the server the
            // blob actually lives on is only known once the resolver has run.
            return BlossomFetcher(
                options = options,
                data = data,
                imageLoader = imageLoader,
                blossomServerResolver = blossomServerResolver,
                isEncrypted = isEncrypted,
                networkFetcher = { url, diskCacheKey -> networkFetcher(url, diskCacheKey, options, imageLoader) },
            )
        }

        private fun networkFetcher(
            url: String,
            diskCacheKey: String,
            options: Options,
            imageLoader: ImageLoader,
        ): Fetcher {
            val keyedOptions = options.copy(diskCacheKey = diskCacheKey)
            val fetcher =
                readAuthAware(url, readAuth) { authHeader ->
                    NetworkFetcher(
                        url = url,
                        options = keyedOptions.withAuthHeader(authHeader),
                        networkClient = lazy { networkClient(url).asNetworkClient() },
                        diskCache = lazy { imageLoader.diskCache },
                        cacheStrategy = cacheStrategyLazy,
                        connectivityChecker = lazy { connectivityCheckers.get(options.context) },
                        concurrentRequestStrategy = concurrentRequestStrategyLazy,
                    )
                }
            return wrapFetcher(fetcher, diskCacheKey)
        }

        private fun isApplicable(data: Uri): Boolean = data.scheme?.startsWithIgnoreCase("blossom", "BLOSSOM") == true
    }
}
