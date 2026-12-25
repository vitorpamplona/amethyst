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
package com.vitorpamplona.amethyst.commons.nip34Git.agents

import com.vitorpamplona.quartz.nip34Git.issue.GitIssueEvent
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GitAgentPoliciesTest {
    private val enabledAt = 1_000L

    private fun policy(
        review: Boolean = true,
        triage: Boolean = true,
        label: String? = null,
        trust: GitAgentTrust = GitAgentTrust.MAINTAINERS,
    ) = GitAgentPolicy("30617:abc:repo", review, triage, label, trust, enabledAt)

    private fun candidate(
        kind: Int,
        createdAt: Long = enabledAt + 10,
        byMaintainer: Boolean = true,
        byFollow: Boolean = false,
        byMe: Boolean = false,
        labels: List<String> = emptyList(),
        isOpen: Boolean = true,
        isSeriesReply: Boolean = false,
    ) = GitAgentPolicies.Candidate(kind, createdAt, byMaintainer, byFollow, byMe, labels, isOpen, isSeriesReply)

    @Test
    fun reviewsANewPullRequestFromAMaintainer() {
        assertEquals(GitAgentRole.REVIEW, GitAgentPolicies.decide(policy(), candidate(GitPullRequestEvent.KIND)))
        assertEquals(GitAgentRole.REVIEW, GitAgentPolicies.decide(policy(), candidate(GitPatchEvent.KIND)))
    }

    @Test
    fun reviewsASeriesOnceAtItsRoot() {
        assertNull(GitAgentPolicies.decide(policy(), candidate(GitPatchEvent.KIND, isSeriesReply = true)))
    }

    @Test
    fun leavesItemsFromBeforeThePolicyAlone() {
        assertNull(GitAgentPolicies.decide(policy(), candidate(GitPullRequestEvent.KIND, createdAt = enabledAt - 1)))
        assertNull(GitAgentPolicies.decide(policy(), candidate(GitIssueEvent.KIND, createdAt = enabledAt - 1)))
    }

    @Test
    fun neverActsOnTheUsersOwnItems() {
        assertNull(GitAgentPolicies.decide(policy(), candidate(GitPullRequestEvent.KIND, byMe = true)))
    }

    @Test
    fun neverActsOnAClosedItem() {
        assertNull(GitAgentPolicies.decide(policy(label = "agent"), candidate(GitIssueEvent.KIND, labels = listOf("agent"), isOpen = false)))
    }

    @Test
    fun trustDecidesWhoseItemsCount() {
        val stranger = candidate(GitPullRequestEvent.KIND, byMaintainer = false)
        val followed = candidate(GitPullRequestEvent.KIND, byMaintainer = false, byFollow = true)
        assertNull(GitAgentPolicies.decide(policy(), stranger))
        assertNull(GitAgentPolicies.decide(policy(), followed))
        assertEquals(GitAgentRole.REVIEW, GitAgentPolicies.decide(policy(trust = GitAgentTrust.FOLLOWS), followed))
        assertNull(GitAgentPolicies.decide(policy(trust = GitAgentTrust.FOLLOWS), stranger))
        assertEquals(GitAgentRole.REVIEW, GitAgentPolicies.decide(policy(trust = GitAgentTrust.ANYONE), stranger))
    }

    @Test
    fun triagesANewIssueNoSessionTook() {
        assertEquals(GitAgentRole.TRIAGE, GitAgentPolicies.decide(policy(), candidate(GitIssueEvent.KIND)))
        assertNull(GitAgentPolicies.decide(policy(), candidate(GitIssueEvent.KIND), handled = setOf(GitAgentRole.WORK)))
        assertNull(GitAgentPolicies.decide(policy(triage = false), candidate(GitIssueEvent.KIND)))
    }

    @Test
    fun doesNotReviewTwice() {
        assertNull(GitAgentPolicies.decide(policy(), candidate(GitPullRequestEvent.KIND), handled = setOf(GitAgentRole.REVIEW)))
        assertNull(GitAgentPolicies.decide(policy(review = false), candidate(GitPullRequestEvent.KIND)))
    }

    @Test
    fun aMaintainersLabelHandsAnyOpenIssueToAnAgent() {
        val old = candidate(GitIssueEvent.KIND, createdAt = enabledAt - 500, byMaintainer = false, labels = listOf("Agent"))
        assertEquals(GitAgentRole.WORK, GitAgentPolicies.decide(policy(triage = false, label = "agent"), old))
        assertNull(GitAgentPolicies.decide(policy(triage = false, label = "agent"), old, handled = setOf(GitAgentRole.WORK)))
        assertNull(GitAgentPolicies.decide(policy(triage = false, label = "agent"), candidate(GitIssueEvent.KIND, labels = listOf("bug"))))
        // A label on a pull request asks for nothing: only issues are worked on.
        assertEquals(GitAgentRole.REVIEW, GitAgentPolicies.decide(policy(label = "agent"), candidate(GitPullRequestEvent.KIND, labels = listOf("agent"))))
    }
}
