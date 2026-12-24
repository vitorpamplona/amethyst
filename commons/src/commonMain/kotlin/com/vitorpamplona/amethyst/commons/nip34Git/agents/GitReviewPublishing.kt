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

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nip34Git.authority.GitAuthority
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip18Reposts.quotes.QAddressableTag
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip34Git.review.GitReviewEvent
import com.vitorpamplona.quartz.nip34Git.review.gitCodeLocation
import com.vitorpamplona.quartz.nip34Git.review.reviewedCommit
import com.vitorpamplona.quartz.nip34Git.review.reviewedFile
import com.vitorpamplona.quartz.nip34Git.review.reviewedLines
import com.vitorpamplona.quartz.nip34Git.review.tags.ReviewedLinesTag

/**
 * Signs and broadcasts [comments] as the user's own inline review comments on [item] (NIP-22
 * replies with the file, commit and lines, as gitworkshop writes them), then the [verdict] with
 * [summary], quoting every inline comment of theirs on it, these included. What the review dialog
 * publishes when the user takes an agent's draft as theirs: each event is the user's, signed by
 * their signer, after their click.
 */
suspend fun Account.publishGitReview(
    item: Note,
    verdict: GitReviewEvent.Verdict,
    summary: String,
    comments: List<GitAgentReviewComment> = emptyList(),
    commit: String? = null,
    authority: GitAuthority = LocalCache.gitAuthority,
): GitReviewEvent? {
    val reviewed = item.toEventHint<Event>() ?: return null
    val coordinates = authority.coordinatesToTag(reviewed.event)
    val published =
        comments.map { comment ->
            signAndComputeBroadcast(
                CommentEvent.replyBuilder(comment.body, reviewed) {
                    reviewedFile(comment.path)
                    commit?.let { reviewedCommit(it) }
                    reviewedLines(ReviewedLinesTag(comment.startLine, maxOf(comment.endLine, comment.startLine), comment.removedSide))
                    coordinates.forEach { add(QAddressableTag.assemble(it, null)) }
                },
            )
        }
    val me = signer.pubKey
    // Only inline comments (those with a code location), not plain replies or resolutions.
    val earlier =
        item.replies
            .filter { (it.event as? CommentEvent)?.let { c -> c.pubKey == me && c.gitCodeLocation() != null } == true }
            .mapNotNull { it.toEventHint<Event>() }
    val quoted = (earlier + published.map { EventHintBundle<Event>(it) }).distinctBy { it.event.id }
    return signAndComputeBroadcast(GitReviewEvent.build(verdict, summary, reviewed, quoted))
}

/**
 * Signs and broadcasts [body] as the user's comment on [item] (a NIP-22 reply, filed under its
 * repositories): what the issue's screen publishes when the user posts an agent's findings.
 */
suspend fun Account.publishGitComment(
    item: Note,
    body: String,
    authority: GitAuthority = LocalCache.gitAuthority,
): CommentEvent? {
    val commented = item.toEventHint<Event>() ?: return null
    val coordinates = authority.coordinatesToTag(commented.event)
    return signAndComputeBroadcast(
        CommentEvent.replyBuilder(body, commented) {
            coordinates.forEach { add(QAddressableTag.assemble(it, null)) }
        },
    )
}
