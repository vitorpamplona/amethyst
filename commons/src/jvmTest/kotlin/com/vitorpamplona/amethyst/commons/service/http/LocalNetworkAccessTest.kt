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
import com.vitorpamplona.amethyst.commons.service.connectivity.firstBlockedHost
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.UnknownHostException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LocalNetworkAccessTest {
    private val noLinks = { emptyList<LinkPrefix>() }

    private fun ip(literal: String): InetAddress = InetAddress.getByName(literal)

    private fun socket(literal: String) = InetSocketAddress(ip(literal), 443)

    @AfterTest
    fun reset() {
        LocalNetworkAccess.isBlockedByPlatform = { false }
        LocalNetworkAccess.clear()
    }

    @Test
    fun privateAndLinkLocalRangesAreLocal() {
        listOf("10.0.0.5", "172.16.0.1", "172.31.255.254", "192.168.1.10", "169.254.1.1", "fd00::1", "fe80::1").forEach {
            assertTrue(ip(it).isOnLocalNetwork(noLinks), it)
        }
    }

    @Test
    fun loopbackAndPublicAddressesAreNotLocal() {
        listOf("127.0.0.1", "::1", "8.8.8.8", "172.32.0.1", "2606:4700:4700::1111").forEach {
            assertFalse(ip(it).isOnLocalNetwork(noLinks), it)
        }
    }

    // Measured on a Pixel 9a (Android 17): the OS also drops a public-range address that sits
    // on the Wi-Fi's own prefix, so the device's links count too.
    @Test
    fun anAddressOnOneOfTheDevicesLinksIsLocal() {
        val wifi = { listOf(LinkPrefix(ip("2001:db8:1:2::8b").address, 64), LinkPrefix(ip("100.64.3.7").address, 22)) }

        assertTrue(ip("2001:db8:1:2::83").isOnLocalNetwork(wifi))
        assertTrue(ip("100.64.1.9").isOnLocalNetwork(wifi))
        assertFalse(ip("2001:db8:1:3::1").isOnLocalNetwork(wifi))
        assertFalse(ip("100.64.4.1").isOnLocalNetwork(wifi))
    }

    @Test
    fun aPrefixThatEndsInsideAByteAbove127IsCompared() {
        val link = { listOf(LinkPrefix(ip("100.64.200.1").address, 20)) }

        assertTrue(ip("100.64.207.9").isOnLocalNetwork(link))
        assertFalse(ip("100.64.208.1").isOnLocalNetwork(link))
    }

    // Images at LAN addresses in other people's notes fail the same way and are recorded too.
    @Test
    fun aFullSetStillTakesTheUsersOwnHost() {
        LocalNetworkAccess.isBlockedByPlatform = { true }
        repeat(100) { LocalNetworkAccess.onConnectFailed("10.9.0.$it", socket("10.9.0.$it"), Proxy.NO_PROXY, noLinks) }

        LocalNetworkAccess.onConnectFailed("relay.home.example", socket("10.0.0.5"), Proxy.NO_PROXY, noLinks)

        assertTrue("relay.home.example" in LocalNetworkAccess.blockedHosts.value)
        assertTrue(LocalNetworkAccess.blockedHosts.value.size < 100)
    }

    @Test
    fun aFailureToReadTheInterfacesDoesNotEscapeIntoTheConnection() {
        LocalNetworkAccess.isBlockedByPlatform = { true }

        LocalNetworkAccess.onConnectFailed("relay.example.com", socket("8.8.8.8"), Proxy.NO_PROXY) { error("no interfaces") }

        assertTrue(LocalNetworkAccess.blockedHosts.value.isEmpty())
    }

    @Test
    fun aFailedLanConnectIsRecordedWhileThePlatformBlocksItUntilCleared() {
        LocalNetworkAccess.isBlockedByPlatform = { true }

        LocalNetworkAccess.onConnectFailed("relay.home.example", socket("10.0.0.5"), Proxy.NO_PROXY, noLinks)
        assertEquals(setOf("relay.home.example"), LocalNetworkAccess.blockedHosts.value)

        LocalNetworkAccess.clear()
        assertTrue(LocalNetworkAccess.blockedHosts.value.isEmpty())
    }

    @Test
    fun nothingIsRecordedWhenThePermissionIsNotTheProblem() {
        LocalNetworkAccess.onConnectFailed("relay.home.example", socket("10.0.0.5"), Proxy.NO_PROXY, noLinks)

        assertTrue(LocalNetworkAccess.blockedHosts.value.isEmpty())
    }

    @Test
    fun publicAndProxiedFailuresAreNotRecorded() {
        LocalNetworkAccess.isBlockedByPlatform = { true }
        val tor = Proxy(Proxy.Type.SOCKS, InetSocketAddress(ip("127.0.0.1"), 9050))

        LocalNetworkAccess.onConnectFailed("relay.example.com", socket("8.8.8.8"), Proxy.NO_PROXY, noLinks)
        LocalNetworkAccess.onConnectFailed("relay.home.example", socket("10.0.0.5"), tor, noLinks)

        assertTrue(LocalNetworkAccess.blockedHosts.value.isEmpty())
    }

    private val home = RelayUrlNormalizer.normalizeOrNull("wss://relay.home.example")!!
    private val direct = { _: NormalizedRelayUrl -> false }

    @Test
    fun aRelayThatResolvesToTheLanIsRecordedWhenItsSocketCannotOpen() {
        LocalNetworkAccess.isBlockedByPlatform = { true }

        LocalNetworkAccess.onRelayConnectFailed(home, { listOf(ip("10.0.0.5")) }, direct, noLinks)

        assertEquals(setOf("relay.home.example"), LocalNetworkAccess.blockedHosts.value)
    }

    @Test
    fun aRelayOnTheInternetBehindAProxyOrWithoutAnAddressIsNotRecorded() {
        LocalNetworkAccess.isBlockedByPlatform = { true }

        LocalNetworkAccess.onRelayConnectFailed(home, { listOf(ip("8.8.8.8")) }, direct, noLinks)
        LocalNetworkAccess.onRelayConnectFailed(home, { listOf(ip("10.0.0.5")) }, { true }, noLinks)
        LocalNetworkAccess.onRelayConnectFailed(home, { throw UnknownHostException(it) }, direct, noLinks)
        LocalNetworkAccess.onRelayConnectFailed(home, { error("resolver broke") }, direct, noLinks)

        assertTrue(LocalNetworkAccess.blockedHosts.value.isEmpty())
    }

    @Test
    fun onlyAHostTheUserConfiguredIsReported() {
        LocalNetworkAccess.isBlockedByPlatform = { true }
        LocalNetworkAccess.onConnectFailed("relay.home.example", socket("10.0.0.5"), Proxy.NO_PROXY, noLinks)
        LocalNetworkAccess.onConnectFailed("fd00::7", socket("fd00::7"), Proxy.NO_PROXY, noLinks)
        val blocked = LocalNetworkAccess.blockedHosts.value

        assertEquals("relay.home.example", firstBlockedHost(blocked, listOf("wss://relay.damus.io/", "wss://Relay.Home.Example/")))
        assertEquals("fd00::7", firstBlockedHost(blocked, listOf("http://[fd00::7]:3355")))
        // A stranger's relay list or a note's image URL must not be able to raise the prompt.
        assertNull(firstBlockedHost(blocked, listOf("wss://relay.damus.io/", "https://blossom.example.com")))
    }
}
