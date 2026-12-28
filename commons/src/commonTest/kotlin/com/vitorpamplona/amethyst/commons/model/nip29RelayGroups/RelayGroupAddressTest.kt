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
package com.vitorpamplona.amethyst.commons.model.nip29RelayGroups

import com.vitorpamplona.amethyst.commons.service.webaddress.WebAddress
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05FetchException
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05Fetcher
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip29RelayGroups.GroupId
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class RelayGroupAddressTest {
    private val relay = RelayUrlNormalizer.normalizeOrNull("wss://groups.example.com")!!
    private val key = "ab".repeat(32)

    @Test
    fun aRelayTakesItsIdFromTheNextWord() {
        for (text in listOf("wss://groups.example.com", "groups.example.com", "WSS://groups.example.com/")) {
            assertEquals(RelayGroupAddress.OnRelay(relay), RelayGroupAddress.parse(text), text)
        }
        // A relay whose URL has a path says so with its scheme.
        assertIs<RelayGroupAddress.OnRelay>(RelayGroupAddress.parse("wss://example.com/groups"))
        assertIs<RelayGroupAddress.OnRelay>(RelayGroupAddress.parse("ws://127.0.0.1:8401"))
        assertIs<RelayGroupAddress.OnRelay>(RelayGroupAddress.parse("127.0.0.1:8401"))
    }

    @Test
    fun anNaddrNamesTheWholeGroup() {
        val naddr = NAddress.create(39000, key, "abc", relay)
        assertEquals(RelayGroupAddress.Named(GroupId("abc", relay), key), RelayGroupAddress.parse(naddr))
        assertEquals("s3cret", assertIs<RelayGroupAddress.Named>(RelayGroupAddress.parse("nostr:$naddr?invite=s3cret")).inviteCode)
        // Another kind, or no relay to find the group on.
        assertNull(RelayGroupAddress.parse(NAddress.create(30023, key, "abc", relay)))
        assertNull(RelayGroupAddress.parse(NAddress.create(39000, key, "abc", null)))
    }

    @Test
    fun anApostropheJoinsRelayAndId() {
        assertEquals(RelayGroupAddress.Named(GroupId("abc", relay), null, "xyz"), RelayGroupAddress.parse("groups.example.com'abc?code=xyz"))
        assertNull(RelayGroupAddress.parse("groups.example.com'"))
    }

    @Test
    fun aHostWithAPathIsAWebAddress() {
        for (text in listOf("wisp.example/rootstock", "https://wisp.example/rootstock", "https://WISP.example/rootstock?x=1#y")) {
            assertEquals("https://wisp.example/.well-known/nostr.json?path=%2Frootstock", assertIs<RelayGroupAddress.OnTheWeb>(RelayGroupAddress.parse(text)).address.lookupUrl, text)
        }
        // Whoever can change a plain http answer picks the relay we write to.
        assertNull(RelayGroupAddress.parse("http://wisp.example/rootstock"))
        assertEquals("http://localhost:8402", assertIs<RelayGroupAddress.OnTheWeb>(RelayGroupAddress.parse("http://localhost:8402/x")).address.origin)
        assertNull(RelayGroupAddress.parse("https://wisp.example"))
        assertNull(RelayGroupAddress.parse("not a host/path"))
    }

    private suspend fun lookUp(body: String) =
        WebAddress.parse("wisp.example/rootstock")!!.resolve(
            object : Nip05Fetcher {
                override suspend fun fetch(url: String) = if (body.isEmpty()) throw Nip05FetchException.Status(404) else body
            },
        )

    @Test
    fun aWebAddressResolvesToItsGroup() =
        runTest {
            val found = assertIs<WebAddress.Lookup.Found>(lookUp("""{"/rootstock":{"filter":{"kinds":[39000],"#d":["abc"],"authors":["$key"]},"relays":["wss://groups.example.com"]}}"""))
            assertEquals(RelayGroupAddress.Named(GroupId("abc", relay), key), RelayGroupAddress.ofWebTarget(found.target))

            // An address for something else, or one that says no relay, is not a group.
            for (entry in listOf(
                """{"filter":{"kinds":[1],"#d":["abc"]},"relays":["wss://groups.example.com"]}""",
                """{"filter":{"kinds":[39000],"#d":["abc"]}}""",
                """{"filter":{"kinds":[39000],"#d":["abc","def"]},"relays":["wss://groups.example.com"]}""",
            )) {
                assertNull(RelayGroupAddress.ofWebTarget(assertIs<WebAddress.Lookup.Found>(lookUp("""{"/rootstock":$entry}""")).target), entry)
            }
            for (body in listOf("", "<html>", "{}", """{"/other":{}}""", """{"/rootstock":{"filter":{}}}""", """{"/rootstock":[]}""")) {
                assertIs<WebAddress.Lookup.Failed>(lookUp(body), body)
            }
        }
}
