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
package com.vitorpamplona.amethyst.commons.service.upload.blossom.bud10

import com.vitorpamplona.amethyst.commons.service.http.IRoleBasedHttpClientBuilder
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nipB7Blossom.BlossomServersEvent
import com.vitorpamplona.quartz.nipB7Blossom.BlossomUri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.coroutines.executeAsync

/** [BlossomUriResolver] over the app's OkHttp clients, with the local Blossom cache tried first when it is on. */
class BlossomServerResolver(
    loggedInUsers: () -> List<HexKey>,
    blossomServers: (Set<Address>) -> List<Flow<BlossomServersEvent>>,
    val httpClientBuilder: IRoleBasedHttpClientBuilder,
    val useLocalBlossomCache: () -> Boolean = { false },
    val localCacheProbe: LocalBlossomCacheProbe? = null,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : BlossomUriResolver(
        loggedInUsers = loggedInUsers,
        blossomServers = blossomServers,
        scope = scope,
        head = { url, clientMimeType -> httpClientBuilder.blossomClientFor(url, clientMimeType).headBlob(url) },
    ) {
    // Same rule as the HTTP-level bridge, which Tor-routed clients don't carry: media the
    // user sends through Tor must not be handed to the local cache, which would fetch it
    // from the origin outside Tor.
    override suspend fun nearbyUrl(
        uri: BlossomUri,
        clientMimeType: String?,
    ): String? =
        if (useLocalBlossomCache() && !isTorRouted(uri, clientMimeType) && localCacheProbe?.isAvailable() == true) {
            uri.toLocalCacheUrl(LocalBlossomCacheProbe.LOCAL_CACHE_BASE)
        } else {
            null
        }

    /** Whether this blob's media type would be fetched through Tor from a regular (clearnet) server. */
    private fun isTorRouted(
        uri: BlossomUri,
        mimeType: String?,
    ): Boolean {
        val url = uri.toServerUrl() ?: "https://blossom.invalid/${uri.filename()}"
        return httpClientBuilder.blossomClientFor(url, mimeType).proxy != null
    }
}

private fun IRoleBasedHttpClientBuilder.blossomClientFor(
    url: String,
    mimeType: String?,
): OkHttpClient =
    when {
        mimeType == null -> okHttpClientForPreview(url)
        mimeType.startsWith("audio/") || mimeType.startsWith("video/") -> okHttpClientForVideo(url)
        mimeType.startsWith("image/") -> okHttpClientForImage(url)
        else -> okHttpClientForPreview(url)
    }

private suspend fun OkHttpClient.headBlob(url: String): BlobAnswer {
    try {
        val request =
            Request
                .Builder()
                .url(url)
                .head()
                .build()

        return newCall(request).executeAsync().use { response ->
            // Only 404 and 410 are the server's own "not here": a 5xx, 429 or auth challenge may pass.
            if (!response.isSuccessful) return@use BlobAnswer.Missing(lasting = response.code == 404 || response.code == 410)

            val size = response.header("Content-Length")?.toLongOrNull()
            val mimeType = response.header("Content-Type")?.toMediaTypeOrNull()?.let { "${it.type}/${it.subtype}" }
            if (size != null && mimeType != null) BlobAnswer.Found(mimeType, size) else BlobAnswer.Missing(lasting = true)
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        // Offline, DNS failure, timeout: says nothing about the server having the file.
        return BlobAnswer.Missing(lasting = false)
    }
}
