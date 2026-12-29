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
package com.vitorpamplona.amethyst.commons.model.navigation.uri

import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.utils.Hex
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RouteUrlCodecTest {
    private val key = "460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c"

    private fun roundTrip(route: Route) = RouteUrlCodec.encode(route)?.let(RouteUrlCodec::decode)

    @Test
    fun placesReadBackAsThemselves() {
        for (route in listOf(Route.Home, Route.Message, Route.Notification(), Route.Discover(), Route.Search(), Route.AllSettings, Route.Profile(key), Route.Hashtag("nostr"), Route.Hashtag("café/日本"), Route.Nip("7D"))) {
            assertEquals(route, roundTrip(route))
        }
    }

    @Test
    fun homeIsTheBareAddress() {
        assertEquals("", RouteUrlCodec.encode(Route.Home))
        for (address in listOf("", "#", "#/", "/", "home")) assertEquals(Route.Home, RouteUrlCodec.decode(address))
    }

    @Test
    fun aNoteOpensThroughTheRedirectThatKnowsItsKind() {
        assertEquals(Route.EventRedirect(key), roundTrip(Route.Note(key)))
        assertEquals(Route.EventRedirect(key), roundTrip(Route.EventRedirect(key)))
        assertEquals(Route.EventRedirect("30023:$key:my/post"), roundTrip(Route.EventRedirect("30023:$key:my/post")))
        assertNull(RouteUrlCodec.encode(Route.EventRedirect(key, isPrivate = true)))
        assertEquals(Route.EventRedirect(key), RouteUrlCodec.decode("#/" + NEvent.create(key, null, 1, null)))
    }

    @Test
    fun aBareNpubIsAProfile() {
        assertEquals(Route.Profile(key), RouteUrlCodec.decode("#/" + Hex.decode(key).toNpub()))
    }

    @Test
    fun aLinkTheBrowserHandsOverOpens() {
        // manifest.webmanifest's protocol_handlers: the whole web+nostr: address, encoded, after #/.
        assertEquals(Route.Profile(key), RouteUrlCodec.decode("web%2Bnostr%3A" + Hex.decode(key).toNpub()))
        assertEquals(Route.EventRedirect(key), RouteUrlCodec.decode("web%2Bnostr%3A" + NEvent.create(key, null, 1, null)))
        assertNull(RouteUrlCodec.decode("web%2Bnostr%3Anostrconnect%3A%2F%2Fabc"))
    }

    @Test
    fun whatTheUserTypedOrAnActionHasNoAddress() {
        assertNull(RouteUrlCodec.encode(Route.NewShortNote(message = "secret plan")))
        assertNull(RouteUrlCodec.encode(Route.Nip46Signer(connectUri = "nostrconnect://x")))
    }

    @Test
    fun strangersLinksOpenNothingElse() {
        for (address in listOf("nostrconnect://abc", "p/nothing", "p/", "nip/../..", "t/", "nope", "e/a/b", "nsec1xyz")) {
            assertNull(RouteUrlCodec.decode(address), address)
        }
    }
}
