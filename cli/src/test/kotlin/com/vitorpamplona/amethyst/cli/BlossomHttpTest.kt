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

import com.vitorpamplona.amethyst.cli.commands.SiteLocator
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** What amy's Blossom clients do on top of its HTTP client. */
class BlossomHttpTest {
    private val a = StubBlossom()

    @AfterTest
    fun cleanup() = a.close()

    // Every name is this machine; `isLocal` then says which of them counts as private.
    private val resolver = Dns { listOf(InetAddress.getByName("127.0.0.1")) }

    private fun OkHttpClient.status(
        url: String,
        put: Boolean = false,
    ) = newCall(
        Request
            .Builder()
            .url(url)
            .apply { if (put) put(ByteArray(1).toRequestBody()) }
            .build(),
    ).execute().use { it.code }

    @Test
    fun aPutWaitsLongerThanAnyOtherRequest() {
        val client = BlossomHttp.client(OkHttpClient.Builder().readTimeout(200, TimeUnit.MILLISECONDS).build())
        a.refuse = { StubBlossom.Refusal(201).also { Thread.sleep(600) } }
        assertEquals(201, client.status("${a.url}/mirror", put = true))
        assertFailsWith<IOException> { client.status("${a.url}/x") }
    }

    @Test
    fun aPublicServerCantRedirectToThisMachine() {
        val port = a.url.substringAfterLast(':')
        val client =
            OkHttpClient
                .Builder()
                .dns(resolver)
                .addNetworkInterceptor(BlossomHttp.privateAddressGuard(emptySet()) { false })
                .build()
        for (target in listOf("http://127.0.0.1:$port/secret", "http://localhost:$port/secret")) {
            a.requests.clear()
            a.refuse = { r -> if (r.path == "/x") StubBlossom.Refusal(302, location = target) else null }
            assertTrue(assertFailsWith<IOException> { client.status("http://cdn.example.com:$port/x") }.message!!.contains("public internet"))
            assertEquals(listOf("/x"), a.requests.map { it.path }, "nothing was sent to $target")
        }
        // To another public name it is followed.
        a.refuse = { r -> if (r.path == "/x") StubBlossom.Refusal(302, location = "http://other.example.com:$port/y") else StubBlossom.Refusal(204) }
        assertEquals(204, client.status("http://cdn.example.com:$port/x"))
    }

    @Test
    fun aPublicNameThatResolvesToThisMachineIsRefusedUnlessTheUserNamedIt() {
        val port = a.url.substringAfterLast(':')
        a.refuse = { StubBlossom.Refusal(204) }
        val strangers = BlossomHttp.strangersClient(OkHttpClient.Builder().dns(resolver).build(), setOf("mine.example.com"))
        assertFailsWith<IOException> { strangers.status("http://cdn.example.com:$port/x") }
        assertEquals(0, a.requests.size)
        assertEquals(204, strangers.status("http://mine.example.com:$port/x"))
    }

    @Test
    fun aSiteCantNameServersOnTheReadersNetwork() {
        val listed = listOf("https://cdn.example.com", "http://192.168.1.1/admin", "http://127.0.0.1:7000", "https://cdn.example.com/x?y=", "not a url")
        assertEquals(listOf("https://cdn.example.com"), SiteLocator.usable(listed, emptyList(), anywhere = false))
        assertEquals(listOf("https://cdn.example.com", "http://127.0.0.1:7000"), SiteLocator.usable(listed, listOf("http://127.0.0.1:7000"), anywhere = false))
        assertEquals(4, SiteLocator.usable(listed, emptyList(), anywhere = true).size)
    }
}
