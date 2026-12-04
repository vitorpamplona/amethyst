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

import com.vitorpamplona.quartz.experimental.notifications.wake.WakeUpEvent
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BroadcastEventIntakeTest {
    private var now = 0L
    private val signer = NostrSignerInternal(KeyPair())

    private fun intake() =
        BroadcastEventIntake(
            bucket =
                KeyedTokenBucket(
                    perKeyCapacity = BroadcastEventIntake.BURST,
                    perKeyRefillPerSecond = BroadcastEventIntake.PER_SECOND,
                    globalCapacity = BroadcastEventIntake.BURST,
                    globalRefillPerSecond = BroadcastEventIntake.PER_SECOND,
                    nowMs = { now },
                ),
        )

    @Test
    fun missingOrOversizedPayloadsAreRefused() {
        val intake = intake()
        assertFalse(intake.admitPayload(null))
        assertFalse(intake.admitPayload(" "))
        assertFalse(intake.admitPayload("x".repeat(BroadcastEventIntake.MAX_PAYLOAD_CHARS + 1)))
        assertTrue(intake.admitPayload("{}"))
    }

    @Test
    fun aBurstIsCappedAndRefills() {
        val intake = intake()
        val admitted = (1..500).count { intake.admitPayload("{}") }
        assertEquals(BroadcastEventIntake.BURST.toInt(), admitted)
        now += 1_000
        assertTrue(intake.admitPayload("{}"))
    }

    @Test
    fun wakeUpsCannotComeInThroughABroadcast() =
        runBlocking {
            val note = signer.sign(TextNoteEvent.build("hello"))
            val wake = signer.sign(WakeUpEvent.build(EventHintBundle(note)))
            val like = signer.sign(ReactionEvent.build("+", EventHintBundle(note)))
            assertFalse(intake().admitEvent(wake))
            assertTrue(intake().admitEvent(like))
        }
}
