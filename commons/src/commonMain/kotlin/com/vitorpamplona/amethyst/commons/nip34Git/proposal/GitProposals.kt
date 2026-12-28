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
package com.vitorpamplona.amethyst.commons.nip34Git.proposal

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nip34Git.GitPrivateRepositoryAuth
import com.vitorpamplona.amethyst.commons.nip34Git.authority.GitAuthority
import com.vitorpamplona.amethyst.commons.nip34Git.merge.GitMergeEngine
import com.vitorpamplona.amethyst.commons.nip34Git.merge.GitMergeTargets
import com.vitorpamplona.amethyst.commons.nip34Git.state.GitSignedState
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishAndCollectResults
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip10Notes.tags.MarkedETag
import com.vitorpamplona.quartz.nip34Git.git.GitHttpAuth
import com.vitorpamplona.quartz.nip34Git.git.GitHttpTransport
import com.vitorpamplona.quartz.nip34Git.git.GitObject
import com.vitorpamplona.quartz.nip34Git.git.GitPerson
import com.vitorpamplona.quartz.nip34Git.git.GitPushClient
import com.vitorpamplona.quartz.nip34Git.git.GitSmartHttpTransport
import com.vitorpamplona.quartz.nip34Git.merge.GitBranchObjects
import com.vitorpamplona.quartz.nip34Git.merge.GitObjectSource
import com.vitorpamplona.quartz.nip34Git.merge.GraspProposalPusher
import com.vitorpamplona.quartz.nip34Git.merge.commitChanges
import com.vitorpamplona.quartz.nip34Git.merge.mergeBaseOf
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.nip34Git.patch.tags.AuthorTag
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestUpdateEvent
import com.vitorpamplona.quartz.nip34Git.pr.repository
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.nip34Git.state.GitRepositoryStateEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusClosedEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlin.coroutines.cancellation.CancellationException
import com.vitorpamplona.quartz.nip34Git.patch.repository as patchRepository

/** A repository a pull request is opened against: its announcement and where its servers are. */
class GitProposalTarget(
    val repository: Address,
    val announcement: GitRepositoryEvent,
    val relayHint: NormalizedRelayUrl?,
    val announcements: List<GitRepositoryEvent>,
    val signedState: GitSignedState?,
    val targets: GitMergeTargets,
) {
    val defaultBranch: String? get() = signedState?.headBranch

    /** The relays the repository is read on: each confirmed announcement's, and its GRASP servers'. */
    val relays: Set<NormalizedRelayUrl> get() = announcements.flatMapTo(HashSet()) { it.relaysNorm() } + targets.grasp.map { it.relay }
}

/** How opening (or updating) a pull request went. */
sealed interface GitProposalResult {
    class Published(
        val event: Event,
        /** The GRASP servers that hold its commits; empty when it names a host that already does. */
        val servers: List<String>,
        /** Each relay's answer to [event]; empty when the host does not wait for them. */
        val acks: Map<NormalizedRelayUrl, PublishResult> = emptyMap(),
    ) : GitProposalResult {
        /** Relays answered and none took it: the commits are on the servers but nobody can see the event. */
        val reachedNoRelay: Boolean get() = acks.isNotEmpty() && acks.values.none { it.accepted }

        /** Why no relay took it, one `relay: reason` per relay. */
        fun refusals(): String = acks.entries.filter { !it.value.accepted }.joinToString("; ") { "${it.key.url}: ${it.value.message}" }
    }

    class Failed(
        val reason: String,
    ) : GitProposalResult
}

/**
 * Opens and updates pull requests from the app, as ngit does: the event is signed, its commits are
 * pushed to `refs/nostr/<event-id>` on the repository's GRASP servers (anyone may), and only once a
 * server holds them is the event published, naming those servers as its clone URLs. An edit made in
 * the app becomes a commit on the branch's tip and opens such a pull request.
 */
