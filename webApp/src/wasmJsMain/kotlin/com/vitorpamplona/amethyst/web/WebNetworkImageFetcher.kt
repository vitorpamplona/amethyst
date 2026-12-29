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
import coil3.Uri
import coil3.annotation.ExperimentalCoilApi
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.network.HttpException
import coil3.network.NetworkClient
import coil3.network.NetworkFetcher
import coil3.network.NetworkRequest
import coil3.network.NetworkResponse
import coil3.network.ktor3.asNetworkClient
import coil3.request.Options
import coil3.toUri
import com.vitorpamplona.amethyst.commons.service.http.BlossomBlobName
import com.vitorpamplona.amethyst.commons.service.http.HiddenFromPagesException
import com.vitorpamplona.amethyst.commons.service.http.answersButHidesFromPages
import com.vitorpamplona.amethyst.commons.service.image.BlossomFallbackFetcher
import com.vitorpamplona.amethyst.commons.service.image.sha256Hex
import com.vitorpamplona.amethyst.commons.service.upload.blossom.bud10.BlossomUriResolver
import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import okio.IOException

/**
 * Loads `https:` and `blossom:` pictures over the browser's `fetch`.
 *
 * A `blossom:` one comes from the server [resolver] finds. One named by its hash that its server lost,
 * or doesn't let a page read, comes from another server that holds the same bytes
 * ([BlossomFallbackFetcher]).
 */
@OptIn(ExperimentalCoilApi::class)
class WebNetworkImageFetcher(
    httpClient: HttpClient,
    private val resolver: () -> BlossomUriResolver,
) : Fetcher.Factory<Uri> {
    private val network = NetworkFetcher.Factory(networkClient = { TellingNetworkClient(httpClient.asNetworkClient()) })

    override fun create(
        data: Uri,
        options: Options,
        imageLoader: ImageLoader,
    ): Fetcher? {
        val url = data.toString()

        fun from(address: String) = network.create(address.toUri(), options, imageLoader) ?: throw IOException("Not a web address: $address")

        return when (data.scheme?.lowercase()) {
            BlossomUriResolver.SCHEME -> {
                Fetcher {
                    val server = resolver().findServers(url, IMAGE) ?: throw IOException("No Blossom server answered for $url")
                    if (!server.readable) throw HiddenFromPagesException(server.serverUrl)
                    from(server.serverUrl).fetch()
                }
            }

            "http", "https" -> {
                val blob = BlossomBlobName.parse(url) ?: return from(url)
                BlossomFallbackFetcher(
                    url = url,
                    blob = blob,
                    resolve = { uri -> resolver().findServers(uri, IMAGE)?.takeIf { it.readable }?.serverUrl },
                    primary = { from(url) },
                    fallback = ::from,
                    isOnline = ::isOnline,
                    verify = { result -> hashesTo(result, blob.sha256) },
                )
            }

            else -> {
                null
            }
        }
    }

    private fun hashesTo(
        result: FetchResult?,
        sha256: String,
    ): Boolean {
        val source = (result as? SourceFetchResult)?.source ?: return true
        if (source.sha256Hex().equals(sha256, ignoreCase = true)) return true
        source.close()
        return false
    }

    private companion object {
        const val IMAGE = "image/*"
    }
}

/**
 * Says why a picture didn't load. Ktor's failure is not the I/O error Coil's callers know, and to a
 * page a server that sends no CORS headers fails like one that is down: this tells the two apart.
 */
private class TellingNetworkClient(
    private val client: NetworkClient,
) : NetworkClient {
    override suspend fun <T> executeRequest(
        request: NetworkRequest,
        block: suspend (response: NetworkResponse) -> T,
    ): T =
        try {
            client.executeRequest(request, block)
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpException) {
            throw e
        } catch (e: Exception) {
            if (isOnline() && answersButHidesFromPages(request.url)) throw HiddenFromPagesException(request.url, e)
            throw IOException("Could not load ${request.url}", e)
        }
}
