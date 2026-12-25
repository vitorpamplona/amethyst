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
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.fail

/**
 * [HttpNip11Fetcher] is the NIP-11 logic every platform runs over its own [Nip11HttpTransport], so
 * these cases pin what a relay screen shows for each kind of answer, on the JVM and on iOS alike.
 */
class HttpNip11FetcherTest {
    private val relay = NormalizedRelayUrl("wss://relay.example.com/")

    private class Outcome {
        var info: Nip11RelayInformation? = null
        var code: Nip11ErrorCode? = null
        var detail: String? = null
    }

    private suspend fun fetch(transport: Nip11HttpTransport): Outcome {
        val outcome = Outcome()
        HttpNip11Fetcher(transport).loadRelayInfo(
            relay = relay,
            onInfo = { outcome.info = it },
            onError = { _, code, detail ->
                outcome.code = code
                outcome.detail = detail
            },
        )
        return outcome
    }

    @Test
    fun asksTheRelaysHttpUrlForNostrJson() =
        runTest {
            var asked: Triple<NormalizedRelayUrl, String, String>? = null
            fetch { r, url, accept ->
                asked = Triple(r, url, accept)
                Nip11HttpResponse(200, "{}")
            }

            assertEquals(Triple(relay, "https://relay.example.com/", "application/nostr+json"), asked)
        }

    @Test
    fun aDocumentIsParsed() =
        runTest {
            val outcome = fetch { _, _, _ -> Nip11HttpResponse(200, """{"name":"Example","self":"aabb"}""") }

            assertEquals("Example", outcome.info?.name)
            assertEquals("aabb", outcome.info?.self)
            assertNull(outcome.code)
        }

    @Test
    fun anErrorStatusReportsTheStatus() =
        runTest {
            val outcome = fetch { _, _, _ -> Nip11HttpResponse(404, """{"name":"ignored"}""") }

            assertNull(outcome.info)
            assertEquals(Nip11ErrorCode.FAIL_WITH_HTTP_STATUS, outcome.code)
            assertEquals("404", outcome.detail)
        }

    @Test
    fun aBodyThatIsNotAnObjectFailsToParse() =
        runTest {
            val outcome = fetch { _, _, _ -> Nip11HttpResponse(200, "<html>relay</html>") }

            assertEquals(Nip11ErrorCode.FAIL_TO_PARSE_RESULT, outcome.code)
            assertEquals("<html>relay</html>", outcome.detail)
        }

    @Test
    fun brokenJsonFailsToParse() =
        runTest {
            val outcome = fetch { _, _, _ -> Nip11HttpResponse(200, """{"name": """) }

            assertNull(outcome.info)
            assertEquals(Nip11ErrorCode.FAIL_TO_PARSE_RESULT, outcome.code)
        }

    @Test
    fun anUnreachableServerFailsToReach() =
        runTest {
            val outcome = fetch { _, _, _ -> throw IllegalStateException("connection refused") }

            assertEquals(Nip11ErrorCode.FAIL_TO_REACH_SERVER, outcome.code)
            assertEquals("connection refused", outcome.detail)
        }

    @Test
    fun aRequestTheStackCantBuildFailsToAssemble() =
        runTest {
            val outcome = fetch { _, _, _ -> throw Nip11InvalidUrlException("bad host") }

            assertEquals(Nip11ErrorCode.FAIL_TO_ASSEMBLE_URL, outcome.code)
            assertEquals("bad host", outcome.detail)
        }

    @Test
    fun aDocumentTheCallerRefusesCountsAsUnparseable() =
        runTest {
            var code: Nip11ErrorCode? = null
            HttpNip11Fetcher { _, _, _ -> Nip11HttpResponse(200, "{}") }.loadRelayInfo(
                relay = relay,
                onInfo = { throw IllegalStateException("caller failed") },
                onError = { _, c, _ -> code = c },
            )

            assertEquals(Nip11ErrorCode.FAIL_TO_PARSE_RESULT, code)
        }

    @Test
    fun theCachedRetrieverServesTheRelaysSelfKey() =
        runTest {
            val cache = Nip11CachedRetriever(HttpNip11Fetcher { _, _, _ -> Nip11HttpResponse(200, """{"self":"aabb"}""") })
            cache.loadRelayInfo(relay, onInfo = {}, onError = { _, _, _ -> fail("expected a document") })

            assertEquals("aabb", cache.getFromCache(relay).self)
        }
}
