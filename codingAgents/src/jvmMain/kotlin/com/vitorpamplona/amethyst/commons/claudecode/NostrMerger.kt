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
import com.vitorpamplona.amethyst.commons.nip34Git.merge.GitMergeBlocker
import com.vitorpamplona.amethyst.commons.nip34Git.merge.GitMergeCheck
import com.vitorpamplona.amethyst.commons.nip34Git.merge.GitMergeLoad
import com.vitorpamplona.amethyst.commons.nip34Git.merge.GitMergeLoader
import com.vitorpamplona.amethyst.commons.nip34Git.merge.GitMergeOutcome
import com.vitorpamplona.amethyst.commons.nip34Git.merge.GitMerger
import com.vitorpamplona.amethyst.commons.nip34Git.merge.GitPreparedMerge
import com.vitorpamplona.amethyst.commons.nip34Git.status.GitStatuses
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip19Bech32.Nip19Parser
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NNote
import com.vitorpamplona.quartz.nip34Git.git.GitHttpTransport
import com.vitorpamplona.quartz.nip34Git.merge.GitMergeStrategy

/**
 * Merges NIP-34 pull requests and patch series as the app's own Merge button does ([GitMerger]):
 * signed with the account's key and pushed to the repository's GRASP servers, with no `ngit` and
 * no git checkout.
 */
