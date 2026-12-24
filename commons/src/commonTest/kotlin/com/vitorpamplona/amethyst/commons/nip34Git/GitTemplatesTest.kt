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
package com.vitorpamplona.amethyst.commons.nip34Git

import com.vitorpamplona.amethyst.commons.nip34Git.actions.GitTemplates
import com.vitorpamplona.amethyst.commons.nip34Git.authority.GitAuthority
import com.vitorpamplona.amethyst.commons.nip34Git.create.NewGitRepository
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip32Labeling.LabelEvent
import com.vitorpamplona.quartz.nip34Git.issue.GitIssueEvent
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryMembership
import com.vitorpamplona.quartz.nip34Git.review.GitReviewEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The NIP-34 events the app and `amy git` both build through [GitTemplates]. The app's authority
 * comes from its cache and amy's from [GitAuthority.of] over the announcements it drained; both
 * resolve the same membership, so these tests drive the templates with [GitAuthority.of].
 */
class GitTemplatesTest {
    private val sig = "0".repeat(128)
    private val owner = "1".repeat(64)
    private val coMaintainer = "2".repeat(64)
    private val author = "4".repeat(64)
    private val euc = "a".repeat(40)
    private val coordinate = Address(GitRepositoryEvent.KIND, owner, "din")
    private val coCoordinate = Address(GitRepositoryEvent.KIND, coMaintainer, "din")

    private fun repo(
        pubKey: HexKey,
        vararg maintainers: HexKey,
    ) = GitRepositoryEvent(pubKey.take(2).repeat(32), pubKey, 1, arrayOf(arrayOf("d", "din"), arrayOf("maintainers", *maintainers), arrayOf("r", euc, "euc")), "", sig)

    private val lead = repo(owner, coMaintainer)
    private val authority = GitAuthority.of(mapOf("din" to GitRepositoryMembership.latestByAuthor(listOf(lead, repo(coMaintainer, owner)), "din")))
    private val issue = GitIssueEvent("c".repeat(64), author, 10, arrayOf(arrayOf("a", coordinate.toValue())), "bug", sig)

    private fun Array<Array<String>>.values(name: String) = filter { it[0] == name }.map { it[1] }

    @Test
    fun anIssueIsFiledUnderEveryMaintainerAndNotifiesThem() {
        val template = GitTemplates.issue(" Crash ", " body \n", EventHintBundle(lead), listOf("bug"), authority)
        assertEquals("body", template.content)
        assertEquals(listOf("Crash"), template.tags.values("subject"))
        assertEquals(setOf(coordinate.toValue(), coCoordinate.toValue()), template.tags.values("a").toSet())
        assertEquals(setOf(owner, coMaintainer), template.tags.values("p").toSet())
        assertEquals(listOf("bug"), template.tags.values("t"))
    }

    @Test
    fun aStatusFollowsGitworkshopsTagging() {
        val template = GitTemplates.status(GitStatusEvent.KIND_CLOSED, EventHintBundle<Event>(issue), owner, authority, "wontfix")!!
        assertEquals(GitStatusEvent.KIND_CLOSED, template.kind)
        assertEquals("wontfix", template.content)
        assertEquals(listOf(issue.id), template.tags.values("e"))
        assertEquals(setOf(coordinate.toValue(), coCoordinate.toValue()), template.tags.values("a").toSet())
        // The signer (the owner) is not notified; the issue's author and the co-maintainer are.
        assertEquals(setOf(author, coMaintainer), template.tags.values("p").toSet())
        assertEquals(listOf(euc), template.tags.values("r"))
    }

    @Test
    fun anAppliedStatusCarriesItsCommits() {
        val template = GitTemplates.status(GitStatusEvent.KIND_APPLIED, EventHintBundle<Event>(issue), owner, authority, mergeCommit = "b".repeat(40), appliedAsCommits = listOf("d".repeat(40)))!!
        assertEquals(listOf("b".repeat(40)), template.tags.values("merge-commit"))
        assertEquals(setOf(euc, "b".repeat(40), "d".repeat(40)), template.tags.values("r").toSet())
    }

    @Test
    fun anUnknownKindIsNoStatus() {
        assertNull(GitTemplates.status(1, EventHintBundle<Event>(issue), owner, authority))
    }

    @Test
    fun withoutTheAnnouncementsAStatusNamesOnlyTheItemsRepository() {
        val template = GitTemplates.status(GitStatusEvent.KIND_OPEN, EventHintBundle<Event>(issue), author, GitAuthority.EMPTY)!!
        assertEquals(listOf(coordinate.toValue()), template.tags.values("a"))
        assertEquals(setOf(author, owner), template.tags.values("p").toSet())
    }

