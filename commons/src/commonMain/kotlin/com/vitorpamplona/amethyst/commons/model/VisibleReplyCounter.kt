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

/**
 * Counts the replies to [note] the thread screen shows: those [Account.isHiddenReply] lets through.
 *
 * Each reply is judged once. A recount after new replies arrive judges only the new ones, and every
 * reply is judged again only when an input of the rule changes: the hidden lists, the follow list
 * (a follow's reply is never too fast) or the too-fast limit. A reply judged visible before its
 * author's profile loaded is judged again on each count until it has: a hidden word can be in the
 * profile.
 *
 * Not thread-safe: one flow at a time calls [count].
 */
class VisibleReplyCounter(
    private val account: Account,
    private val note: Note,
) {
    private var hidden: LiveHiddenUsers? = null
    private var follows: Set<HexKey>? = null
    private var limit = 0
    private var visible = HashMap<Note, Boolean>()

    fun count(): Int {
        val hidden = account.hiddenUsers.flow.value
        val follows = account.followingKeySet()
        val limit = account.hideRepliesFasterThanSeconds()
        val ruleChanged = hidden !== this.hidden || follows !== this.follows || limit != this.limit
        this.hidden = hidden
        this.follows = follows
        this.limit = limit

        val known = if (ruleChanged) emptyMap() else visible
        val replies = note.replies
        // Rebuilt each count, so a reply that left the note leaves the map too.
        val next = HashMap<Note, Boolean>(replies.size)
        var count = 0
        for (reply in replies) {
            val isVisible = known[reply] ?: !account.isHiddenReply(reply, hidden)
            if (!isVisible || hidden.hiddenWordsMatcher.isEmpty || reply.author?.metadataOrNull() != null) {
                next[reply] = isVisible
            }
            if (isVisible) count++
        }
        visible = next
        return count
    }
}
