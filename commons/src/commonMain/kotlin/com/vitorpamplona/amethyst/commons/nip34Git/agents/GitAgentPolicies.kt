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

import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nip34Git.authority.GitAuthority
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.hashtags
import com.vitorpamplona.quartz.nip34Git.issue.GitIssueEvent
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestEvent

/**
 * What a repository's [GitAgentPolicy] does with one of its items: which role an agent takes on
 * it, or none. Pure, so the rules are tested apart from the watcher that applies them.
 */
object GitAgentPolicies {
    /** The facts about an item a policy decides on. */
    class Candidate(
        val kind: Int,
        val createdAt: Long,
        /** The item's author is one of the repository's confirmed maintainers. */
        val byMaintainer: Boolean,
        /** The user follows the item's author. */
        val byFollow: Boolean,
        /** The user wrote the item. */
        val byMe: Boolean,
        /**
         * The labels the repository's maintainers gave it ([maintainerLabels]): an item's author
         * can't hand their own issue to an agent by labelling it.
         */
        val labels: Collection<String>,
        /** It is open (no applied or closed status). */
        val isOpen: Boolean,
        /** A patch that is a reply in a series, not its root: the series is reviewed once, at the root. */
        val isSeriesReply: Boolean = false,
    )

    fun trusted(
        trust: GitAgentTrust,
        candidate: Candidate,
    ): Boolean =
        when (trust) {
            GitAgentTrust.MAINTAINERS -> candidate.byMaintainer
            GitAgentTrust.FOLLOWS -> candidate.byMaintainer || candidate.byFollow
            GitAgentTrust.ANYONE -> true
        }

    /**
     * The role an agent takes on [candidate] under [policy], or null. A maintainer's [GitAgentPolicy.workOnLabel]
     * on an open issue hands it to an agent whenever it was filed: the label is their call. Otherwise
     * a policy acts only on items made since it was turned on, by authors it trusts, never the
     * user's own: a review of a pull request or the root patch of a series, a triage of an issue.
     * [handled] are the roles some session already took on it, so none runs twice.
     */
    fun decide(
        policy: GitAgentPolicy,
        candidate: Candidate,
        handled: Set<GitAgentRole> = emptySet(),
    ): GitAgentRole? {
        if (!candidate.isOpen) return null
        val label = policy.workOnLabel?.trim()?.ifEmpty { null }
        if (candidate.kind == GitIssueEvent.KIND && label != null && GitAgentRole.WORK !in handled && candidate.labels.any { it.equals(label, ignoreCase = true) }) {
            return GitAgentRole.WORK
        }
        if (candidate.byMe || candidate.createdAt < policy.enabledAt || !trusted(policy.trust, candidate)) return null
        return when (candidate.kind) {
            GitPullRequestEvent.KIND, GitPatchEvent.KIND -> GitAgentRole.REVIEW.takeIf { policy.reviewPullRequests && !candidate.isSeriesReply && it !in handled }
            GitIssueEvent.KIND -> GitAgentRole.TRIAGE.takeIf { policy.triageIssues && handled.isEmpty() }
            else -> null
        }
    }

    /** The labels of [item] that count for [decide]: those its maintainers added, and its own when a maintainer filed it. */
    fun maintainerLabels(
        item: Note,
        authority: GitAuthority = LocalCache.gitAuthority,
    ): List<String> {
        val event = item.event ?: return emptyList()
        val own = if (authority.isMemberAt(event.pubKey, event, event.createdAt)) event.tags.hashtags() else emptyList()
        val added =
            item.labels
                .filter { (_, labelers) -> labelers.any { labeler -> labeler.event?.let { authority.isMemberAt(it.pubKey, event, it.createdAt) } == true } }
                .keys
        return (own + added).filter { it.isNotBlank() }.distinct()
    }
}