class NostrMerger(
    /** The proposal it merged, once it did: the workstream records it at once. */
    private val onMerged: (HexKey) -> Unit = {},
    /** The account on screen and its git transport; null while none is signed in. */
    private val session: () -> Session?,
) : PullRequestMerger {
    class Session(
        val account: Account,
        val http: GitHttpTransport,
    )

    override fun handles(reference: String) = eventOf(reference) != null

    override suspend fun plan(
        reference: String,
        method: String?,
    ): MergePlan {
        val (id, hints) = eventOf(reference) ?: return MergePlan.Refused("$reference is not a Nostr event.")
        if (method != null && method != "merge") return MergePlan.Refused("a Nostr proposal is merged with a merge commit; $method is GitHub's only. Leave the method out.")
        val session = session() ?: return MergePlan.Refused("no Nostr account is signed in to Amethyst.")
        return when (val looked = look(session, id, hints)) {
            is Looked.No -> {
                MergePlan.Refused(looked.reason)
            }

            is Looked.Yes -> {
                MergePlan.Ready(cardFor(session.account, looked.ready)) { merge(session, id, hints, looked.ready.merge) }
            }
        }
    }

    private sealed interface Looked {
        class No(
            val reason: String,
        ) : Looked

        class Yes(
            val item: Note,
            val merger: GitMerger,
            val ready: GitMergeCheck.Ready,
        ) : Looked
    }

    private suspend fun look(
        session: Session,
        id: HexKey,
        hints: List<NormalizedRelayUrl>,
    ): Looked {
        val account = session.account
        if (!account.isWriteable()) return Looked.No("the account signed in to Amethyst is read-only, so it can't sign a merge.")
        val loaded =
            when (val load = GitMergeLoader(account).load(id, hints)) {
                is GitMergeLoad.Loaded -> load
                GitMergeLoad.NotFound -> return Looked.No("no relay has the event $id. An nevent with the repository's relay in it helps.")
                GitMergeLoad.NotAProposal -> return Looked.No("$id is not a pull request, nor the first patch of a series.")
                GitMergeLoad.NoRepository -> return Looked.No("the announcement of the repository it is filed against was not found.")
                GitMergeLoad.RelaysSilent -> return Looked.No("none of the repository's relays answered, so it can't be told whether this is its latest version. Try again later.")
            }
        val item = loaded.item
        val event = item.event ?: return Looked.No("no relay has the event $id.")
        val authority = LocalCache.gitAuthority
        if (authority.membership(loaded.repository)?.isMaintainer(account.signer.pubKey) != true) {
            return Looked.No("${account.userProfile().toBestDisplayName()}, the account signed in to Amethyst, is not a maintainer of ${loaded.repository.dTag}.")
        }
        if (GitStatuses.isClosedOrResolved(GitStatuses.latest(item, authority))) return Looked.No("${event.id} is already merged or closed.")

        val merger = GitMerger(account, session.http)
        return when (val check = merger.check(item)) {
            is GitMergeCheck.Ready -> Looked.Yes(item, merger, check)
            is GitMergeCheck.AlreadyMerged -> Looked.No("its commits are already in the branch. The user can mark it merged in Amethyst.")
            is GitMergeCheck.Conflicts -> Looked.No("it has conflicts in ${check.paths.joinToString()}. Resolve them on its branch, update the proposal, and ask again.")
            is GitMergeCheck.Blocked -> Looked.No(wordsFor(check.blocker))
            is GitMergeCheck.Failed -> Looked.No(check.message)
        }
    }

    private fun cardFor(
        account: Account,
        ready: GitMergeCheck.Ready,
    ): ApprovalCard {
        val merge = ready.merge
        val inputs = merge.inputs
        val author = inputs.authorName?.takeIf { it.isNotBlank() } ?: inputs.authorNpub
        val commit = inputs.pullRequestTip ?: merge.plan.newTip
        return cardOf(
            phrase(CardKey.MERGE_INTO, verbatim(inputs.title), verbatim(merge.branch), verbatim(inputs.repository.dTag)),
            phrase(CardKey.MERGE_BY, verbatim(author), verbatim(commit.take(SHORT_SHA))),
            phrase(CardKey.MERGE_METHOD, verbatim(if (merge.plan.strategy == GitMergeStrategy.APPLY_TO_TIP) "git am" else "merge")),
            phrase(CardKey.MERGE_SIGNED_AS, verbatim(account.userProfile().toBestDisplayName()), itemsOf(merge.targets.map { it.cloneUrl })),
            if (ready.resolutions.isEmpty()) null else phrase(CardKey.MERGE_RESOLVES, itemsOf(ready.resolutions.map { it.issue.subject() ?: it.issue.id.take(SHORT_SHA) })),
            if (merge.otherClones.isEmpty()) null else phrase(CardKey.MERGE_NOT_PUSHED_TO, itemsOf(merge.otherClones)),
        )
    }

    /**
     * Merges what the user approved. The card may have waited for hours, so everything is read and
     * planned again first: signing a state that starts from an old tip would undo what others
     * merged meanwhile.
     */
    private suspend fun merge(
        approvedBy: Session,
        id: HexKey,
        hints: List<NormalizedRelayUrl>,
        approved: GitPreparedMerge,
    ): MergeOutcome {
        if (session()?.account !== approvedBy.account) return MergeOutcome.Failed("another account is signed in now. Ask again to merge with it.")
        val now =
            when (val looked = look(approvedBy, id, hints)) {
                is Looked.No -> return MergeOutcome.Failed(looked.reason)
                is Looked.Yes -> looked
            }
        val merge = now.ready.merge
        if (!isSame(approved, merge)) return MergeOutcome.Failed("the proposal or the ${merge.branch} branch changed while the user was deciding. Call the tool again, so they approve what it is now.")

        return when (val outcome = now.merger.merge(now.item, merge, now.ready.resolutions)) {
            is GitMergeOutcome.PushFailed -> {
                MergeOutcome.Failed("no server took the push: ${outcome.reason}")
            }

            is GitMergeOutcome.Merged -> {
                onMerged(id)
                MergeOutcome.Merged(
                    buildString {
                        append("Merged “${merge.inputs.title}” into ${outcome.branch} of ${merge.inputs.repository.dTag}, now at ${outcome.newTip}.")
                        val missed = outcome.push.result.describeFailures()
                        if (missed.isNotEmpty()) append(" Some servers did not take it: $missed.")
                        if (merge.otherClones.isNotEmpty()) append(" Not updated, since only a git push by the user reaches them: ${merge.otherClones.joinToString()}. Tell the user.")
                        if (!outcome.markedMerged) append(" The proposal could not be marked merged: the user can do it in Amethyst.")
                        if (outcome.resolvedIssues.isNotEmpty()) append(" Issues marked resolved: ${outcome.resolvedIssues.joinToString { it.issue.subject() ?: it.issue.id }}.")
                    },
                )
            }
        }
    }

    companion object {
        private const val SHORT_SHA = 8
        private val HEX = Regex("[0-9a-f]{64}")

        /** The event [reference] names: hex, or the first nevent or note in it (a `nostr:` URI, a web client's link). */
        internal fun eventOf(reference: String): Pair<HexKey, List<NormalizedRelayUrl>>? {
            val text = reference.trim()
            if (HEX.matches(text)) return text to emptyList()
            // A GitHub link is never one, whatever its path spells.
            if (text.contains("://github.com/", ignoreCase = true)) return null
            return when (val entity = Nip19Parser.uriToRoute(text.substringAfterLast('/'))?.entity) {
                is NEvent -> entity.hex to entity.relay
                is NNote -> entity.hex to emptyList()
                else -> null
            }
        }

        /** Whether [now] merges the same commits onto the same tip as [approved]; only the clock may differ. */
        internal fun isSame(
            approved: GitPreparedMerge,
            now: GitPreparedMerge,
        ): Boolean =
            approved.branch == now.branch &&
                approved.oldTip == now.oldTip &&
                approved.inputs.source.id == now.inputs.source.id &&
                approved.inputs.pullRequestTip == now.inputs.pullRequestTip &&
                approved.inputs.patches.map { it.id } == now.inputs.patches.map { it.id }

        private fun wordsFor(blocker: GitMergeBlocker): String =
            when (blocker) {
                GitMergeBlocker.REPOSITORY_NOT_LOADED -> "its repository's announcement was not found."
                GitMergeBlocker.NOT_ON_GRASP -> "none of the repository's clone URLs is a GRASP server, so only a git push by the user can merge it."
                GitMergeBlocker.NO_SIGNED_STATE -> "the maintainers never signed the repository's state (kind 30618), so there is no branch tip to start from."
                GitMergeBlocker.NO_BRANCH_TIP -> "the repository's signed state has no tip for the branch it targets."
                GitMergeBlocker.NO_PULL_REQUEST_TIP -> "the pull request names no tip commit."
            }
    }
}
