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

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nip34Git.actions.GitTemplates
import com.vitorpamplona.amethyst.commons.nip34Git.create.NewGitRepository
import com.vitorpamplona.amethyst.commons.nip34Git.create.myGraspServers
import com.vitorpamplona.amethyst.commons.nip34Git.merge.GitMergeLoad
import com.vitorpamplona.amethyst.commons.nip34Git.merge.GitMergeLoader
import com.vitorpamplona.amethyst.commons.nip34Git.pr.GitPullRequestRevisions
import com.vitorpamplona.amethyst.commons.nip34Git.repository.GitRepositoryReference
import com.vitorpamplona.amethyst.commons.nip34Git.settings.GitRepositorySettings
import com.vitorpamplona.amethyst.commons.nip34Git.state.GitRepositoryRefs
import com.vitorpamplona.amethyst.commons.nip34Git.status.GitStatuses
import com.vitorpamplona.amethyst.commons.nip34Git.status.publishGitStatus
import com.vitorpamplona.amethyst.commons.nip34Git.title.GitItemTitles
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.DEFAULT_TRANSPORT_RETRIES
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllWithHooks
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishAndCollectResults
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestEvent
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.nip34Git.review.GitReviewEvent
import com.vitorpamplona.quartz.nip34Git.state.tags.RefTag
import com.vitorpamplona.quartz.nip34Git.status.GitStatusEvent
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * [RepositoryToolServer]'s actions on Nostr repositories (NIP-34): signed with the account on
 * screen and pushed to the repository's GRASP servers by the app, with no `ngit`.
 */