class GitProposals(
    private val host: GitProposalHost,
    http: GitHttpTransport,
    private val cache: EventCache,
    private val authority: GitAuthority,
    auth: GitHttpAuth?,
) {
    /** The app's: the account signs and publishes, its cache and authority judge. */
    constructor(account: Account, http: GitHttpTransport) :
        this(AccountGitProposalHost(account), http, account.cache, LocalCache.gitAuthority, GitPrivateRepositoryAuth(account.signer, account.cache))

    private val transport = GitSmartHttpTransport(http, auth)
    private val pusher = GraspProposalPusher(GitPushClient(http, "amethyst", auth))

    /** The repository [repositoryNote] (an announcement) proposes into, from what the cache holds. */
    fun targetFor(repositoryNote: AddressableNote): GitProposalTarget? {
        val announcement = repositoryNote.event as? GitRepositoryEvent ?: return null
        val address = repositoryNote.address
        val membership = authority.membership(address)
        val announcements = membership?.confirmedAnnouncements ?: listOf(announcement)
        val maintainers = membership?.confirmedMaintainers ?: listOf(address.pubKeyHex)
        val states =
            maintainers.mapNotNull { cache.getAddressableNoteIfExists(Address(GitRepositoryStateEvent.KIND, it, address.dTag))?.event as? GitRepositoryStateEvent }
        return GitProposalTarget(address, announcement, repositoryNote.relayHintUrl(), announcements, GitSignedState.latest(states), GitMergeTargets.of(announcements))
    }

    /** The branches [cloneUrl] serves, by name, with their tips. */
    suspend fun branches(cloneUrl: String): List<Pair<String, String>> {
        val caps = transport.fetchCapabilities(cloneUrl)
        return transport
            .lsRefs(cloneUrl, caps)
            .filter { it.name.startsWith("refs/heads/") }
            .map { it.name.removePrefix("refs/heads/") to it.oid }
            .sortedBy { it.first }
    }

    /**
     * Opens a pull request of [tip] (served by [sourceClones]) into [targetBranch] (the default
     * branch when null): its merge base is found from the servers, its commits are pushed to the
     * repository's GRASP servers, and the event is published once one holds them.
     */
    suspend fun openPullRequest(
        target: GitProposalTarget,
        sourceClones: List<String>,
        tip: String,
        title: String,
        description: String,
        labels: List<String> = emptyList(),
        branchName: String? = null,
        targetBranch: String? = null,
        newObjects: List<GitObject> = emptyList(),
        knownMergeBase: String? = null,
        branchTip: String = tip,
        earliestUniqueCommitFallback: String? = null,
    ): GitProposalResult {
        val setup = Setup(target, sourceClones, targetBranch ?: target.defaultBranch, earliestUniqueCommitFallback)
        val head = setup.head
        // [branchTip] is the newest commit a server can serve: the tip itself, or for an edit made
        // here, the parent the new commit sits on (the new commit travels in [newObjects]).
        // A known base with no GRASP server to push to needs nothing from the servers.
        val serverBase = if (knownMergeBase != null && setup.graspClones.isEmpty()) null else head?.let { setup.mergeBaseOrNull(it, branchTip) }
        val base = knownMergeBase ?: serverBase
        // With no merge base the branch goes whole, so a server that lacks its history still takes it.
        val branchObjects = if (branchTip == head) null else GitBranchObjects(branchTip, serverBase, setup.sourceObjects)
        val coMaintainers = setup.coMaintainers

        fun template(clones: List<String>): EventTemplate<GitPullRequestEvent> =
            GitPullRequestEvent.build(
                description = description,
                repository = setup.repositoryHint,
                earliestUniqueCommit = setup.earliestUniqueCommit,
                currentCommit = tip,
                cloneUrls = clones,
                subject = title.ifBlank { null },
                labels = labels,
                branchName = branchName,
                mergeBase = base,
                targetBranch = targetBranch?.takeIf { it != target.defaultBranch },
                notify = coMaintainers.map { PTag(it.pubKeyHex) },
            ) {
                // Filed under every maintainer's announcement, as issues and statuses are, so the
                // lead's #a query finds a PR opened from a co-maintainer's page and the reverse.
                coMaintainers.forEach { repository(ATag(it)) }
            }

        return publishWithCommits(
            target = target,
            graspClones = setup.graspClones,
            fallbackClones = sourceClones,
            tip = tip,
            newObjects = newObjects,
            branchObjects = branchObjects,
            template = ::template,
        )
    }

    /** Moves [pullRequest] (its author's, or a maintainer's) to [tip] served by [sourceClones]: a kind 1619 with its commits pushed first. */
    suspend fun updatePullRequest(
        pullRequest: Note,
        target: GitProposalTarget,
        sourceClones: List<String>,
        tip: String,
    ): GitProposalResult {
        val prHint = pullRequest.toEventHint<GitPullRequestEvent>() ?: return GitProposalResult.Failed("not a pull request")
        return updatePullRequest(prHint, target, sourceClones, tip)
    }

    /** [updatePullRequest] for a pull request known by its event (and where it was seen). */
    suspend fun updatePullRequest(
        prHint: EventHintBundle<GitPullRequestEvent>,
        target: GitProposalTarget,
        sourceClones: List<String>,
        tip: String,
        earliestUniqueCommitFallback: String? = null,
        knownMergeBase: String? = null,
    ): GitProposalResult {
        val setup = Setup(target, sourceClones, prHint.event.targetBranch() ?: target.defaultBranch, earliestUniqueCommitFallback)
        val serverBase = if (knownMergeBase != null && setup.graspClones.isEmpty()) null else setup.head?.let { setup.mergeBaseOrNull(it, tip) }
        val base = knownMergeBase ?: serverBase
        val coMaintainers = setup.coMaintainers
        return publishWithCommits(
            target = target,
            graspClones = setup.graspClones,
            fallbackClones = sourceClones,
            tip = tip,
            newObjects = emptyList(),
            branchObjects = GitBranchObjects(tip, serverBase, setup.sourceObjects),
        ) { clones ->
            GitPullRequestUpdateEvent.build(prHint, setup.repositoryHint, setup.earliestUniqueCommit, tip, clones, base, notify = coMaintainers.map { PTag(it.pubKeyHex) }) {
                coMaintainers.forEach { repository(ATag(it)) }
            }
        }
    }

    /**
     * Opens a pull request of [tip] whose commits exist only on this computer (a local checkout):
     * [objects] are what the servers lack, every commit after [mergeBase] with its trees and blobs,
     * and they go to the repository's GRASP servers with the event. A repository without a GRASP
     * server can't hold them, so it fails there; push the branch somewhere and use [openPullRequest].
     */
    suspend fun openPullRequestFromLocal(
        target: GitProposalTarget,
        objects: List<GitObject>,
        tip: String,
        mergeBase: String?,
        title: String,
        description: String,
        labels: List<String> = emptyList(),
        branchName: String? = null,
        targetBranch: String? = null,
    ): GitProposalResult {
        val setup = Setup(target, emptyList(), targetBranch ?: target.defaultBranch)
        val coMaintainers = setup.coMaintainers
        return publishWithCommits(
            target = target,
            graspClones = setup.graspClones,
            fallbackClones = emptyList(),
            tip = tip,
            newObjects = objects,
            branchObjects = null,
        ) { clones ->
            GitPullRequestEvent.build(
                description = description,
                repository = setup.repositoryHint,
                earliestUniqueCommit = setup.earliestUniqueCommit,
                currentCommit = tip,
                cloneUrls = clones,
                subject = title.ifBlank { null },
                labels = labels,
                branchName = branchName,
                mergeBase = mergeBase,
                targetBranch = targetBranch?.takeIf { it != target.defaultBranch },
                notify = coMaintainers.map { PTag(it.pubKeyHex) },
            ) {
                coMaintainers.forEach { repository(ATag(it)) }
            }
        }
    }

    /** [updatePullRequest] for commits that exist only on this computer; see [openPullRequestFromLocal]. */
    suspend fun updatePullRequestFromLocal(
        prHint: EventHintBundle<GitPullRequestEvent>,
        target: GitProposalTarget,
        objects: List<GitObject>,
        tip: String,
        mergeBase: String?,
    ): GitProposalResult {
        val setup = Setup(target, emptyList(), prHint.event.targetBranch() ?: target.defaultBranch)
        val coMaintainers = setup.coMaintainers
        return publishWithCommits(
            target = target,
            graspClones = setup.graspClones,
            fallbackClones = emptyList(),
            tip = tip,
            newObjects = objects,
            branchObjects = null,
        ) { clones ->
            GitPullRequestUpdateEvent.build(prHint, setup.repositoryHint, setup.earliestUniqueCommit, tip, clones, mergeBase, notify = coMaintainers.map { PTag(it.pubKeyHex) }) {
                coMaintainers.forEach { repository(ATag(it)) }
            }
        }
    }

    /**
     * Proposes [changes] (paths to new bytes, or null to delete) on top of [parent], the tip of
     * [branch] as served by [sourceClones]: a commit by the user, opened as a pull request into it,
     * called [title] or by the message's first line.
     */
    suspend fun proposeEdit(
        target: GitProposalTarget,
        sourceClones: List<String>,
        branch: String?,
        parent: String,
        changes: Map<List<String>, ByteArray?>,
        message: String,
        description: String,
        title: String? = null,
    ): GitProposalResult {
        changes.keys.firstOrNull { !isSafePath(it) }?.let { return GitProposalResult.Failed("not a path a commit may write: ${it.joinToString("/")}") }
        val commit = GitObjectSource(transport, sourceClones).commitChanges(parent, changes, author(), message)
        val firstLine =
            message
                .lineSequence()
                .firstOrNull()
                ?.trim()
                .orEmpty()
                .ifBlank { message }
        val body = message.substringAfter('\n', "").trim()
        return openPullRequest(
            target = target,
            sourceClones = sourceClones,
            tip = commit.commit,
            title = title?.takeIf { it.isNotBlank() } ?: firstLine,
            description = description.ifBlank { body },
            branchName =
                "edit-" + (
                    changes.keys
                        .firstOrNull()
                        ?.lastOrNull()
                        ?.substringBefore('.') ?: "file"
                ),
            targetBranch = branch,
            newObjects = commit.objects,
            knownMergeBase = parent,
            branchTip = parent,
        )
    }

    companion object {
        /** The patch tags ngit writes that quartz's builders don't. */
        private const val COVER_LETTER = "cover-letter"
        private const val BRANCH_NAME = "branch-name"
        private const val DESCRIPTION = "description"

        /**
         * A file path a commit may write: segments, none empty, `.` or `..`, and none named `.git`
         * in any case (git refuses trees with those, and a checkout of one could write outside the
         * work tree or into its hooks: CVE-2014-9390).
         */
        fun isSafePath(path: List<String>): Boolean =
            path.isNotEmpty() &&
                path.all { segment ->
                    segment.isNotEmpty() && segment != "." && segment != ".." && !segment.equals(".git", ignoreCase = true) && '\u0000' !in segment && '/' !in segment
                }
    }

    /** What opening and updating a pull request share: where the commits go, the branch's signed tip, and what the event names. */
    private inner class Setup(
        target: GitProposalTarget,
        sourceClones: List<String>,
        branch: String?,
        earliestUniqueCommitFallback: String? = null,
    ) {
        val graspClones = target.targets.grasp.map { it.cloneUrl }
        val targetClones = graspClones + target.targets.others

        /** The branch's tip in the maintainers' signed state. */
        val head = branch?.let { target.signedState?.commitFor(it) }
        val sourceObjects = GitObjectSource(transport, (sourceClones + targetClones).distinct())
        val repositoryHint = EventHintBundle(target.announcement, target.relayHint)
        val earliestUniqueCommit =
            authority.earliestUniqueCommit(target.repository)
                ?: target.announcements.firstNotNullOfOrNull { it.earliestUniqueCommit() }
                ?: earliestUniqueCommitFallback
                ?: ""

        /** The other maintainers' coordinates of the repository, which its events also name. */
        val coMaintainers: List<Address> = authority.coordinatesToTag(target.repository).filter { it != target.repository }

        /** The merge base of [tip] and [head], or null when the servers share none or could not be read; a cancelled caller still stops. */
        suspend fun mergeBaseOrNull(
            head: String,
            tip: String,
        ): String? =
            try {
                mergeBaseOf(GitObjectSource(transport, targetClones), head, sourceObjects, tip)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
    }

    /**
     * Sends [patches] (oldest first) as a NIP-34 patch series, as `ngit send` does: a new
     * proposal opens with a cover letter carrying [title] and [description] (`t root`), its patches
     * replying in order; a new version of [revisionOf] (a patch series root) has no cover letter,
     * and its first patch carries `t root`, `t root-revision` and a reply to the original. Every
     * event shares one timestamp, a revision's later than the original's. Nothing is pushed: the
     * commits travel in the events.
     */
    suspend fun sendPatches(
        target: GitProposalTarget,
        patches: List<LocalPatch>,
        title: String,
        description: String,
        branchName: String?,
        revisionOf: EventHintBundle<GitPatchEvent>? = null,
        createdAt: Long = TimeUtils.now(),
    ): GitProposalResult {
        if (patches.isEmpty()) return GitProposalResult.Failed("no commits to send")
        val setup = Setup(target, emptyList(), target.defaultBranch)
        val coMaintainers = setup.coMaintainers
        val notify = coMaintainers.map { PTag(it.pubKeyHex) }
        val branch = GitPatchSend.branchNameTag(branchName)
        val at = revisionOf?.let { maxOf(createdAt, it.event.createdAt + 1) } ?: createdAt
        val events = ArrayList<Event>()

        val cover =
            if (revisionOf == null) {
                host.signer
                    .sign(
                        GitPatchEvent.build(
                            patch = GitPatchSend.coverLetter(patches.last().commit, patches.size, title, description),
                            repository = setup.repositoryHint,
                            earliestUniqueCommit = setup.earliestUniqueCommit,
                            notify = notify,
                            root = true,
                            createdAt = at,
                        ) {
                            coMaintainers.forEach { patchRepository(ATag(it)) }
                            add(arrayOf("t", COVER_LETTER))
                            branch?.let { add(arrayOf(BRANCH_NAME, it)) }
                        },
                    ).also(events::add)
            } else {
                null
            }

        var root: Event? = cover
        var previous: Event? = cover
        patches.forEachIndexed { i, patch ->
            val first = i == 0
            val template =
                GitPatchEvent.build(
                    patch = patch.content,
                    repository = setup.repositoryHint,
                    earliestUniqueCommit = setup.earliestUniqueCommit,
                    commit = patch.commit,
                    parentCommit = patch.parent,
                    commitPgpSig = patch.pgpSignature,
                    committer = patch.committer,
                    notify = notify,
                    // The series' first event is its root: the cover letter, or the first patch.
                    root = root == null,
                    rootRevision = root == null && revisionOf != null,
                    createdAt = at,
                ) {
                    coMaintainers.forEach { patchRepository(ATag(it)) }
                    add(arrayOf("r", patch.commit))
                    root?.let { add(MarkedETag.assemble(it.id, null, MarkedETag.MARKER.ROOT, it.pubKey)) }
                    if (root == null && revisionOf != null) add(MarkedETag.assemble(revisionOf.event.id, revisionOf.relay, MarkedETag.MARKER.REPLY, revisionOf.event.pubKey))
                    previous?.let { add(MarkedETag.assemble(it.id, null, MarkedETag.MARKER.REPLY, it.pubKey)) }
                    if (first && cover == null) branch?.let { add(arrayOf(BRANCH_NAME, it)) }
                    add(arrayOf(DESCRIPTION, patch.message))
                    patch.author?.let { add(AuthorTag.assemble(it.name, it.email, it.timestamp, it.timezoneInMinutes)) }
                }
            val signed = host.signer.sign(template)
            events.add(signed)
            if (root == null) root = signed
            previous = signed
        }
        // Signed all before any goes out: a signer that refuses midway leaves nothing half sent.
        val acks = events.map { publish(target, it) }
        return GitProposalResult.Published(events.first(), emptyList(), acks.first())
    }

    /**
     * Replaces the patch series [patchRoot] with a pull request of [tip], as ngit does when its new
     * version can't go as patches (too big, a submodule): a kind 1618 naming the series root,
     * its commits pushed like [openPullRequestFromLocal]'s, and a closed status on the series.
     */
    suspend fun replacePatchesFromLocal(
        patchRoot: EventHintBundle<GitPatchEvent>,
        target: GitProposalTarget,
        objects: List<GitObject>,
        tip: String,
        mergeBase: String?,
        title: String,
        description: String,
        branchName: String?,
    ): GitProposalResult {
        val setup = Setup(target, emptyList(), target.defaultBranch)
        val coMaintainers = setup.coMaintainers
        val notify = coMaintainers.map { PTag(it.pubKeyHex) }
        val opened =
            publishWithCommits(
                target = target,
                graspClones = setup.graspClones,
                fallbackClones = emptyList(),
                tip = tip,
                newObjects = objects,
                branchObjects = null,
            ) { clones ->
                GitPullRequestEvent.build(
                    description = description,
                    repository = setup.repositoryHint,
                    earliestUniqueCommit = setup.earliestUniqueCommit,
                    currentCommit = tip,
                    cloneUrls = clones,
                    subject = title.ifBlank { null },
                    branchName = GitPatchSend.branchNameTag(branchName),
                    mergeBase = mergeBase,
                    rootPatch = patchRoot,
                    notify = notify + PTag(patchRoot.event.pubKey),
                ) {
                    coMaintainers.forEach { repository(ATag(it)) }
                }
            }
        if (opened !is GitProposalResult.Published) return opened
        val closed =
            host.signer.sign(
                GitStatusClosedEvent.build("", patchRoot, notify = notify + PTag(patchRoot.event.pubKey)) {
                    coMaintainers.forEach { add(ATag(it).toATagArray()) }
                },
            )
        publish(target, closed)
        return opened
    }

    /** The user as git writes them: their name, and NIP-05 address (or npub) as the email. */
    fun author(): GitPerson = host.author()

    /**
     * Signs the event built by [template] with every GRASP server as a clone URL, pushes its
     * commits to them, and publishes it naming those that took them (signing again when some
     * didn't, as the event must not point at a server without the commits). A repository with no
     * GRASP server gets the event as is, pointing at the [fallbackClones] that serve the commits.
     *
     * A server that took a round's push keeps that round's `refs/nostr/<id>` when another refused
     * and the event was signed again: refs/nostr refs are create-only, so the stale one stays as
     * an unreferenced ref beside the one the published event names.
     */
    private suspend fun <T : Event> publishWithCommits(
        target: GitProposalTarget,
        graspClones: List<String>,
        fallbackClones: List<String>,
        tip: String,
        newObjects: List<GitObject>,
        branchObjects: GitBranchObjects?,
        template: (List<String>) -> EventTemplate<T>,
    ): GitProposalResult {
        if (graspClones.isEmpty()) {
            if (newObjects.isNotEmpty()) return GitProposalResult.Failed("the repository has no GRASP server to hold a commit made here")
            val event = host.signer.sign(template(fallbackClones))
            return GitProposalResult.Published(event, emptyList(), publish(target, event))
        }
        // Each round signs for the servers still in, and pushes the ref under that event's id; a
        // server that refuses drops out and the event is signed again without it, so the event
        // published names only servers that hold refs/nostr/<its id>.
        var servers = graspClones
        // Each round either publishes, fails, or drops at least one server, so the loop ends.
        while (true) {
            val event = host.signer.sign(template(servers))
            val results = pusher.push(event.id, servers, tip, newObjects, branchObjects)
            val accepted = servers.filter { results[it] == null }
            val failures = results.filterValues { it != null }
            if (accepted.isEmpty()) return GitProposalResult.Failed(failures.entries.joinToString("; ") { "${it.key}: ${it.value}" })
            if (accepted.size == servers.size) return GitProposalResult.Published(event, accepted, publish(target, event))
            servers = accepted
        }
    }

    /** Each relay's answer to [event], as the host reports them. */
    private suspend fun publish(
        target: GitProposalTarget,
        event: Event,
    ): Map<NormalizedRelayUrl, PublishResult> {
        cache.justConsumeMyOwnEvent(event)
        // A private repository's events stay on its own relays (GRASP-08).
        return host.publish(event, target.relays, private = target.announcements.any { it.isPrivate() })
    }
}

/** Who opens the proposals: their signer, their name as git writes it, and how their events go out. */
interface GitProposalHost {
    val signer: NostrSigner

    fun author(): GitPerson

    /**
     * Publishes [event] to [repositoryRelays] and, unless [private], wherever the user's events go,
     * and returns each relay's answer (empty when it does not wait for them).
     */
    suspend fun publish(
        event: Event,
        repositoryRelays: Set<NormalizedRelayUrl>,
        private: Boolean,
    ): Map<NormalizedRelayUrl, PublishResult>
}

/** The app's [GitProposalHost]: the account's signer, profile and outbox. */
class AccountGitProposalHost(
    private val account: Account,
) : GitProposalHost {
    override val signer: NostrSigner get() = account.signer

    override fun author(): GitPerson {
        val me = account.userProfile()
        val info =
            me
                .metadataOrNull()
                ?.flow
                ?.value
                ?.info
        val name = info?.bestName()?.takeIf { it.isNotBlank() } ?: "Anonymous"
        val email = info?.nip05?.takeIf { it.isNotBlank() } ?: "${me.pubkeyNpub()}@nostr"
        return GitMergeEngine.committer(name, email)
    }

    override suspend fun publish(
        event: Event,
        repositoryRelays: Set<NormalizedRelayUrl>,
        private: Boolean,
    ): Map<NormalizedRelayUrl, PublishResult> {
        val wider = if (private) emptySet() else account.computeRelayListToBroadcast(event) + account.outboxRelays.flow.value
        return account.client.publishAndCollectResults(event, repositoryRelays + wider)
    }
}
