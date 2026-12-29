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

import com.vitorpamplona.amethyst.commons.nip34Git.authority.GitAuthority
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip18Reposts.quotes.QAddressableTag
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip32Labeling.LabelEvent
import com.vitorpamplona.quartz.nip32Labeling.tags.LabelTag
import com.vitorpamplona.quartz.nip34Git.coverNote.GitCoverNoteEvent
import com.vitorpamplona.quartz.nip34Git.issue.GitIssueEvent
import com.vitorpamplona.quartz.nip34Git.issue.notify
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.nip34Git.review.GitReviewEvent
import com.vitorpamplona.quartz.nip34Git.review.gitCodeLocation
import com.vitorpamplona.quartz.nip34Git.review.resolvesThread
import com.vitorpamplona.quartz.nip34Git.review.reviewedCommit
import com.vitorpamplona.quartz.nip34Git.review.reviewedFile
import com.vitorpamplona.quartz.nip34Git.review.reviewedLines
import com.vitorpamplona.quartz.nip34Git.review.tags.ReviewedLinesTag
import com.vitorpamplona.quartz.nip34Git.state.GitRepositoryStateEvent
import com.vitorpamplona.quartz.nip34Git.state.tags.RefTag
import com.vitorpamplona.quartz.nip34Git.status.GitStatusAppliedEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusClosedEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusDraftEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusOpenEvent
import com.vitorpamplona.quartz.nip34Git.status.earliestUniqueCommit
import com.vitorpamplona.quartz.nip92IMeta.IMetaTag
import com.vitorpamplona.quartz.nip92IMeta.imetas
import com.vitorpamplona.quartz.nip34Git.issue.repository as issueRepository
import com.vitorpamplona.quartz.nip34Git.patch.repository as patchRepository
import com.vitorpamplona.quartz.nip34Git.status.repository as statusRepository

/**
 * The NIP-34 events a user writes about a repository, as the app and `amy git` both build them.
 * Pure: each takes what was typed, the items it is about and the [GitAuthority] that knows the
 * repository's confirmed maintainers, and returns a template for the caller to sign and send.
 * The app wraps them in `Account` extensions ([publishGitIssue], [publishGitStatus], …); `amy`
 * signs them with its own signer. Everything follows gitworkshop's tagging, so whichever
 * maintainer's announcement a client opens finds the event:
 *
 *  - an `a` for every confirmed maintainer's coordinate of the repository;
 *  - a `p` for each of those maintainers but the signer (and the item's author, which the quartz
 *    builders already tag);
 *  - on statuses, the repository's earliest unique commit as `r`.
 */
object GitTemplates {
    /** The other maintainers' coordinates of [repository]: the ones an event filed under it also names. */
    fun coMaintainerCoordinates(
        repository: Address,
        authority: GitAuthority,
    ): List<Address> = authority.coordinatesToTag(repository).filter { it != repository }

    /**
     * A kind 1621 issue on [repository] (its announcement): [subject], the markdown [body], the
     * [labels] as `t`, and an `imeta` for each of [imetas] (the uploads the body links).
     */
    fun issue(
        subject: String,
        body: String,
        repository: EventHintBundle<GitRepositoryEvent>,
        labels: List<String>,
        authority: GitAuthority,
        imetas: List<IMetaTag> = emptyList(),
    ): EventTemplate<GitIssueEvent> {
        val address = repository.event.address()
        val coMaintainers = coMaintainerCoordinates(address, authority)
        return GitIssueEvent.build(subject.trim(), body.trim(), repository, emptyList(), labels) {
            coMaintainers.forEach { issueRepository(ATag(it)) }
            notify(coMaintainers.map { PTag(it.pubKeyHex) })
            if (imetas.isNotEmpty()) imetas(imetas)
        }
    }

