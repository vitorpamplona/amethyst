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
package com.vitorpamplona.amethyst.commons.relays.nip11RelayInfo

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.fail

/** [KtorNip11Transport], iOS's NIP-11 transport, against a mock server, through the shared fetcher. */
class KtorNip11TransportTest {
    private val relay = NormalizedRelayUrl("wss://relay.example.com/")

    @Test
    fun asksWithTheNostrJsonAcceptOnTheRelaysOwnClient() =
        runTest {
            var accept: String? = null
            var url: String? = null
            var clientFor: NormalizedRelayUrl? = null
            val engine =
                MockEngine { request ->
                    accept = request.headers[HttpHeaders.Accept]
                    url = request.url.toString()
                    respond("""{"name":"Example","self":"aabb"}""", HttpStatusCode.OK)
                }
            val cache =
                Nip11CachedRetriever { r: NormalizedRelayUrl ->
                    clientFor = r
                    HttpClient(engine)
                }

            var name: String? = null
            cache.loadRelayInfo(relay, onInfo = { name = it.name }, onError = { _, code, _ -> fail("unexpected $code") })

            assertEquals("Example", name)
            assertEquals("aabb", cache.getFromCache(relay).self)
            assertEquals("application/nostr+json", accept)
            assertEquals("https://relay.example.com/", url)
            assertEquals(relay, clientFor)
        }

    @Test
    fun aUrlOkHttpAcceptsIsAsked() =
        runTest {
            val hosts = mutableListOf<String>()
            val transport =
                KtorNip11Transport {
                    HttpClient(
                        MockEngine { request ->
                            hosts += request.url.host
                            respond("{}", HttpStatusCode.OK)
                        },
                    )
                }

            listOf("HTTPS://relay.example.com/", "https:///nohost").forEach { url ->
                transport.get(relay, url, HttpNip11Fetcher.ACCEPT)
            }
            assertEquals(listOf("relay.example.com", "nohost"), hosts)
        }

    @Test
    fun anErrorStatusIsReportedAsOnTheJvm() =
        runTest {
            val engine = MockEngine { respond("nope", HttpStatusCode.ServiceUnavailable) }

            var code: Nip11ErrorCode? = null
            var detail: String? = null
            HttpNip11Fetcher(KtorNip11Transport { HttpClient(engine) }).loadRelayInfo(
                relay,
                onInfo = { fail("expected an error") },
                onError = { _, c, d ->
                    code = c
                    detail = d
                },
            )

            assertEquals(Nip11ErrorCode.FAIL_WITH_HTTP_STATUS, code)
            assertEquals("503", detail)
        }

    @Test
    fun aUrlOkHttpWouldRefuseIsReportedAsInvalid() =
        runTest {
            var requests = 0
            val transport =
                KtorNip11Transport {
                    HttpClient(
                        MockEngine {
                            requests++
                            respond("{}", HttpStatusCode.OK)
                        },
                    )
                }

            listOf("relay.example.com", "ftp://relay.example.com/", "https://:443/", "https://relay example.com/", "https://user@/").forEach { url ->
                assertFailsWith<Nip11InvalidUrlException>(url) { transport.get(relay, url, HttpNip11Fetcher.ACCEPT) }
            }
            assertEquals(0, requests, "nothing is sent for an invalid URL")
        }
}
