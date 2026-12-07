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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.quartz.nip56Reports.ReportType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SocialToolServerTest {
    private val choices = listOf("+", ":blob:https://e.example/blob.png", "🔥")
    private val myEmojis = listOf("party" to "https://e.example/party.gif")

    @Test
    fun aBlankReactionIsTheDefault() {
        assertEquals("+", SocialToolServer.reactionFor(null, choices, myEmojis))
        assertEquals("+", SocialToolServer.reactionFor("  ", choices, myEmojis))
        assertEquals("+", SocialToolServer.reactionFor(null, emptyList(), emptyList()))
    }

    @Test
    fun aShortcodeResolvesToTheEmojiItNames() {
        assertEquals(":blob:https://e.example/blob.png", SocialToolServer.reactionFor(":blob:", choices, myEmojis))
        assertEquals(":party:https://e.example/party.gif", SocialToolServer.reactionFor(":party:", choices, myEmojis))
        assertNull(SocialToolServer.reactionFor(":nope:", choices, myEmojis))
    }

    @Test
    fun anEmojiGoesAsGiven() {
        assertEquals("🔥", SocialToolServer.reactionFor("🔥", choices, myEmojis))
        assertEquals(":x:https://e.example/x.png", SocialToolServer.reactionFor(":x:https://e.example/x.png", choices, myEmojis))
    }

    @Test
    fun reportTypesParseByCodeButNotTheRetiredOne() {
        assertEquals(ReportType.SPAM, SocialToolServer.reportTypeOf(" Spam "))
        assertEquals(ReportType.IMPERSONATION, SocialToolServer.reportTypeOf("impersonation"))
        assertNull(SocialToolServer.reportTypeOf("explicit"))
        assertNull(SocialToolServer.reportTypeOf("rude"))
    }

    @Test
    fun aListIsFoundByIdOrTitle() {
        val lists = listOf("a1" to "Friends", "b2" to "Bitcoin devs", "c3" to "Nostr devs")
        assertEquals("a1", assertIs<SocialToolServer.ListMatch.Found>(SocialToolServer.matchList(lists, "a1")).id)
        assertEquals("a1", assertIs<SocialToolServer.ListMatch.Found>(SocialToolServer.matchList(lists, "friends")).id)
        assertEquals("b2", assertIs<SocialToolServer.ListMatch.Found>(SocialToolServer.matchList(lists, "bitcoin")).id)
        assertIs<SocialToolServer.ListMatch.Problem>(SocialToolServer.matchList(lists, "devs"))
        assertIs<SocialToolServer.ListMatch.Problem>(SocialToolServer.matchList(lists, "family"))
        assertIs<SocialToolServer.ListMatch.Problem>(SocialToolServer.matchList(lists, ""))
    }

    @Test
    fun feedsAreNormalized() {
        assertEquals("nostr", assertIs<SocialToolServer.Feed.Hashtag>(SocialToolServer.feedOf("hashtag", "#Nostr")).tag)
        assertEquals("u4pru", assertIs<SocialToolServer.Feed.Geohash>(SocialToolServer.feedOf("geohash", "U4PRU")).geohash)
        assertIs<SocialToolServer.Feed.Problem>(SocialToolServer.feedOf("geohash", "ail"))
        assertEquals("wss://nos.lol", assertIs<SocialToolServer.Feed.Relay>(SocialToolServer.feedOf("relay", "nos.lol")).url)
        assertIs<SocialToolServer.Feed.Problem>(SocialToolServer.feedOf("person", "x"))
        assertIs<SocialToolServer.Feed.Problem>(SocialToolServer.feedOf("hashtag", ""))
    }

    @Test
    fun everyWriteAsksAndEveryToolIsClassified() {
        val names = SocialToolServer.TOOLS.map { it.name }
        assertEquals(names.size, names.toSet().size)
        assertEquals(names.toSet(), SocialToolServer.ALWAYS_ASK + SocialToolServer.READ_ONLY_TOOLS)
        assertTrue(SocialToolServer.ALWAYS_ASK.none { it in SocialToolServer.READ_ONLY_TOOLS })
        assertEquals(SocialToolServer.READ_ONLY_TOOLS, SocialToolServer.SPEC.readOnly)
        val others = (AccountToolServer.TOOLS + NavigationToolServer.TOOLS + SettingsToolServer.TOOLS).map { it.name }
        assertTrue(names.none { it in others }, names.filter { it in others }.toString())
    }
}
