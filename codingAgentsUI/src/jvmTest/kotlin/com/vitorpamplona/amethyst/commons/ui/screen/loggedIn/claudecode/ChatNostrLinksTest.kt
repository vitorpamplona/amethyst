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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.claudecode

import kotlin.test.Test
import kotlin.test.assertEquals

class ChatNostrLinksTest {
    private val event = "nostr:nevent1qqswcz7nh058hcfry0w5aknyuzh6h6e822z29mu808h4u6zvwpy5uzg2ewre9"

    @Test
    fun aBareEventLinkBecomesALink() {
        assertEquals("Sent as [$event]($event).", linkNostrEvents("Sent as $event."))
        assertEquals("[nostr:note1xyz](nostr:note1xyz)", linkNostrEvents("nostr:note1xyz"))
    }

    @Test
    fun codeLinksAndOtherEntitiesStayAsTheyAre() {
        listOf(
            "`$event`",
            "[the proposal]($event)",
            "<$event>",
            "```\n$event\n```",
            "nostr:npub1abc",
            "see https://x.example/$event",
        ).forEach { assertEquals(it, linkNostrEvents(it)) }
    }
}
