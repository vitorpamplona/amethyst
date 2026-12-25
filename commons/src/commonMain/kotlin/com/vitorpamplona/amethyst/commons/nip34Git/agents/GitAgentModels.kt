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

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip34Git.issue.GitIssueEvent
import com.vitorpamplona.quartz.nip34Git.review.GitReviewEvent
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable

/**
 * What an agent does for a git item. [WORK] changes code for an issue or the user's own pull
 * request; [REVIEW] reads a pull request and drafts a review the user publishes, committing fixes
 * for small problems; [TRIAGE] reads an issue and fixes it when the fix is small, or else drafts
 * findings the user posts. Each publishes nothing: the user sends what it made.
 */
@Serializable
enum class GitAgentRole { WORK, REVIEW, TRIAGE }

/**
 * The issue, pull request or patch an agent session was started for, kept with its workstream:
 * how the git screens find the session again, and the session finds its item.
 */
@Immutable
@Serializable
data class GitWorkItem(
    /** The item's event id. */
    val id: HexKey,
    /** Its kind: an issue (1621), a pull request (1618) or a patch (1617). */
    val kind: Int,
    /** The repository it is filed under, as `30617:<pubkey>:<d>`. */
    val repository: String,
    val title: String? = null,
    val role: GitAgentRole = GitAgentRole.WORK,
    /** The commit the session started from: a pull request's tip, so a review knows what it read. */
    val commit: String? = null,
    /** Started by a repository's policy rather than by the user's click. */
    val automated: Boolean = false,
    /**
     * The user may publish a new version of this pull request (its author or a maintainer), so the
     * session's commits go to it as an update; otherwise they go out as a follow-up pull request.
     */
    val canUpdate: Boolean = false,
) {
    val isIssue: Boolean get() = kind == GitIssueEvent.KIND

    val repositoryAddress: Address? get() = Address.parse(repository)
}

/** Where an item's agent session stands, as the git screens show it. */
enum class GitAgentState {
    /** A turn is running. */
    WORKING,

    /** It waits on the user: a question, an approval, a publish request. */
    NEEDS_YOU,

    /** It finished its turn, or hasn't started one. */
    IDLE,

    /** The user archived it. */
    ARCHIVED,
}

/** One agent session linked to a git item. [key] opens its chat (`Route.ClaudeCodeChat`). */
@Immutable
data class GitAgentSession(
    val key: String,
    val title: String,
    val agentName: String,
    val item: GitWorkItem,
    val state: GitAgentState,
    val updatedAt: Long,
)

/** One inline comment of an agent's review, on the lines of one file at the reviewed commit. */
@Immutable
@Serializable
data class GitAgentReviewComment(
    val path: String,
    val startLine: Int,
    val endLine: Int = startLine,
    /** The lines are ones the change removed (the old side of the diff). */
    val removedSide: Boolean = false,
    val body: String,
)

/**
 * A review an agent drafted for a pull request or patch: a verdict, a summary and inline comments,
 * read at [commit]. Nothing of it is published until the user picks it as their own review; a new
 * version of the item makes it stale ([isStaleAt]).
 *
 * A triage of an issue is kept the same way, as [isFindings]: no verdict, the findings in
 * [summary], for the user to post as a comment. Either may list [fixes] the session committed on
 * its branch, which the user sends from the session.
 */
@Immutable
@Serializable
data class GitAgentReview(
    val itemId: HexKey,
    val commit: String?,
    /** A [GitReviewEvent.Verdict] code ("ACK", "Changes Required", …). */
    val verdict: String,
    val summary: String,
    val comments: List<GitAgentReviewComment> = emptyList(),
    /** Who drafted it: the agent's name, or the AI key's model. */
    val by: String,
    /** The chat it came from, when an agent session drafted it. */
    val sessionKey: String? = null,
    val createdAt: Long,
    /** The fixes the session committed on its branch, one line each. */
    val fixes: List<String> = emptyList(),
    /** The fixes go to the item as a new version of it ([GitWorkItem.canUpdate]), not as a pull request of their own. */
    val fixesUpdateItem: Boolean = false,
) {
    fun verdictOrNull(): GitReviewEvent.Verdict? = GitReviewEvent.Verdict.parse(verdict)

    /** A triage's findings on an issue, not a review. */
    val isFindings: Boolean get() = verdict == FINDINGS

    /** It came from an agent session on this computer, which can build and run the code, not from the AI key's read of a diff. */
    val fromSession: Boolean get() = sessionKey != null

    /** The item moved on since the review read it. */
    fun isStaleAt(currentCommit: String?): Boolean = commit != null && currentCommit != null && !commit.equals(currentCommit, ignoreCase = true)

    companion object {
        /** The [verdict] of a triage's findings. */
        const val FINDINGS = ""
    }
}

/** Whose items a repository's policy acts on by itself. */
@Serializable
enum class GitAgentTrust {
    /** The repository's confirmed maintainers. */
    MAINTAINERS,

    /** Maintainers and whoever the user follows. */
    FOLLOWS,

    /** Anyone. */
    ANYONE,
}

/**
 * What agents do by themselves in one repository, on this computer. Off by default; each part acts
 * only on items made after [enabledAt], from authors [trust] allows. What they produce are drafts:
 * a review to accept, findings to post, a branch to publish. Publishing stays the user's click.
 */
@Immutable
@Serializable
data class GitAgentPolicy(
    /** The repository, as `30617:<pubkey>:<d>`. */
    val repository: String,
    /** Review every new pull request. */
    val reviewPullRequests: Boolean = false,
    /** Triage every new issue: fix it when the fix is small, else draft findings to post. */
    val triageIssues: Boolean = false,
    /** Work on an issue once it has this label; null for never. */
    val workOnLabel: String? = null,
    val trust: GitAgentTrust = GitAgentTrust.MAINTAINERS,
    val enabledAt: Long,
) {
    val isActive: Boolean get() = reviewPullRequests || triageIssues || !workOnLabel.isNullOrBlank()

    companion object {
        /** The label maintainers add to hand an issue to an agent. */
        const val DEFAULT_LABEL = "agent"
    }
}

/** An item a policy picked, waiting for a free agent. */
@Immutable
data class GitAgentQueued(
    val item: GitWorkItem,
    val queuedAt: Long,
)

/**
 * The coding agents of this computer as the git screens see them: which sessions work on which
 * item, what each repository's policy is, and what waits in its queue. Only the desktop has it;
 * elsewhere the screens get none and offer the AI-key review instead.
 */
interface GitAgentActivity {
    /** Every session linked to an item, newest first. */
    val sessions: StateFlow<List<GitAgentSession>>

    val policies: StateFlow<Map<String, GitAgentPolicy>>

    /** Items policies picked that wait for a free agent, oldest first. */
    val queue: StateFlow<List<GitAgentQueued>>

    /** How many automated sessions run at once. */
    val concurrency: Int

    /** Whether an agent program that can work here is installed. */
    fun canStart(): Boolean

    fun setPolicy(policy: GitAgentPolicy)

    fun removePolicy(repository: String)

    /** Drops [itemId] from the queue. */
    fun dequeue(itemId: HexKey)
}

/** The sessions of [itemId], newest first. */
fun List<GitAgentSession>.of(itemId: HexKey): List<GitAgentSession> = filter { it.item.id == itemId }
