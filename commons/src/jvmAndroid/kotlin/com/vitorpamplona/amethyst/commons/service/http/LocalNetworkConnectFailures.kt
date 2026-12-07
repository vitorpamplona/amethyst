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
import com.vitorpamplona.amethyst.commons.service.connectivity.urlHostOrNull
import com.vitorpamplona.quartz.nip01Core.relay.client.listeners.RelayConnectionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.IRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.utils.Ipv4
import com.vitorpamplona.quartz.utils.Ipv6
import com.vitorpamplona.quartz.utils.Log
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Proxy
import java.net.UnknownHostException

/** One address of one of the device's network interfaces, with the length of its prefix. */
internal class LinkPrefix(
    val address: ByteArray,
    val prefixLength: Int,
)

/**
 * Tells [LocalNetworkAccess] about relays whose socket could not be opened.
 *
 * OkHttp runs every WebSocket call with `EventListener.NONE` (`RealWebSocket.connect`), so a
 * relay's failed connect never reaches `connectFailed`: the client's own listener is the only
 * place that hears of it. It knows the URL but not the address the connect went to, hence
 * [resolve], which the app points at the DNS cache the dial has just used.
 */
class LocalNetworkRelayWatcher(
    private val resolve: (host: String) -> List<InetAddress>,
    private val isProxied: (NormalizedRelayUrl) -> Boolean,
) : RelayConnectionListener {
    override fun onCannotConnect(
        relay: IRelayClient,
        errorMessage: String,
    ) = LocalNetworkAccess.onRelayConnectFailed(relay.url, resolve, isProxied)
}

internal fun LocalNetworkAccess.onRelayConnectFailed(
    relay: NormalizedRelayUrl,
    resolve: (host: String) -> List<InetAddress>,
    isProxied: (NormalizedRelayUrl) -> Boolean,
    links: () -> List<LinkPrefix> = ::deviceLinkPrefixes,
) {
    try {
        if (!isBlockedByPlatform() || isProxied(relay)) return
        val host = urlHostOrNull(relay.url) ?: return
        if (resolve(host).any { it.isOnLocalNetwork(links) }) reportBlocked(host)
    } catch (_: UnknownHostException) {
        // The name does not resolve: whatever stopped this relay, it was not the permission.
    } catch (e: Exception) {
        // This runs in the relay client's failure callback, which must not throw.
        Log.w("LocalNetworkAccess", "Could not tell whether ${relay.url} is on the local network", e)
    }
}

/**
 * Reports a failed connect to [LocalNetworkAccess] when the OS is dropping local-network
 * traffic and [address] is on the local network. Called from OkHttp's `connectFailed`, so it
 * costs nothing while connections succeed, and one lambda call when the permission is granted
 * or the OS has no such protection. Relay sockets never get here: see
 * [LocalNetworkRelayWatcher].
 */
internal fun LocalNetworkAccess.onConnectFailed(
    host: String,
    address: InetSocketAddress,
    proxy: Proxy,
    links: () -> List<LinkPrefix> = ::deviceLinkPrefixes,
) {
    // Through a proxy the socket goes to the proxy, which is on this device.
    if (proxy.type() != Proxy.Type.DIRECT) return
    try {
        if (!isBlockedByPlatform()) return
        val ip = address.address ?: return
        if (ip.isOnLocalNetwork(links)) reportBlocked(host)
    } catch (e: Exception) {
        // This runs inside OkHttp's connect: an exception here would replace the connect's own
        // IOException, and OkHttp rethrows anything else on its dispatcher thread.
        Log.w("LocalNetworkAccess", "Could not tell whether $host is on the local network", e)
    }
}

private fun LocalNetworkAccess.reportBlocked(host: String) {
    if (report(host)) {
        Log.w("LocalNetworkAccess") { "Connect to $host failed and the local network permission is missing" }
    }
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
// fail within the same second, and one reading serves nearly all of them: the threads that
// find the snapshot stale at the same instant each read once, which is harmless.
private const val LINK_SNAPSHOT_TTL_NANOS = 10_000_000_000L

@Volatile
private var linkSnapshot: LinkSnapshot? = null

/** The prefixes of every interface that is up, loopback aside, at most ten seconds old. */
internal fun deviceLinkPrefixes(): List<LinkPrefix> {
    val now = System.nanoTime()
    linkSnapshot?.let { if (now - it.readAtNanos < LINK_SNAPSHOT_TTL_NANOS) return it.prefixes }
    return readDeviceLinkPrefixes().also { linkSnapshot = LinkSnapshot(now, it) }
}

/** Throws what `NetworkInterface` throws; the two `on…ConnectFailed` callers catch it. */
private fun readDeviceLinkPrefixes(): List<LinkPrefix> =
    NetworkInterface
        .getNetworkInterfaces()
        ?.asSequence()
        .orEmpty()
        .filter { it.isUp && !it.isLoopback }
        .flatMap { it.interfaceAddresses }
        .map { LinkPrefix(it.address.address, it.networkPrefixLength.toInt()) }
        .toList()
