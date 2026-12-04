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
package com.vitorpamplona.amethyst.commons.model.cache

import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The filter flags the same long text posted again, by its author or by anyone else: copy-spam
 * sent from many keys at once is one campaign.
 */
class AntiSpamFilterTest {
    private val alice = NostrSignerSync(KeyPair())
    private val bob = NostrSignerSync(KeyPair())

    private val text = "Buy cheap followers now at a totally legit website that is definitely not a scam, promise."

    private fun note(
        signer: NostrSignerSync,
        at: Long,
    ) = signer.sign<TextNoteEvent>(at, TextNoteEvent.KIND, emptyArray(), text)

    @Test
    fun theSameAuthorRepeatingItselfIsSpam() {
        val filter = AntiSpamFilter()
        assertFalse(filter.isSpam(note(alice, 1), null))
        assertTrue(filter.isSpam(note(alice, 2), null))
        assertEquals(
            setOf(alice.pubKey),
            filter.spamMessages
                .snapshot()
                .values
                .map { it.pubkeyHex }
                .toSet(),
        )
    }

    @Test
    fun theSameTextFromManyKeysIsSpam() {
        val filter = AntiSpamFilter()
        assertFalse(filter.isSpam(note(alice, 1), null))
        assertTrue(filter.isSpam(note(bob, 2), null))
        (3..6).forEach { assertTrue(filter.isSpam(note(NostrSignerSync(KeyPair()), it.toLong()), null)) }
        assertTrue(
            filter.spamMessages
                .snapshot()
                .values
                .any { it.shouldHide() },
        )
    }

    @Test
    fun theSameEventDeliveredAgainIsNotSpam() {
        val filter = AntiSpamFilter()
        val once = note(alice, 1)
        assertFalse(filter.isSpam(once, null))
        assertFalse(filter.isSpam(once, null))
    }
}
