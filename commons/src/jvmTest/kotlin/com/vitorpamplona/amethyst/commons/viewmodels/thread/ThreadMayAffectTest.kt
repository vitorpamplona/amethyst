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
package com.vitorpamplona.amethyst.commons.viewmodels.thread

import com.vitorpamplona.amethyst.commons.feeds.FeedContentState
import com.vitorpamplona.amethyst.commons.feeds.FeedFilter
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.StubCache
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A thread screen rebuilt itself on every event bundle, about once a second, for every thread in
 * the back stack. Only a bundle that reaches the thread does that now.
 */
class ThreadMayAffectTest {
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val me = "a".repeat(64)
    private val someone = "b".repeat(64)

    @AfterTest
    fun tearDown() = scope.cancel()

    private fun note(
        c: Char,
        author: String = someone,
    ) = Note(c.toString().repeat(64)).also { it.event = TextNoteEvent(it.idHex, author, 1000, emptyArray(), "hi", "0".repeat(128)) }

    private val root = note('1').also { it.replyTo = emptyList() }
    private val reply = note('2').also { it.replyTo = listOf(root) }
    private val shown = setOf(root, reply)

    private fun affects(vararg notes: Note) = ThreadFeedFilter.mayAffectThread(shown, notes.toSet(), root.idHex, me)

    @Test
    fun anUnrelatedBundleDoesNot() {
        val otherRoot = note('3')
        val otherReply = note('4').also { it.replyTo = listOf(otherRoot) }
        assertFalse(affects(otherRoot, otherReply))
    }

    @Test
    fun aReplyToAThreadNoteDoes() = assertTrue(affects(note('5').also { it.replyTo = listOf(reply) }))

    @Test
    fun aParentOfAThreadNoteDoes() {
        val parent = note('6')
        parent.addReply(root)
        assertTrue(affects(parent))
    }

    @Test
    fun aThreadNoteItselfDoes() = assertTrue(affects(reply))

    @Test
    fun anythingOfMineDoes() = assertTrue(affects(note('7', author = me)))

    private class CountingFilter(
        val affects: Boolean,
    ) : FeedFilter<Note>() {
        val scans = AtomicInteger(0)

        override fun feedKey(): Any = "thread"

        override fun feed(): List<Note> {
            scans.incrementAndGet()
            return emptyList()
        }

        override fun mayAffect(newItems: Set<Note>): Boolean = affects
    }

    @Test
    fun aFeedSkipsTheRebuildForABundleThatCannotAffectIt() {
        val skipping = CountingFilter(affects = false)
        val rebuilding = CountingFilter(affects = true)
        val a = FeedContentState(skipping, scope, StubCache())
        val b = FeedContentState(rebuilding, scope, StubCache())

        a.updateFeedWith(setOf(root))
        b.updateFeedWith(setOf(root))
        Thread.sleep(600) // past the 250 ms bundler

        assertEquals(0, skipping.scans.get())
        assertEquals(1, rebuilding.scans.get())
    }
}
