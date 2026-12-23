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
package com.vitorpamplona.amethyst.commons.relayClient.oneshot

import com.vitorpamplona.amethyst.commons.model.nip51Lists.HiddenUsersState
import com.vitorpamplona.amethyst.commons.model.serverList.MergedFollowListsState.AllFollows
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.hashtag
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip51Lists.muteList.MuteListEvent
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.UserTag
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.WordTag
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayInfo
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayType
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HomeFeedLoaderTest {
    private fun signer(n: Int) = NostrSignerInternal(KeyPair(n.toString(16).padStart(64, '0').hexToByteArray()))

    private val me = signer(0xf031)
    private val alice = signer(0xf032)
    private val bob = signer(0xf033)
    private val carol = signer(0xf034)

    private val aliceOut = relay("alice-home-out")
    private val bobOut = relay("bob-home-out")

    private suspend fun outbox(
        who: NostrSignerInternal,
        relay: NormalizedRelayUrl,
    ) = AdvertisedRelayListEvent.create(listOf(AdvertisedRelayInfo(relay, AdvertisedRelayType.WRITE)), who)

    @Test
    fun homeAsksEachFollowOnTheirOutboxSplitsThreadsFromRepliesAndHidesMutes() =
        runTest {
            val access = FakeRelayAccess()
            access.publish(relay("bootstrap"), outbox(alice, aliceOut), outbox(bob, bobOut))

            val root = alice.sign(TextNoteEvent.build("alice's thread", createdAt = 100))
            val reply = alice.sign(TextNoteEvent.build("alice replies", EventHintBundle(root, aliceOut), createdAt = 110))
            val strangers = carol.sign(TextNoteEvent.build("not followed", createdAt = 120))
            val bobs = bob.sign(TextNoteEvent.build("bob is muted", createdAt = 130))
            access.publish(aliceOut, root, reply, strangers)
            access.publish(bobOut, bobs)

            // Bob is muted, publicly; the list is in the store.
            access.storeAll(MuteListEvent.create(UserTag(bob.pubKey), isPrivate = false, signer = me))

            val loader = HomeFeedLoader(access, timeoutMs = 1)
            val hidden = loader.hiddenUsers(me.pubKey, me)
            assertTrue(bob.pubKey in hidden.hiddenUsers)

            val feed = loader.load(setOf(alice.pubKey, bob.pubKey), hidden, limit = 10)

            assertEquals(listOf(root.id), feed.threads.map { it.idHex })
            assertEquals(listOf(reply.id), feed.conversations.map { it.idHex })
            // Each follow is asked where they write.
            assertTrue(aliceOut in feed.queriedRelays)
            assertTrue(bobOut in feed.queriedRelays)
        }

    @Test
    fun theWindowAndTheLimitApply() =
        runTest {
            val access = FakeRelayAccess()
            access.publish(relay("bootstrap"), outbox(alice, aliceOut))
            val notes = (1..5).map { alice.sign(TextNoteEvent.build("note $it", createdAt = 1_000L + it)) }
            access.publish(aliceOut, *notes.toTypedArray())

            val loader = HomeFeedLoader(access, timeoutMs = 1)
            val feed = loader.load(setOf(alice.pubKey), loader.hiddenUsers(me.pubKey, null), limit = 2, until = 1_004)

            assertEquals(listOf(notes[3].id, notes[2].id), feed.threads.map { it.idHex })
        }

    @Test
    fun theThreadHidesWhatTheMuteListHides() =
        runTest {
            val root = alice.sign(TextNoteEvent.build("a thread", createdAt = 200))
            val bobsReply = bob.sign(TextNoteEvent.build("muted reply", EventHintBundle(root, aliceOut), createdAt = 210))
            val carolsReply = carol.sign(TextNoteEvent.build("fine reply", EventHintBundle(root, aliceOut), createdAt = 220))
            val access = FakeRelayAccess()
            access.storeAll(MuteListEvent.create(UserTag(bob.pubKey), isPrivate = false, signer = me))

            val loader = HomeFeedLoader(access, timeoutMs = 1)
            val hidden = loader.hiddenUsers(me.pubKey, me)
            val notes = listOf(root, bobsReply, carolsReply).map { loader.notes.add(it)!! }

            assertEquals(listOf(false, true, false), notes.map { HiddenUsersState.hides(hidden, it) })
        }

    @Test
    fun allFollowsBringInFollowedHashtagsUnderTheAccountsWordsAndHashtagLimit() =
        runTest {
            val access = FakeRelayAccess()
            access.publish(relay("bootstrap"), outbox(alice, aliceOut))
            val alices = alice.sign(TextNoteEvent.build("alice's note", createdAt = 300))
            // Carol is not followed; her note shows for the hashtag the account follows.
            val tagged = carol.sign(TextNoteEvent.build("about #kotlin", createdAt = 310) { hashtag("kotlin") })
            val spammy = carol.sign(TextNoteEvent.build("#kotlin spam", createdAt = 320) { (1..6).forEach { hashtag(if (it == 1) "kotlin" else "tag$it") } })
            val worded = carol.sign(TextNoteEvent.build("#kotlin with a hidden word: durian", createdAt = 330) { hashtag("kotlin") })
            // Followed hashtags are asked on the relays Home reads its follows on, as in the app.
            access.publish(aliceOut, alices, tagged, spammy, worded)

            val loader = HomeFeedLoader(access, timeoutMs = 1)
            // What the account's hiddenUsers state assembles: a muted word and the synced hashtag limit.
            val hidden = HiddenUsersState.liveHiddenUsers(blockList = emptyList(), muteList = listOf(WordTag("durian")), maxHashtagLimit = 5)
            val feed = loader.load(AllFollows(authors = setOf(alice.pubKey), hashtags = setOf("kotlin")), hidden, limit = 10)

            assertEquals(listOf(tagged.id, alices.id), feed.threads.map { it.idHex })
            assertEquals(setOf(aliceOut), feed.queriedRelays)
        }
}
