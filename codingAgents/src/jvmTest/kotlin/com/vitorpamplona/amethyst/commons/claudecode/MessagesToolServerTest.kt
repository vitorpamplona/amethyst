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
import com.vitorpamplona.amethyst.commons.claudecode.MessagesToolServer.Companion.CoordinatorReach
import com.vitorpamplona.amethyst.commons.claudecode.MessagesToolServer.Companion.DmProtocol
import com.vitorpamplona.amethyst.commons.claudecode.MessagesToolServer.Companion.InvitationId
import com.vitorpamplona.amethyst.commons.claudecode.MessagesToolServer.Companion.LinkTarget
import com.vitorpamplona.amethyst.commons.claudecode.MessagesToolServer.Companion.StartProtocol
import com.vitorpamplona.amethyst.commons.model.ConcordDirectInviteSendResult
import com.vitorpamplona.amethyst.commons.model.ConcordInviteResult
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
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
    fun onlyTheListsRunWithoutAsking() {
        assertEquals(listOf(MessagesToolServer.LIST, MessagesToolServer.LIST_INVITES), MessagesToolServer.SPEC.readOnly)
        listOf(
            MessagesToolServer.READ,
            MessagesToolServer.SEND,
            MessagesToolServer.JOIN,
            MessagesToolServer.LEAVE,
            MessagesToolServer.START,
            MessagesToolServer.ADD_MEMBERS,
            MessagesToolServer.REMOVE_MEMBERS,
            MessagesToolServer.INVITE_LINK,
        ).forEach { assertTrue(it in MessagesToolServer.SPEC.alwaysAsk, it) }
        assertTrue(MessagesToolServer.SPEC.readOnly.none { it in MessagesToolServer.SPEC.alwaysAsk })
        val names = MessagesToolServer.TOOLS.map { it.name }
        assertEquals(names.size, names.toSet().size)
        assertTrue(names.containsAll(MessagesToolServer.SPEC.alwaysAsk))
        assertTrue(names.containsAll(MessagesToolServer.SPEC.readOnly))
    }

    @Test
    fun everyProtocolButLiveCanBeStarted() {
        assertEquals(StartProtocol.entries.map { it.word }.toSet(), MessagesToolServer.PREFIXES.toSet() - "live")
        assertEquals(StartProtocol.NIP29, MessagesToolServer.startProtocolOf("NIP-29"))
        assertEquals(StartProtocol.DM, MessagesToolServer.startProtocolOf("nip17"))
        assertEquals(StartProtocol.CHAT, MessagesToolServer.startProtocolOf("nip28"))
        assertEquals(StartProtocol.MARMOT, MessagesToolServer.startProtocolOf("mls"))
        assertEquals(StartProtocol.CORDN, MessagesToolServer.startProtocolOf("cordn"))
        assertNull(MessagesToolServer.startProtocolOf("live"))
        assertNull(MessagesToolServer.startProtocolOf("telegram"))
    }

    @Test
    fun startNeedsWhatEachProtocolNeeds() {
        fun problem(
            protocol: StartProtocol,
            name: String? = null,
            members: Int = 0,
            relays: Int = 0,
            geohash: String? = null,
            inCommunity: Boolean = false,
        ) = MessagesToolServer.startProblem(protocol, name, members, relays, geohash, inCommunity)

        // A DM needs people; a Marmot group can start with only its creator and no name.
        assertTrue(problem(StartProtocol.DM)!!.contains("members"))
        assertNull(problem(StartProtocol.DM, members = 2))
        assertNull(problem(StartProtocol.MARMOT))
        // Named groups.
        assertTrue(problem(StartProtocol.CORDN)!!.contains("name"))
        assertNull(problem(StartProtocol.CORDN, name = "Team", members = 3))
        assertTrue(problem(StartProtocol.CONCORD)!!.contains("community"))
        assertTrue(problem(StartProtocol.CONCORD, inCommunity = true)!!.contains("channel"))
        assertNotNull(problem(StartProtocol.CONCORD, name = "dev", members = 1, inCommunity = true))
        assertNull(problem(StartProtocol.CONCORD, name = "Club", members = 2))
        // Relay-hosted ones need their relay.
        assertTrue(problem(StartProtocol.NIP29, name = "pizza")!!.contains("relay"))
        assertNull(problem(StartProtocol.NIP29, name = "pizza", relays = 1, members = 2))
        assertTrue(problem(StartProtocol.EPHEMERAL, name = "_")!!.contains("relay"))
        assertNull(problem(StartProtocol.EPHEMERAL, name = "_", relays = 1))
        // ...and only one: the group or room lives on that relay alone.
        assertTrue(problem(StartProtocol.NIP29, name = "pizza", relays = 2)!!.contains("one relay"))
        assertTrue(problem(StartProtocol.EPHEMERAL, name = "_", relays = 3)!!.contains("one relay"))
        assertNull(problem(StartProtocol.CHAT, name = "Kotlin"))
        // Public chats have no members; a geohash chat needs a valid cell.
        assertTrue(problem(StartProtocol.CHAT, name = "Kotlin", members = 1)!!.contains("public"))
        assertNotNull(problem(StartProtocol.GEOHASH))
        assertNotNull(problem(StartProtocol.GEOHASH, geohash = "ua!"))
        assertNull(problem(StartProtocol.GEOHASH, geohash = "u4pruy"))
    }

    @Test
    fun invitationIdsRoundTrip() {
        val cordn = InvitationId.Cordn(alice, "kp-ref-1")
        val parsedCordn = assertIs<InvitationId.Cordn>(InvitationId.parse(cordn.format()))
        assertEquals(alice, parsedCordn.coordinator)
        assertEquals("kp-ref-1", parsedCordn.keyPackageRef)

        val concord = InvitationId.Concord(bob)
        assertEquals(bob, assertIs<InvitationId.Concord>(InvitationId.parse(concord.format())).wrapId)

        val marmot = assertIs<InvitationId.Conversation>(InvitationId.parse("marmot:f00d"))
        assertEquals(ConversationId.Marmot("f00d"), marmot.id)

        listOf("cordn-invite:short/ref", "cordn-invite:$alice/", "concord-invite:xyz", "nope:1").forEach { assertNull(InvitationId.parse(it), it) }
    }

    @Test
    fun aChatScreenLeadsBackToItsConversation() {
        listOf(
            ConversationId.Marmot("f00d"),
            ConversationId.Cordn(alice, "gid"),
            ConversationId.Concord("community", "channel"),
            ConversationId.RelayGroup("wss://groups.example.com/", "pizza"),
            ConversationId.PublicChat(alice),
            ConversationId.Ephemeral("wss://relay.example.com/", "_"),
            ConversationId.Geohash("u4pruy"),
            ConversationId.Live(30311, alice, "d"),
        ).forEach { assertEquals(it, MessagesToolServer.conversationOf(MessagesToolServer.routeOf(it)), it.format()) }
        assertNull(MessagesToolServer.conversationOf(Route.Home))
    }

    @Test
    fun linksBecomeWhatJoinActsOn() {
        val group = assertIs<LinkTarget.Conversation>(MessagesToolServer.linkTargetOf(Route.RelayGroup("pizza", "wss://groups.example.com/", inviteCode = "c0de")))
        assertEquals(ConversationId.RelayGroup("wss://groups.example.com/", "pizza"), group.id)
        assertEquals("c0de", group.inviteCode)
        assertEquals("https://a.example/invite/x#y", assertIs<LinkTarget.ConcordInvite>(MessagesToolServer.linkTargetOf(Route.ConcordInvite("https://a.example/invite/x#y"))).link)
        assertIs<LinkTarget.BuzzInvite>(MessagesToolServer.linkTargetOf(Route.BuzzInvite("https://buzz.example/invite/t")))
        assertIs<LinkTarget.CordnLink>(MessagesToolServer.linkTargetOf(Route.CordnLink("cordn1xyz")))
        assertNull(MessagesToolServer.linkTargetOf(Route.CordnLink(null)))
        assertEquals(ConversationId.PublicChat(alice), assertIs<LinkTarget.Conversation>(MessagesToolServer.linkTargetOf(Route.PublicChatChannel(alice))).id)
        assertNull(MessagesToolServer.linkTargetOf(Route.Home))
    }

    @Test
    fun membersAndRelaysAreReadEitherWay() {
        assertEquals(listOf(alice, bob), MessagesToolServer.membersOf(args("""{"members":["$alice","nostr:$bob"]}""")))
        assertEquals(listOf(alice, bob), MessagesToolServer.membersOf(args("""{"members":"$alice, $bob"}""")))
        assertEquals(emptyList(), MessagesToolServer.membersOf(args("{}")))
        assertNull(MessagesToolServer.membersOf(args("""{"members":["$alice","bob"]}""")))

        assertEquals(listOf("wss://a.example", "wss://b.example"), MessagesToolServer.relaysOf(args("""{"relay":"wss://a.example, wss://b.example"}""")))
        assertEquals(listOf("wss://a.example"), MessagesToolServer.relaysOf(args("""{"relay":["wss://a.example"]}""")))
        assertEquals(emptyList(), MessagesToolServer.relaysOf(args("{}")))
    }

    @Test
    fun aCommunityIsNamedByItsIdOrAChannelOfIt() {
        assertEquals(alice, MessagesToolServer.communityIdOf(alice))
        assertEquals(alice, MessagesToolServer.communityIdOf("concord:$alice/$bob"))
        assertNull(MessagesToolServer.communityIdOf("not an id"))
        assertNull(MessagesToolServer.communityIdOf(""))
    }

    @Test
    fun changingAGroupDmsMembersMakesAnotherConversation() {
        assertEquals(setOf(alice, bob), MessagesToolServer.membersAfter(setOf(alice), listOf(bob), adding = true))
        assertEquals(setOf(alice), MessagesToolServer.membersAfter(setOf(alice, bob), listOf(bob), adding = false))
        assertNull(MessagesToolServer.membersAfter(setOf(alice), listOf(alice), adding = false))
    }

    @Test
    fun theCoordinatorThatReachesTheMostWins() {
        val reaches =
            listOf(
                CoordinatorReach(alice, answered = true, reachable = 1),
                CoordinatorReach(bob, answered = true, reachable = 3),
                CoordinatorReach(me, answered = false, reachable = 0),
            )
        assertEquals(bob, MessagesToolServer.bestCoordinator(reaches))
        // Nobody answered: the first one the user uses.
        assertEquals(me, MessagesToolServer.bestCoordinator(listOf(CoordinatorReach(me, false, 0), CoordinatorReach(alice, false, 0))))
        assertNull(MessagesToolServer.bestCoordinator(emptyList()))
    }

    @Test
    fun concordOutcomesAreExplained() {
        assertNull(MessagesToolServer.concordDirectInviteText(ConcordDirectInviteSendResult.SENT))
        ConcordDirectInviteSendResult.entries.filter { it != ConcordDirectInviteSendResult.SENT }.forEach {
            assertTrue(MessagesToolServer.concordDirectInviteText(it)!!.isNotBlank(), it.name)
        }
        assertTrue(MessagesToolServer.concordJoinText(ConcordInviteResult.Expired).contains("expired"))
        assertTrue(MessagesToolServer.concordJoinText(ConcordInviteResult.Banned).contains("banned"))
    }

    private fun args(json: String) = Json.parseToJsonElement(json).jsonObject
}
