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
package com.vitorpamplona.geode.server

import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.UnknownHostException

/**
 * Resolves only to public addresses, so a fetch the relay makes for someone else (a Blossom
 * mirror, the owner's LNURL or mint) can't reach the machine's own services or its provider's
 * metadata endpoint: loopback, private, link-local, CGNAT, multicast and unique-local are
 * dropped. OkHttp skips [Dns] for an IP-address URL, so a client also needs [PublicOnlyGuard]:
 * use [publicOnly], which sets both.
 */
object PublicOnlyDns : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val public = Dns.SYSTEM.lookup(hostname).filter(::isPublic)
        if (public.isEmpty()) throw UnknownHostException("$hostname has no public address")
        return public
    }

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

/**
 * Refuses a request whose connection reached a non-public address. OkHttp asks [PublicOnlyDns]
 * only for host names: a URL written as an IP address, or a redirect to one, is dialed without
 * it. A network interceptor runs on every hop, redirects included, after the connection is made
 * and before anything is sent, so this checks the address actually used.
 */
object PublicOnlyGuard : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val address =
            chain
                .connection()
                ?.route()
                ?.socketAddress
                ?.address
        if (address != null && !PublicOnlyDns.isPublic(address)) {
            throw IOException("${chain.request().url.host} is not a public address")
        }
        return chain.proceed(chain.request())
    }
}

/** Resolves and connects only to public addresses ([PublicOnlyDns], [PublicOnlyGuard]). */
fun OkHttpClient.Builder.publicOnly(): OkHttpClient.Builder = dns(PublicOnlyDns).addNetworkInterceptor(PublicOnlyGuard)
