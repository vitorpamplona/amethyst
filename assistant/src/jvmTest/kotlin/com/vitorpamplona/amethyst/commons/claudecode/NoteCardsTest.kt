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

import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.entities.NNote
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class NoteCardsTest {
    private val a = "a".repeat(64)
    private val b = "b".repeat(64)

    @Test
    fun findsEachEntrysIdInOrder() {
        val article = NAddress.create(30023, b, "my-post", null)
        val result =
            "Latest notes:\n\n${NNote.create(a)} · Bob · 2m · kind 1\nhi, see note1 in the text\n\n" +
                "$article · you · 5m · kind 30023\nMy post — text\n\n${NNote.create(a)} · Bob · 2m · kind 1\nagain"
        assertEquals(listOf(NNote.create(a), article), NoteCards.idsOf(result))
    }

    @Test
    fun nothingInAnAnswerWithoutNotes() {
        assertTrue(NoteCards.idsOf("No notes found.").isEmpty())
        assertTrue(NoteCards.idsOf("note1notanid · Bob").isEmpty())
    }

    @Test
    fun messagesAsBubblesTheRestAsCards() {
        assertEquals(NoteCards.Style.MESSAGES, NoteCards.styleOf(MessagesToolServer.READ_RECENT))
        assertEquals(NoteCards.Style.MESSAGES, NoteCards.styleOf("mcp__${MessagesToolServer.NAME}__${MessagesToolServer.READ}"))
        assertEquals(NoteCards.Style.NOTES, NoteCards.styleOf(ReadingToolServer.READ_FEED))
        assertEquals(NoteCards.Style.NOTES, NoteCards.styleOf("mcp__${AccountToolServer.NAME}__${AccountToolServer.READ_THREAD}"))
    }

    @Test
    fun otherToolsStayText() {
        assertNull(NoteCards.styleOf(MessagesToolServer.LIST))
        assertNull(NoteCards.styleOf(AccountToolServer.READ_NOTIFICATIONS))
        assertNull(NoteCards.styleOf("mcp__other__${ReadingToolServer.READ_FEED}"))
        // A tool of another server with the same name is not the app's.
        assertNull(NoteCards.styleOf("mcp__${ReadingToolServer.NAME}__${MessagesToolServer.READ}"))
    }

    @Test
    fun aReadHoldsTheNotesItNamesEvenBeforeTheyLoad() =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val account = testAccount(NostrSignerInternal(KeyPair()), EmptyNostrClient(), scope)
                val unknown = "d".repeat(64)
                val result = "Latest notes:\n\n${NNote.create(unknown)} · Bob · 2m · kind 1\ngm"
                val notes = NoteCards.notesOf(ReadingToolServer.READ_FEED, result, account)
                // A placeholder the cache files under its id, to fill once the note lands.
                assertEquals(listOf(unknown), notes.map { it.idHex })
                assertSame(notes.single(), LocalCache.getNoteIfExists(unknown))
                assertTrue(NoteCards.notesOf(MessagesToolServer.LIST, result, account).isEmpty(), "a text tool keeps no notes")
            } finally {
                scope.cancel()
            }
        }
}
