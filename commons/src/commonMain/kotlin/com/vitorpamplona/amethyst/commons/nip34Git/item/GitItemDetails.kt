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

import com.vitorpamplona.amethyst.commons.nip34Git.authority.GitAuthority
import com.vitorpamplona.amethyst.commons.nip34Git.ci.CiRollup
import com.vitorpamplona.amethyst.commons.nip34Git.ci.CiSummary
import com.vitorpamplona.amethyst.commons.nip34Git.coverNote.GitCoverNotes
import com.vitorpamplona.amethyst.commons.nip34Git.pr.GitPatchSeries
import com.vitorpamplona.amethyst.commons.nip34Git.pr.GitPullRequestRevisions
import com.vitorpamplona.amethyst.commons.nip34Git.status.GitStatuses
import com.vitorpamplona.amethyst.commons.nip34Git.title.GitItemTitles
import com.vitorpamplona.amethyst.commons.nip34Git.title.GitRename
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip32Labeling.LabelEvent
import com.vitorpamplona.quartz.nip34Git.ci.workflowProgress.CiWorkflowProgressEvent
import com.vitorpamplona.quartz.nip34Git.ci.workflowResult.CiWorkflowResultEvent
import com.vitorpamplona.quartz.nip34Git.coverNote.GitCoverNoteEvent
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestUpdateEvent
import com.vitorpamplona.quartz.nip34Git.reply.GitReplyEvent
import com.vitorpamplona.quartz.nip34Git.review.GitCodeLocation
import com.vitorpamplona.quartz.nip34Git.review.GitReviewEvent
import com.vitorpamplona.quartz.nip34Git.review.gitCodeLocation
import com.vitorpamplona.quartz.nip34Git.review.isGitThreadResolution
import com.vitorpamplona.quartz.nip34Git.status.GitStatusEvent
import com.vitorpamplona.quartz.utils.TimeUtils

/** One comment in an item's discussion, and where it stands in it. */
class GitThreadComment(
    val event: Event,
    /** The comment this one answers; null when it answers the item itself. */
    val parentId: HexKey?,
    /** The file and lines an inline review comment is on. */
    val location: GitCodeLocation?,
    /** The resolutions of the thread this comment opens that count: by the item's author or a maintainer. */
    val resolutions: List<CommentEvent>,
) {
    val isResolved: Boolean get() = resolutions.isNotEmpty()
}

/**
 * Everything an issue, patch or pull request shows, put together from events held outside the
 * cache (`amy`, tests) by the same rules the app's screens read the cache with. [related] may hold
 * anything that names the item (`e`, `E`): what is about another item, or signed by someone who
 * doesn't count, is left out here.
 */