    /**
     * A status of [kind] (`GitStatusEvent.KIND_*`) on [item], an issue, patch or PR, by [signer].
     * An applied status (1631) also carries [mergeCommit], [appliedAsCommits] and the
     * [appliedPatches] of a series it took (`q`). Null for a kind that is not a status.
     */
    fun status(
        kind: Int,
        item: EventHintBundle<out Event>,
        signer: HexKey,
        authority: GitAuthority,
        content: String = "",
        mergeCommit: String? = null,
        appliedAsCommits: List<String> = emptyList(),
        appliedPatches: List<EventHintBundle<GitPatchEvent>> = emptyList(),
    ): EventTemplate<GitStatusEvent>? {
        @Suppress("UNCHECKED_CAST")
        val target = item as EventHintBundle<Event>
        val coordinates = authority.coordinatesToTag(target.event)
        val euc = coordinates.firstOrNull()?.let(authority::earliestUniqueCommit)
        val notify = notifyFor(coordinates, signer, target.event.pubKey)
        val template =
            when (kind) {
                GitStatusEvent.KIND_OPEN -> GitStatusOpenEvent.build(content, target, notify = notify) { fileUnder(coordinates, euc) }
                GitStatusEvent.KIND_APPLIED -> applied(target, coordinates, euc, signer, content, mergeCommit, appliedAsCommits, appliedPatches)
                GitStatusEvent.KIND_CLOSED -> GitStatusClosedEvent.build(content, target, notify = notify) { fileUnder(coordinates, euc) }
                GitStatusEvent.KIND_DRAFT -> GitStatusDraftEvent.build(content, target, notify = notify) { fileUnder(coordinates, euc) }
                else -> null
            }
        // Each status kind is a GitStatusEvent; signing reads the kind, so the wider type is safe.
        @Suppress("UNCHECKED_CAST")
        return template as EventTemplate<GitStatusEvent>?
    }

    /**
     * The applied status (1631) of [target]: the target as `root`, an `a` for each of
     * [coordinates], a `p` for the target's author and each coordinate's owner but [signer], the
     * applied patches as `q`, the commits, and the earliest unique commit as `r`.
     */
    fun applied(
        target: EventHintBundle<Event>,
        coordinates: List<Address>,
        earliestUniqueCommit: String?,
        signer: HexKey,
        content: String = "",
        mergeCommit: String? = null,
        appliedAsCommits: List<String> = emptyList(),
        appliedPatches: List<EventHintBundle<GitPatchEvent>> = emptyList(),
        extra: TagArrayBuilder<GitStatusAppliedEvent>.() -> Unit = {},
    ): EventTemplate<GitStatusAppliedEvent> =
        GitStatusAppliedEvent.build(
            content = content,
            target = target,
            appliedPatches = appliedPatches,
            mergeCommit = mergeCommit,
            appliedAsCommits = appliedAsCommits,
            notify = notifyFor(coordinates, signer, target.event.pubKey),
        ) {
            fileUnder(coordinates, earliestUniqueCommit)
            extra()
        }

    /**
     * A review (gitworkshop's kind 7321) of [reviewed] with [verdict] and [summary], quoting
     * [myInlineComments], the reviewer's own comments with a code location on it.
     */
    fun review(
        verdict: GitReviewEvent.Verdict,
        summary: String,
        reviewed: EventHintBundle<out Event>,
        myInlineComments: List<EventHintBundle<out Event>>,
    ): EventTemplate<GitReviewEvent> = GitReviewEvent.build(verdict, summary.trim(), reviewed, myInlineComments)

    /** The reviewer's own inline comments among [replies] of an item: theirs, with a code location. */
    fun myInlineComments(
        replies: List<Event>,
        me: HexKey,
    ): List<CommentEvent> = replies.filterIsInstance<CommentEvent>().filter { it.pubKey == me && it.gitCodeLocation() != null }

    /** A label (gitworkshop's: the hashtag namespace) on [item], normalized by [normalizeLabel]. */
    fun label(
        item: EventHintBundle<out Event>,
        label: String,
    ): EventTemplate<LabelEvent> = LabelEvent.buildHashtagLabel(item, normalizeLabel(label))

