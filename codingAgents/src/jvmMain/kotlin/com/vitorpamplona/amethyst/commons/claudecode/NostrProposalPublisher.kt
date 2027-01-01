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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nip34Git.local.LocalPatches
import com.vitorpamplona.amethyst.commons.nip34Git.merge.GitMergeLoad
import com.vitorpamplona.amethyst.commons.nip34Git.merge.GitMergeLoader
import com.vitorpamplona.amethyst.commons.nip34Git.proposal.GitPatchSend
import com.vitorpamplona.amethyst.commons.nip34Git.proposal.GitProposalResult
import com.vitorpamplona.amethyst.commons.nip34Git.proposal.GitProposalTarget
import com.vitorpamplona.amethyst.commons.nip34Git.proposal.GitProposals
import com.vitorpamplona.amethyst.commons.nip34Git.proposal.LocalPatch
import com.vitorpamplona.amethyst.commons.nip34Git.repository.GitRepositoryReference
import com.vitorpamplona.amethyst.commons.nip34Git.state.GitRepositoryRefs
import com.vitorpamplona.amethyst.commons.nip34Git.status.GitStatuses
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestEvent
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusAppliedEvent
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.URI
import java.net.URISyntaxException
import kotlin.coroutines.cancellation.CancellationException

/**
 * Sends a workstream's branch to its NIP-34 repository as a proposal, the way the Propose screen
 * and `ngit send` do: signed with the account signed in to Amethyst ([NostrMerger.Session]) and
 * carried by [GitProposals], with no `ngit`, `amy` or key of the agent's. A pull request (kind
 * 1618) when the repository has a GRASP server to hold the commits, else a patch series; a branch
 * already proposed gets a new version of the proposal, of the same kind.
 */