class GitItemDetails(
    val item: Event,
    related: Collection<Event>,
    private val authority: GitAuthority,
    now: Long = TimeUtils.now(),
) {
    private val events = related.distinctBy { it.id }.filter { it.id != item.id }
    private val labelEvents = events.filterIsInstance<LabelEvent>().filter { item.id in it.labeledEvents() }

    /** Every status written about the item, oldest first; [status] is the one that counts. */
    val statusEvents: List<GitStatusEvent> = events.filterIsInstance<GitStatusEvent>().filter { it.rootEventId() == item.id }.sortedWith(oldestFirst)

    /** The status that counts, or null for an item open by default. */
    val status: GitStatusEvent? = GitStatuses.latestAuthorised(statusEvents, item, authority)

    /** The titles it was given after it was opened, oldest first. */
    val renames: List<GitRename> = GitItemTitles.renamesOf(item, labelEvents, authority)

    val title: String? = renames.lastOrNull()?.to ?: GitItemTitles.originalTitleOf(item)

    /** Its own labels and the ones members added. */
    val labels: List<String> = GitItemTitles.labelsOf(item, labelEvents, authority)

    /** The label events that added [labels], oldest first. */
    val labelsAdded: List<LabelEvent> =
        labelEvents.filter { it.hashtagAssociations().isNotEmpty() && authority.isMemberAt(it.pubKey, item, it.createdAt) }.sortedWith(oldestFirst)

    /** The versions of its cover note, oldest first: the last is the one shown. */
    val coverNotes: List<GitCoverNoteEvent> = GitCoverNotes.authorised(events.filterIsInstance<GitCoverNoteEvent>(), item, authority)

    val reviews: List<GitReviewEvent> = events.filterIsInstance<GitReviewEvent>().filter { it.reviewedEventId() == item.id }.sortedWith(oldestFirst)

    /** A pull request's updates that count, oldest first: the last names its current tip. */
    val updates: List<GitPullRequestUpdateEvent> =
        (item as? GitPullRequestEvent)?.let { GitPullRequestRevisions.tipOf(it, events.filterIsInstance<GitPullRequestUpdateEvent>(), authority).updates }.orEmpty()

    /** The later versions of a patch series, oldest first. */
    val seriesRevisions: List<Event> = if (item is GitPatchEvent) GitPatchSeries.revisions(item, events, authority) else emptyList()

    /** The commit a pull request (at its latest update) or a patch stands at. */
    val currentCommit: String? get() =
        when (item) {
            is GitPullRequestEvent -> (updates.lastOrNull()?.currentCommit() ?: item.currentCommit())?.takeIf { it.isNotBlank() }
            is GitPatchEvent -> item.commit()
            else -> null
        }

    /** What a pull request's [currentCommit] is compared with, null when the event that set it doesn't say. */
    val mergeBase: String? get() = (item as? GitPullRequestEvent)?.let { if (updates.isEmpty()) it.mergeBase() else updates.last().mergeBase() }?.takeIf { it.isNotBlank() }

    /** Where a pull request's tip can be fetched: the latest update's servers, then the pull request's. */
    val cloneUrls: List<String> get() = (updates.lastOrNull()?.cloneUrls().orEmpty() + (item as? GitPullRequestEvent)?.cloneUrls().orEmpty()).filter { it.isNotBlank() }.distinct()

    /** The discussion, oldest first, nested answers included; a thread's resolutions are on the comment that opens it. */
    @Suppress("DEPRECATION") // GitReplyEvent (kind 1622): replaced by NIP-22 comments, still in older repositories.
    val comments: List<GitThreadComment> by lazy {
        val comments = events.filterIsInstance<CommentEvent>().filter { item.id in it.rootEventIds() || item.id in it.replyEventIds() }
        val resolutions =
            comments
                .filter { it.isGitThreadResolution() && authority.isMaintainerAt(it.pubKey, item, it.createdAt) }
                .groupBy { it.replyingTo() }
        val threaded =
            comments
                .filter { !it.isGitThreadResolution() }
                .map { GitThreadComment(it, it.replyingTo()?.takeIf { parent -> parent != item.id }, it.gitCodeLocation(), resolutions[it.id].orEmpty()) }
        val legacy =
            events
                .filterIsInstance<GitReplyEvent>()
                .filter { it.rootIssueOrPatch() == item.id }
                .map { GitThreadComment(it, null, null, emptyList()) }
        (threaded + legacy).sortedWith(compareBy<GitThreadComment> { it.event.createdAt }.thenBy { it.event.id })
    }

    /** The CI runs on it: the newest attempt of each workflow counts. */
    val ci: CiSummary by lazy {
        CiRollup.summarize(
            events.filterIsInstance<CiWorkflowResultEvent>().filter { it.pullRequest()?.pullRequestId == item.id },
            events.filterIsInstance<CiWorkflowProgressEvent>().filter { it.pullRequest()?.pullRequestId == item.id },
            now,
        )
    }

    companion object {
        private val oldestFirst: Comparator<Event> = compareBy<Event> { it.createdAt }.thenBy { it.id }

        /** [events] by the item of [itemIds] each one names (`e`, `E`), so a list builds every item's details in one pass. */
        fun relatedByItem(
            events: Collection<Event>,
            itemIds: Set<HexKey>,
        ): Map<HexKey, List<Event>> {
            val result = HashMap<HexKey, MutableList<Event>>()
            for (event in events) {
                event.tags
                    .mapNotNullTo(HashSet()) { tag -> tag.getOrNull(1)?.takeIf { (tag[0] == "e" || tag[0] == "E") && it in itemIds } }
                    .forEach { result.getOrPut(it) { ArrayList() }.add(event) }
            }
            return result
        }
    }
}
