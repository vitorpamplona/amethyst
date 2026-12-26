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
package com.vitorpamplona.amethyst.commons.service.http

import com.vitorpamplona.amethyst.commons.account.startup.LocalOnlyNetwork
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/**
 * Refuses any request to a host [LocalOnlyNetwork] does not allow, before it leaves the process:
 * a local-only test run's HTTP (images, previews, NIP-05, NIP-11, uploads) stays on its relays'
 * hosts and loopback. As an application interceptor it sees every call; as a network interceptor it
 * also stops a redirect to another host from being sent. Passes everything when the gate is off.
 */
object LocalOnlyInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val url = chain.request().url
        if (!LocalOnlyNetwork.allowsHost(url.host)) {
            throw IOException("Local-only run: ${url.host} is not one of the local relays' hosts")
        }
        return chain.proceed(chain.request())
    }
}
