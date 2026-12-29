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
package com.vitorpamplona.amethyst.commons.nip34Git.actions

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nip34Git.authority.GitAuthority
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip32Labeling.LabelEvent
import com.vitorpamplona.quartz.nip34Git.issue.GitIssueEvent
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.nip34Git.review.GitReviewEvent
import com.vitorpamplona.quartz.nip92IMeta.IMetaTag

/*
 * The app's side of [GitTemplates]: each builds the template from what the cache holds, then the
 * account signs and broadcasts it. `amy git` builds the same templates with its own signer.
 */

/** An unsigned issue on [repository] ([GitTemplates.issue]), to save as a draft; null when it is not an announcement. */
fun gitIssueTemplate(
    repository: AddressableNote,
    subject: String,
    body: String,
    labels: List<String>,
    imetas: List<IMetaTag> = emptyList(),
    authority: GitAuthority = LocalCache.gitAuthority,
): EventTemplate<GitIssueEvent>? {
    val hint = repository.toEventHint<GitRepositoryEvent>() ?: return null
    return GitTemplates.issue(subject, body, hint, labels, authority, imetas)
}

/** Signs and broadcasts an issue on [repository] ([gitIssueTemplate]); null when it is not an announcement. */
suspend fun Account.publishGitIssue(
    repository: AddressableNote,
    subject: String,
    body: String,
    labels: List<String>,
    imetas: List<IMetaTag> = emptyList(),
    authority: GitAuthority = LocalCache.gitAuthority,
): GitIssueEvent? {
    val template = gitIssueTemplate(repository, subject, body, labels, imetas, authority) ?: return null
    return signAndComputeBroadcast(template)
}

/** One inline comment of a review and where it sits in the change, such as an agent's draft carries. */
data class GitInlineComment(
    val path: String,
    val startLine: Int,
    val endLine: Int = startLine,
    /** The lines are ones the change removed (the old side of the diff). */
    val removedSide: Boolean = false,
    val body: String,
)

/**
 * Publishes [verdict] on [item] ([GitTemplates.review]), quoting this user's own inline comments on
 * it. [newComments] are published first, as their inline comments read at [commit] and filed under
 * the item's repositories: an agent's draft the user took as their review.
 */
suspend fun Account.publishGitReview(
    item: Note,
    verdict: GitReviewEvent.Verdict,
    summary: String,
    newComments: List<GitInlineComment> = emptyList(),
    commit: String? = null,
    authority: GitAuthority = LocalCache.gitAuthority,
): GitReviewEvent? {
    val reviewed = item.toEventHint<Event>() ?: return null
    val coordinates = authority.coordinatesToTag(reviewed.event)
    val published =
        newComments.map {
            signAndComputeBroadcast(GitTemplates.inlineComment(it.body, reviewed, it.path, it.startLine, it.endLine, it.removedSide, commit, coordinates))
        }
    val mine = GitTemplates.myInlineComments(item.replies.mapNotNull { it.event }, signer.pubKey).map { it.id }.toSet()
    val earlier = item.replies.filter { it.idHex in mine }.mapNotNull { it.toEventHint<Event>() }
    val quoted = (earlier + published.map { EventHintBundle<Event>(it) }).distinctBy { it.event.id }
    return signAndComputeBroadcast(GitTemplates.review(verdict, summary, reviewed, quoted))
}

/** Adds [label] to [item] ([GitTemplates.label]). */
suspend fun Account.addGitLabel(
    item: Note,
    label: String,
): LabelEvent? {
    val hint = item.toEventHint<Event>() ?: return null
    return signAndComputeBroadcast(GitTemplates.label(hint, label))
}

/**
 * Takes back [label]: deletes this user's label events that added it. One that also carried other
 * labels is deleted whole, so those are published again as written, one per event, as gitworkshop does.
 */
suspend fun Account.removeGitLabel(
    item: Note,
    label: String,
) {
    val hint = item.toEventHint<Event>() ?: return
    val mine = item.labels[label].orEmpty().filter { it.author?.pubkeyHex == signer.pubKey }
    if (mine.isEmpty()) return
    val others = GitTemplates.labelsKeptAfterRemoving(mine.mapNotNull { it.event as? LabelEvent }, label)
    delete(mine)
    others.forEach { signAndComputeBroadcast(GitTemplates.relabel(hint, it)) }
}

/** Renames [item] to [title] ([GitTemplates.rename]). */
suspend fun Account.renameGitItem(
    item: Note,
    title: String,
): LabelEvent? {
    val event = item.event ?: return null
    return signAndComputeBroadcast(GitTemplates.rename(event, item.relayHintUrl()?.url, title))
}

/** Marks the inline thread that [threadComment] opens on [item] resolved ([GitTemplates.resolveThread]). */
suspend fun Account.resolveGitThread(
    item: Note,
    threadComment: Note,
): CommentEvent? {
    val root = item.toEventHint<Event>() ?: return null
    val parent = threadComment.toEventHint<Event>() ?: return null
    return signAndComputeBroadcast(GitTemplates.resolveThread(root, parent))
}
