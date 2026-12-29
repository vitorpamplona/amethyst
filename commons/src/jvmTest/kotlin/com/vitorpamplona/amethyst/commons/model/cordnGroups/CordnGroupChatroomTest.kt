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
package com.vitorpamplona.amethyst.commons.model.cordnGroups

import com.vitorpamplona.cordn.groups.CordnCredential
import com.vitorpamplona.cordn.groups.CordnGroupPolicy
import com.vitorpamplona.cordn.spec01GroupMetadata.CordnGroupMetadata
import com.vitorpamplona.cordn.spec02Envelopes.CordnDeliveredMessage
import com.vitorpamplona.cordn.spec02Envelopes.CordnEnvelope
import com.vitorpamplona.cordn.spec02Envelopes.CordnMessageKinds
import com.vitorpamplona.cordn.spec02Envelopes.CordnMessageReferences
import com.vitorpamplona.mls.group.MlsGroup
import com.vitorpamplona.mls.tree.Extension
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The room a cordn screen renders.
 *
 * The rules under test are the ones that fail quietly. A room that keys on the
 * cursor duplicates history the moment a client re-syncs; a room that sorts on
 * one clock alone either lets a coordinator reorder the past or lets one bad
 * device clock scatter its owner's messages through it. Neither throws.
 */
class CordnGroupChatroomTest {
    private val alice = "a".repeat(64)
    private val bob = "b".repeat(64)
    private val coordinator = "c".repeat(64)

    private fun room() = CordnGroupChatroom("gid-1", coordinator)

    /** The target an annotation points at: id, its author, and its kind. */
    private fun target(
        id: String,
        author: HexKey,
        kind: Int = CordnMessageKinds.TEXT,
    ) = CordnMessageReferences.Target(id = id.padEnd(64, '0'), pubKey = author, kind = kind)

    private fun message(
        id: String,
        at: Long,
        cursor: Long,
        author: HexKey = alice,
        content: String = "msg-$id",
        kind: Int = CordnMessageKinds.TEXT,
        tags: Array<Array<String>> = emptyArray(),
    ) = CordnDeliveredMessage(
        CordnEnvelope(id = id.padEnd(64, '0'), pubKey = author, createdAt = at, kind = kind, tags = tags, content = content),
        cursor,
    )

    @Test
    fun `an encrypted custom emoji is found by the first reaction that carried it`() {
        val room = room()
        val text = message("m1", at = 100, cursor = 1)
        val media = arrayOf("emoji-media", "name party", "url https://blossom.example/p", "m image/png", "filename p.png", "x " + "1".repeat(64), "n " + "2".repeat(24), "v cordn-media-v1")

        fun react(
            id: String,
            cursor: Long,
            author: HexKey,
        ) = message(
            id,
            at = 100 + cursor,
            cursor = cursor,
            author = author,
            content = ":party:",
            kind = CordnMessageKinds.REACTION,
            tags = CordnMessageReferences.reactionTags(target("m1", alice)) + arrayOf(media),
        )

        room.addAll(listOf(text, react("r1", 2, bob), react("r2", 3, alice)))

        val emoji =
            room.annotations.value
                .customEmojiOf(text.envelope.id)
                .getValue(":party:")
        assertEquals("r1".padEnd(64, '0'), room.reactionCarrierOf(emoji.media!!)?.envelope?.id)
    }

    @Test
    fun `a calendar event's RSVPs fold onto it and are not rows of their own`() {
        val room = room()
        val event =
            message(
                "e1",
                at = 100,
                cursor = 1,
                content = "",
                kind = CordnMessageKinds.CALENDAR_TIME,
                tags = arrayOf(arrayOf("d", "standup"), arrayOf("title", "Standup"), arrayOf("start", "1767312000")),
            )

        fun rsvp(
            id: String,
            cursor: Long,
            author: HexKey,
            status: String,
        ) = message(
            id,
            at = 100 + cursor,
            cursor = cursor,
            author = author,
            content = "",
            kind = CordnMessageKinds.CALENDAR_RSVP,
            tags = arrayOf(arrayOf("a", "${CordnMessageKinds.CALENDAR_TIME}:$alice:standup"), arrayOf("status", status)),
        )

        room.addAll(listOf(event, rsvp("r1", 2, bob, "accepted"), rsvp("r2", 3, alice, "tentative"), rsvp("r3", 4, bob, "declined")))

        assertEquals(listOf(event.envelope.id), room.messages.value.map { it.envelope.id })
        val attendees =
            room.calendar.value.attendees
                .getValue(event.envelope.id)
        assertEquals(emptyList(), attendees.going)
        assertEquals(listOf(alice), attendees.maybe)
        assertEquals(listOf(bob), attendees.declined)
    }

