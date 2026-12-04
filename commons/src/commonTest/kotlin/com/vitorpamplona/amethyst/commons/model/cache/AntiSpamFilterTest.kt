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
import com.vitorpamplona.quartz.nip23LongContent.LongFormContentEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The filter flags an author who posts the same long text again and again. A copy of someone
 * else's text is that copier's business: it must never count against the author copied.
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
    fun copiesByOtherAuthorsNeverFlagTheOriginalAuthor() {
        val filter = AntiSpamFilter()
        // Clones arrive first (relays send newest first), the original last.
        (1..6).forEach { filter.isSpam(note(NostrSignerSync(KeyPair()), 100L + it), null) }
        assertFalse(filter.isSpam(note(alice, 1), null), "the original was taken for a duplicate of a clone")
        assertTrue(
            filter.spamMessages
                .snapshot()
                .values
                .none { it.pubkeyHex == alice.pubKey },
        )
    }

    @Test
    fun anotherAuthorsCopyIsNotSpam() {
        val filter = AntiSpamFilter()
        assertFalse(filter.isSpam(note(alice, 1), null))
        assertFalse(filter.isSpam(note(bob, 2), null))
        assertTrue(filter.spamMessages.snapshot().isEmpty())
    }

    @Test
    fun anotherAuthorsCopyOfAnArticleIsNotSpam() {
        val filter = AntiSpamFilter()
        val a = alice.sign<LongFormContentEvent>(1, LongFormContentEvent.KIND, arrayOf(arrayOf("d", "x")), text)
        val b = bob.sign<LongFormContentEvent>(2, LongFormContentEvent.KIND, arrayOf(arrayOf("d", "x")), text)
        assertFalse(filter.isSpam(b, null))
        assertFalse(filter.isSpam(a, null))
        assertTrue(filter.spamMessages.snapshot().isEmpty())
    }

    @Test
    fun fiveRepeatsHideOnlyTheRepeater() {
        val filter = AntiSpamFilter()
        filter.isSpam(note(alice, 1), null)
        (2..6).forEach { filter.isSpam(note(bob, it.toLong()), null) }
        val spammers = filter.spamMessages.snapshot().values
        assertTrue(spammers.all { it.pubkeyHex == bob.pubKey })
        assertTrue(spammers.any { it.shouldHide() })
    }
}
