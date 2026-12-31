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
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nip34Git.authority.GitAuthority
import com.vitorpamplona.amethyst.commons.nip34Git.pr.GitPullRequestRevisions
import com.vitorpamplona.amethyst.commons.nip34Git.title.GitItemTitles
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip34Git.issue.GitIssueEvent
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestEvent
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent

/**
 * What an agent session for one git item starts from: the item, the repository to clone, what
 * the item says, and for a pull request the tip to check out and where to fetch it.
 */
@Immutable
class GitWorkStart(
    val item: GitWorkItem,
    /** The repository's clone URL, https first; null when its announcement isn't loaded or has none. */
    val cloneUrl: String?,
    /** The repository's name, as its announcement gives it. */
    val repositoryName: String,
    /** The item's body: an issue's or pull request's description, a patch's diff. */
    val content: String,
    /** The item's `nostr:` link, which a first message points to instead of copying [content]. */
    val link: String,
    /** A pull request's current tip. */
    val tip: String?,
    /** Where the tip may be fetched from: the latest update's clone URLs, the pull request's, the repository's. */
    val fetchUrls: List<String>,
    /** The branch it merges into, when the pull request says. */
    val targetBranch: String?,
)

object GitWorkItems {
    /** The kinds an agent can start from. */
    val KINDS = setOf(GitIssueEvent.KIND, GitPullRequestEvent.KIND, GitPatchEvent.KIND)

    /**
     * [note]'s start for [role], or null when it is not an issue, pull request or patch filed under
     * a repository. [repository] picks the coordinate when the item names several (the one on screen).
     */
    fun start(
        note: Note,
        role: GitAgentRole,
        repository: Address? = null,
        automated: Boolean = false,
        /** The user's pubkey: whether they may update a pull request ([GitWorkItem.canUpdate]). */
        me: HexKey? = null,
        authority: GitAuthority = LocalCache.gitAuthority,
    ): GitWorkStart? {
        val event = note.event ?: return null
        if (event.kind !in KINDS) return null
        val address =
            repository ?: when (event) {
                is GitIssueEvent -> event.repositoryAddress()
                is GitPullRequestEvent -> event.repositoryAddress()
                is GitPatchEvent -> event.repositoryAddress()
                else -> null
            } ?: return null
        val announcement = LocalCache.getAddressableNoteIfExists(address)?.event as? GitRepositoryEvent
        val clones = announcement?.clones().orEmpty()
        val pullRequest = event as? GitPullRequestEvent
        val update = pullRequest?.let { GitPullRequestRevisions.latest(note, authority) }
        val tip = (update?.currentCommit() ?: pullRequest?.currentCommit())?.trim()?.ifEmpty { null }
        val item =
            GitWorkItem(
                id = event.id,
                kind = event.kind,
                repository = address.toValue(),
                title = GitItemTitles.titleOf(note, authority),
                role = role,
                commit = tip,
                automated = automated,
                canUpdate = me != null && event.kind != GitIssueEvent.KIND && (event.pubKey == me || me in maintainersOf(address, authority)),
            )
        return GitWorkStart(
            item = item,
            cloneUrl = cloneUrlOf(clones),
            repositoryName = announcement?.name() ?: address.dTag,
            content = event.content,
            link = note.toNostrUri(),
            tip = tip,
            fetchUrls = (update?.cloneUrls().orEmpty() + pullRequest?.cloneUrls().orEmpty() + clones).distinct(),
            targetBranch = pullRequest?.targetBranch(),
        )
    }

    /** Who may publish a new version of a pull request besides its author: the confirmed maintainers, else the announcement's owner. */
    private fun maintainersOf(
        address: Address,
        authority: GitAuthority,
    ): List<HexKey> = authority.membership(address)?.confirmedMaintainers ?: listOf(address.pubKeyHex)

    /** The clone URL to give an agent: an https one, else the first. */
    fun cloneUrlOf(clones: List<String>): String? = clones.firstOrNull { it.startsWith("https://") } ?: clones.firstOrNull()

    /** The role a click on [note] takes by default: a review of someone's pull request, work on anything else. */
    fun defaultRole(
        note: Note,
        me: String,
    ): GitAgentRole {
        val event = note.event ?: return GitAgentRole.WORK
        return if (event.kind != GitIssueEvent.KIND && event.pubKey != me) GitAgentRole.REVIEW else GitAgentRole.WORK
    }
}
