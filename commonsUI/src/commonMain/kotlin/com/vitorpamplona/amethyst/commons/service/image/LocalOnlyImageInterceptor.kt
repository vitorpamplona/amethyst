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
import coil3.request.ErrorResult
import coil3.request.ImageResult
import com.vitorpamplona.amethyst.commons.account.startup.LocalOnlyNetwork
import okio.IOException

/**
 * Ends an image request before it is fetched when a local-only run ([LocalOnlyNetwork]) can't reach
 * its host: the HTTP gate would only refuse it, after the request had been made and logged. The
 * image shows its error placeholder. Off (every request proceeds) outside a local-only run.
 */
object LocalOnlyImageInterceptor : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val request = chain.request
        if (isUnreachableImage(request.data)) {
            return ErrorResult(null, request, IOException("Local-only run: ${request.data} is not reachable"))
        }
        return chain.proceed()
    }
}

/** True when [data] is an http(s) URL a local-only run may not reach; never for local or inline data. */
internal fun isUnreachableImage(data: Any?): Boolean {
    if (!LocalOnlyNetwork.isOn) return false
    val url =
        when (data) {
            is String -> data
            is Uri -> data.toString()
            else -> return false
        }
    if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) return false
    return !LocalOnlyNetwork.allowsUrl(url)
}
