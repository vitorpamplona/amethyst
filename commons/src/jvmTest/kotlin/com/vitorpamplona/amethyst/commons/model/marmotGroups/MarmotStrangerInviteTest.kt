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
package com.vitorpamplona.amethyst.commons.model.marmotGroups

import com.vitorpamplona.marmot.client.GroupMemberInfo
import com.vitorpamplona.quartz.marmot.mip02Welcome.WelcomeEvent
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Strangers cannot join the user into a Marmot group, make it Known, push from it, or aim its relays. */
class MarmotStrangerInviteTest {
    private val me = "01".repeat(32)
    private val followed = "aa".repeat(32)
    private val stranger = "bb".repeat(32)
    private val muted = "cc".repeat(32)
    private val following = setOf(followed)

    private fun decide(
        inviter: String?,
        declined: Boolean = false,
        accepted: Boolean = false,
    ) = decideMarmotWelcome(inviter, me, { it in following }, { it == muted }, declined, accepted)

    @Test
    fun onlyFollowsAndOwnDevicesJoinDirectly() {
        assertEquals(MarmotWelcomeAction.JOIN, decide(followed))
        assertEquals(MarmotWelcomeAction.JOIN, decide(me), "a device link sealed by my own key")
        assertEquals(MarmotWelcomeAction.HOLD, decide(stranger))
        assertEquals(MarmotWelcomeAction.HOLD, decide(null), "no seal: nothing proves the sender")
        assertEquals(MarmotWelcomeAction.IGNORE, decide(muted))
        assertEquals(MarmotWelcomeAction.IGNORE, decide(stranger, declined = true))
        assertEquals(MarmotWelcomeAction.JOIN, decide(stranger, accepted = true))
    }

    private fun welcome(id: String) = WelcomeEvent(id, stranger, 100, arrayOf(arrayOf("e", "dd".repeat(32))), "AAAA", "")

    @Test
    fun theInboxHoldsTakesAndRemembersDeclines() =
        runBlocking {
            val inbox = MarmotWelcomeInbox(null, maxPending = 2)
            inbox.hold(welcome("11".repeat(32)), stranger)
            inbox.hold(welcome("11".repeat(32)), stranger)
            assertEquals(1, inbox.pending.value.size, "a re-delivered wrap is one invite")
            inbox.hold(welcome("12".repeat(32)), stranger)
            inbox.hold(welcome("13".repeat(32)), null)
            assertEquals(2, inbox.pending.value.size, "capped")

            inbox.decline("13".repeat(32))
            assertTrue(inbox.isDeclined("13".repeat(32)))
            assertNull(inbox.pendingFor("13".repeat(32)))
            assertEquals(stranger, inbox.take("12".repeat(32))?.inviter)
            assertTrue(inbox.pending.value.isEmpty())
        }

    @Test
    fun followingTheSenderLaterDoesNotJoinAHeldInvite() {
        val heldBefore = decideMarmotWelcome(followed, me, { it in following }, { it == muted }, declined = false, acceptedByUser = false, heldBefore = true)
        assertEquals(MarmotWelcomeAction.HOLD, heldBefore, "held once, it waits for the user's accept")
        assertEquals(
            MarmotWelcomeAction.JOIN,
            decideMarmotWelcome(followed, me, { it in following }, { it == muted }, declined = false, acceptedByUser = true, heldBefore = true),
        )
        assertEquals(
            MarmotWelcomeAction.IGNORE,
            decideMarmotWelcome(muted, me, { it in following }, { it == muted }, declined = false, acceptedByUser = false, heldBefore = true),
        )
    }

    @Test
    fun aHeldInviteIsRememberedButAnEarlyOneIsDecidedOnceTheFollowsLoad() =
        runBlocking {
            val inbox = MarmotWelcomeInbox(null)
            inbox.hold(welcome("21".repeat(32)), stranger, followsKnown = true)
            inbox.hold(welcome("22".repeat(32)), followed, followsKnown = false)

            assertTrue(inbox.wasHeld("21".repeat(32)))
            assertFalse(inbox.wasHeld("22".repeat(32)), "held only because the follow list had not loaded")

            val early = inbox.followsLoaded()
            assertEquals(listOf("22".repeat(32)), early.map { it.welcome.id })
            assertEquals(listOf("21".repeat(32)), inbox.pending.value.map { it.welcome.id })
            assertTrue(inbox.followsLoaded().isEmpty(), "decided once")
        }

