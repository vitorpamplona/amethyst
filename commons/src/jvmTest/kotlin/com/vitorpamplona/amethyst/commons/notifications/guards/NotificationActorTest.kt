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
package com.vitorpamplona.amethyst.commons.notifications.guards

import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip18Reposts.RepostEvent
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NotificationActorTest {
    private val me = NostrSignerInternal(KeyPair())
    private val muted = NostrSignerInternal(KeyPair())
    private val friend = NostrSignerInternal(KeyPair())
    private val isHidden = { key: String -> key == muted.pubKey }

    @Test
    fun aMutedReactorOrBoosterDoesNotNotify() =
        runBlocking {
            val myNote = me.sign(TextNoteEvent.build("mine"))
            val mutedLike = muted.sign(ReactionEvent.build("+", EventHintBundle(myNote)))
            val mutedBoost = muted.sign(RepostEvent.build(EventHintBundle(myNote)))
            val friendLike = friend.sign(ReactionEvent.build("+", EventHintBundle(myNote)))

            assertEquals(muted.pubKey, notificationActorOf(mutedLike))
            assertTrue(isFromHiddenActor(mutedLike, isHidden))
            assertTrue(isFromHiddenActor(mutedBoost, isHidden))
            assertFalse(isFromHiddenActor(friendLike, isHidden))
        }
}
