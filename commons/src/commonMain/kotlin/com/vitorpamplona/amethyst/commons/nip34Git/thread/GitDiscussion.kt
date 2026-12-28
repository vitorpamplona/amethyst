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
package com.vitorpamplona.amethyst.commons.nip34Git.thread

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip10Notes.BaseThreadedEvent

/** A reply in an issue's, patch's or pull request's discussion and where it hangs. */
class GitDiscussionReply(
    val event: Event,
    /** What it answers: another reply, or the item. */
    val parentId: HexKey,
    /** 1 for an answer to the item, 2 for an answer to that, and so on. */
    val depth: Int,
)

/** The comments of an item as a tree, for a reader with no cache to thread them in. */
object GitDiscussion {
    /**
     * [replies] to the item [rootId], oldest first, each with its parent and depth. One whose parent
     * isn't among them (deleted, or on another relay) counts as an answer to the item.
     */
    fun of(
        rootId: HexKey,
        replies: Collection<Event>,
    ): List<GitDiscussionReply> {
        val parents = replies.associate { it.id to ((it as? BaseThreadedEvent)?.replyingTo() ?: rootId) }

        fun depthOf(id: HexKey): Int {
            var depth = 1
            var parent = parents[id]
            val seen = hashSetOf(id)
            while (parent != null && parent != rootId && parent in parents && seen.add(parent)) {
                depth++
                parent = parents[parent]
            }
            return depth
        }
        return replies
            .distinctBy { it.id }
            .sortedWith(compareBy<Event> { it.createdAt }.thenBy { it.id })
            .map { GitDiscussionReply(it, parents.getValue(it.id), depthOf(it.id)) }
    }
}