    /**
     * The labels to publish again after taking [removed] back: the others [mine] carried, as they
     * were written (an older or another client's "Good First" stays "Good First").
     */
    fun labelsKeptAfterRemoving(
        mine: List<LabelEvent>,
        removed: String,
    ): List<String> = labelsKeptAfterRemoving(mine, setOf(removed))

    /** [labelsKeptAfterRemoving] for several labels at once. A label is the same in any case, as the item shows it. */
    fun labelsKeptAfterRemoving(
        mine: List<LabelEvent>,
        removed: Set<String>,
    ): List<String> {
        val gone = removed.mapTo(HashSet()) { it.lowercase() }
        return mine
            .flatMap { it.labelsByNamespace(LabelEvent.HASHTAG_NAMESPACE).map { tag -> tag.label } }
            .filter { it.lowercase() !in gone }
            .distinct()
    }

    /** The label events of [signer] among [labels] that put any of [removed] on [item]: the ones to delete to take those back. */
    fun labelEventsToDelete(
        item: Event,
        labels: Collection<LabelEvent>,
        removed: Set<String>,
        signer: HexKey,
    ): List<LabelEvent> {
        val gone = removed.mapTo(HashSet()) { it.lowercase() }
        return labels.filter { it.pubKey == signer && item.id in it.labeledEvents() && it.hashtagAssociations().any { label -> label.lowercase() in gone } }
    }

    /**
     * [label] on [item] again, exactly as it was written: neither [normalizeLabel] nor the
     * lowercasing of [LabelEvent.buildHashtagLabel].
     */
    fun relabel(
        item: EventHintBundle<out Event>,
        label: String,
    ): EventTemplate<LabelEvent> = LabelEvent.buildEventLabel(item.event.id, item.relay?.url, item.event.pubKey, listOf(LabelTag(label, LabelEvent.HASHTAG_NAMESPACE)))

    /** A label in a namespace of the caller's choosing (`amy git label --namespace`). */
    fun labelInNamespace(
        item: Event,
        labels: List<String>,
        namespace: String,
        content: String = "",
    ): EventTemplate<LabelEvent> = LabelEvent.buildEventLabel(item.id, null, item.pubKey, labels.map { LabelTag(it, namespace) }, content)

    /** A rename of [item]: a label in the subject namespace that replaces the title it shows. */
    fun rename(
        item: Event,
        relayHint: String?,
        title: String,
    ): EventTemplate<LabelEvent> = LabelEvent.buildEventLabel(item.id, relayHint, item.pubKey, listOf(LabelTag(title.trim(), LabelEvent.SUBJECT_NAMESPACE)))

    /** gitworkshop's resolution of an inline thread: a reply to its first comment, rooted at the item, labelled `resolved`. */
    fun resolveThread(
        item: EventHintBundle<out Event>,
        threadComment: EventHintBundle<out Event>,
    ): EventTemplate<CommentEvent> = CommentEvent.replyBuilder(RESOLVED_CONTENT, root = item, replyingTo = threadComment) { resolvesThread() }

    /** A NIP-22 comment (1111) on an issue, patch, PR or repository, with an `imeta` for each upload [body] links. */
    @Suppress("UNCHECKED_CAST")
    fun comment(
        body: String,
        target: EventHintBundle<out Event>,
        imetas: List<IMetaTag> = emptyList(),
    ): EventTemplate<CommentEvent> =
        CommentEvent.replyBuilder(body.trim(), target as EventHintBundle<Event>) {
            if (imetas.isNotEmpty()) imetas(imetas)
        }

    /**
     * An inline review comment on [reviewed]: a NIP-22 reply naming the file, the commit and the
     * lines, filed under each of [coordinates], as gitworkshop writes them.
     */
    @Suppress("UNCHECKED_CAST")
    fun inlineComment(
        body: String,
        reviewed: EventHintBundle<out Event>,
        path: String,
        startLine: Int,
        endLine: Int,
        removedSide: Boolean,
        commit: String?,
        coordinates: List<Address>,
    ): EventTemplate<CommentEvent> =
        CommentEvent.replyBuilder(body.trim(), reviewed as EventHintBundle<Event>) {
            reviewedFile(path)
            commit?.let { reviewedCommit(it) }
            reviewedLines(ReviewedLinesTag(startLine, maxOf(endLine, startLine), removedSide))
            coordinates.forEach { add(QAddressableTag.assemble(it, null)) }
        }

