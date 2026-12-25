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

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.claudecode.ClaudeCodeProposeViewModel
import com.vitorpamplona.amethyst.commons.claudecode.ClaudeCodeService
import com.vitorpamplona.amethyst.commons.claudecode.GitWorkInfo
import com.vitorpamplona.amethyst.commons.claudecode.ProposalDraft
import com.vitorpamplona.amethyst.commons.claudecode.PushRemote
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.nip34Git.proposal.GitPatchSend
import com.vitorpamplona.amethyst.commons.nip34Git.proposal.GitProposalResult
import com.vitorpamplona.amethyst.commons.nip34Git.proposal.GitProposalTarget
import com.vitorpamplona.amethyst.commons.nip34Git.proposal.GitProposalUiState
import com.vitorpamplona.amethyst.commons.nip34Git.proposal.LocalPatch
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.claude_code_ask_to_commit
import com.vitorpamplona.amethyst.commons.resources.claude_code_changes
import com.vitorpamplona.amethyst.commons.resources.claude_code_check_read_diff
import com.vitorpamplona.amethyst.commons.resources.claude_code_check_tested
import com.vitorpamplona.amethyst.commons.resources.claude_code_commit_prompt
import com.vitorpamplona.amethyst.commons.resources.claude_code_create_pr
import com.vitorpamplona.amethyst.commons.resources.claude_code_draft_failed
import com.vitorpamplona.amethyst.commons.resources.claude_code_drafting
import com.vitorpamplona.amethyst.commons.resources.claude_code_propose_desc
import com.vitorpamplona.amethyst.commons.resources.claude_code_propose_desc_no_grasp
import com.vitorpamplona.amethyst.commons.resources.claude_code_propose_description
import com.vitorpamplona.amethyst.commons.resources.claude_code_propose_description_hint
import com.vitorpamplona.amethyst.commons.resources.claude_code_propose_title
import com.vitorpamplona.amethyst.commons.resources.claude_code_propose_update_desc
import com.vitorpamplona.amethyst.commons.resources.claude_code_publish
import com.vitorpamplona.amethyst.commons.resources.claude_code_publish_failed
import com.vitorpamplona.amethyst.commons.resources.claude_code_publish_new_version
import com.vitorpamplona.amethyst.commons.resources.claude_code_publish_no_repo
import com.vitorpamplona.amethyst.commons.resources.claude_code_push_clone_url
import com.vitorpamplona.amethyst.commons.resources.claude_code_push_desc
import com.vitorpamplona.amethyst.commons.resources.claude_code_push_failed
import com.vitorpamplona.amethyst.commons.resources.claude_code_push_no_remotes
import com.vitorpamplona.amethyst.commons.resources.claude_code_push_title
import com.vitorpamplona.amethyst.commons.resources.claude_code_redraft
import com.vitorpamplona.amethyst.commons.resources.claude_code_show_changes
import com.vitorpamplona.amethyst.commons.resources.claude_code_step_check
import com.vitorpamplona.amethyst.commons.resources.claude_code_step_confirm
import com.vitorpamplona.amethyst.commons.resources.claude_code_step_describe
import com.vitorpamplona.amethyst.commons.resources.claude_code_uncommitted_warning
import com.vitorpamplona.amethyst.commons.resources.claude_code_update_pr
import com.vitorpamplona.amethyst.commons.resources.claude_code_write_it_myself
import com.vitorpamplona.amethyst.commons.resources.more_options
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.RoundedDropdownMenu
import com.vitorpamplona.amethyst.commons.ui.components.RoundedMenuSection
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.gitRepo.rememberGitProposalTarget
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.gitRepo.rememberGitProposals
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestEvent
import kotlinx.coroutines.launch

/**
 * Publishes a session's branch as a NIP-34 proposal, signed by the user: the step an agent must
 * never take itself (CONTRIBUTING-WITH-AI.md). The user confirms they read the diff and tried the
 * change, the repository's build gate runs, and the branch goes out as ngit would send it: a pull
 * request with its commits on the GRASP servers, or, where ngit sends patches (a repository with no
 * GRASP server, or a proposal that already is a patch series), a patch series. A branch already
 * published becomes a new version of its proposal.
 */
