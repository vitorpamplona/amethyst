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
package com.vitorpamplona.amethyst.commons.model

import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.muteSets.MuteSetScreenHarness
import com.vitorpamplona.amethyst.commons.muteSets.awaitValue
import com.vitorpamplona.amethyst.commons.muteSets.testAccount
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip51Lists.muteList.MuteListEvent
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.MuteTag
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.UserTag
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.WordTag
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A reply counter counts only the replies the thread screen shows: a reply from a muted author, one
 * carrying a hidden word or one arriving too fast is left out, so a note whose only replies are
 * muted spam shows none. The counter judges each reply once, so these also check that a reply
 * judged before a mute, or before its author's profile loaded, is judged again.
 */
class VisibleReplyCounterTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val client = MuteSetScreenHarness.RecordingClient(scope = scope)

    // LocalCache is global and holds notes weakly: fresh keys keep tests apart, and these pins keep
    // the notes the test reads alive.
    private val keyPair = KeyPair()
    private val pins = mutableListOf<Note>()

    private val author = NostrSignerSync(KeyPair())
    private val friend = NostrSignerSync(KeyPair())
    private val mutedSpammer = NostrSignerSync(KeyPair())
    private val wordSpammer = NostrSignerSync(KeyPair())
    private val stranger = NostrSignerSync(KeyPair())

    @AfterTest
    fun tearDown() = scope.cancel()

    private fun consume(event: Event): Note {
        LocalCache.justConsume(event, null, true)
        return LocalCache.getOrCreateNote(event.id).also { pins.add(it) }
    }

    private fun reply(
        signer: NostrSignerSync,
        root: Event,
        at: Long,
        text: String,
    ) = consume(
        signer.sign<TextNoteEvent>(
            at,
            TextNoteEvent.KIND,
            arrayOf(arrayOf("e", root.id, "", "root"), arrayOf("p", root.pubKey)),
            text,
        ),
    )

    // Minutes apart from the root, so no reply is hidden for coming too fast unless a test says so.
    private val start = TimeUtils.now() - 3_600
    private val rootEvent = author.sign<TextNoteEvent>(start, TextNoteEvent.KIND, emptyArray(), "a note")

    private fun rootNote() = consume(rootEvent)

    private suspend fun muteList(
        vararg mutes: MuteTag,
        createdAt: Long = TimeUtils.now(),
    ) = consume(MuteListEvent.create(publicMutes = mutes.toList(), signer = NostrSignerInternal(keyPair), createdAt = createdAt))

    private suspend fun account(vararg mutes: MuteTag): Account {
        muteList(*mutes)
        val account = testAccount(AccountSettings(keyPair), NostrSignerInternal(keyPair), client, scope)
        val words = mutes.filterIsInstance<WordTag>().map { it.word }
        val users = mutes.filterIsInstance<UserTag>().map { it.pubKey }
        account.hiddenUsers.flow.awaitValue { it.hiddenWords.containsAll(words) && it.hiddenUsers.containsAll(users) }
        return account
    }

    @Test
    fun repliesTheUserHidLeaveTheCount() =
        runTest {
            val account = account(UserTag(mutedSpammer.pubKey), WordTag("evmnest"))
            val root = rootNote()
            val counter = VisibleReplyCounter(account, root)
            assertEquals(0, counter.count())

            reply(mutedSpammer, rootEvent, start + 600, "Claim your ETH reward now")
            reply(wordSpammer, rootEvent, start + 1_200, "Verify here: https://ai.evmnest.cc/?ref=x")
            assertEquals(2, root.replies.size)
            assertEquals(0, counter.count(), "only hidden replies: nothing to count")

            reply(friend, rootEvent, start + 1_800, "nice note")
            assertEquals(3, root.replies.size)
            assertEquals(1, counter.count())

            // A stranger's reply inside the default too-fast limit is hidden like a muted one.
            reply(stranger, rootEvent, start + 2, "first!")
            assertEquals(4, root.replies.size)
            assertEquals(1, counter.count())
        }

    @Test
    fun aMuteAfterTheRepliesWereCountedCountsThemAgain() =
        runTest {
            val account = account(WordTag("evmnest"))
            val root = rootNote()
            reply(friend, rootEvent, start + 600, "nice note")
            reply(mutedSpammer, rootEvent, start + 1_200, "Claim your ETH reward now")
            val counter = VisibleReplyCounter(account, root)
            assertEquals(2, counter.count())

            muteList(WordTag("evmnest"), UserTag(mutedSpammer.pubKey), createdAt = TimeUtils.now() + 1)
            account.hiddenUsers.flow.awaitValue { mutedSpammer.pubKey in it.hiddenUsers }

            assertEquals(1, counter.count())
        }

    @Test
    fun aHiddenWordInAProfileThatLoadsLaterCountsTheReplyAgain() =
        runTest {
            val account = account(WordTag("evmnest"))
            val root = rootNote()
            reply(wordSpammer, rootEvent, start + 600, "Claim your ETH reward now")
            val counter = VisibleReplyCounter(account, root)
            assertEquals(1, counter.count(), "no profile yet: nothing hides it")
            assertEquals(1, counter.count(), "still no profile")

            consume(wordSpammer.sign<MetadataEvent>(start, MetadataEvent.KIND, emptyArray(), """{"name":"evmnest.cc airdrops"}"""))
            assertEquals(0, counter.count())
        }

    @Test
    fun aTooFastReplyWhoseParentLoadsLaterCountsAgain() =
        runTest {
            val account = account(UserTag(mutedSpammer.pubKey))
            val root = rootNote()
            // A muted account's reply, then a stranger's reply to it two seconds later. Both tag the
            // root, so both are the root's replies; the first has not loaded when the second is counted.
            val parent =
                mutedSpammer.sign<TextNoteEvent>(
                    start + 600,
                    TextNoteEvent.KIND,
                    arrayOf(arrayOf("e", rootEvent.id, "", "root"), arrayOf("p", rootEvent.pubKey)),
                    "Claim your ETH reward now",
                )
            consume(
                stranger.sign<TextNoteEvent>(
                    start + 602,
                    TextNoteEvent.KIND,
                    arrayOf(arrayOf("e", rootEvent.id, "", "root"), arrayOf("e", parent.id, "", "reply"), arrayOf("p", parent.pubKey)),
                    "first!",
                ),
            )
            val counter = VisibleReplyCounter(account, root)
            assertEquals(1, counter.count(), "its parent unknown, the reply cannot be judged too fast yet")

            consume(parent)
            assertEquals(0, counter.count())
        }

    @Test
    fun followingAStrangerCountsTheirFastReply() =
        runTest {
            val account = account()
            val root = rootNote()
            reply(stranger, rootEvent, start + 2, "first!")
            val counter = VisibleReplyCounter(account, root)
            assertEquals(0, counter.count())

            consume(ContactListEvent.create("", arrayOf(arrayOf("p", stranger.pubKey)), NostrSignerInternal(keyPair)))
            account.kind3FollowList.flow.awaitValue { stranger.pubKey in it.authors }

            assertEquals(1, counter.count(), "a follow's reply is never too fast")
        }
}
