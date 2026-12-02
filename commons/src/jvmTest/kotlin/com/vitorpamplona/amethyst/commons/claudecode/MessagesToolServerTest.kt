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

import com.vitorpamplona.amethyst.commons.claudecode.MessagesToolServer.Companion.ConversationId
import com.vitorpamplona.amethyst.commons.claudecode.MessagesToolServer.Companion.DmProtocol
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MessagesToolServerTest {
    private val alice = "a".repeat(64)
    private val bob = "b".repeat(64)
    private val me = "c".repeat(64)

    @Test
    fun everyIdRoundTrips() {
        val ids =
            listOf(
                ConversationId.Dm(setOf(bob, alice)),
                ConversationId.Marmot("f00d"),
                ConversationId.Cordn(alice, "gid-1"),
                ConversationId.Concord("community", "channel"),
                ConversationId.RelayGroup("wss://groups.example.com/", "pizza"),
                ConversationId.PublicChat(alice),
                ConversationId.Ephemeral("wss://relay.example.com/", "_"),
                ConversationId.Geohash("u4pruy"),
                ConversationId.Live(30311, alice, "stream:1"),
            )
        ids.forEach { id ->
            val parsed = ConversationId.parse(id.format())
            assertEquals(id, parsed, id.format())
            assertEquals(id.prefix, parsed!!.prefix)
        }
        assertTrue(ids.map { it.prefix }.toSet() == MessagesToolServer.PREFIXES.toSet())
    }

    @Test
    fun aDmIdIsTheSameWhateverTheOrder() {
        assertEquals("dm:$alice,$bob", ConversationId.Dm(setOf(bob, alice)).format())
        assertEquals(ConversationId.parse("dm:$bob,$alice"), ConversationId.parse("dm:$alice,$bob"))
    }

    @Test
    fun malformedIdsAreRefused() {
        listOf(
            "",
            "dm:",
            "dm:nothex",
            "whatsapp:123",
            "nip29:pizza",
            "nip29:wss://relay'",
            "cordn:short/gid",
            "chat:1234",
            "geohash:a!",
            "live:x:$alice:d",
            "concord:/channel",
        ).forEach { assertNull(ConversationId.parse(it), it) }
    }

    @Test
    fun aGroupIdKeepsTheQuoteAfterTheRelay() {
        val id = ConversationId.parse("nip29:wss://groups.example.com/'pizza")
        assertIs<ConversationId.RelayGroup>(id)
        assertEquals("wss://groups.example.com/", id.relay)
        assertEquals("pizza", id.group)
    }

    @Test
    fun aDmLeavesTheUserOutUnlessItIsANoteToSelf() {
        assertEquals(setOf(alice, bob), MessagesToolServer.dmOf(listOf(alice, me, bob), me)!!.users)
        assertEquals(setOf(me), MessagesToolServer.dmOf(listOf(me), me)!!.users)
        assertNull(MessagesToolServer.dmOf(emptyList(), me))
    }

    @Test
    fun nip04OnlyAnswersInsideAOneToOneNip04Conversation() {
        // A new conversation, and every group, is NIP-17.
        assertEquals(DmProtocol.NIP17, MessagesToolServer.pickDmProtocol(1, replyIsNip04 = false, hasNip04 = false, hasNip17 = false))
        assertEquals(DmProtocol.NIP17, MessagesToolServer.pickDmProtocol(2, replyIsNip04 = true, hasNip04 = true, hasNip17 = false))
        // A conversation held only over NIP-04, or a reply to a NIP-04 message, stays NIP-04.
        assertEquals(DmProtocol.NIP04, MessagesToolServer.pickDmProtocol(1, replyIsNip04 = false, hasNip04 = true, hasNip17 = false))
        assertEquals(DmProtocol.NIP04, MessagesToolServer.pickDmProtocol(1, replyIsNip04 = true, hasNip04 = true, hasNip17 = true))
        // Once it has moved to NIP-17, new messages stay there.
        assertEquals(DmProtocol.NIP17, MessagesToolServer.pickDmProtocol(1, replyIsNip04 = false, hasNip04 = true, hasNip17 = true))
    }

    @Test
    fun protocolFiltersTakeNipNames() {
        assertEquals("dm", MessagesToolServer.protocolFilterOf("NIP-17"))
        assertEquals("chat", MessagesToolServer.protocolFilterOf("nip28"))
        assertEquals("nip29", MessagesToolServer.protocolFilterOf("nip29"))
        assertEquals("marmot", MessagesToolServer.protocolFilterOf("Marmot"))
        assertNull(MessagesToolServer.protocolFilterOf("telegram"))
    }

    @Test
    fun theScreenIsWhatOpenScreenTakes() {
        val ids =
            listOf(
                ConversationId.Dm(setOf(alice)),
                ConversationId.Marmot("f00d"),
                ConversationId.Cordn(alice, "gid"),
                ConversationId.Concord("community", "channel"),
                ConversationId.RelayGroup("wss://groups.example.com/", "pizza"),
                ConversationId.PublicChat(alice),
                ConversationId.Ephemeral("wss://relay.example.com/", "_"),
                ConversationId.Geohash("u4pruy"),
                ConversationId.Live(30311, alice, "d"),
            )
        ids.forEach { id ->
            val route = MessagesToolServer.routeOf(id)
            val screen = MessagesToolServer.screenOf(route)
            val name = screen.substringBefore(' ')
            val args = Json.parseToJsonElement(screen.substringAfter(' ')).jsonObject
            val opened = NavigationToolServer.routeOf(name, args)
            assertIs<NavigationToolServer.Companion.Found.Screen>(opened, screen)
            assertEquals(route, opened.route)
        }
        assertEquals("""MarmotGroupChat {"nostrGroupId":"f00d"}""", MessagesToolServer.screenOf(Route.MarmotGroupChat("f00d")))
    }

    @Test
    fun onlyTheListRunsWithoutAsking() {
        assertEquals(listOf(MessagesToolServer.LIST), MessagesToolServer.SPEC.readOnly)
        assertTrue(MessagesToolServer.READ in MessagesToolServer.SPEC.alwaysAsk)
        assertTrue(MessagesToolServer.SEND in MessagesToolServer.SPEC.alwaysAsk)
        assertTrue(MessagesToolServer.TOOLS.map { it.name }.containsAll(MessagesToolServer.SPEC.alwaysAsk))
    }
}