@Composable
fun ClaudeCodeProposeScreen(
    key: String,
    accountViewModel: AccountViewModel,
    nav: INav,
    /** A repository's folder in the chat's workspace, or null for the chat's own folder. */
    folder: String? = null,
) {
    val viewModel = rememberViewModel(key = "ClaudeCodePropose-$key-$folder") { ClaudeCodeProposeViewModel(ClaudeCodeService.shared, key, folder) }
    val info by viewModel.info.collectAsStateWithLifecycle()
    val isUpdate = info?.proposalId != null
    // The model outlives the screen: coming back reads the branch as it is now, not as it was.
    LaunchedEffect(viewModel) { viewModel.reloadInfo() }

    Scaffold(
        topBar = {
            ChatTopBar(
                title = stringRes(if (isUpdate) Res.string.claude_code_update_pr else Res.string.claude_code_create_pr),
                subtitle = info?.let { listOfNotNull(it.repo?.identifier, it.branch).joinToString(" · ") },
                nav = nav,
            ) {
                TextButton(onClick = { nav.nav(Route.ClaudeCodeChanges(key, folder)) }) { Text(stringRes(Res.string.claude_code_changes)) }
            }
        },
    ) { padding ->
        val current = info
        val repo = current?.repo
        Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            if (current == null) {
                CircularProgressIndicator(Modifier.padding(32.dp))
            } else if (repo == null) {
                Text(stringRes(Res.string.claude_code_publish_no_repo), color = MaterialTheme.colorScheme.grayText, modifier = Modifier.padding(32.dp))
            } else {
                val repoNote = remember(repo) { LocalCache.getOrCreateAddressableNote(Address(repo.kind, repo.pubKeyHex, repo.identifier)) }
                ProposeForm(key, folder, current, repoNote, viewModel, accountViewModel, nav)
            }
        }
    }
}