    @Test
    fun `messages are keyed by envelope id, so a re-sync does not duplicate them`() {
        // spec/02.md §7: the envelope id is the identity, the cursor is a
        // delivery primitive. A catch_up after a restart re-walks the stream
        // and hands back messages we already have — with a NEW cursor, because
        // a cursor is coordinator-local. Keying on it would double the room
        // every time it recovers, which is exactly when it must not.
        val room = room()
        assertTrue(room.add(message("1", at = 10, cursor = 1)))

        assertFalse(room.add(message("1", at = 10, cursor = 99)), "same message, different cursor")

        assertEquals(1, room.messages.value.size)
    }

    @Test
    fun `messages are ordered as the coordinator delivered them`() {
        val room = room()
        room.add(message("3", at = 30, cursor = 3))
        room.add(message("1", at = 10, cursor = 1))
        room.add(message("2", at = 20, cursor = 2))

        assertEquals(listOf("msg-1", "msg-2", "msg-3"), room.messages.value.map { it.envelope.content })
    }

    @Test
    fun `a sender's clock cannot move their message in the room`() {
        // The rule the ordering exists for, and the only test that can tell
        // the two orders apart — everywhere else the cursor and created_at
        // agree. A device with a wrong clock, or a member who simply sets
        // whatever they like, must not be able to reorder the room: sorting on
        // created_at would let this message sit at the top of the history
        // forever, above things said long before it.
        val room = room()
        room.add(message("1", at = 1_000, cursor = 1, content = "said first"))
        room.add(message("2", at = 5, cursor = 2, content = "backdated to 1970"))

        assertEquals(
            listOf("said first", "backdated to 1970"),
            room.messages.value.map { it.envelope.content },
            "a backdated message jumped the queue",
        )
    }

    @Test
    fun `annotations are folded, not rendered as messages`() {
        // A reaction is not a line in the chat. Showing one would put a bare
        // "+" in the transcript and, worse, make it the room's preview.
        val room = room()
        room.add(message("1", at = 10, cursor = 1, content = "hello"))
        room.add(
            message(
                "2",
                at = 11,
                cursor = 2,
                author = bob,
                kind = CordnMessageKinds.REACTION,
                content = "+",
                tags = CordnMessageReferences.reactionTags(target("1", alice)),
            ),
        )

        assertEquals(listOf("hello"), room.messages.value.map { it.envelope.content })
        assertEquals(
            "hello",
            room.newest.value
                ?.envelope
                ?.content,
            "a reaction must not become the preview",
        )

        val reacted = room.annotations.value.reactions["1".padEnd(64, '0')]
        assertEquals(setOf(bob), reacted?.get("+"), "the reaction still has to land on its target")
    }

    @Test
    fun `an edit changes the rendered text without adding a row`() {
        val room = room()
        room.add(message("1", at = 10, cursor = 1, content = "typo"))
        room.add(
            message(
                "2",
                at = 11,
                cursor = 2,
                content = "fixed",
                kind = CordnMessageKinds.EDIT,
                tags = CordnMessageReferences.editTags(target("1", alice)),
            ),
        )

        assertEquals(1, room.messages.value.size)
        assertEquals("fixed", room.annotations.value.contentOf("1".padEnd(64, '0')))
    }

    @Test
    fun `the newest message drives the inbox preview`() {
        val room = room()
        room.add(message("1", at = 10, cursor = 1, content = "older"))
        room.add(message("2", at = 20, cursor = 2, content = "newer"))

        assertEquals(
            "newer",
            room.newest.value
                ?.envelope
                ?.content,
        )
    }