class NostrActions(
    /** The account on screen and its git transport; null while none is signed in. */
    private val session: () -> NostrMerger.Session?,
    private val refsOf: (NostrMerger.Session) -> GitRepositoryRefs = { GitRepositoryRefs(it.account, it.http) },
    /** How long a relay may stay silent on the announcement's read. */
    private val relayIdleMs: Long = RELAY_IDLE_MS,
    /** How long the announcement's publish waits for the relays' OKs. */
    private val publishTimeoutS: Long = PUBLISH_TIMEOUT_S,
    /** How many times the publish re-sends to a relay that hung up or never connected; each adds its grace to the wait. */
    private val publishRetries: Int = DEFAULT_TRANSPORT_RETRIES,
    /** A proposal it closed (or marked resolved), once the status went out: the workstream records it at once. */
    private val onClosed: (id: HexKey, resolved: Boolean) -> Unit = { _, _ -> },
) {
    class Announcement(
        val identifier: String,
        val name: String?,
        val description: String?,
        val graspServers: List<String>?,
        val clones: List<String>?,
        val webs: List<String>?,
        val relays: List<String>?,
        val maintainers: List<String>?,
        val topics: List<String>?,
        val earliestCommit: String?,
    )

    private val authority get() = LocalCache.gitAuthority

    private fun writer(): NostrMerger.Session {
        val session = session() ?: throw ActionRefused("no Nostr account is signed in to Amethyst.")
        if (!session.account.isWriteable()) throw ActionRefused("the account signed in to Amethyst is read-only, so it can't sign.")
        return session
    }

    /** The card may have waited for hours: what was approved is done by the account that was asked. */
    private fun stillOn(asked: NostrMerger.Session) {
        if (session()?.account !== asked.account) throw ActionRefused("another account is signed in now. Ask again to do it with that one.")
    }

    private fun signedAs(account: Account) = phrase(CardKey.REPOSITORY_SIGNED_AS, verbatim(account.userProfile().toBestDisplayName()))

    private class Item(
        val note: Note,
        val event: Event,
        val repository: Address,
    )

    private suspend fun item(
        account: Account,
        reference: String,
        issues: Boolean,
    ): Item {
        val (id, hints) = NostrMerger.eventOf(reference) ?: throw ActionRefused("give a GitHub pull request's URL, or a Nostr event's nevent, note or hex id.")
        return when (val load = GitMergeLoader(account).load(id, hints, issues)) {
            is GitMergeLoad.Loaded -> Item(load.item, load.item.event ?: throw ActionRefused("no relay has the event $id."), load.repository)
            GitMergeLoad.NotFound -> throw ActionRefused("no relay has the event $id. An nevent with the repository's relay in it helps.")
            GitMergeLoad.NotAProposal -> throw ActionRefused("$id is not a pull request, nor the first patch of a series${if (issues) ", nor an issue" else ""}.")
            GitMergeLoad.NoRepository -> throw ActionRefused("the announcement of the repository it is filed against was not found.")
            GitMergeLoad.RelaysSilent -> throw ActionRefused("none of the repository's relays answered. Try again later.")
        }
    }

    private suspend fun openItem(
        account: Account,
        reference: String,
        issues: Boolean,
    ): Item {
        val item = item(account, reference, issues)
        if (GitStatuses.isClosedOrResolved(GitStatuses.latest(item.note, authority))) throw ActionRefused("${item.event.id} is already closed or resolved.")
        return item
    }

    private fun titleOf(item: Item) = GitItemTitles.titleOf(item.note, authority)?.ifBlank { null } ?: item.event.id.take(SHORT)

    suspend fun close(
        reference: String,
        resolved: Boolean,
    ): RepositoryAction {
        val session = writer()
        val account = session.account
        val item = openItem(account, reference, issues = true)
        if (!authority.isMemberAt(account.signer.pubKey, item.event, TimeUtils.now())) {
            throw ActionRefused("only its author and the repository's maintainers can close it, and ${account.userProfile().toBestDisplayName()} is neither.")
        }
        val key = if (resolved) CardKey.REPOSITORY_RESOLVE else CardKey.REPOSITORY_CLOSE
        return RepositoryAction(cardOf(phrase(key, verbatim(titleOf(item)), verbatim(item.repository.dTag)), signedAs(account))) {
            stillOn(session)
            // Merged by someone meanwhile, say: a status signed now would say otherwise.
            val now = openItem(account, reference, issues = true)
            account.publishGitStatus(now.note, if (resolved) GitStatusEvent.KIND_APPLIED else GitStatusEvent.KIND_CLOSED) ?: throw ActionRefused("its status could not be written.")
            onClosed(item.event.id, resolved)
            "Signed and sent: ${item.event.id} is ${if (resolved) "resolved" else "closed"}."
        }
    }

    /** What a review is of: the pull request's current tip, or the patch's commit. */
    private fun tipOf(item: Item): String? =
        when (val event = item.event) {
            is GitPullRequestEvent -> GitPullRequestRevisions.latest(item.note, authority)?.currentCommit() ?: event.currentCommit()
            is GitPatchEvent -> event.commit()
            else -> null
        }

    suspend fun review(
        reference: String,
        verdict: String,
        body: String?,
    ): RepositoryAction {
        if (verdict == "comment") throw ActionRefused("a Nostr review approves or asks for changes. Post a comment with ${RepositoryToolServer.COMMENT} instead.")
        val session = writer()
        val account = session.account
        val item = openItem(account, reference, issues = false)
        val tip = tipOf(item)
        val approves = verdict == "approve"
        val key = if (approves) CardKey.REPOSITORY_APPROVE else CardKey.REPOSITORY_REQUEST_CHANGES
        val card =
            cardOf(
                phrase(key, verbatim(titleOf(item)), verbatim(item.repository.dTag), verbatim(tip?.take(SHORT) ?: item.event.id.take(SHORT))),
                signedAs(account),
                body?.let { quoted(it) },
            )
        return RepositoryAction(card) {
            stillOn(session)
            val now = openItem(account, reference, issues = false)
            if (tipOf(now) != tip) throw ActionRefused("it got new commits while the user was deciding. Review them and ask again.")
            val reviewed = now.note.toEventHint<Event>() ?: throw ActionRefused("the event is gone.")
            account.signAndComputeBroadcast(GitReviewEvent.build(if (approves) GitReviewEvent.Verdict.ACK else GitReviewEvent.Verdict.CHANGES_REQUIRED, body.orEmpty(), reviewed))
            "Signed and sent the review ($verdict) of ${item.event.id}."
        }
    }

    /** A NIP-22 comment (kind 1111) on a pull request, patch or issue, signed with the account on screen. */
    suspend fun comment(
        reference: String,
        body: String,
    ): RepositoryAction {
        val session = writer()
        val account = session.account
        val item = item(account, reference, issues = true)
        val card = cardOf(phrase(CardKey.REPOSITORY_COMMENT, verbatim(titleOf(item)), verbatim(item.repository.dTag)), signedAs(account), quoted(body))
        return RepositoryAction(card) {
            stillOn(session)
            val target = item.note.toEventHint<Event>() ?: throw ActionRefused("the event is gone.")
            account.signAndComputeBroadcast(GitTemplates.comment(body, target))
            "Signed and sent the comment on ${item.event.id}."
        }
    }

    private suspend fun snapshot(
        session: NostrMerger.Session,
        reference: String,
    ): GitRepositoryRefs.Snapshot {
        val (address, hints) = repositoryOf(reference) ?: throw ActionRefused("$reference is not a repository: give GitHub's owner/name, or a Nostr one's naddr, nostr:// URL or 30617:pubkey:identifier.")
        val snapshot =
            when (val load = refsOf(session).load(address, hints)) {
                is GitRepositoryRefs.Load.Loaded -> load.snapshot
                GitRepositoryRefs.Load.NotFound -> throw ActionRefused("the announcement of ${address.dTag} was not found.")
                GitRepositoryRefs.Load.RelaysSilent -> throw ActionRefused("none of the relays of ${address.dTag} answered, so its current branches are not known. Try again later.")
            }
        if (!snapshot.isMaintainer) throw ActionRefused("${session.account.userProfile().toBestDisplayName()}, the account signed in to Amethyst, is not a maintainer of ${address.dTag}.")
        return snapshot
    }

    /** [snapshot] read again after the yes; refused when the state moved: signing on top of an old one would undo it. */
    private suspend fun unchanged(
        session: NostrMerger.Session,
        reference: String,
        approved: GitRepositoryRefs.Snapshot,
    ): GitRepositoryRefs.Snapshot {
        stillOn(session)
        val now = snapshot(session, reference)
        if (now.state?.id != approved.state?.id) throw ActionRefused("the repository's branches changed while the user was deciding. Ask again.")
        return now
    }

    private fun pushedTo(
        account: Account,
        snapshot: GitRepositoryRefs.Snapshot,
    ): Array<CardText?> =
        arrayOf(
            phrase(CardKey.MERGE_SIGNED_AS, verbatim(account.userProfile().toBestDisplayName()), itemsOf(snapshot.targets.grasp.map { it.cloneUrl })),
            if (snapshot.targets.others.isEmpty()) null else phrase(CardKey.MERGE_NOT_PUSHED_TO, itemsOf(snapshot.targets.others)),
        )

    private suspend fun move(
        session: NostrMerger.Session,
        snapshot: GitRepositoryRefs.Snapshot,
        ref: String,
        commit: String?,
        done: String,
    ): String {
        val moved = refsOf(session).move(snapshot, ref, commit)
        if (moved.done.isEmpty()) throw ActionRefused("no server took it, and the state was signed back as it was: ${moved.failed.joinToString("; ")}")
        return buildString {
            append(done)
            if (moved.failed.isNotEmpty()) append(" Some servers did not take it: ${moved.failed.joinToString("; ")}.")
            if (snapshot.targets.others.isNotEmpty()) append(" Not changed, since only a git push by the user reaches them: ${snapshot.targets.others.joinToString()}. Tell the user.")
        }
    }

    private fun needsGrasp(snapshot: GitRepositoryRefs.Snapshot) {
        if (snapshot.state == null) throw ActionRefused("the maintainers never signed the branches of ${snapshot.repository.dTag}.")
        if (snapshot.targets.grasp.isEmpty()) throw ActionRefused("none of the clone URLs of ${snapshot.repository.dTag} is a GRASP server, so only a git push by the user can do it.")
    }

    suspend fun tag(
        repository: String,
        tag: String,
        target: String,
    ): RepositoryAction {
        val session = writer()
        val name = RepositoryToolServer.refName(tag)
        val snapshot = snapshot(session, repository)
        needsGrasp(snapshot)
        val ref = RefTag.PREFIX_TAGS + name
        snapshot.commitOf(ref)?.let { throw ActionRefused("the tag $name exists already, at ${it.take(SHORT)}.") }
        val commit = snapshot.commitOf(RefTag.PREFIX_HEADS + target) ?: target.takeIf(SHA::matches) ?: throw ActionRefused("$target is neither a branch of it nor a full commit id.")
        val card = cardOf(phrase(CardKey.REPOSITORY_TAG, verbatim(name), verbatim(snapshot.repository.dTag), verbatim(commit.take(SHORT))), *pushedTo(session.account, snapshot))
        return RepositoryAction(card) {
            move(session, unchanged(session, repository, snapshot), ref, commit, "Created the tag $name of ${snapshot.repository.dTag} at $commit.")
        }
    }

    suspend fun deleteBranch(
        repository: String,
        branch: String,
    ): RepositoryAction {
        val session = writer()
        val name = RepositoryToolServer.refName(branch)
        val snapshot = snapshot(session, repository)
        needsGrasp(snapshot)
        // Without a HEAD nothing says which one is the default: none is deleted on a guess.
        val head = snapshot.state?.head() ?: throw ActionRefused("the signed state names no default branch, so $name could be it.")
        if (name == head) throw ActionRefused("$name is the default branch of ${snapshot.repository.dTag}.")
        val ref = RefTag.PREFIX_HEADS + name
        val tip = snapshot.commitOf(ref) ?: throw ActionRefused("${snapshot.repository.dTag} has no branch $name.")
        val merged = tip == snapshot.commitOf(RefTag.PREFIX_HEADS + head)
        val card =
            cardOf(
                phrase(CardKey.REPOSITORY_DELETE_BRANCH, verbatim(name), verbatim(snapshot.repository.dTag), verbatim(tip.take(SHORT))),
                // Not known without reading the history: said so rather than left out.
                if (merged) null else phrase(CardKey.REPOSITORY_UNMERGED, verbatim(head), verbatim("?")),
                *pushedTo(session.account, snapshot),
            )
        return RepositoryAction(card) {
            move(session, unchanged(session, repository, snapshot), ref, null, "Deleted the branch $name of ${snapshot.repository.dTag}. It was at $tip.")
        }
    }

    suspend fun signState(
        repository: String,
        branches: Map<String, String>,
        head: String?,
    ): RepositoryAction {
        val session = writer()
        val snapshot = snapshot(session, repository)
        val changes =
            branches.entries.associate { (branch, commit) ->
                if (!SHA.matches(commit)) throw ActionRefused("$commit is not a full commit id.")
                RefTag.PREFIX_HEADS + RepositoryToolServer.refName(branch) to commit
            }
        val default = head?.let(RepositoryToolServer::refName)
        if (changes.isEmpty() && default == null) throw ActionRefused("give branches, head or both.")
        val current = snapshot.state?.head()
        val moved = changes.filter { (ref, commit) -> snapshot.commitOf(ref) != commit }
        listOfNotNull(current, default.takeIf { snapshot.state != null }).forEach { branch ->
            val ref = RefTag.PREFIX_HEADS + branch
            if (snapshot.commitOf(ref) != null && ref in moved) throw ActionRefused("$branch is or becomes the default branch: merge into it with ${MergeToolServer.MERGE}.")
        }
        if (default != null && snapshot.commitOf(RefTag.PREFIX_HEADS + default) == null && RefTag.PREFIX_HEADS + default !in changes) throw ActionRefused("there is no branch $default to make the default.")
        if (moved.isEmpty() && (default == null || default == current)) throw ActionRefused("the signed state already says that.")
        val lines =
            moved.map { (ref, commit) -> "${ref.removePrefix(RefTag.PREFIX_HEADS)}: ${snapshot.commitOf(ref)?.take(SHORT) ?: "–"} → ${commit.take(SHORT)}" } +
                listOfNotNull(default?.takeIf { it != current }?.let { "HEAD: ${current ?: "–"} → $it" })
        val card = cardOf(phrase(CardKey.REPOSITORY_STATE, verbatim(snapshot.repository.dTag)), phrase(CardKey.REPOSITORY_DETAILS, itemsOf(lines)), signedAs(session.account))
        return RepositoryAction(card) {
            refsOf(session).sign(unchanged(session, repository, snapshot), moved, default)
            "Signed and sent. Its servers hold the old commits until a git push brings these."
        }
    }

    suspend fun announce(wanted: Announcement): RepositoryAction {
        val session = writer()
        val account = session.account
        val address = Address(GitRepositoryEvent.KIND, account.signer.pubKey, wanted.identifier)
        val previous = published(account, address)
        val template = if (previous == null) newRepository(account, wanted) else edited(previous, wanted)
        val key = if (previous == null) CardKey.REPOSITORY_ANNOUNCE else CardKey.REPOSITORY_ANNOUNCE_CHANGE
        val lines = changedTags(previous, template)
        return RepositoryAction(cardOf(phrase(key, verbatim(wanted.identifier)), phrase(CardKey.REPOSITORY_DETAILS, itemsOf(lines)), signedAs(account))) {
            stillOn(session)
            if (published(account, address)?.id != previous?.id) throw ActionRefused("the announcement changed while the user was deciding. Ask again.")
            val signed = account.signer.sign(template)
            val relays = signed.relaysNorm().toSet() + previous?.relaysNorm().orEmpty() + if (signed.isPrivate()) emptySet() else account.outboxRelays.flow.value
            val taken =
                account.client
                    .publishAndCollectResults(signed, relays, timeoutInSeconds = publishTimeoutS, transportRetries = publishRetries)
                    .filterValues { it.accepted }
                    .keys
            if (taken.isEmpty()) throw ActionRefused("no relay took the announcement: ${relays.joinToString { it.url }}")
            account.cache.justConsumeMyOwnEvent(signed)
            "Published the announcement of ${wanted.identifier} (30617:${signed.pubKey}:${wanted.identifier}) to ${taken.joinToString { it.url }}." +
                if (previous == null) " Sign its branches with ${RepositoryToolServer.SIGN_STATE} before the first push to a GRASP server." else ""
        }
    }

    /**
     * The user's own announcement as the relays that would hold it have it now. Refused when none
     * of those answered: what is published next replaces what they hold, seen or not.
     */
    private suspend fun published(
        account: Account,
        address: Address,
    ): GitRepositoryEvent? {
        fun known() = account.cache.getAddressableNoteIfExists(address)?.event as? GitRepositoryEvent
        val relays = account.outboxRelays.flow.value + account.graspRelayList.flow.value + known()?.relaysNorm().orEmpty()
        val filter = Filter(kinds = listOf(address.kind), authors = listOf(address.pubKeyHex), tags = mapOf("d" to listOf(address.dTag)))
        val found = account.client.fetchAllWithHooks(filters = relays.associateWith { listOf(filter) }, idleTimeoutMs = relayIdleMs) { _, _ -> true }
        if (!found.anyRelayServed) throw ActionRefused("none of the account's relays answered, so whether ${address.dTag} is announced already is not known. Try again later.")
        found.events.forEach { (relay, event) -> account.cache.justConsume(event, relay, wasVerified = false) }
        return known()
    }

    private suspend fun newRepository(
        account: Account,
        wanted: Announcement,
    ): EventTemplate<GitRepositoryEvent> {
        val servers = wanted.graspServers ?: if (wanted.clones == null) account.myGraspServers() else null
        servers?.firstOrNull { !NewGitRepository.isValidGraspServer(it) }?.let { throw ActionRefused("$it is not a GRASP server's address.") }
        wanted.relays?.firstOrNull { !NewGitRepository.isValidRelay(it) }?.let { throw ActionRefused("$it is not a relay.") }
        if (!NewGitRepository.isValidCommitId(wanted.earliestCommit.orEmpty())) throw ActionRefused("earliest_commit is a full commit id.")
        if (servers.isNullOrEmpty() && wanted.clones.isNullOrEmpty()) throw ActionRefused("give grasp_servers, or clone with relays.")
        if (servers.isNullOrEmpty() && wanted.relays.isNullOrEmpty()) throw ActionRefused("give relays: without any, no one finds its pull requests.")
        if (!wanted.maintainers.isNullOrEmpty()) throw ActionRefused("announce it first, then call again with the maintainers.")
        return NewGitRepository.build(
            NewGitRepository.Draft(
                name = wanted.name ?: wanted.identifier,
                identifier = wanted.identifier,
                description = wanted.description.orEmpty(),
                graspServers = servers.orEmpty(),
                cloneUrls = wanted.clones.orEmpty(),
                webUrls = wanted.webs.orEmpty(),
                relays = wanted.relays.orEmpty(),
                earliestUniqueCommit = wanted.earliestCommit.orEmpty(),
                hashtags = wanted.topics.orEmpty(),
            ),
            account.signer.pubKey,
        )
    }

    private fun edited(
        previous: GitRepositoryEvent,
        wanted: Announcement,
    ): EventTemplate<GitRepositoryEvent> {
        if (wanted.graspServers != null || wanted.earliestCommit != null) throw ActionRefused("grasp_servers and earliest_commit are for new repositories. Change clone and relays instead.")
        val relays = (wanted.relays ?: previous.relays()).joinToString("\n")
        val maintainers = (wanted.maintainers ?: previous.maintainers().filter { it != previous.pubKey }).joinToString("\n")
        GitRepositorySettings.problems(relays, maintainers).firstOrNull()?.let { throw ActionRefused("can't read ${it.entries.joinToString()}.") }
        val template =
            GitRepositorySettings.edit(
                previous = previous,
                name = wanted.name ?: previous.name().orEmpty(),
                description = wanted.description ?: previous.description().orEmpty(),
                webUrls = (wanted.webs ?: previous.webs()).joinToString("\n"),
                cloneUrls = (wanted.clones ?: previous.clones()).joinToString("\n"),
                relays = relays,
                maintainers = maintainers,
                topics = wanted.topics ?: previous.hashtags(),
            )
        if (GitRepositorySettings.isUnchanged(previous, template)) throw ActionRefused("the announcement already says that.")
        return template
    }

    companion object {
        private const val SHORT = 8
        private const val RELAY_IDLE_MS = 5_000L
        private const val PUBLISH_TIMEOUT_S = 15L
        private val SHA = Regex("[0-9a-f]{40}|[0-9a-f]{64}")

        /** The repository [reference] names, and the relays it says to ask. */
        internal fun repositoryOf(reference: String): Pair<Address, List<NormalizedRelayUrl>>? {
            val named = GitRepositoryReference.parse(reference) ?: return null
            return named.address to named.relays
        }

        /** Each tag of [now] that [before] doesn't have, and the other way round, as the card shows them. */
        internal fun changedTags(
            before: GitRepositoryEvent?,
            now: EventTemplate<GitRepositoryEvent>,
        ): List<String> {
            fun lines(tags: Array<Array<String>>) = tags.filter { it.size > 1 && it[0] != "d" && it[0] != "alt" }.map { tag -> "${tag[0]}: ${tag.drop(1).joinToString(" ")}" }
            val new = lines(now.tags)
            if (before == null) return new
            val old = lines(before.tags)
            return (old - new.toSet()).map { "− $it" } + (new - old.toSet()).map { "+ $it" }
        }
    }
}
