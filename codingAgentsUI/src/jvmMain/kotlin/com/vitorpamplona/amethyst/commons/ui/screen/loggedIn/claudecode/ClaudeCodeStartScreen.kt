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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.claudecode

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.claudecode.ClaudeCodeService
import com.vitorpamplona.amethyst.commons.claudecode.ClaudeCodeSessionsViewModel
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentRole
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitWorkItems
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitWorkStart
import com.vitorpamplona.amethyst.commons.nip34Git.ui.agents.gitItemRoles
import com.vitorpamplona.amethyst.commons.nip34Git.ui.observeGitPullRequestUpdates
import com.vitorpamplona.amethyst.commons.relayClient.event.observeNote
import com.vitorpamplona.amethyst.commons.relayClient.event.observeNoteEvent
import com.vitorpamplona.amethyst.commons.relayClient.gitRepo.LoadGitRepositoryAnnouncements
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.git_agent_prompt_review
import com.vitorpamplona.amethyst.commons.resources.git_agent_prompt_triage
import com.vitorpamplona.amethyst.commons.resources.git_agent_prompt_work_issue
import com.vitorpamplona.amethyst.commons.resources.git_agent_prompt_work_pr
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.threadview.datasources.ThreadFilterAssemblerSubscription
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import kotlinx.coroutines.delay
import java.io.File

/**
 * A workstream started from a git repository, issue or pull request: the new workstream page,
 * filled with the repository to clone and, for an item, a first message about it and the item
 * linked in the role the route asks for (work, review, triage). The session shows on the item, and
 * the item on the session.
 */
@Composable
fun ClaudeCodeStartScreen(
    route: Route.ClaudeCodeStart,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val viewModel = rememberViewModel(key = "ClaudeCodeSessions") { ClaudeCodeSessionsViewModel(ClaudeCodeService.shared) }
    val address = remember(route) { Address(route.kind, route.pubKeyHex, route.dTag) }
    val repoNote = remember(address) { LocalCache.getOrCreateAddressableNote(address) }
    val repoEvent by observeNoteEvent<GitRepositoryEvent>(repoNote, accountViewModel)
    LoadGitRepositoryAnnouncements(remember(address) { listOf(address) })

    val itemId = route.proposalId ?: route.issueId
    itemId?.let { ThreadFilterAssemblerSubscription(it, accountViewModel) }
    val itemNote = remember(itemId) { itemId?.let { LocalCache.getOrCreateNote(it) } }
    val itemState = itemNote?.let { observeNote(it, accountViewModel).value }
    // A pull request's later updates move the tip its branch starts from.
    val updates = itemNote?.let { observeGitPullRequestUpdates(it) }
    val me = accountViewModel.account.signer.pubKey
    val role =
        remember(route.role, itemState, me) {
            route.role?.let { name -> GitAgentRole.entries.firstOrNull { it.name == name } }
                ?: itemNote?.let { GitWorkItems.defaultRole(it, me) }
                ?: GitAgentRole.WORK
        }
    val work: GitWorkStart? =
        remember(itemState, repoEvent, updates, role, me) { itemNote?.let { GitWorkItems.start(it, role, address, me = me) } }

    // Relays answer in seconds; past that, the page opens with what has come, the user filling the rest.
    var waited by remember(route) { mutableStateOf(false) }
    LaunchedEffect(route) {
        delay(LOAD_WAIT_MS)
        waited = true
    }
    val ready = waited || (repoEvent != null && (itemId == null || work != null))

    val draft = rememberSaveable(route, saver = NewWorkstreamDraft.Saver) { NewWorkstreamDraft() }
    val prompts = work?.let { promptsFor(it) }
    LaunchedEffect(ready, prompts) {
        if (!ready || draft.filled) return@LaunchedEffect
        val agentId = viewModel.preferredAgentId()
        if (work != null && prompts != null) {
            draft.startFrom(work, prompts, agentId)
        } else {
            draft.startFromRepository(GitWorkItems.cloneUrlOf(repoEvent?.clones().orEmpty()), agentId)
        }
    }

    if (!draft.filled) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }

    val projects by viewModel.projects.collectAsStateWithLifecycle()
    NewWorkstreamPage(
        viewModel = viewModel,
        suggestedFolders = remember(projects) { projects.map { it.cwd }.filter { File(it).isDirectory } },
        draft = draft,
        onClose = {
            viewModel.clearNewChatError()
            viewModel.forgetStart()
            nav.popBack()
        },
        onStarted = { key ->
            nav.popBack()
            nav.nav(Route.ClaudeCodeChat(key))
        },
    )
}

/**
 * The first message of each role [work] offers: what to do, with the item's title, repository and
 * link. The item's text goes to the agent in its brief ([GitItemBriefs]), not into the message.
 */
@Composable
private fun promptsFor(work: GitWorkStart): Map<GitAgentRole, String> {
    val title = work.item.title ?: ""
    val body = work.link
    val name = work.repositoryName
    return gitItemRoles(work.item).associateWith { role ->
        when (role) {
            GitAgentRole.REVIEW -> {
                stringRes(Res.string.git_agent_prompt_review, title, name, body)
            }

            GitAgentRole.TRIAGE -> {
                stringRes(Res.string.git_agent_prompt_triage, title, name, body)
            }

            GitAgentRole.WORK -> {
                if (work.item.isIssue) {
                    stringRes(Res.string.git_agent_prompt_work_issue, title, name, body)
                } else {
                    stringRes(Res.string.git_agent_prompt_work_pr, title, name, body)
                }
            }
        }.trimEnd()
    }
}

/** How long the page waits for the repository and the item before it opens with what it has. */
private const val LOAD_WAIT_MS = 5000L
