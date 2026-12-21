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
package com.vitorpamplona.geode.blossom

import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.Proxy
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * Fetches a blob for a mirror request (BUD-04, BUD-13) from the public internet only. Every
 * address a name resolves to, redirects included, must be public: loopback, private, link-local,
 * CGNAT, multicast and unique-local are refused, so a mirror request can't reach the machine's own
 * services or its provider's metadata endpoint. OkHttp connects only to what [Dns] returns, so
 * the check covers the address actually dialled.
 */
class BlobFetcher(
    allowPrivate: Boolean = false,
) {
    private val client =
        OkHttpClient
            .Builder()
            .proxy(Proxy.NO_PROXY)
            .dns(if (allowPrivate) Dns.SYSTEM else PublicOnlyDns)
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()

    sealed interface Result {
        class Failed(
            val reason: String,
        ) : Result

        class Body(
            val stream: InputStream,
            val type: String?,
            private val response: Response,
        ) : Result,
            Closeable {
            override fun close() = response.close()
        }
    }

    /** Blocking: call it on an IO dispatcher. */
    fun fetch(url: String): Result {
        if (!url.startsWith("https://") && !url.startsWith("http://")) return Result.Failed("only http and https sources")
        val request =
            try {
                Request
                    .Builder()
                    .url(url)
                    .get()
                    .build()
            } catch (_: IllegalArgumentException) {
                return Result.Failed("$url is not a URL")
            }
        val response =
            try {
                client.newCall(request).execute()
            } catch (e: IOException) {
                return Result.Failed("$url: ${e.message ?: e::class.simpleName}")
            }
        if (!response.isSuccessful) {
            response.close()
            return Result.Failed("$url answered ${response.code}")
        }
        return Result.Body(response.body.byteStream(), response.header("Content-Type"), response)
    }

    private object PublicOnlyDns : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val all = Dns.SYSTEM.lookup(hostname)
            val public = all.filter(::isPublic)
            if (public.isEmpty()) throw UnknownHostException("$hostname has no public address")
            return public
        }
    }

    companion object {
        fun isPublic(address: InetAddress): Boolean {
            if (address.isLoopbackAddress || address.isAnyLocalAddress || address.isLinkLocalAddress ||
                address.isSiteLocalAddress || address.isMulticastAddress
            ) {
                return false
            }
            val b = address.address
            return when (address) {
                is Inet4Address -> {
                    val first = b[0].toInt() and 0xff
                    val second = b[1].toInt() and 0xff
                    // 0/8, 100.64/10 (CGNAT), 192.0.0/24, 198.18/15 (benchmarking), 240/4.
                    !(
                        first == 0 || (first == 100 && second in 64..127) || (first == 192 && second == 0 && (b[2].toInt() and 0xff) == 0) ||
                            (first == 198 && second in 18..19) || first >= 240
                    )
                }

                is Inet6Address -> {
                    val first = b[0].toInt() and 0xff
                    // fc00::/7 unique-local; an IPv4-mapped address is judged as its IPv4.
                    if ((first and 0xfe) == 0xfc) return false
                    val mapped = b.take(10).all { it.toInt() == 0 } && (b[10].toInt() and 0xff) == 0xff && (b[11].toInt() and 0xff) == 0xff
                    if (mapped) isPublic(InetAddress.getByAddress(b.copyOfRange(12, 16))) else true
                }

                else -> {
                    false
                }
            }
        }
    }
}