    @Test
    fun `an empty room previews nothing rather than failing`() {
        val room = room()
        assertNull(room.newest.value)
        assertTrue(room.messages.value.isEmpty())
    }

    @Test
    fun `addAll reports how many were actually new`() {
        // The count feeds unread badges, so counting a re-delivery would make
        // a recovering room look like it had new traffic.
        val room = room()
        room.add(message("1", at = 10, cursor = 1))

        val added = room.addAll(listOf(message("1", at = 10, cursor = 50), message("2", at = 20, cursor = 51)))

        assertEquals(1, added)
        assertEquals(2, room.messages.value.size)
    }

    @Test
    fun `a new room knows nothing until it is pointed at an MLS group`() {
        val room = room()

        assertNull(room.name.value)
        assertNull(room.description.value)
        assertEquals(emptyList(), room.members.value)
        assertEquals(0L, room.epoch.value)
    }

    @Test
    fun `refreshFrom reads the name, description and admins out of the metadata extension`() {
        val room = room()
        val metadata = CordnGroupMetadata(name = "Stage B", description = "the visible half", adminPubkeys = listOf(alice))

        room.refreshFrom(groupOf(alice, metadata))

        assertEquals("Stage B", room.name.value)
        assertEquals("the visible half", room.description.value)
        assertEquals(listOf(alice), room.adminPubkeys.value)
    }

    @Test
    fun `refreshFrom reads the icon and the image, and treats blank as none`() {
        val room = room()

        room.refreshFrom(groupOf(alice, CordnGroupMetadata(name = "Stage B", icon = "\uD83C\uDFB8", imageUrl = "https://example.test/g.png")))
        assertEquals("\uD83C\uDFB8", room.icon.value)
        assertEquals("https://example.test/g.png", room.imageUrl.value)

        room.refreshFrom(groupOf(alice, CordnGroupMetadata(name = "Stage B", icon = " ", imageUrl = "")))
        assertEquals(null, room.icon.value)
        assertEquals(null, room.imageUrl.value)
    }

    @Test
    fun `refreshFrom reports the creator as a member by account pubkey, not by hex-of-hex`() {
        val room = room()

        room.refreshFrom(groupOf(alice, CordnGroupMetadata(name = "Stage B")))

        // The trap MlsGroup.memberIdentityHex falls into: a cordn credential is
        // already 64 chars of hex, so hex-encoding it again gives 128.
        assertEquals(listOf(alice), room.members.value)
    }

    @Test
    fun `a group carrying no metadata extension leaves the room unnamed rather than mis-named`() {
        val room = room()
        room.refreshFrom(groupOf(alice, CordnGroupMetadata(name = "Stage B")))

        room.refreshFrom(MlsGroup.create(CordnCredential.of(bob).identity, policy = CordnGroupPolicy))

        // Not "Stage B" left over: the fields are derived from whatever group
        // they were last pointed at, never accumulated across groups.
        assertNull(room.name.value)
        assertEquals(emptyList(), room.adminPubkeys.value)
    }

    /** One such group used to throw here, and its coordinator's other groups stopped syncing with it. */
    @Test
    fun `metadata that cannot be decoded keeps the room's name and records no change`() {
        val room = room()
        val group = groupOf(alice, CordnGroupMetadata(name = "Stage B", adminPubkeys = listOf(alice)))
        room.refreshFrom(group)

        group.proposeGroupContextExtensions(
            group.extensions.filterNot { it.extensionType == CordnGroupMetadata.EXTENSION_TYPE } +
                Extension(CordnGroupMetadata.EXTENSION_TYPE, byteArrayOf(0, 9)),
        )
        group.commit()
        assertTrue(room.isStale(group))

        assertEquals(emptyList(), room.refreshFrom(group))
        assertEquals("Stage B", room.name.value)
        assertEquals(emptyList(), room.adminPubkeys.value)
        assertEquals(listOf(alice), room.members.value)
        assertFalse(room.isStale(group))
    }

    @Test
    fun `an empty admin list stays empty, because egalitarian is a choice and not a gap`() {
        val room = room()

        room.refreshFrom(groupOf(alice, CordnGroupMetadata(name = "Flat", adminPubkeys = emptyList())))

        assertTrue(room.adminPubkeys.value.isEmpty())
    }

