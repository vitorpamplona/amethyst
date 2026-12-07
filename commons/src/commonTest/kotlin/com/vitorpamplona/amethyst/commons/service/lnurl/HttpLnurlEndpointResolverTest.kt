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
@file:OptIn(ExperimentalCoroutinesApi::class)

package com.vitorpamplona.amethyst.commons.service.lnurl

import com.vitorpamplona.quartz.nip57Zaps.validate.LnurlEndpointCache
import com.vitorpamplona.quartz.nip57Zaps.validate.LnurlEndpointInfo
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * [HttpLnurlEndpointResolver] is the zap-receipt lookup every platform runs over its own
 * [LnurlHttpTransport], so these cases run on the JVM and on iOS alike.
 */
class HttpLnurlEndpointResolverTest {
    @BeforeTest
    @AfterTest
    fun clearCache() {
        LnurlEndpointCache.clear()
    }

    private fun answering(
        status: Int,
        body: String,
    ) = LnurlHttpTransport { LnurlHttpResponse(status, "", body) }

    @Test
    fun readsTheProvidersKeyAndNostrSupport() =
        runTest {
            val info = HttpLnurlEndpointResolver(answering(200, """{"nostrPubkey":"aabbcc","allowsNostr":true}""")).resolve(URL)

            assertEquals(LnurlEndpointInfo(nostrPubkey = "aabbcc", allowsNostr = true), info)
        }

    @Test
    fun aBlankKeyIsNoKey() =
        runTest {
            val info = HttpLnurlEndpointResolver(answering(200, """{"nostrPubkey":"  ","allowsNostr":"true"}""")).resolve(URL)

            assertNull(info?.nostrPubkey)
            assertEquals(true, info?.allowsNostr)
        }

    @Test
    fun anErrorStatusResolvesNothing() =
        runTest {
            assertNull(HttpLnurlEndpointResolver(answering(500, """{"nostrPubkey":"aabbcc"}""")).resolve(URL))
        }

    @Test
    fun aBodyThatIsNotAnObjectResolvesNothing() =
        runTest {
            assertNull(HttpLnurlEndpointResolver(answering(200, "[1,2]")).resolve(URL))
            LnurlEndpointCache.clear()
            assertNull(HttpLnurlEndpointResolver(answering(200, "not json")).resolve(URL))
        }

    @Test
    fun anUnreachableServerResolvesNothing() =
        runTest {
            assertNull(HttpLnurlEndpointResolver { throw IllegalStateException("offline") }.resolve(URL))
        }

    @Test
    fun aResolvedEndpointIsCachedForTheCacheHost() =
        runTest {
            HttpLnurlEndpointResolver(answering(200, """{"nostrPubkey":"aabbcc","allowsNostr":true}""")).resolve(URL)

            assertEquals("aabbcc", LnurlEndpointCache.get(URL)?.nostrPubkey)
        }

    /**
     * Deduplication belongs to `LnurlEndpointCache` (pinned by its own test in quartz). This proves
     * the resolver goes through it, so a burst of receipts for one recipient is one request.
     */
    @Test
    fun aBurstOfCallersMakesOneRequest() =
        runTest {
            var calls = 0
            val release = CompletableDeferred<Unit>()
            val resolver =
                HttpLnurlEndpointResolver {
                    calls++
                    release.await()
                    LnurlHttpResponse(200, "", """{"nostrPubkey":"aabbcc","allowsNostr":true}""")
                }

            val callers = (0 until 20).map { async { resolver.resolve(URL) } }
            runCurrent()
            release.complete(Unit)
            val results = callers.awaitAll()

            assertEquals(1, calls, "20 concurrent callers must share one request")
            assertTrue(results.all { it?.nostrPubkey == "aabbcc" }, "every caller gets the result")
        }

    private companion object {
        const val URL = "https://example.com/.well-known/lnurlp/vitor"
    }
}
