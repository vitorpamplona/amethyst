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
package com.vitorpamplona.amethyst.commons.moderation

import com.vitorpamplona.amethyst.commons.model.AccountSyncedSettingsInternal
import com.vitorpamplona.amethyst.commons.model.DEFAULT_TOO_FAST_REPLY_SECONDS
import com.vitorpamplona.quartz.nip01Core.core.JsonMapper
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip17Dm.messages.ChatMessageEvent
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TooFastRepliesTest {
    private val alice = "a".repeat(64)
    private val bot = "b".repeat(64)
    private val rootId = "1".repeat(64)
    private val parentId = "2".repeat(64)

    private fun note(
        id: String,
        author: String,
        createdAt: Long,
        tags: Array<Array<String>> = emptyArray(),
    ) = TextNoteEvent(id, author, createdAt, tags, "hi", "0".repeat(128))

    private val parent = note(parentId, alice, 1_000)

    private fun replyAt(
        createdAt: Long,
        author: String = bot,
    ) = note(
        "3".repeat(64),
        author,
        createdAt,
        arrayOf(
            arrayOf("e", rootId, "", "root"),
            arrayOf("e", parentId, "", "reply"),
        ),
    )

    @Test
    fun directParentIsTheReplyMarkerNotTheRoot() {
        assertEquals(parentId, TooFastReplies.directParentId(replyAt(1_001)))
    }

    @Test
    fun aReactionIsNotAReply() {
        val reaction = ReactionEvent("4".repeat(64), bot, 1_001, arrayOf(arrayOf("e", parentId)), "+", "0".repeat(128))
        assertNull(TooFastReplies.directParentId(reaction))
    }

    @Test
    fun aDmIsNeverJudged() {
        val dm = ChatMessageEvent("5".repeat(64), bot, 1_001, arrayOf(arrayOf("p", alice), arrayOf("e", parentId)), "ok", "")
        assertNull(TooFastReplies.directParentId(dm))
    }

    @Test
    fun hidesAtOrUnderTheLimit() {
        assertTrue(TooFastReplies.isTooFast(replyAt(1_000), parent, 5))
        assertTrue(TooFastReplies.isTooFast(replyAt(1_005), parent, 5))
    }

    @Test
    fun keepsOverTheLimit() {
        assertFalse(TooFastReplies.isTooFast(replyAt(1_006), parent, 5))
    }

    @Test
    fun aReplyDatedBeforeItsParentCounts() {
        assertTrue(TooFastReplies.isTooFast(replyAt(990), parent, 5))
    }

    @Test
    fun zeroTurnsItOff() {
        assertFalse(TooFastReplies.isTooFast(replyAt(1_000), parent, 0))
    }

    @Test
    fun anAuthorAnsweringThemselvesIsNotABot() {
        assertFalse(TooFastReplies.isTooFast(replyAt(1_001, author = alice), parent, 5))
    }

    @Test
    fun settingsSavedBeforeTheSettingExistedGetTheDefault() {
        val settings = JsonMapper.fromJson<AccountSyncedSettingsInternal>("""{"security":{"maxHashtagLimit":8}}""")
        assertEquals(3, DEFAULT_TOO_FAST_REPLY_SECONDS)
        assertEquals(DEFAULT_TOO_FAST_REPLY_SECONDS, settings.security.hideRepliesFasterThanSeconds)
    }
}