    @Test
    fun `forgetting a coordinator drops its rooms and keeps everyone else's`() {
        // CordnRuntime.purge deletes one coordinator's files; the in-memory
        // list has to lose exactly the same rooms. A gid is unique only within
        // a coordinator, so two of them can hold the same gid as unrelated
        // groups -- dropping by gid would take a stranger's room with it.
        val list = CordnGroupList()
        val other = "d".repeat(64)
        list.getOrCreate(coordinator, "shared-gid")
        list.getOrCreate(other, "shared-gid")
        list.getOrCreate(other, "another")

        list.forgetCoordinator(coordinator)

        assertNull(list.get(coordinator, "shared-gid"))
        assertEquals(2, list.all.value.size)
        assertEquals(
            setOf(other),
            list.all.value
                .map { it.coordinatorPubKey }
                .toSet(),
        )
    }

    @Test
    fun `unread counts what other people said, past the read position`() {
        val room = CordnGroupChatroom("gid-1", coordinator, accountPubKey = alice)
        room.addAll(
            listOf(
                message("01", at = 10, cursor = 1, author = bob),
                message("02", at = 11, cursor = 2, author = bob),
            ),
        )
        assertEquals(2, room.unreadCount.value)

        room.markRead()
        assertEquals(0, room.unreadCount.value)

        room.add(message("03", at = 12, cursor = 3, author = bob))
        assertEquals(1, room.unreadCount.value)
    }

    @Test
    fun `your own messages are not unread, however they come back`() {
        // A message echoes back from the coordinator with a cursor past the
        // read position, exactly like someone else's. Counting it would badge
        // every room the moment its owner spoke in it.
        val room = CordnGroupChatroom("gid-1", coordinator, accountPubKey = alice)
        room.add(message("01", at = 10, cursor = 1, author = alice))

        assertEquals(0, room.unreadCount.value)
    }

    @Test
    fun `a reaction to something already read is not an unread message`() {
        val room = CordnGroupChatroom("gid-1", coordinator, accountPubKey = alice)
        room.add(message("01", at = 10, cursor = 1, author = bob))
        room.markRead()

        room.add(message("02", at = 11, cursor = 2, author = bob, content = "\uD83D\uDC4D", kind = CordnMessageKinds.REACTION, tags = arrayOf(arrayOf("e", "01".padEnd(64, '0')))))

        // Badging a room for a thumbs-up trains people to ignore the badge.
        assertEquals(0, room.unreadCount.value)
    }

    @Test
    fun `a restored read position is honoured before anything new arrives`() {
        val room = CordnGroupChatroom("gid-1", coordinator, accountPubKey = alice)
        room.addAll(
            listOf(
                message("01", at = 10, cursor = 1, author = bob),
                message("02", at = 11, cursor = 2, author = bob),
            ),
        )
        room.restoreState(draft = "half typed", lastReadCursor = 1)

        assertEquals("half typed", room.draft.value)
        assertEquals(1, room.unreadCount.value, "only the message past the saved cursor")
    }

    @Test
    fun `the stored draft never replaces text already typed`() {
        val room = room()
        room.draft.value = "typed before the restore"
        room.restoreState(draft = "", lastReadCursor = 0)
        assertEquals("typed before the restore", room.draft.value)
    }

    @Test
    fun `the stored draft is read once, so a later open cannot bring back sent text`() {
        val room = room()
        room.restoreState(draft = "old draft", lastReadCursor = 0)
        assertEquals("old draft", room.draft.value)
        // Sent: the screen clears the draft. The file still holds the old one until the room is left.
        room.draft.value = ""
        room.restoreState(draft = "old draft", lastReadCursor = 0)
        assertEquals("", room.draft.value)
    }

    @Test
    fun `a room is not loaded until its history is read`() {
        val room = room()
        assertFalse(room.historyLoaded.value)
        room.markHistoryLoaded()
        assertTrue(room.historyLoaded.value)
    }

    @Test
    fun `a room reads its group once per epoch`() {
        // An application message changes no group state, so the sync path skips the ratchet-tree
        // read for it unless the room is behind; a room that never read its group always is.
        val room = room()
        val group = groupOf(alice, CordnGroupMetadata(name = "Stage B"))

        assertTrue(room.isStale(group), "never read")
        room.refreshFrom(group)
        assertFalse(room.isStale(group), "read at this epoch")
    }

