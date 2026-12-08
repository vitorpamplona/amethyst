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
 * (a follow's reply is never too fast) or the too-fast limit. A reply judged visible while part of
 * what judges it had not loaded is judged once more when it has: its author's profile (a hidden
 * word can be in it) or the parent it replies to (a too-fast reply is measured against it).
 *
 * Not thread-safe: one flow at a time calls [count] and [clear].
 */
class VisibleReplyCounter(
    private val account: Account,
    private val note: Note,
) {
    private enum class Verdict { HIDDEN, VISIBLE, VISIBLE_UNTIL_LOADED }

    private var hidden: LiveHiddenUsers? = null
    private var follows: Set<HexKey>? = null
    private var limit = 0
    private var verdicts = HashMap<Note, Verdict>()

    fun count(): Int {
        val hidden = account.hiddenUsers.flow.value
        val follows = account.followingKeySet()
        val limit = account.hideRepliesFasterThanSeconds()
        if (hidden !== this.hidden || follows !== this.follows || limit != this.limit) {
            verdicts.clear()
            this.hidden = hidden
            this.follows = follows
            this.limit = limit
        }

        val replies = note.replies
        // Rebuilt each count, so a reply that left the note leaves the map too.
        val next = HashMap<Note, Verdict>(replies.size)
        var count = 0
        for (reply in replies) {
            val verdict =
                verdicts[reply]?.takeUnless { it == Verdict.VISIBLE_UNTIL_LOADED && !awaitsLoad(reply, hidden) }
                    ?: when {
                        account.isHiddenReply(reply, hidden) -> Verdict.HIDDEN
                        awaitsLoad(reply, hidden) -> Verdict.VISIBLE_UNTIL_LOADED
                        else -> Verdict.VISIBLE
                    }
            next[reply] = verdict
            if (verdict != Verdict.HIDDEN) count++
        }
        verdicts = next
        return count
    }

    /** Whether part of what judges [reply] has not loaded yet, so a visible verdict may still change. */
    private fun awaitsLoad(
        reply: Note,
        hidden: LiveHiddenUsers,
    ) = (!hidden.hiddenWordsMatcher.isEmpty && reply.author?.metadataOrNull() == null) || account.isTooFastReplyAwaitingParent(reply)

    /** Forgets every verdict, for when the count is not watched: the next [count] judges every reply. */
    fun clear() {
        verdicts = HashMap()
        hidden = null
    }
}
