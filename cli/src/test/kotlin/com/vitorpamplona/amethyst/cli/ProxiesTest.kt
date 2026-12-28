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

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.DataInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProxiesTest {
    private fun env(vararg values: Pair<String, String>): (String) -> String? = values.toMap()::get

    private fun ProxyEnv.of(url: String) = select(URI(url)).single().let { if (it.type() == Proxy.Type.DIRECT) "direct" else "${it.type()} ${it.address()}".replace("/<unresolved>", "") }

    @Test
    fun eachSchemeHasItsVariableAndLoopbackHasNone() {
        val proxies = ProxyEnv.of(env("HTTP_PROXY" to "http://p1.test:1", "https_proxy" to "p2.test:2"))!!
        assertEquals("HTTP p1.test:1", proxies.of("http://a.test/"))
        assertEquals("HTTP p2.test:2", proxies.of("https://a.test/"))
        assertEquals("HTTP p2.test:2", proxies.of("wss://a.test/"))
        for (host in listOf("localhost", "x.localhost", "127.0.0.1", "127.9.9.9", "[::1]")) assertEquals("direct", proxies.of("https://$host:8/"), host)
        assertNull(ProxyEnv.of(env("HTTP_PROXY" to " ", "NO_PROXY" to "x")))
        assertEquals("SOCKS", ProxyEnv.of(env("ALL_PROXY" to "socks5h://127.0.0.1:9050"))!!.of("https://a.test/").substringBefore(' '))
    }

    @Test
    fun noProxyFollowsGosRules() {
        fun covers(
            list: String,
            host: String,
            port: Int = 443,
        ) = NoProxy(list).covers(host, port)
        assertTrue(covers("*", "x.test"))
        assertTrue(covers("a.test, b.test", "b.test"))
        assertTrue(covers("B.test", "x.b.test"))
        assertFalse(covers("b.test", "ab.test"))
        assertFalse(covers(".b.test", "b.test"))
        assertTrue(covers(".b.test", "x.b.test"))
        assertTrue(covers("*.b.test", "x.b.test"))
        assertTrue(covers("b.test:443", "b.test", 443))
        assertFalse(covers("b.test:443", "b.test", 80))
        assertTrue(covers("10.0.0.0/8", "10.200.3.4"))
        assertFalse(covers("10.0.0.0/8", "11.0.0.1"))
        assertFalse(covers("10.0.0.0/8", "10.test"))
        assertTrue(covers("192.168.1.1", "192.168.1.1"))
        assertFalse(covers("192.168.1.1", "192.168.1.10"))
        assertTrue(covers("192.168.1.1:80", "192.168.1.1", 80))
        assertTrue(covers("fd00::/8", "fd12::1"))
        assertFalse(covers("::/0", "10.0.0.1"))
        assertTrue(covers("[fd12::1]:443", "fd12::1"))
    }

    @Test
    fun aBadProxyIsNamedAndItsPasswordIsNot() {
        for (value in listOf("https://bob:hunter2@p.test", "socks4://bob:hunter2@p.test", "http://bob:hunter2@", "http://bob:hunter2@p.test:99999", "http://bob hunter2")) {
            val e = assertFailsWith<BadArgs>(value) { ProxyEnv.of(env("HTTPS_PROXY" to value)) }
            assertContains(e.message.orEmpty(), "HTTPS_PROXY")
            assertFalse("hunter2" in e.message.orEmpty())
        }
        assertEquals(2, amy("--proxy", "ftp://x", "decode", "npub1gcxzte5zlkncx26j68ez60fzkvtkm9e0vrwdcvsjakxf9mu9qewqlfnj5z").exit)
        assertEquals(0, amy("--proxy", "none", "decode", "npub1gcxzte5zlkncx26j68ez60fzkvtkm9e0vrwdcvsjakxf9mu9qewqlfnj5z").exit)
    }

    /** A proxy that serves everything itself, so no test needs a name to resolve. It records who asked for what. */
    private class StubProxy(
        val answer: (target: String) -> String,
    ) : AutoCloseable {
        val seen = CopyOnWriteArrayList<String>()
        private val socket = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
        val port = socket.localPort

        init {
            thread(isDaemon = true) {
                while (!socket.isClosed) {
                    val client = runCatching { socket.accept() }.getOrNull() ?: break
                    thread(isDaemon = true) { client.use(::serve) }
                }
            }
        }

        private fun serve(client: Socket) {
            val input = DataInputStream(client.getInputStream())
            val first = input.readUnsignedByte()
            if (first == 5) return socks(client, input)
            respond(client, input, first.toChar().toString())
        }

        private fun respond(
            client: Socket,
            input: DataInputStream,
            start: String,
        ) {
            val head = StringBuilder(start)
            while (!head.endsWith("\r\n\r\n")) head.append(input.readByte().toInt().toChar())
            val login = head.lines().firstOrNull { it.startsWith("Proxy-Authorization") }.orEmpty()
            seen += (head.lines().first() + " " + login).trim()
            client.getOutputStream().write(answer(head.lines().first()).encodeToByteArray())
            client.getOutputStream().flush()
        }

        private fun socks(
            client: Socket,
            input: DataInputStream,
        ) {
            input.skipNBytes(input.readUnsignedByte().toLong())
            client.getOutputStream().write(byteArrayOf(5, 2))
            input.readUnsignedByte()
            val user = String(input.readNBytes(input.readUnsignedByte()))
            val password = String(input.readNBytes(input.readUnsignedByte()))
            client.getOutputStream().write(byteArrayOf(1, 0))
            input.skipNBytes(3)
            // 3: a name, still unresolved.
            val type = input.readUnsignedByte()
            val name = if (type == 3) String(input.readNBytes(input.readUnsignedByte())) else "type $type".also { input.readNBytes(if (type == 1) 4 else 16) }
            input.skipNBytes(2)
            seen += "socks $user:$password $name"
            client.getOutputStream().write(byteArrayOf(5, 0, 0, 1, 0, 0, 0, 0, 0, 0))
            respond(client, input, "")
        }

        override fun close() = socket.close()
    }

    private val ok = "HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nhi"

    private fun get(
        client: OkHttpClient,
        url: String,
    ) = client.newCall(Request.Builder().url(url).build()).execute().use { "${it.code} ${it.body.string()}" }

    private fun clientOf(proxies: ProxyEnv?) = OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS).also { Proxies.install(it, proxies) }

    @Test
    fun anHttpProxyGetsTheRequestAndItsLogin() {
        StubProxy { ok }.use { proxy ->
            var asked = 0
            val login = StubProxy { if (asked++ == 0) "HTTP/1.1 407 Login\r\nProxy-Authenticate: Basic realm=\"x\"\r\nContent-Length: 0\r\nConnection: close\r\n\r\n" else ok }
            assertEquals("200 hi", get(clientOf(ProxyEnv.of(env("HTTP_PROXY" to "http://127.0.0.1:${proxy.port}"))).build(), "http://no-such-host.test/x"))
            assertEquals(listOf("GET http://no-such-host.test/x HTTP/1.1"), proxy.seen.toList())
            login.use {
                assertEquals("200 hi", get(clientOf(ProxyEnv.of(env("HTTP_PROXY" to "http://bob:p%40ss+1@127.0.0.1:${it.port}"))).build(), "http://no-such-host.test/x"))
                assertEquals("bob:p@ss+1", String(Base64.getDecoder().decode(it.seen.last().substringAfter("Basic "))))
            }
        }
    }

    @Test
    fun aSocksProxyResolvesTheNameAndGetsItsLogin() {
        StubProxy { ok }.use { proxy ->
            assertEquals("200 hi", get(clientOf(ProxyEnv.of(env("ALL_PROXY" to "socks5://bob:pw@127.0.0.1:${proxy.port}"))).build(), "http://no-such-host.test/x"))
            assertEquals("socks bob:pw no-such-host.test", proxy.seen.first())
        }
    }

    @Test
    fun aProxyThatIsDownIsAnErrorAndNotADirectConnection() {
        StubBlossom().use { origin ->
            val closed = ServerSocket(0).use { it.localPort }
            // The origin is up and reachable, under a name that is no loopback to the rules.
            val url = origin.url.replace("127.0.0.1", "0.0.0.0")
            assertFailsWith<IOException> { get(clientOf(ProxyEnv.of(env("ALL_PROXY" to "http://127.0.0.1:$closed"))).build(), url) }
            assertEquals(0, origin.requests.size)
        }
    }

    @Test
    fun theGuardJudgesARedirectBehindAProxy() {
        StubProxy { ok }.use { proxy ->
            StubBlossom().use { origin ->
                origin.refuse = { StubBlossom.Refusal(302, location = "http://1.1.1.1/leak") }
                val builder = OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS)
                LocalOnly.guard(builder, ProxyEnv.of(env("ALL_PROXY" to "http://127.0.0.1:${proxy.port}")))
                val e = assertFailsWith<IOException> { get(builder.build(), origin.url) }
                assertContains(e.message.orEmpty(), LocalOnly.ENV)
                assertEquals(emptyList(), proxy.seen.toList(), "nothing about 1.1.1.1 may reach the proxy")
                assertEquals(1, origin.requests.size)
            }
        }
    }

    @Test
    fun theGuardLetsAProxyCarryOnlyNamedHosts() {
        StubProxy { ok }.use { proxy ->
            val builder = OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS)
            LocalOnly.guard(builder, ProxyEnv.of(env("ALL_PROXY" to "http://127.0.0.1:${proxy.port}")), named = setOf("named.test"))
            assertEquals("200 hi", get(builder.build(), "http://named.test/x"))
            assertEquals(1, proxy.seen.size)
            assertFailsWith<IOException> { get(builder.build(), "http://1.1.1.1/x") }
            assertEquals(1, proxy.seen.size)
        }
    }

    @Test
    fun curlGetsTheSameProxiesAsAmy() {
        val environment = mutableMapOf("HTTP_PROXY" to "http://old", "ALL_PROXY" to "socks5://tor", "NO_PROXY" to "x", "HOME" to "/h")
        try {
            Proxies.applyTo(environment)
            assertEquals("http://old", environment["http_proxy"], "curl reads only the lower-case name")
            assertEquals("socks5h://tor", environment["ALL_PROXY"], "the proxy resolves the names")
            assertEquals("x,localhost,127.0.0.1,::1", environment["no_proxy"])
            Proxies.flag = "socks5://p.test:1"
            Proxies.applyTo(environment)
            assertEquals(mapOf("HOME" to "/h", "all_proxy" to "socks5h://p.test:1", "no_proxy" to "localhost,127.0.0.1,::1"), environment)
            Proxies.flag = "none"
            Proxies.applyTo(environment)
            assertEquals(mapOf("HOME" to "/h"), environment)
        } finally {
            Proxies.flag = null
        }
    }
}
