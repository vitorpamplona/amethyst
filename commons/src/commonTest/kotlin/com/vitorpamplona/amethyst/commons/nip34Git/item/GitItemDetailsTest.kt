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
package com.vitorpamplona.amethyst.commons.nip34Git.item

import com.vitorpamplona.amethyst.commons.nip34Git.actions.GitTemplates
import com.vitorpamplona.amethyst.commons.nip34Git.authority.GitAuthority
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip32Labeling.LabelEvent
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestUpdateEvent
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusAppliedEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusClosedEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GitItemDetailsTest {
    private val sig = "0".repeat(128)
    private val author = "1".repeat(64)
    private val owner = "2".repeat(64)
    private val stranger = "4".repeat(64)
    private val root = "a".repeat(64)

    private val repo = GitRepositoryEvent("c".repeat(64), owner, 1, arrayOf(arrayOf("d", "repo")), "", sig)
    private val authority = GitAuthority.of(mapOf("repo" to mapOf(owner to repo)))
    private val pr = GitPullRequestEvent(root, author, 10, arrayOf(arrayOf("a", "30617:$owner:repo"), arrayOf("subject", "Fix it"), arrayOf("c", "1".repeat(40)), arrayOf("clone", "https://a.example/x.git")), "", sig)

    private var next = 0

    private fun id() = (++next).toString(16).padStart(64, '0')

    private fun details(vararg related: Event) = GitItemDetails(pr, related.toList(), authority, now = 1_000)

    private fun label(
        by: String,
        at: Long,
        vararg labels: String,
    ) = LabelEvent(id(), by, at, arrayOf(arrayOf("e", root), *labels.map { arrayOf("l", it, "#t") }.toTypedArray(), arrayOf("L", "#t")), "", sig)

    private fun comment(
        by: String,
        at: Long,
        parent: String = root,
    ) = CommentEvent(id(), by, at, arrayOf(arrayOf("E", root), arrayOf("K", "1618"), arrayOf("e", parent), arrayOf("k", if (parent == root) "1618" else "1111")), "hi", sig)

    @Test
    fun onlyAMembersStatusCounts() {
        val byStranger = GitStatusAppliedEvent(id(), stranger, 30, arrayOf(arrayOf("e", root, "", "root")), "", sig)
        assertNull(details(byStranger).status)
        assertEquals(1, details(byStranger).statusEvents.size)

        val byOwner = GitStatusClosedEvent(id(), owner, 20, arrayOf(arrayOf("e", root, "", "root")), "", sig)
        assertEquals(byOwner, details(byStranger, byOwner).status)
    }

    @Test
    fun labelsOfStrangersAreLeftOut() {
        assertEquals(listOf("bug"), details(label(owner, 20, "bug"), label(stranger, 21, "spam")).labels)
    }

    @Test
    fun theLatestAuthorisedUpdateNamesTheTip() {
        fun update(
            by: String,
            at: Long,
            commit: String,
        ) = GitPullRequestUpdateEvent(id(), by, at, arrayOf(arrayOf("E", root), arrayOf("P", author), arrayOf("c", commit), arrayOf("clone", "https://b.example/x.git")), "", sig)

        assertEquals("1".repeat(40), details().currentCommit)
        val found = details(update(author, 20, "2".repeat(40)), update(stranger, 30, "3".repeat(40)))
        assertEquals("2".repeat(40), found.currentCommit)
        assertEquals(listOf("https://b.example/x.git", "https://a.example/x.git"), found.cloneUrls)
    }

    @Test
    fun commentsNameTheirParentAndComeOldestFirst() {
        val first = comment(stranger, 20)
        val answer = comment(author, 30, parent = first.id)
        val comments = details(answer, first).comments
        assertEquals(listOf(first.id, answer.id), comments.map { it.event.id })
        assertEquals(listOf(null, first.id), comments.map { it.parentId })
    }

    @Test
    fun relatedEventsAreGroupedOncePerItem() {
        val other = "b".repeat(64)
        val both = LabelEvent(id(), owner, 20, arrayOf(arrayOf("e", root), arrayOf("e", root), arrayOf("e", other)), "", sig)
        val grouped = GitItemDetails.relatedByItem(listOf(both, comment(author, 30)), setOf(root, other))
        assertEquals(2, grouped[root]?.size)
        assertEquals(1, grouped[other]?.size)
    }

    @Test
    fun aLabelIsTakenBackInAnyCaseAndKeepsTheOthers() {
        val mine = label(owner, 20, "Bug", "ui")
        val elsewhere = LabelEvent(id(), owner, 21, arrayOf(arrayOf("e", "b".repeat(64)), arrayOf("l", "bug", "#t"), arrayOf("L", "#t")), "", sig)
        val toDelete = GitTemplates.labelEventsToDelete(pr, listOf(mine, elsewhere, label(author, 22, "bug")), setOf("BUG"), owner)
        assertEquals(listOf(mine), toDelete)
        assertEquals(listOf("ui"), GitTemplates.labelsKeptAfterRemoving(toDelete, setOf("BUG")))
    }

    @Test
    fun aSeriesListsEveryVersionOldestFirst() {
        fun patch(
            id: Char,
            by: String,
            at: Long,
            vararg tags: Array<String>,
        ) = GitPatchEvent(id.toString().repeat(64), by, at, arrayOf(arrayOf("a", "30617:$owner:repo"), *tags), "", sig)

        val series = patch('d', author, 10, arrayOf("t", "root"))

        fun version(
            id: Char,
            by: String,
            at: Long,
        ) = patch(id, by, at, arrayOf("t", "root"), arrayOf("t", "root-revision"), arrayOf("e", series.id, "", "reply"))

        val second = version('e', author, 20)
        val third = version('f', author, 30)
        val found = GitItemDetails(series, listOf(third, version('9', stranger, 40), second), authority, now = 1_000)
        assertEquals(listOf<Event>(second, third), found.seriesRevisions)
    }
}
