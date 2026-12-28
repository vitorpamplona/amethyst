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
package com.vitorpamplona.amethyst.cli

import com.vitorpamplona.amethyst.commons.service.upload.PartialFiles
import com.vitorpamplona.amethyst.commons.service.upload.isPublicBlossomServer
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** What amy's Blossom clients add to its one HTTP client. */
internal object BlossomHttp {
    /**
     * How long a server may think about a `PUT`. A `/mirror` answers once the server has fetched the blob, and
     * a `/media` once it has transcoded it: OkHttp's 10 seconds of silence are too few for both.
     */
    const val PUT_TIMEOUT_MINUTES = 10

    /** One shutdown hook a process, whatever the number of clients: Ctrl-C leaves no half a download behind. */
    private val cleansUpOnExit = AtomicBoolean()

    fun client(okhttp: OkHttpClient): OkHttpClient {
        if (cleansUpOnExit.compareAndSet(false, true)) Runtime.getRuntime().addShutdownHook(Thread { PartialFiles.shared.deleteAll() })
        return okhttp
            .newBuilder()
            .addInterceptor { chain ->
                val patient = if (chain.request().method == "PUT") chain.withReadTimeout(PUT_TIMEOUT_MINUTES, TimeUnit.MINUTES) else chain
                patient.proceed(chain.request())
            }.build()
    }

    /**
     * [okhttp] for the servers a stranger's site manifest names: what a public server answers must not send
     * the next request to this machine or its network, neither by a redirect nor by a name that resolves to
     * a private address. A server the user gave themselves ([trusted] hosts) may do both.
     */
    fun strangersClient(
        okhttp: OkHttpClient,
        trusted: Set<String>,
    ): OkHttpClient = okhttp.newBuilder().addNetworkInterceptor(privateAddressGuard(trusted, LocalOnly::isLocalAddress)).build()

    /** Runs once connected and before the request is written, for every hop. [isLocal] is a test seam. */
    fun privateAddressGuard(
        trusted: Set<String>,
        isLocal: (InetAddress) -> Boolean,
    ) = Interceptor { chain ->
        val asked = chain.call().request().url
        if (asked.host !in trusted) {
            val url = chain.request().url
            val route = chain.connection()?.route()
            // Behind a proxy the address is the proxy's: only the name is left to judge.
            val address = route?.takeIf { it.proxy.type() == Proxy.Type.DIRECT }?.socketAddress?.address
            if (!isPublicBlossomServer("${url.scheme}://${url.host.asUrlHost()}/") || (address != null && isLocal(address))) {
                throw IOException("refusing to reach ${url.host}, which is not on the public internet")
            }
        }
        chain.proceed(chain.request())
    }

    private fun String.asUrlHost() = if (':' in this) "[$this]" else this
}
