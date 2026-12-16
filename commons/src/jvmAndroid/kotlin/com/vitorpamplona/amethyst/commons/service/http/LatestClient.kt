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

import okhttp3.OkHttpClient

/**
 * The client for the latest route key (a proxy port, the metered flag), built once per distinct
 * key and handed out until the key changes.
 *
 * A caller must get the client for the route as it is now. A `stateIn` flow of clients only
 * catches up after its collector runs, and not at all without one, so reading its value right
 * after Tor's port appeared handed out the client built before, pointed at the 9050 fallback where
 * nothing listens. Reading through here and keying on the providers' current values cannot lag.
 * Two threads racing on a new key may both build; either client routes the same way, and OkHttp
 * shares the connection pool between them.
 */
internal class LatestClient<K>(
    private val build: (K) -> OkHttpClient,
) {
    private class Built<K>(
        val key: K,
        val client: OkHttpClient,
    )

    @Volatile private var last: Built<K>? = null

    fun get(key: K): OkHttpClient {
        last?.let { if (it.key == key) return it.client }
        return build(key).also { last = Built(key, it) }
    }
}
