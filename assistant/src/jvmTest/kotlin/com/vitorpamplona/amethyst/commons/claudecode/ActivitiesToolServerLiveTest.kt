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

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAll
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishAndConfirm
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.relay.server.NostrServer
import com.vitorpamplona.quartz.nip01Core.relay.server.inprocess.InProcessWebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocketListener
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.store.sqlite.EventStore
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NNote
import com.vitorpamplona.quartz.nip30CustomEmoji.pack.EmojiPackEvent
import com.vitorpamplona.quartz.nip30CustomEmoji.selection.EmojiListEvent
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.UserTag
import com.vitorpamplona.quartz.nip51Lists.starterPack.StarterPackEvent
import com.vitorpamplona.quartz.nip52Calendar.appt.time.CalendarTimeSlotEvent
import com.vitorpamplona.quartz.nip52Calendar.rsvp.CalendarRSVPEvent
import com.vitorpamplona.quartz.nip58Badges.award.BadgeAwardEvent
import com.vitorpamplona.quartz.nip58Badges.definition.BadgeDefinitionEvent
import com.vitorpamplona.quartz.nip58Badges.profile.ProfileBadgesEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * [ActivitiesToolServer] against an in-process relay that is the user's only relay: what each
 * action publishes is read back from the relay, the way another client would see it. No network.
 */
class ActivitiesToolServerLiveTest {
    private val relay = RelayUrlNormalizer.normalizeOrNull("wss://activities.test")!!
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val server = NostrServer(EventStore(null))

    private val sockets =
        object : WebsocketBuilder {
            override fun build(
                url: NormalizedRelayUrl,
                out: WebSocketListener,
            ): WebSocket = InProcessWebSocket(server, out)
        }

    private val client = NostrClient(sockets, scope)
    private val me = NostrSignerInternal(KeyPair())
    private val friend = NostrSignerInternal(KeyPair())
    private val account = testAccount(me, client, scope, localRelays = setOf(relay.url))
    private val tools = ActivitiesToolServer { account }

    @AfterTest
    fun tearDown() {
        client.close()
        scope.cancel()
    }

    private suspend fun call(
        tool: String,
        json: String,
    ) = tools.call(tool, Json.parseToJsonElement(json).jsonObject)

    private suspend fun publish(event: Event) = assertTrue(client.publishAndConfirm(event, setOf(relay)), "publishing kind ${event.kind}")

    /** What the relay holds for [filter], polled briefly: the broadcaster sends in the background. */
    private suspend fun onRelay(filter: Filter): List<Event> {
        repeat(50) {
            val found = client.fetchAll(relay, filter, idleTimeoutMs = 2_000)
            if (found.isNotEmpty()) return found
            delay(100)
        }
        return emptyList()
    }

    @Test
    fun publishesACalendarEventAndRsvpsToIt() =
        runBlocking {
            val created =
                call(
                    ActivitiesToolServer.CREATE_EVENT,
                    """{"title":"Nostr meetup","start":"2026-12-25T19:00Z","end":"2026-12-25T21:00Z","location":"Lisbon","summary":"Bring a friend"}""",
                )
            assertFalse(created.isError, created.text)
            val event = onRelay(Filter(kinds = listOf(CalendarTimeSlotEvent.KIND), authors = listOf(me.pubKey))).single() as CalendarTimeSlotEvent
            assertEquals("Nostr meetup", event.title())
            assertEquals(1_798_225_200L, event.start())
            assertEquals(1_798_232_400L, event.end())
            val naddr = NAddress.create(event.kind, event.pubKey, event.dTag(), emptyList())
            assertContains(created.text, naddr)

            val answered = call(ActivitiesToolServer.RSVP, """{"event":"$naddr","status":"going"}""")
            assertFalse(answered.isError, answered.text)
            val rsvp = onRelay(Filter(kinds = listOf(CalendarRSVPEvent.KIND), authors = listOf(me.pubKey))).single() as CalendarRSVPEvent
            assertEquals("accepted", rsvp.status()?.value)
            assertEquals(event.address(), rsvp.calendarEventAddress())
        }

    @Test
    fun readsWallClockTimesInTheZoneGiven() =
        runBlocking {
            val created = call(ActivitiesToolServer.CREATE_EVENT, """{"title":"Churrasco","start":"2026-12-26T20:00","time_zone":"America/Sao_Paulo"}""")
            assertFalse(created.isError, created.text)
            val event = onRelay(Filter(kinds = listOf(CalendarTimeSlotEvent.KIND), authors = listOf(me.pubKey))).single() as CalendarTimeSlotEvent
            // 2026-12-26T20:00-03:00
            assertEquals(1_798_326_000L, event.start())
            assertEquals("America/Sao_Paulo", event.startTzId())

            val unknown = call(ActivitiesToolServer.CREATE_EVENT, """{"title":"Nowhere","start":"2026-12-26T20:00","time_zone":"Mars/Olympus"}""")
            assertTrue(unknown.isError)
            assertContains(unknown.text, "Mars/Olympus")
        }

