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
package com.vitorpamplona.amethyst.commons.hosting

/**
 * The HTTP a hosting provider's API needs: JSON requests with a bearer token. Each platform
 * supplies one (OkHttp on Android and the JVM, Ktor on iOS). Throws on a transport failure; an
 * HTTP error status is a [HostingHttpResponse].
 */
interface HostingHttp {
    suspend fun request(
        method: String,
        url: String,
        jsonBody: String? = null,
        headers: Map<String, String> = emptyMap(),
    ): HostingHttpResponse

    /** Form-encoded POST, for OAuth token endpoints. */
    suspend fun postForm(
        url: String,
        fields: Map<String, String>,
    ): HostingHttpResponse

    /** For hosts (previews, tests) that never reach the network. */
    object Unsupported : HostingHttp {
        override suspend fun request(
            method: String,
            url: String,
            jsonBody: String?,
            headers: Map<String, String>,
        ): HostingHttpResponse = throw UnsupportedOperationException("No HTTP on this platform")

        override suspend fun postForm(
            url: String,
            fields: Map<String, String>,
        ): HostingHttpResponse = throw UnsupportedOperationException("No HTTP on this platform")
    }

    companion object {
        /** Provider answers are small JSON; a misbehaving endpoint must not stream the app out of memory. */
        const val MAX_BODY_BYTES = 4L * 1024 * 1024
    }
}

/** A provider answer past [HostingHttp.MAX_BODY_BYTES], cut off before it could fill the app's memory. */
class ResponseTooLargeException(
    url: String,
) : Exception("$url answered with more than ${HostingHttp.MAX_BODY_BYTES} bytes")

class HostingHttpResponse(
    val status: Int,
    val body: String,
    /** Response headers, names in lower case; the first value of each. */
    val headers: Map<String, String> = emptyMap(),
) {
    val isSuccessful: Boolean get() = status in 200..299
}
