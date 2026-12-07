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
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip51Lists.muteList.MuteListEvent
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
 * A reply counter counts only the replies the thread screen shows: a reply from a muted author or
 * one carrying a hidden word is left out, so a note whose only replies are muted spam shows none.
 */
class AccountVisibleReplyCountTest {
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

    @Test
    fun repliesTheUserHidLeaveTheCount() =
        runTest {
            val signer = NostrSignerInternal(keyPair)
            consume(
                MuteListEvent.create(
                    publicMutes = listOf(UserTag(mutedSpammer.pubKey), WordTag("evmnest")),
                    signer = signer,
                ),
            )
            val account = testAccount(AccountSettings(keyPair), signer, client, scope)
            account.hiddenUsers.flow.awaitValue { mutedSpammer.pubKey in it.hiddenUsers && "evmnest" in it.hiddenWords }

            // Minutes apart, so no reply is hidden for coming too fast.
            val start = TimeUtils.now() - 3_600
            val rootEvent = author.sign<TextNoteEvent>(start, TextNoteEvent.KIND, emptyArray(), "a note")
            val root = consume(rootEvent)

            reply(mutedSpammer, rootEvent, start + 600, "Claim your ETH reward now")
            reply(wordSpammer, rootEvent, start + 1_200, "Verify here: https://ai.evmnest.cc/?ref=x")
            assertEquals(2, root.replies.size)
            assertEquals(0, account.visibleReplyCount(root), "only hidden replies: nothing to count")

            reply(friend, rootEvent, start + 1_800, "nice note")
            assertEquals(3, root.replies.size)
            assertEquals(1, account.visibleReplyCount(root))
        }

    @Test
    fun aNoteWithoutRepliesCountsNone() {
        val signer = NostrSignerInternal(keyPair)
        val account = testAccount(AccountSettings(keyPair), signer, client, scope)
        val root = consume(author.sign<TextNoteEvent>(TimeUtils.now(), TextNoteEvent.KIND, emptyArray(), "alone ${keyPair.pubKey.toHexKey()}"))

        assertEquals(0, account.visibleReplyCount(root))
    }
}