    @Test
    fun `filing a history in batches ends where filing it one by one does`() {
        // A catch-up is filed a batch at a time (CordnDeliveryBatcher); the room it leaves must be
        // the room one add per delivery leaves: rows, folded annotations, preview and unread.
        val history =
            (1..250).flatMap { i ->
                // Zero-padded: `message` pads ids to 64 chars, so "m1" and "m10" would collide.
                val id = "m" + i.toString().padStart(4, '0')
                val text = message(id, at = 1_000L - i, cursor = i * 2L, author = if (i % 3 == 0) alice else bob)
                if (i % 10 == 0) {
                    val reaction =
                        message(
                            "r" + i.toString().padStart(4, '0'),
                            at = 2_000L + i,
                            cursor = i * 2L + 1,
                            author = alice,
                            kind = CordnMessageKinds.REACTION,
                            content = "+",
                            tags = CordnMessageReferences.reactionTags(target(id, text.envelope.pubKey)),
                        )
                    listOf(text, reaction)
                } else {
                    listOf(text)
                }
            }
        // Arrival order is not cursor order, as after a re-sync.
        val arrival = history.reversed()

        val oneByOne = CordnGroupChatroom("gid-1", coordinator, accountPubKey = alice)
        arrival.forEach { oneByOne.add(it) }

        val batched = CordnGroupChatroom("gid-1", coordinator, accountPubKey = alice)
        arrival.chunked(100).forEach { batched.addAll(it) }

        assertEquals(oneByOne.messages.value, batched.messages.value)
        assertEquals(oneByOne.newest.value, batched.newest.value)
        assertEquals(oneByOne.unreadCount.value, batched.unreadCount.value)
        assertEquals(oneByOne.annotations.value.reactions, batched.annotations.value.reactions)
        assertEquals(250, batched.messages.value.size)
    }

    /** A real cordn group, created the way [CordnGroupManager.createGroup] does. */
    @Test
    fun `the first read of a group records no system event`() {
        val room = room()

        room.refreshFrom(groupOf(alice, CordnGroupMetadata(name = "Stage B")), atCursor = 3)

        assertEquals(emptyList(), room.systemEvents.value)
    }

    @Test
    fun `a later read records who came, who went and a new name, at the cursor that surfaced it`() {
        val room = room()
        room.refreshFrom(groupOf(alice, CordnGroupMetadata(name = "Stage B")))

        room.refreshFrom(groupOf(bob, CordnGroupMetadata(name = "Stage C")), atCursor = 7)

        assertEquals(
            listOf(
                CordnSystemEvent.MemberAdded(7, bob),
                CordnSystemEvent.MemberRemoved(7, alice),
                CordnSystemEvent.Renamed(7, "Stage C"),
            ),
            room.systemEvents.value,
        )
    }

    @Test
    fun `a change made through a call, with no cursor, lands after the newest message`() {
        val room = room()
        room.add(message("m1", at = 100, cursor = 5))
        room.refreshFrom(groupOf(alice, CordnGroupMetadata(name = "Stage B")))

        room.refreshFrom(groupOf(alice, CordnGroupMetadata(name = "Renamed")))

        assertEquals(listOf<CordnSystemEvent>(CordnSystemEvent.Renamed(6, "Renamed")), room.systemEvents.value)
    }

    @Test
    fun `a read names the committer and returns what it recorded`() {
        val room = room()
        room.refreshFrom(groupOf(alice, CordnGroupMetadata(name = "Stage B")))

        val recorded = room.refreshFrom(groupOf(alice, CordnGroupMetadata(name = "Stage C")), atCursor = 7, committer = bob)

        assertEquals(listOf<CordnSystemEvent>(CordnSystemEvent.Renamed(7, "Stage C", by = bob)), recorded)
        assertEquals(recorded, room.systemEvents.value)
    }

