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
package com.vitorpamplona.amethyst.commons.model.buzz

import com.vitorpamplona.quartz.buzz.links.BuzzOpenLink
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import kotlin.test.Test
import kotlin.test.assertEquals

class BuzzOpenLinksTest {
    private val channelId = "0b6f3c1e-4a2d-4c8e-9f10-2a3b4c5d6e7f"

    @Test
    fun secureRelayGetsAnHttpsChannelLinkThatOpensBackToIt() {
        val relay = RelayUrlNormalizer.normalize("wss://acme.communities.buzz.xyz")
        val link = BuzzOpenLinks.channel(relay, channelId)
        assertEquals("https://acme.communities.buzz.xyz/open/channel/$channelId", link)

        val parsed = BuzzOpenLink.parse(link!!)!!
        assertEquals(channelId, parsed.channelId)
        assertEquals(relay, RelayUrlNormalizer.normalize(parsed.relayUrl()))
    }

    @Test
    fun plainWsRelayKeepsItsPortOverHttp() {
        val relay = RelayUrlNormalizer.normalize("ws://buzz.interop-lab.test:7890")
        assertEquals("http://buzz.interop-lab.test:7890/open/channel/$channelId", BuzzOpenLinks.channel(relay, channelId))
    }
}
