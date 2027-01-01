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
package com.vitorpamplona.amethyst.commons.viewmodels

import com.vitorpamplona.amethyst.commons.feeds.AdditiveFeedFilter
import com.vitorpamplona.amethyst.commons.feeds.ChangesFlowFilter
import com.vitorpamplona.amethyst.commons.model.ListChange
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals

/** An open chat ([ListChangeFeedViewModel]) shows a message that arrives while it opens. */
class ListChangeFeedViewModelTest {
    private fun message(id: String) = Note(id.repeat(64)).also { it.event = TextNoteEvent(it.idHex, "a".repeat(64), 1L, emptyArray(), id, "0".repeat(128)) }

    private class Room(
        first: Note,
    ) : AdditiveFeedFilter<Note>(),
        ChangesFlowFilter<Note> {
        val messages = CopyOnWriteArraySet(listOf(first))
        val changes = MutableSharedFlow<ListChange<Note>>(0, 100, BufferOverflow.DROP_OLDEST)
        private val loaded = CountDownLatch(1)
        var arriving: Note? = null

        /** As the listener is about to subscribe: once a load read the room, if one runs before it, a message lands. */
        override fun changesFlow(): MutableSharedFlow<ListChange<Note>> {
            val _ = loaded.await(500, TimeUnit.MILLISECONDS)
            arriving?.let {
                messages.add(it)
                changes.tryEmit(ListChange.Addition(it))
            }
            return changes
        }

        override fun feedKey() = "room"

        override fun limit() = 100

        override fun feed(): List<Note> = messages.toList().also { loaded.countDown() }

        override fun applyFilter(newItems: Set<Note>) = newItems

        override fun sort(items: Set<Note>) = items.toList()
    }

    @Test
    fun aMessageThatArrivesAsTheChatOpensIsShown() =
        runBlocking {
            val first = message("1")
            val second = message("2")
            val room = Room(first).apply { arriving = second }
            val chat = object : ListChangeFeedViewModel(room, LocalCache) {}

            val _ = withTimeoutOrNull(3_000) { while (chat.feedState.visibleNotes().size < 2) delay(20) }
            assertEquals(setOf(first, second), chat.feedState.visibleNotes().toSet())
        }
}