    @Test
    fun aPackNotLoadedYetIsNamedByItsIdOnTheCard() {
        val naddr = NAddress.create(StarterPackEvent.KIND, friend.pubKey, "not-loaded-pack", emptyList())
        val card = tools.card(ActivitiesToolServer.FOLLOW_PACK, Json.parseToJsonElement("""{"pack":"$naddr"}""").jsonObject)
        assertEquals(CardKey.FOLLOW_PACK_ALL, (card!!.lines.single() as CardText.Text).key)
        assertContains(card.toString(), "not-loaded-pack")
    }

    @Test
    fun rsvpsToAnEventNamedByItsNeventId() =
        runBlocking {
            val event = friend.sign(CalendarTimeSlotEvent.build(title = "Friend's talk", start = 1_798_225_200L, startTzId = "UTC", endTzId = "UTC"))
            publish(event)
            val nevent = NEvent.create(event.id, event.pubKey, event.kind, relay)

            val answered = call(ActivitiesToolServer.RSVP, """{"event":"$nevent","status":"maybe"}""")
            assertFalse(answered.isError, answered.text)
            val rsvp = onRelay(Filter(kinds = listOf(CalendarRSVPEvent.KIND), authors = listOf(me.pubKey))).single() as CalendarRSVPEvent
            assertEquals(event.address(), rsvp.calendarEventAddress())
            assertEquals("tentative", rsvp.status()?.value)
        }

    @Test
    fun refusesAnEventThatEndsBeforeItStarts() =
        runBlocking {
            val result = call(ActivitiesToolServer.CREATE_EVENT, """{"title":"Backwards","start":"2026-12-25T19:00Z","end":"2026-12-25T18:00Z"}""")
            assertTrue(result.isError)
            assertContains(result.text, "ends before it starts")
        }

    @Test
    fun followsEveryoneInAPackItDoesNotFollowYet() =
        runBlocking {
            val a = NostrSignerInternal(KeyPair()).pubKey
            val b = NostrSignerInternal(KeyPair()).pubKey
            val pack = StarterPackEvent.create("Lisbon devs", listOf(UserTag(a), UserTag(b), UserTag(me.pubKey)), friend)
            publish(pack)
            publish(ContactListEvent.createFromScratch(emptyList(), null, me))

            val naddr = NAddress.create(pack.kind, pack.pubKey, pack.dTag(), listOf(relay))
            val result = call(ActivitiesToolServer.FOLLOW_PACK, """{"pack":"$naddr"}""")
            assertFalse(result.isError, result.text)
            assertContains(result.text, "2 people")
            assertTrue(account.isFollowing(a) && account.isFollowing(b), result.text)
        }

    @Test
    fun addsAndRemovesAnEmojiPack() =
        runBlocking {
            val pack = friend.sign(EmojiPackEvent.build("Lisbon", dTag = "lisbon-emoji"))
            publish(pack)
            val naddr = NAddress.create(pack.kind, pack.pubKey, pack.dTag(), listOf(relay))

            val added = call(ActivitiesToolServer.ADD_EMOJI_PACK, """{"pack":"$naddr"}""")
            assertFalse(added.isError, added.text)
            val list = onRelay(Filter(kinds = listOf(EmojiListEvent.KIND), authors = listOf(me.pubKey))).single() as EmojiListEvent
            assertEquals(listOf(pack.address().toValue()), list.emojiPackIds())
            assertContains(call(ActivitiesToolServer.ADD_EMOJI_PACK, """{"pack":"$naddr"}""").text, "already in your emoji list")

            val removed = call(ActivitiesToolServer.REMOVE_EMOJI_PACK, """{"pack":"$naddr"}""")
            assertFalse(removed.isError, removed.text)
            assertContains(call(ActivitiesToolServer.REMOVE_EMOJI_PACK, """{"pack":"$naddr"}""").text, "isn't in your emoji list")
        }

    @Test
    fun listsBadgesAndShowsOneOnTheProfile() =
        runBlocking {
            val definition = friend.sign(BadgeDefinitionEvent.build("first-zap", name = "First zap"))
            publish(definition)
            val award = friend.sign(BadgeAwardEvent.build(ATag(definition.address(), null), listOf(PTag(me.pubKey))))
            publish(award)

            val listed = call(ActivitiesToolServer.READ_BADGES, "{}")
            assertFalse(listed.isError, listed.text)
            val id = NNote.create(award.id)
            assertContains(listed.text, "$id · “First zap”")
            assertContains(listed.text, "on profile: no")

            val shown = call(ActivitiesToolServer.ACCEPT_BADGE, """{"award":"$id"}""")
            assertFalse(shown.isError, shown.text)
            val profile = onRelay(Filter(kinds = listOf(ProfileBadgesEvent.KIND), authors = listOf(me.pubKey))).single() as ProfileBadgesEvent
            assertEquals(listOf(award.id), profile.badgeAwardEvents().map { it.eventId })
            assertContains(call(ActivitiesToolServer.READ_BADGES, "{}").text, "on profile: yes")
        }
}