    @Test
    fun aDeclineForgetsTheHeldMarkAndTheHeldRecordIsBounded() =
        runBlocking {
            val inbox = MarmotWelcomeInbox(null)
            inbox.hold(welcome("31".repeat(32)), stranger)
            inbox.decline("31".repeat(32))
            assertFalse(inbox.wasHeld("31".repeat(32)), "declined, so no longer kept as held")

            val first = "%064x".format(0)
            repeat(MarmotWelcomeInbox.MAX_DECLINED + 1) { i -> inbox.hold(welcome("%064x".format(i)), stranger) }
            assertFalse(inbox.wasHeld(first), "the oldest falls off past the cap")
            assertTrue(inbox.wasHeld("%064x".format(MarmotWelcomeInbox.MAX_DECLINED)))
        }

    private fun room(
        admins: List<String>,
        members: List<String>,
    ) = MarmotGroupChatroom("dd".repeat(32)).apply {
        adminPubkeys.value = admins
        this.members.value = members.mapIndexed { i, key -> GroupMemberInfo(leafIndex = i, pubkey = key) }
        memberCount.value = members.size
    }

    @Test
    fun aFollowedNameInTheAdminListAloneIsNotKnown() {
        assertFalse(room(listOf(followed, stranger), listOf(stranger, me)).isKnown(following))
        assertTrue(room(listOf(followed), listOf(followed, me)).isKnown(following), "a legacy group run by a followed member")
    }

    @Test
    fun theRecordedInviterDecides() {
        val fromStranger = room(listOf(followed), listOf(followed, stranger, me)).apply { joinRecord = MarmotJoinRecord(inviter = stranger) }
        assertFalse(fromStranger.isKnown(following), "a stranger's invite stays a request even with a followed admin")
        assertTrue(room(emptyList(), listOf(me)).apply { joinRecord = MarmotJoinRecord(inviter = followed) }.isKnown(following))
        assertTrue(room(emptyList(), listOf(me)).apply { joinRecord = MarmotJoinRecord(inviter = stranger, accepted = true) }.isKnown(following))
    }

    @Test
    fun onlyKnownGroupsAndUnhiddenSendersPush() {
        val known = room(emptyList(), listOf(me)).apply { joinRecord = MarmotJoinRecord(inviter = followed) }
        val request = room(emptyList(), listOf(me)).apply { joinRecord = MarmotJoinRecord(inviter = stranger) }
        val isHidden = { key: String -> key == muted }
        assertTrue(marmotGroupMessageMayNotify(known, followed, following, isHidden))
        assertFalse(marmotGroupMessageMayNotify(known, muted, following, isHidden))
        assertFalse(marmotGroupMessageMayNotify(request, stranger, following, isHidden))
        assertFalse(marmotGroupMessageMayNotify(null, followed, following, isHidden))
    }

    @Test
    fun groupRelaysAreCappedAndPublic() {
        val listed = (1..50).map { "wss://relay$it.example.com" } + listOf("ws://127.0.0.1:4869", "ws://192.168.1.10", "ws://printer.local")
        val selected = MarmotGroupRelays.select(listOf("ws://192.168.1.10", "ws://127.0.0.1:4869") + listed)
        assertEquals(MarmotGroupRelays.MAX, selected.size)
        assertTrue(selected.none { it.url.contains("127.0.0.1") || it.url.contains("192.168") || it.url.contains(".local") })

        val mine = RelayUrlNormalizer.normalize("ws://127.0.0.1:4869")
        assertTrue(mine in MarmotGroupRelays.select(listOf("ws://127.0.0.1:4869"), ownRelays = setOf(mine)), "the user's own local relay still works")
    }
}
