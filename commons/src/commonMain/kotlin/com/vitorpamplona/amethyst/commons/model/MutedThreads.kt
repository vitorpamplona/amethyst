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

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip10Notes.threadRootIdOrSelf

/** How many cached ancestors [isInMutedThread] looks at, at most. */
const val MUTED_THREAD_ANCESTRY_LIMIT = 64

/**
 * Whether [this] note belongs to one of the [mutedThreads]: it is one, names one as its root, or
 * has one among the notes it replies to, up the cached reply chain. The root a reply names is
 * the replier's word: one with no `root` marker or a made-up one would otherwise slip into a
 * muted thread. Walks at most [MUTED_THREAD_ANCESTRY_LIMIT] notes.
 */
fun Note.isInMutedThread(mutedThreads: Set<HexKey>): Boolean {
    if (mutedThreads.isEmpty()) return false
    if (isMutedHere(mutedThreads)) return true

    val start = replyTo
    if (start.isNullOrEmpty()) return false

    val seen = HashSet<Note>()
    val queue = ArrayDeque<Note>()
    seen.add(this)
    start.forEach { if (seen.add(it)) queue.addLast(it) }

    var visited = 0
    while (queue.isNotEmpty() && visited < MUTED_THREAD_ANCESTRY_LIMIT) {
        val note = queue.removeFirst()
        visited++
        if (note.isMutedHere(mutedThreads)) return true
        note.replyTo?.forEach { if (seen.add(it)) queue.addLast(it) }
    }
    return false
}

private fun Note.isMutedHere(mutedThreads: Set<HexKey>): Boolean {
    if (idHex in mutedThreads) return true
    val root = event?.threadRootIdOrSelf() ?: return false
    return root in mutedThreads
}