    /** A cover note (1624) on [item]: the summary shown above its description, replacing the one before. */
    fun coverNote(
        markdown: String,
        item: EventHintBundle<out Event>,
    ): EventTemplate<GitCoverNoteEvent> = GitCoverNoteEvent.build(markdown.trim(), item)

    /** The repository state (30618) of [identifier]: its branches and tags, and the branch HEAD points at. */
    fun state(
        identifier: String,
        branches: List<Pair<String, String>>,
        tags: List<Pair<String, String>>,
        head: String?,
    ): EventTemplate<GitRepositoryStateEvent> =
        GitRepositoryStateEvent.build(
            dTag = identifier,
            refs = branches.map { RefTag.branch(it.first, it.second) } + tags.map { RefTag.tag(it.first, it.second) },
            head = head,
        )

    /**
     * One patch (1617) of `git format-patch` text on [repository], filed under every maintainer's
     * coordinate. A reply to [replyingTo] continues a series; else [root] starts one.
     */
    fun patch(
        patch: String,
        repository: EventHintBundle<GitRepositoryEvent>,
        earliestUniqueCommit: String,
        authority: GitAuthority,
        commit: String? = null,
        parentCommit: String? = null,
        root: Boolean = false,
        rootRevision: Boolean = false,
        replyingTo: EventHintBundle<GitPatchEvent>? = null,
    ): EventTemplate<GitPatchEvent> {
        val coMaintainers = coMaintainerCoordinates(repository.event.address(), authority)
        val notify = coMaintainers.map { PTag(it.pubKeyHex) }
        return if (replyingTo != null) {
            GitPatchEvent.reply(
                patch = patch,
                repository = repository,
                earliestUniqueCommit = earliestUniqueCommit,
                replyingTo = replyingTo,
                commit = commit,
                parentCommit = parentCommit,
                notify = notify,
            ) { coMaintainers.forEach { patchRepository(ATag(it)) } }
        } else {
            GitPatchEvent.build(
                patch = patch,
                repository = repository,
                earliestUniqueCommit = earliestUniqueCommit,
                commit = commit,
                parentCommit = parentCommit,
                notify = notify,
                root = root,
                rootRevision = rootRevision,
            ) { coMaintainers.forEach { patchRepository(ATag(it)) } }
        }
    }

    /** gitworkshop's label form: lowercase, with anything but letters, digits and dashes made a dash. */
    fun normalizeLabel(text: String): String =
        text
            .trim()
            .removePrefix("#")
            .lowercase()
            .replace(NOT_LABEL_CHARS, "-")
            .trim('-')

    /** Splits a free-text label field on commas and lines (a space belongs to a label), stripping any leading `#`. */
    fun parseLabels(raw: String): List<String> =
        raw
            .split(',', '\n', '\t')
            .map { it.trim().removePrefix("#") }
            .filter { it.isNotEmpty() }
            .distinct()

    const val RESOLVED_CONTENT = "marked as resolved"

    private val NOT_LABEL_CHARS = Regex("[^a-z0-9-]+")

    private fun notifyFor(
        coordinates: List<Address>,
        signer: HexKey,
        itemAuthor: HexKey,
    ): List<PTag> =
        coordinates
            .map { it.pubKeyHex }
            .filter { it != signer && it != itemAuthor }
            .distinct()
            .map { PTag(it) }

    private fun <T : GitStatusEvent> TagArrayBuilder<T>.fileUnder(
        coordinates: List<Address>,
        earliestUniqueCommit: String?,
    ) {
        coordinates.forEach { statusRepository(ATag(it)) }
        earliestUniqueCommit?.let { earliestUniqueCommit(it) }
    }
}