@Composable
private fun ProposeForm(
    key: String,
    folder: String?,
    info: GitWorkInfo,
    repoNote: AddressableNote,
    viewModel: ClaudeCodeProposeViewModel,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val proposals = rememberGitProposals("ClaudeCode-$key-$folder", accountViewModel)
    val target = rememberGitProposalTarget(repoNote, proposals, accountViewModel)
    val publishState by proposals.state.collectAsStateWithLifecycle()
    val draft by viewModel.draft.collectAsStateWithLifecycle()
    val drafting by viewModel.drafting.collectAsStateWithLifecycle()
    val draftFailed by viewModel.draftFailed.collectAsStateWithLifecycle()
    val gate by viewModel.gate.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val isUpdate = info.proposalId != null

    var readDiff by remember { mutableStateOf(false) }
    var tested by remember { mutableStateOf(false) }
    var preparing by remember { mutableStateOf(false) }

    val done = publishState as? GitProposalUiState.Done
    (done?.result as? GitProposalResult.Published)?.let { published ->
        LaunchedEffect(published.event.id) {
            viewModel.published(published.event.id)
            proposals.reset()
            nav.popBack()
            nav.nav(Route.Note(info.proposalId ?: published.event.id))
        }
    }

    // A repository with no GRASP server can't take commits with the event: the branch goes to
    // a host the user picks first, and the proposal points at it.
    val noGrasp = target != null && target.targets.grasp.isEmpty()
    val remotes by viewModel.remotes.collectAsStateWithLifecycle()
    var remote by remember { mutableStateOf<PushRemote?>(null) }
    var cloneUrl by remember { mutableStateOf("") }
    var pushError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(noGrasp) { if (noGrasp) viewModel.loadRemotes() }
    LaunchedEffect(remotes) {
        if (remote == null) {
            remotes.firstOrNull { it.name == "origin" }?.let {
                remote = it
                cloneUrl = it.cloneUrl
            } ?: remotes.firstOrNull()?.let {
                remote = it
                cloneUrl = it.cloneUrl
            }
        }
    }
    val gateOk = gate.allowsPublishing
    val title = draft?.title.orEmpty()
    // As ngit decides (https://github.com/DanConwayDev/ngit-cli, `send`): a proposal that is a pull
    // request stays one, and a new one is a pull request where the repository has a GRASP server.
    // Otherwise the branch goes as patches when they fit; too big, it is a pull request after all.
    val existing = remember(info.proposalId) { info.proposalId?.let { LocalCache.getOrCreateNote(it) } }
    var asPatches by remember { mutableStateOf<List<LocalPatch>?>(null) }
    LaunchedEffect(target, info) {
        val t = target ?: return@LaunchedEffect
        asPatches = patchesToSend(viewModel, t, existing?.event, noGrasp)
    }
    val pushReady = !noGrasp || asPatches != null || (remote != null && cloneUrl.isNotBlank())
    val commitPrompt = stringRes(Res.string.claude_code_commit_prompt)

    // The steps scroll; publishing stays at the bottom, with what still blocks it.
    Column(Modifier.widthIn(max = 760.dp).fillMaxSize()) {
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(Gutter),
            verticalArrangement = Arrangement.spacedBy(GroupGap),
        ) {
            Text(
                stringRes(
                    when {
                        isUpdate -> Res.string.claude_code_propose_update_desc

                        // Patches carry their commits in the events: no remote to pick.
                        noGrasp && asPatches == null -> Res.string.claude_code_propose_desc_no_grasp

                        else -> Res.string.claude_code_propose_desc
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.grayText,
            )

            CommitList(info)
            if (info.uncommitted > 0) {
                // Left out of the proposal unless committed: say so, with the two ways forward.
                Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    // The buttons at the bottom bring their own room: less padding there and on the right.
                    Column(Modifier.padding(start = CardPadding, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
                        Text(
                            pluralStringRes(Res.plurals.claude_code_uncommitted_warning, info.uncommitted, info.uncommitted),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Row {
                            TextButton(onClick = { nav.nav(Route.ClaudeCodeChanges(key, folder)) }) { Text(stringRes(Res.string.claude_code_show_changes), color = MaterialTheme.colorScheme.onErrorContainer) }
                            TextButton(onClick = {
                                viewModel.chat?.send(commitPrompt)
                                nav.popBack()
                            }) { Text(stringRes(Res.string.claude_code_ask_to_commit), color = MaterialTheme.colorScheme.onErrorContainer) }
                        }
                    }
                }
            }

            var step = 0
            if (!isUpdate) {
                ProposeStep(
                    ++step,
                    stringRes(Res.string.claude_code_step_describe),
                    done = title.isNotBlank(),
                    trailing = {
                        DraftMenu(
                            agent = viewModel.agentName,
                            drafting = drafting,
                            onRedraft = viewModel::draftWithAgent,
                            onStop = viewModel::stopDrafting,
                        )
                    },
                ) {
                    val value = draft ?: ProposalDraft("", "")
                    if (draftFailed) {
                        Text(stringRes(Res.string.claude_code_draft_failed, viewModel.agentName), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    LabeledField(Res.string.claude_code_propose_title) {
                        FormTextField(value = value.title, onValueChange = { viewModel.setDraft(value.copy(title = it)) })
                    }
                    LabeledField(Res.string.claude_code_propose_description) {
                        FormTextField(
                            value = value.description,
                            onValueChange = { viewModel.setDraft(value.copy(description = it)) },
                            placeholder = stringRes(Res.string.claude_code_propose_description_hint),
                            singleLine = false,
                            minLines = 6,
                            textStyle = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.heightIn(max = 360.dp),
                        )
                    }
                }
            }

            if (noGrasp && asPatches == null) {
                ProposeStep(++step, stringRes(Res.string.claude_code_push_title), done = pushReady) {
                    PushSection(
                        remotes = remotes,
                        selected = remote,
                        cloneUrl = cloneUrl,
                        onSelect = {
                            remote = it
                            cloneUrl = it.cloneUrl
                        },
                        onCloneUrl = { cloneUrl = it },
                    )
                }
            }
            val logFile by viewModel.gateLogFile.collectAsStateWithLifecycle()
            ProposeStep(++step, stringRes(Res.string.claude_code_step_check), done = gateOk) {
                GateSection(
                    gate = gate,
                    logFile = logFile,
                    fullLog = viewModel::fullGateLog,
                    onRun = { viewModel.runGate() },
                    onCancel = { viewModel.cancelGate() },
                )
            }

            ProposeStep(++step, stringRes(Res.string.claude_code_step_confirm), done = readDiff && tested) {
                // In a card like the checks above, each whole row a box to tick.
                Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(vertical = 4.dp)) {
                        CheckRow(stringRes(Res.string.claude_code_check_read_diff), readDiff, { readDiff = it })
                        CheckRow(stringRes(Res.string.claude_code_check_tested), tested, { tested = it })
                    }
                }
            }
        }

        Column(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(InlineGap)) {
            (done?.result as? GitProposalResult.Failed)?.let {
                Text(stringRes(Res.string.claude_code_publish_failed, it.reason), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            if (publishState is GitProposalUiState.Working || preparing) LinearProgressIndicator(Modifier.fillMaxWidth())

            pushError?.let { Text(stringRes(Res.string.claude_code_push_failed, it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

            val ready = readDiff && tested && gateOk && pushReady && target != null && (isUpdate || title.isNotBlank()) && publishState !is GitProposalUiState.Working && !preparing
            Button(
                enabled = ready,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    val t = target ?: return@Button
                    preparing = true
                    pushError = null
                    scope.launch {
                        val prNote = info.proposalId?.let { LocalCache.getOrCreateNote(it) }
                        val description = draft?.description.orEmpty().trim()
                        // Decided again now, on the proposal as the cache has it: the screen's guess may
                        // predate its event arriving, and a wrong one would close a series.
                        val fresh = patchesToSend(viewModel, t, prNote?.event, noGrasp)
                        // Patches carry their commits: nothing to push first.
                        fresh?.let { patches ->
                            preparing = false
                            proposals.sendPatches(t, prNote, patches, title.trim(), description, info.branch)
                            return@launch
                        }
                        // A patch series whose new version is too big for patches: a pull request replaces it, as ngit does.
                        (prNote?.event as? GitPatchEvent)?.let { series ->
                            val branch = t.defaultBranch
                            val head = branch?.let { t.signedState?.commitFor(it) }
                            val tip = viewModel.localTip(head, t.targets.grasp.map { it.cloneUrl } + t.targets.others, branch)
                            preparing = false
                            if (tip == null) return@launch
                            proposals.replacePatchesFromLocal(
                                target = t,
                                proposal = prNote,
                                objects = { viewModel.objects(tip) },
                                tip = tip.tip,
                                mergeBase = tip.mergeBase,
                                title = series.title() ?: title.trim(),
                                description = series.description() ?: description,
                                branchName = info.branch,
                            )
                            return@launch
                        }
                        if (noGrasp) {
                            val pushTo = remote
                            val branchName = info.branch
                            val tip = viewModel.localTip(null, emptyList(), null)
                            if (pushTo == null || branchName == null || tip == null) {
                                preparing = false
                                return@launch
                            }
                            val error = viewModel.pushBranch(pushTo.name, branchName)
                            preparing = false
                            if (error != null) {
                                pushError = error
                                return@launch
                            }
                            if (prNote != null) {
                                proposals.updatePullRequest(prNote, t, cloneUrl.trim(), tip.tip)
                            } else {
                                proposals.openPullRequest(t, cloneUrl.trim(), tip.tip, branchName, null, title.trim(), draft?.description.orEmpty().trim(), emptyList())
                            }
                            return@launch
                        }
                        val branch = t.defaultBranch
                        val head = branch?.let { t.signedState?.commitFor(it) }
                        val tip = viewModel.localTip(head, t.targets.grasp.map { it.cloneUrl } + t.targets.others, branch)
                        preparing = false
                        if (tip == null) return@launch
                        proposals.publishFromLocal(
                            target = t,
                            pullRequest = prNote,
                            objects = { viewModel.objects(tip) },
                            tip = tip.tip,
                            mergeBase = tip.mergeBase,
                            sourceBranch = info.branch,
                            title = title.trim(),
                            description = draft?.description.orEmpty().trim(),
                        )
                    }
                },
            ) {
                Text(stringRes(if (isUpdate) Res.string.claude_code_publish_new_version else Res.string.claude_code_publish))
            }
        }
    }
}

/**
 * The branch as the patches ngit would send for [proposal] (null: a new one), or null when it goes
 * as a pull request: a proposal that is one stays one, a new proposal is one where the repository
 * has a GRASP server, and patches that don't fit (too big, a submodule, a merge) make one too.
 */
private suspend fun patchesToSend(
    viewModel: ClaudeCodeProposeViewModel,
    target: GitProposalTarget,
    proposal: Event?,
    noGrasp: Boolean,
): List<LocalPatch>? {
    if (proposal is GitPullRequestEvent || (proposal !is GitPatchEvent && !noGrasp)) return null
    val branch = target.defaultBranch
    val head = branch?.let { target.signedState?.commitFor(it) }
    val tip = viewModel.localTip(head, target.targets.grasp.map { it.cloneUrl } + target.targets.others, branch)
    return viewModel.patches(tip?.mergeBase, withCoverLetter = proposal !is GitPatchEvent)?.takeIf(GitPatchSend::fitsAsPatches)
}

/** One numbered step of publishing; its number turns into a check once it is done. */
@Composable
private fun ProposeStep(
    number: Int,
    title: String,
    done: Boolean,
    /** At the end of the step's title row: its status and menu. */
    trailing: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    // A step starts a section: more room above it than between its parts.
    Column(Modifier.padding(top = SectionGap - GroupGap), verticalArrangement = Arrangement.spacedBy(PartGap)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                if (done) {
                    Icon(MaterialSymbols.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp))
                } else {
                    Text(number.toString(), style = MaterialTheme.typography.labelMedium)
                }
            }
            Spacer(Modifier.width(InlineGap))
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            trailing()
        }
        // Under the title, past the 24 dp mark and its gap.
        Column(Modifier.padding(start = 24.dp + InlineGap), verticalArrangement = Arrangement.spacedBy(PartGap)) { content() }
    }
}

/** Where the branch goes for a repository with no GRASP server: one of the checkout's remotes. */
@Composable
private fun PushSection(
    remotes: List<PushRemote>,
    selected: PushRemote?,
    cloneUrl: String,
    onSelect: (PushRemote) -> Unit,
    onCloneUrl: (String) -> Unit,
) {
    // A darker card than the others: its field is filled with their tone.
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(CardPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringRes(Res.string.claude_code_push_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.grayText)
            if (remotes.isEmpty()) {
                Text(stringRes(Res.string.claude_code_push_no_remotes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    remotes.forEach { r ->
                        FilterChip(selected = r == selected, onClick = { onSelect(r) }, label = { Text(r.name) })
                    }
                }
                LabeledField(Res.string.claude_code_push_clone_url) {
                    FormTextField(value = cloneUrl, onValueChange = onCloneUrl, textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace))
                }
            }
        }
    }
}

/**
 * The describe step's corner: a note while the agent writes the title and description, and the
 * menu to ask it again or to stop it and write them by hand.
 */
@Composable
private fun RowScope.DraftMenu(
    agent: String,
    drafting: Boolean,
    onRedraft: () -> Unit,
    onStop: () -> Unit,
) {
    if (drafting) {
        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(InlineGap))
        Text(stringRes(Res.string.claude_code_drafting, agent), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(MaterialSymbols.MoreVert, contentDescription = stringRes(Res.string.more_options)) }
        RoundedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            RoundedMenuSection {
                if (drafting) {
                    MenuRow(stringRes(Res.string.claude_code_write_it_myself)) {
                        open = false
                        onStop()
                    }
                } else {
                    MenuRow(stringRes(Res.string.claude_code_redraft, agent)) {
                        open = false
                        onRedraft()
                    }
                }
            }
        }
    }
}
