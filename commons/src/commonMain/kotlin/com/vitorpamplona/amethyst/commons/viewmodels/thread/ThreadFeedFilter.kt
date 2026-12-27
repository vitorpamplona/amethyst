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

import androidx.compose.runtime.Immutable
import com.vitorpamplona.amethyst.commons.feeds.FeedFilter
import com.vitorpamplona.amethyst.commons.model.IAccount
import com.vitorpamplona.amethyst.commons.model.LevelSignature
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.ThreadAssembler
import com.vitorpamplona.amethyst.commons.model.ThreadLevelCalculator
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.cache.ICacheProvider
import com.vitorpamplona.quartz.nip34Git.issue.GitIssueEvent
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.collections.immutable.toImmutableSet
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.minusAssign
import kotlin.concurrent.atomics.plusAssign

/**
 * Filter for assembling and sorting thread feeds.
 *
 * This filter uses ThreadAssembler to find all notes in a thread and
 * ThreadLevelCalculator to sort them by reply level and relevance.
 *
 * @param account The current user's account (provides user profile and following set)
 * @param noteId The root note ID of the thread to display
 * @param cacheProvider The cache provider for accessing notes
 */
@Immutable
class ThreadFeedFilter(
    val account: IAccount,
    private val noteId: String,
    private val cacheProvider: ICacheProvider,
) : FeedFilter<Note>() {
    override fun feedKey(): String = noteId

    // The notes the last finished build showed, and how many builds are walking the cache now.
    // A bundle that reaches none of those notes cannot change the thread: see [mayAffect].
    @Volatile
    private var lastThread: Set<Note>? = null

    @OptIn(ExperimentalAtomicApi::class)
    private val buildsRunning = AtomicInt(0)

    @OptIn(ExperimentalAtomicApi::class)
    override fun feed(): List<Note> {
        buildsRunning += 1
        try {
            val notes = thread(noteId, cacheProvider, account.userProfile(), account.followingKeySet())
            // Published before the count drops, so a bundle checked after this build sees its notes.
            lastThread = notes.toHashSet()
            return notes
        } finally {
            buildsRunning -= 1
        }
    }

    /**
     * Every event bundle (about one a second) rebuilt every open thread: the thread walk and the
     * level sort, for each thread screen in the back stack. Only a bundle that reaches the thread
     * can change it. While a build runs, its notes are not known yet, so any bundle counts.
     */
    @OptIn(ExperimentalAtomicApi::class)
    override fun mayAffect(newItems: Set<Note>): Boolean {
        if (buildsRunning.load() > 0) return true
        val shown = lastThread ?: return true
        return mayAffectThread(shown, newItems, noteId, account.userProfile().pubkeyHex)
    }

    companion object {
        /**
         * Whether [newItems] can change the thread of [noteId], last built as [shown]: a note of
         * it (an event that arrived for a placeholder, a newer version), a reply to one of its
         * notes, a parent of one, the opened note itself, or anything of [myPubkey]'s (a contact
         * list moves the reply order; a draft).
         */
        fun mayAffectThread(
            shown: Set<Note>,
            newItems: Set<Note>,
            noteId: String,
            myPubkey: String,
        ): Boolean =
            newItems.any { note ->
                note in shown ||
                    note.idHex == noteId ||
                    note.event?.pubKey == myPubkey ||
                    note.replyTo?.any { it in shown } == true ||
                    note.replies.any { it in shown }
            }

        /**
         * The thread [noteId] belongs to, in the order the thread screen shows it: assembled
         * by [ThreadAssembler], ordered by [ThreadLevelCalculator] reply-level signatures
         * (the thread author's own replies first, then [me], then people [me] follows, then
         * everyone else). Shared with amy's `notes thread`.
         */
        fun thread(
            noteId: String,
            cacheProvider: ICacheProvider,
            me: User,
            followingKeySet: Set<String>,
        ): List<Note> {
            val cachedSignatures: MutableMap<Note, LevelSignature> = mutableMapOf()
            val eventsToWatch = ThreadAssembler(cacheProvider).findThreadFor(noteId) ?: return emptyList()

            // Filter out drafts made by other accounts on device
            val filteredEvents =
                eventsToWatch.allNotes
                    .filter { !it.isDraft() || (it.author?.pubkeyHex == me.pubkeyHex) }
                    .toImmutableSet()
            val filteredThreadInfo = ThreadAssembler.ThreadInfo(eventsToWatch.root, filteredEvents)

            val eventsInHex = filteredThreadInfo.allNotes.map { it.idHex }.toSet()
            val now = TimeUtils.now()
            // An issue, patch or PR thread is its history: comments, status changes and pushes in
            // the order they happened, as forges and gitworkshop list them.
            val chronological = eventsToWatch.root.event.let { it is GitIssueEvent || it is GitPatchEvent || it is GitPullRequestEvent }

            val signatures =
                filteredThreadInfo.allNotes.associateWith {
                    ThreadLevelCalculator
                        .replyLevelSignature(
                            it,
                            eventsInHex,
                            cachedSignatures,
                            me,
                            followingKeySet,
                            now,
                            chronological,
                        ).signature
                }

            // Currently orders by date of each event, descending, at each level of the reply stack
            val order =
                compareByDescending<Note> { signatures[it] }
                    .thenBy { it.idHex }

            return filteredThreadInfo.allNotes.sortedWith(order)
        }
    }
}
