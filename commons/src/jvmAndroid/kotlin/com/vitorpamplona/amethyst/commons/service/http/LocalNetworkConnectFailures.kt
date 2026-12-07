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

import com.vitorpamplona.amethyst.commons.service.connectivity.LocalNetworkAccess
import com.vitorpamplona.quartz.utils.Ipv4
import com.vitorpamplona.quartz.utils.Ipv6
import com.vitorpamplona.quartz.utils.Log
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Proxy
import java.net.SocketException

/** One address of one of the device's network interfaces, with the length of its prefix. */
internal class LinkPrefix(
    val address: ByteArray,
    val prefixLength: Int,
)

/**
 * Reports a failed connect to [LocalNetworkAccess] when the OS is dropping local-network
 * traffic and [address] is on the local network. Called from OkHttp's `connectFailed`, so it
 * costs nothing while connections succeed, and one lambda call when the permission is granted
 * or the OS has no such protection.
 */
internal fun LocalNetworkAccess.onConnectFailed(
    host: String,
    address: InetSocketAddress,
    proxy: Proxy,
    links: () -> List<LinkPrefix> = ::deviceLinkPrefixes,
) {
    // Through a proxy the socket goes to the proxy, which is on this device.
    if (proxy.type() != Proxy.Type.DIRECT) return
    if (!isBlockedByPlatform()) return
    val ip = address.address ?: return
    if (!ip.isOnLocalNetwork(links)) return
    Log.w("LocalNetworkAccess") { "Connect to $host failed and the local network permission is missing" }
    report(host)
}

/**
 * What Android 17 treats as the local network: the private and link-local ranges, plus any
 * address on a link the device is attached to. The second part is measured, not documented: a
 * Pixel 9a without the permission could not reach a `2001:…` address on its own Wi-Fi prefix
 * while a public one answered. Loopback is never blocked.
 */
internal fun InetAddress.isOnLocalNetwork(links: () -> List<LinkPrefix> = ::deviceLinkPrefixes): Boolean {
    if (isLoopbackAddress) return false
    val bytes = address
    val isPrivateRange =
        when (bytes.size) {
            4 -> isLanIpv4(bytes)
            else -> Ipv6.embeddedIpv4(bytes)?.let(::isLanIpv4) ?: (Ipv6.isUniqueLocal(bytes) || Ipv6.isLinkLocal(bytes))
        }
    return isPrivateRange || links().any { it.contains(bytes) }
}

private fun isLanIpv4(bytes: ByteArray) = Ipv4.isPrivate(bytes) || Ipv4.isLinkLocal(bytes)

private fun LinkPrefix.contains(other: ByteArray): Boolean {
    if (other.size != address.size || prefixLength !in 1..address.size * 8) return false
    val wholeBytes = prefixLength / 8
    for (i in 0 until wholeBytes) {
        if (address[i] != other[i]) return false
    }
    val remainingBits = prefixLength % 8
    if (remainingBits == 0) return true
    val mask = (0xFF shl (8 - remainingBits)) and 0xFF
    return (address[wholeBytes].toInt() and mask) == (other[wholeBytes].toInt() and mask)
}

private class LinkSnapshot(
    val readAtNanos: Long,
    val prefixes: List<LinkPrefix>,
)

// Reading the interfaces costs a few syscalls each. When a network drops, hundreds of relays
// fail within the same second, so one reading serves them all.
private const val LINK_SNAPSHOT_TTL_NANOS = 10_000_000_000L

@Volatile
private var linkSnapshot: LinkSnapshot? = null

/** The prefixes of every interface that is up, loopback aside, at most ten seconds old. */
internal fun deviceLinkPrefixes(): List<LinkPrefix> {
    val now = System.nanoTime()
    linkSnapshot?.let { if (now - it.readAtNanos < LINK_SNAPSHOT_TTL_NANOS) return it.prefixes }
    return readDeviceLinkPrefixes().also { linkSnapshot = LinkSnapshot(now, it) }
}

/** Empty if the interfaces cannot be read. */
private fun readDeviceLinkPrefixes(): List<LinkPrefix> =
    try {
        NetworkInterface
            .getNetworkInterfaces()
            ?.asSequence()
            .orEmpty()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.interfaceAddresses }
            .map { LinkPrefix(it.address.address, it.networkPrefixLength.toInt()) }
            .toList()
    } catch (e: SocketException) {
        Log.w("LocalNetworkAccess", "Could not read the network interfaces", e)
        emptyList()
    }