class NostrProposalPublisher(
    /** The account on screen and its git transport; null while none is signed in. */
    private val session: () -> NostrMerger.Session?,
) {
    /** What became of [publish]. */
    sealed interface Result {
        class Sent(
            /** The proposal as a `nostr:nevent1…` link: what the workstream records and the agent is given. */
            val url: String,
            val eventId: HexKey,
            /** How it went: a pull request, patches, a new version of either. */
            val route: ProposalRoute,
            /** The GRASP servers that took the commits; empty for patches. */
            val servers: List<String>,
        ) : Result

        /**
         * The branch's proposal was merged or closed meanwhile: it takes no new version, and a new
         * one needs a title the user gave. Its link is dropped from the branch, so the next
         * publish opens a new proposal.
         */
        class Ended(
            val url: String,
            /** `MERGED` or `CLOSED`. */
            val state: String,
        ) : Result

        class Blocked(
            val reason: String,
            /** Nothing the agent can mend: no account, a read-only one, a repository that can't take it. */
            val forUser: Boolean,
        ) : Result
    }

    /**
     * Proposes [branch] of the clone [dir] to [repo]: a new proposal called [title], or, with
     * [proposalId] (the branch's earlier one, still open), its next version. An earlier one merged
     * or closed since is [Result.Ended] when there is no [title] for a new one.
     */
    suspend fun publish(
        dir: File,
        repo: NostrRepoRef,
        branch: String,
        baseBranch: String,
        title: String,
        description: String,
        proposalId: HexKey?,
        /** Where the clone came from: a GRASP server's URL names its relay, where the announcement is. */
        cloneUrl: String? = null,
    ): Result {
        val session = session() ?: return Result.Blocked("no Nostr account is signed in to Amethyst, so nothing can sign the proposal. Ask the user to sign in.", forUser = true)
        val account = session.account
        if (!account.isWriteable()) return Result.Blocked("the account signed in to Amethyst is read-only, so it can't sign a proposal.", forUser = true)
        val address = Address(repo.kind, repo.pubKeyHex, repo.identifier)

        val current = GitWorkspace.git(dir, "branch", "--show-current")?.trim()
        if (current != branch) return Result.Blocked("the clone is on ${current ?: "no branch"}, not $branch: check $branch out, then call again.", forUser = false)
        val tip = GitWorkspace.objects.resolve(dir, "refs/heads/$branch") ?: return Result.Blocked("git can't read the tip of $branch.", forUser = false)

        // The announcements and the maintainers' signed state, read from the relays now.
        val hints = relayHints(address, dir, cloneUrl)
        when (GitRepositoryRefs(account, session.http).load(address, hints)) {
            is GitRepositoryRefs.Load.Loaded -> Unit
            GitRepositoryRefs.Load.NotFound -> return Result.Blocked("the announcement of ${repo.identifier} was not found on any relay.", forUser = true)
            GitRepositoryRefs.Load.RelaysSilent -> return Result.Blocked("none of the relays of ${repo.identifier} answered. Try again in a while.", forUser = false)
        }
        val proposals = GitProposals(account, session.http)
        val target =
            proposals.targetFor(LocalCache.getOrCreateAddressableNote(address))
                ?: return Result.Blocked("the announcement of ${repo.identifier} was not found on any relay.", forUser = true)

        // Looked for where the repository keeps its events too: a private one's are on its own relays only.
        val existing = proposalId?.let { id -> openProposal(session, id, hints + target.relays) ?: return Result.Blocked("the proposal $id was not found, so its new version can't be sent. Try again in a while.", forUser = false) }
        if (existing != null && !existing.open && title.isBlank()) {
            unlink(dir, branch)
            return Result.Ended(urlOf(proposalId), if (existing.merged) "MERGED" else "CLOSED")
        }
        val existingEvent = existing?.takeIf { it.open }?.note?.event
        if (existingEvent != null && existingEvent.pubKey != account.signer.pubKey && LocalCache.gitAuthority.membership(address)?.isMaintainer(account.signer.pubKey) != true) {
            return Result.Blocked("the proposal ${existingEvent.id} is someone else's, and the account signed in to Amethyst is not a maintainer, so it can't send a new version.", forUser = true)
        }

        val head = target.defaultBranch?.let { target.signedState?.commitFor(it) }
        val cloneUrls = target.targets.grasp.map { it.cloneUrl } + target.targets.others
        val mergeBase =
            head?.let { GitWorkspace.objects.mergeBase(dir, it, tip, cloneUrls, target.defaultBranch) }
                ?: GitWorkspace.git(dir, "merge-base", tip, "refs/remotes/origin/$baseBranch")?.trim()?.takeIf { it.isNotEmpty() }
        val hasGrasp = target.targets.grasp.isNotEmpty()
        // Without a base, the commits to send would be the repository's whole history.
        if (mergeBase == null && (hasGrasp || existingEvent is GitPullRequestEvent)) {
            return Result.Blocked(
                "git can't find where $branch left $baseBranch: there is no signed state of ${repo.identifier}, and refs/remotes/origin/$baseBranch is missing. Fetch $baseBranch from origin, then call again.",
                forUser = false,
            )
        }

        // Read only where they decide the route: patches are three git runs over the branch.
        val patches: List<LocalPatch>? =
            if (existingEvent is GitPatchEvent || (existingEvent == null && !hasGrasp)) {
                mergeBase?.let { LocalPatches.read(dir, it, numbered = if (existingEvent == null) true else null, git = GitWorkspace.runner) }?.takeIf(GitPatchSend::fitsAsPatches)
            } else {
                null
            }
        val route =
            routeOf(existingEvent, hasGrasp, patches != null)
                ?: return Result.Blocked(
                    "${repo.identifier} has no GRASP server to hold the commits and the branch doesn't fit as patches (more than ${GitPatchSend.MAX_PATCHES} commits, a large or merge commit, or a submodule), " +
                        "so the branch must first go to a host that serves it: the user does that on the Propose screen.",
                    forUser = true,
                )

        val result =
            try {
                when (route) {
                    ProposalRoute.OPEN_PULL_REQUEST -> {
                        proposals.openPullRequestFromLocal(target, GitWorkspace.objects.between(dir, mergeBase, tip), tip, mergeBase, title, description, branchName = branch)
                    }

                    ProposalRoute.UPDATE_PULL_REQUEST -> {
                        val hint = existing!!.note.toEventHint<GitPullRequestEvent>() ?: return Result.Blocked("${existingEvent!!.id} is not a pull request.", forUser = false)
                        proposals.updatePullRequestFromLocal(hint, target, GitWorkspace.objects.between(dir, mergeBase, tip), tip, mergeBase)
                    }

                    ProposalRoute.SEND_PATCHES -> {
                        proposals.sendPatches(target, patches!!, title, description, branch)
                    }

                    ProposalRoute.REVISE_PATCHES -> {
                        val root = existing!!.note.toEventHint<GitPatchEvent>() ?: return Result.Blocked("${existingEvent!!.id} is not a patch.", forUser = false)
                        proposals.sendPatches(target, patches!!, title, description, branch, revisionOf = root)
                    }

                    ProposalRoute.REPLACE_PATCHES -> {
                        val root = existing!!.note.toEventHint<GitPatchEvent>() ?: return Result.Blocked("${existingEvent!!.id} is not a patch.", forUser = false)
                        val series = root.event
                        proposals.replacePatchesFromLocal(root, target, GitWorkspace.objects.between(dir, mergeBase, tip), tip, mergeBase, series.title() ?: title, series.description() ?: description, branch)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                GitProposalResult.Failed(e.message ?: e::class.simpleName ?: "failed")
            }

        return when (result) {
            is GitProposalResult.Failed -> {
                Result.Blocked("the proposal did not go out: ${result.reason}", forUser = false)
            }

            is GitProposalResult.Published -> {
                // The commits went up but no relay took the event: nobody would ever see the proposal.
                if (result.reachedNoRelay) return Result.Blocked("no relay accepted the proposal: ${result.refusals()}", forUser = false)
                // A new proposal (or a pull request replacing a patch series) is the branch's now: the next version goes to it.
                val proposal = if (route == ProposalRoute.OPEN_PULL_REQUEST || route == ProposalRoute.SEND_PATCHES || route == ProposalRoute.REPLACE_PATCHES) result.event else existingEvent!!
                // It is out already: a link git failed to write must not hide it, or the next call sends a second one.
                if (proposal.id != proposalId) {
                    try {
                        GitWorkspace.link(dir, branch, repo = repo, proposalId = proposal.id)
                    } catch (e: IOException) {
                        Log.w(TAG, "could not link $branch to its proposal ${proposal.id}", e)
                    }
                }
                Result.Sent(urlOf(proposal, target), proposal.id, route, result.servers)
            }
        }
    }

    /** Where [address]'s announcement may be: the relays the cached one names, a `nostr://` remote's, and the GRASP server [cloneUrl] is on. */
    private fun relayHints(
        address: Address,
        dir: File,
        cloneUrl: String?,
    ): Set<NormalizedRelayUrl> =
        buildSet {
            (LocalCache.getAddressableNoteIfExists(address)?.event as? GitRepositoryEvent)?.relaysNorm()?.let(::addAll)
            GitWorkspace.remoteUrls(dir).filter { it.startsWith("nostr://") }.forEach { url -> GitRepositoryReference.parse(url)?.relays?.let(::addAll) }
            cloneUrl?.let(::relayOfServer)?.let(::add)
        }

    /** A proposal and whether it is still open, as its repository's relays have it now; null when none has it. */
    class Proposal(
        val note: Note,
        val open: Boolean,
        val merged: Boolean,
    )

    /** Drops [branch]'s link to a proposal that ended: its next publish opens a new one. */
    private suspend fun unlink(
        dir: File,
        branch: String,
    ) = withContext(Dispatchers.IO) { GitWorkspace.git(dir, "config", "--unset", "branch.$branch.${GitWorkspace.KEY_PROPOSAL}") }

    private suspend fun openProposal(
        session: NostrMerger.Session,
        id: HexKey,
        hints: Collection<NormalizedRelayUrl>,
    ): Proposal? {
        val loaded = GitMergeLoader(session.account).load(id, hints) as? GitMergeLoad.Loaded ?: return null
        val status = GitStatuses.latest(loaded.item, LocalCache.gitAuthority)
        return Proposal(loaded.item, open = !GitStatuses.isClosedOrResolved(status), merged = status is GitStatusAppliedEvent)
    }

    /**
     * The proposal at [url] ([isNostr]) as the Pull requests screen shows it, looked for on the
     * relays its link names and [repo]'s; null when it can't be read now.
     */
    suspend fun state(
        url: String,
        repo: NostrRepoRef? = null,
    ): PullRequestInfo? {
        val session = session() ?: return null
        val (id, linkRelays) = NostrMerger.eventOf(url)?.takeIf { isNostr(url) } ?: return null
        val repoRelays = repo?.let { (LocalCache.getAddressableNoteIfExists(Address(it.kind, it.pubKeyHex, it.identifier))?.event as? GitRepositoryEvent)?.relaysNorm() }.orEmpty()
        val proposal = openProposal(session, id, linkRelays + repoRelays) ?: return null
        val state =
            when {
                proposal.open -> "OPEN"
                proposal.merged -> "MERGED"
                else -> "CLOSED"
            }
        val event = proposal.note.event
        val title = (event as? GitPullRequestEvent)?.subject() ?: (event as? GitPatchEvent)?.title()
        return PullRequestInfo(url, state, isDraft = false, createdAt = event?.createdAt?.times(1000), title = title)
    }

    /** How a branch goes out, as ngit decides it. */
    enum class ProposalRoute(
        val words: String,
    ) {
        OPEN_PULL_REQUEST("a pull request"),
        UPDATE_PULL_REQUEST("a new version of its pull request"),
        SEND_PATCHES("a patch series"),
        REVISE_PATCHES("a new version of its patch series"),
        REPLACE_PATCHES("a pull request replacing its patch series, too big for patches now"),
    }

    companion object {
        /**
         * As ngit decides (https://github.com/DanConwayDev/ngit-cli, `send`), and the Propose screen
         * with it: a proposal that is a pull request stays one; a patch series gets a new version as
         * patches while they fit, else a pull request in its place; a new proposal is a pull request
         * where a GRASP server can hold the commits, else patches. Null when none of them can carry it.
         */
        fun routeOf(
            existing: Event?,
            hasGrasp: Boolean,
            patchesFit: Boolean,
        ): ProposalRoute? =
            when (existing) {
                is GitPullRequestEvent -> {
                    if (hasGrasp) ProposalRoute.UPDATE_PULL_REQUEST else null
                }

                is GitPatchEvent -> {
                    if (patchesFit) {
                        ProposalRoute.REVISE_PATCHES
                    } else if (hasGrasp) {
                        ProposalRoute.REPLACE_PATCHES
                    } else {
                        null
                    }
                }

                else -> {
                    if (hasGrasp) {
                        ProposalRoute.OPEN_PULL_REQUEST
                    } else if (patchesFit) {
                        ProposalRoute.SEND_PATCHES
                    } else {
                        null
                    }
                }
            }

        private const val TAG = "NostrProposalPublisher"
        private const val SCHEME = "nostr:"

        /** The relay of the git server at [cloneUrl] (`https://host/…` → `wss://host`), as a GRASP server is both. */
        internal fun relayOfServer(cloneUrl: String): NormalizedRelayUrl? {
            val uri =
                try {
                    URI(cloneUrl.trim())
                } catch (_: URISyntaxException) {
                    return null
                }
            val scheme =
                when (uri.scheme?.lowercase()) {
                    "https" -> "wss"
                    "http" -> "ws"
                    else -> return null
                }
            val host = uri.host ?: return null
            return RelayUrlNormalizer.normalizeOrNull("$scheme://$host${if (uri.port > 0) ":${uri.port}" else ""}")
        }

        /** Whether a saved pull request's [url] is a Nostr proposal rather than a GitHub page. */
        fun isNostr(url: String): Boolean = url.startsWith(SCHEME)

        /** The proposal's event id in a `nostr:nevent1…` [url]; null for any other. */
        fun eventIdOf(url: String): HexKey? = if (isNostr(url)) NostrMerger.eventOf(url)?.first else null

        /** The `nostr:nevent1…` link of [event], with a relay of [target] to find it on. */
        internal fun urlOf(
            event: Event,
            target: GitProposalTarget,
        ): String = SCHEME + NEvent.create(event.id, event.pubKey, event.kind, target.relays.firstOrNull())

        /** The link of a proposal known only by its [id], as the Propose screen knows it. */
        fun urlOf(id: HexKey): String = SCHEME + NEvent.create(id, null, null, null as NormalizedRelayUrl?)
    }
}