    @Test
    fun `rows restored from disk merge with live ones in cursor order, once each`() {
        val room = room()
        room.refreshFrom(groupOf(alice, CordnGroupMetadata(name = "Stage B")))
        room.refreshFrom(groupOf(alice, CordnGroupMetadata(name = "Stage C")), atCursor = 9, committer = bob)
        val live = room.systemEvents.value.single()
        val older = CordnSystemEvent.MemberAdded(3, bob, by = alice)

        room.restoreSystemEvents(listOf(live, older))

        assertEquals(listOf(older, live), room.systemEvents.value)
    }

    @Test
    fun `a read that changes nothing records nothing`() {
        val room = room()
        room.refreshFrom(groupOf(alice, CordnGroupMetadata(name = "Stage B")))

        room.refreshFrom(groupOf(alice, CordnGroupMetadata(name = " Stage B ")), atCursor = 9)
        room.refreshFrom(groupOf(alice, CordnGroupMetadata(name = "")), atCursor = 10)

        assertEquals(emptyList(), room.systemEvents.value)
    }

    @Test
    fun `two reads of the same change racing record it once`() {
        val before = groupOf(alice, CordnGroupMetadata(name = "Stage B"))
        val after = groupOf(bob, CordnGroupMetadata(name = "Stage B"))
        repeat(200) {
            val room = room()
            room.refreshFrom(before)
            val start = CountDownLatch(1)
            val threads =
                List(4) {
                    thread {
                        start.await()
                        room.refreshFrom(after, atCursor = 7)
                    }
                }
            start.countDown()
            threads.forEach { it.join() }

            assertEquals(
                listOf(CordnSystemEvent.MemberAdded(7, bob), CordnSystemEvent.MemberRemoved(7, alice)),
                room.systemEvents.value,
            )
        }
    }

    private fun groupOf(
        creator: HexKey,
        metadata: CordnGroupMetadata,
    ) = MlsGroup.create(
        identity = CordnCredential.of(creator).identity,
        policy = CordnGroupPolicy,
        initialExtensions = listOf(metadata.toExtension()),
        groupId = "gid-1".encodeToByteArray(),
    )

    @Test
    fun `a poll vote is never a row, nor the room's preview`() {
        // cordn-web 0.6.0 sends NIP-88 votes as kind 1018 with content
        // "Voted: …" for clients without polls. Rendering that content would
        // put words in the voter's mouth and make it the room's last message.
        val room = room()
        room.add(message("1", at = 10, cursor = 1, content = "Lunch?", kind = CordnMessageKinds.POLL))
        room.add(
            message(
                "2",
                at = 11,
                cursor = 2,
                author = bob,
                content = "Voted: Pizza",
                kind = CordnMessageKinds.POLL_RESPONSE,
                tags = arrayOf(arrayOf("e", "1".padEnd(64, '0')), arrayOf("response", "a")),
            ),
        )

        assertEquals(listOf("Lunch?"), room.messages.value.map { it.envelope.content })
        assertEquals(
            "Lunch?",
            room.newest.value
                ?.envelope
                ?.content,
        )
    }

    @Test
    fun `an RSVP is never a row`() {
        val room = room()
        room.add(message("1", at = 10, cursor = 1, content = "hi"))
        room.add(message("2", at = 11, cursor = 2, author = bob, content = "Going", kind = CordnMessageKinds.CALENDAR_RSVP))

        assertEquals(listOf("hi"), room.messages.value.map { it.envelope.content })
        assertEquals(
            "hi",
            room.newest.value
                ?.envelope
                ?.content,
        )
    }

    @Test
    fun `only the latest revision of a calendar event is a row`() {
        // calendar-events.md §5: a revision replaces the event in place.
        val room = room()
        val tags = arrayOf(arrayOf("d", "standup"), arrayOf("title", "Standup"), arrayOf("start", "1757000000"))
        room.add(message("1", at = 10, cursor = 1, content = "", kind = CordnMessageKinds.CALENDAR_TIME, tags = tags))
        room.add(message("2", at = 20, cursor = 2, content = "hello"))
        room.add(message("3", at = 30, cursor = 3, content = "", kind = CordnMessageKinds.CALENDAR_TIME, tags = tags))

        assertEquals(listOf("2", "3").map { it.padEnd(64, '0') }, room.messages.value.map { it.envelope.id })
        assertTrue(room.annotations.value.isRevised("3".padEnd(64, '0')))
    }
}