    @Test
    fun takingALabelBackRepublishesTheOthersAsWritten() {
        val both =
            LabelEvent(
                "d".repeat(64),
                author,
                11,
                arrayOf(arrayOf("e", issue.id), arrayOf("L", LabelEvent.HASHTAG_NAMESPACE), arrayOf("l", "bug", LabelEvent.HASHTAG_NAMESPACE), arrayOf("l", "Good First", LabelEvent.HASHTAG_NAMESPACE)),
                "",
                sig,
            )
        val kept = GitTemplates.labelsKeptAfterRemoving(listOf(both), "bug")
        assertEquals(listOf("Good First"), kept)
        val template = GitTemplates.relabel(EventHintBundle<Event>(issue), kept.single())
        assertEquals(listOf("Good First"), template.tags.filter { it[0] == "l" }.map { it[1] })
        assertEquals(listOf(LabelEvent.HASHTAG_NAMESPACE), template.tags.values("L"))
        assertEquals(listOf(issue.id), template.tags.values("e"))
    }

    @Test
    fun labelsAreNormalizedAsGitworkshopWritesThem() {
        assertEquals("help-wanted", GitTemplates.normalizeLabel(" #Help Wanted! "))
        assertEquals(listOf("good first issue", "bug"), GitTemplates.parseLabels("#good first issue, bug\nbug"))
        val template = GitTemplates.label(EventHintBundle<Event>(issue), "Bug")
        assertEquals(listOf("bug"), template.tags.filter { it[0] == "l" }.map { it[1] })
    }

    @Test
    fun aReviewQuotesOnlyTheReviewersInlineComments() {
        val inline = CommentEvent("e".repeat(64), owner, 11, arrayOf(arrayOf("E", issue.id), arrayOf("f", "src/a.kt"), arrayOf("line", "3")), "nit", sig)
        val plain = CommentEvent("f".repeat(64), owner, 12, arrayOf(arrayOf("E", issue.id)), "thanks", sig)
        val theirs = CommentEvent("9".repeat(64), author, 13, arrayOf(arrayOf("E", issue.id), arrayOf("f", "src/a.kt"), arrayOf("line", "4")), "hm", sig)
        val mine = GitTemplates.myInlineComments(listOf(inline, plain, theirs), owner)
        val template = GitTemplates.review(GitReviewEvent.Verdict.ACK, " lgtm ", EventHintBundle<Event>(issue), mine.map { EventHintBundle(it) })
        assertEquals("lgtm", template.content)
        assertTrue(template.tags.any { it[0] == "q" && it[1] == inline.id } || template.tags.any { it.contains(inline.id) })
        assertTrue(template.tags.none { it.contains(plain.id) || it.contains(theirs.id) })
    }

    @Test
    fun aResolutionRepliesToTheThreadAndIsLabelledResolved() {
        val thread = CommentEvent("e".repeat(64), owner, 11, arrayOf(arrayOf("E", issue.id)), "nit", sig)
        val template = GitTemplates.resolveThread(EventHintBundle<Event>(issue), EventHintBundle<Event>(thread))
        assertEquals(GitTemplates.RESOLVED_CONTENT, template.content)
        assertTrue(template.tags.any { it[0] == "l" && it[1] == "resolved" })
        assertEquals(listOf(issue.id), template.tags.values("E"))
        assertEquals(listOf(thread.id), template.tags.values("e"))
    }

    @Test
    fun amysAnnounceFlagsGoThroughTheAppsBuilder() {
        val template =
            NewGitRepository.build(
                NewGitRepository.Draft(
                    name = "din",
                    identifier = "din",
                    graspServers = listOf("grasp.example.com"),
                    cloneUrls = listOf("https://example.com/din.git"),
                    maintainers = listOf(coMaintainer),
                    personalFork = true,
                    isPrivate = true,
                ),
                owner,
            )
        assertEquals(listOf("private"), template.tags.filter { it[0] == "private" }.map { it[0] })
        assertTrue(template.tags.any { it[0] == "maintainers" && coMaintainer in it })
        assertTrue(template.tags.any { it[0] == "t" && it[1] == GitRepositoryEvent.PERSONAL_FORK })
        assertTrue(template.tags.first { it[0] == "clone" }.any { it.startsWith("https://grasp.example.com/") })
    }
}
