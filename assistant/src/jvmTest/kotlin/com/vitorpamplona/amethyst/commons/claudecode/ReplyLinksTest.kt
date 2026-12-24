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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.quartz.nip19Bech32.entities.NNote
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import kotlin.test.Test
import kotlin.test.assertEquals

class ReplyLinksTest {
    private val npub = NPub.create("a".repeat(64))
    private val note = NNote.create("b".repeat(64))

    @Test
    fun aBareReferenceGetsItsScheme() {
        assertEquals("Ask nostr:$npub about nostr:$note.", ReplyLinks.linked("Ask $npub about $note."))
    }

    @Test
    fun aReferenceAlreadyLinkedStaysAsWritten() {
        val text = "nostr:$npub, [Bob](nostr:$npub), https://njump.me/$npub and @$npub"
        assertEquals(text, ReplyLinks.linked(text))
    }

    @Test
    fun codeKeepsItsReferences() {
        val text = "Run `amy profile show $npub`:\n```\namy fetch --author $npub\n```\nthen ask $npub."
        assertEquals("Run `amy profile show $npub`:\n```\namy fetch --author $npub\n```\nthen ask nostr:$npub.", ReplyLinks.linked(text))
    }

    @Test
    fun anAddressKeepsTheReferenceInIt() {
        val text = "Open https://site.example/#$npub or https://site.example/?id=$note"
        assertEquals(text, ReplyLinks.linked(text))
    }

    @Test
    fun doubleBacktickCodeKeepsItsReferences() {
        val text = "Type ``amy dm send $npub `hi` `` to try."
        assertEquals(text, ReplyLinks.linked(text))
    }

    @Test
    fun aWordThatOnlyLooksLikeAReferenceStays() {
        assertEquals("See note12345678 in the log.", ReplyLinks.linked("See note12345678 in the log."))
    }

    @Test
    fun textWithoutReferencesIsTheSame() {
        assertEquals("You follow 12 people.", ReplyLinks.linked("You follow 12 people."))
    }
}
