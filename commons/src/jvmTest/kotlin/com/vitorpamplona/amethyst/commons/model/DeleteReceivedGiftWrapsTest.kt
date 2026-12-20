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
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip17Dm.messages.ChatMessageEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * A recipient's kind 5 of a gift wrap removes the message it delivered, even after the wrap note
 * was collected (the usual case), and blocks the wrap when a relay sends it again. Nobody else's
 * kind 5 does: a wrap's id is public.
 */
class DeleteReceivedGiftWrapsTest {
    private val me = NostrSignerSync()
    private val spammer = NostrSignerSync()
    private val mallory = NostrSignerSync()

    @Test
    fun theRecipientsDeletionRemovesTheMessageAndBlocksTheWrap() {
        val rumor = ChatMessageEvent("e1".repeat(32), spammer.pubKey, 200, arrayOf(arrayOf("p", me.pubKey)), "buy now", "")
        val wrap = GiftWrapEvent.create(rumor, me.pubKey)
        // Only the message is cached, as after the wrap note was collected.
        val message = LocalCache.getOrCreateNote(rumor.id).apply { event = rumor }
        message.recordRumorHost(wrap)

        LocalCache.justConsume(mallory.sign(DeletionRequestEvent.buildForReceivedGiftWraps(listOf(wrap.id))), null, false)
        assertNotNull(LocalCache.getNoteIfExists(rumor.id), "a stranger can't delete my messages by naming the wrap")

        LocalCache.justConsume(me.sign(DeletionRequestEvent.buildForReceivedGiftWraps(listOf(wrap.id))), null, false)
        assertNull(LocalCache.getNoteIfExists(rumor.id), "the recipient's deletion removed the message")
        assertFalse(LocalCache.justConsume(wrap, null, false), "and the wrap doesn't come back")
        // Keep the note alive past the asserts so a GC can't pass this for the wrong reason.
        assertNotNull(message.event)
    }
}
