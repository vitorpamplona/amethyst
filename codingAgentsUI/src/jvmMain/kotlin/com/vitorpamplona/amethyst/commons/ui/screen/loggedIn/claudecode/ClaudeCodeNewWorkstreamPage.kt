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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.agents.PermissionMode
import com.vitorpamplona.amethyst.commons.claudecode.AgentWorkspaces
import com.vitorpamplona.amethyst.commons.claudecode.ClaudeCodeService
import com.vitorpamplona.amethyst.commons.claudecode.ClaudeCodeSessionsViewModel
import com.vitorpamplona.amethyst.commons.claudecode.ContainerReadiness
import com.vitorpamplona.amethyst.commons.claudecode.FirstMessage
import com.vitorpamplona.amethyst.commons.claudecode.GitAgents
import com.vitorpamplona.amethyst.commons.claudecode.GitWorktrees
import com.vitorpamplona.amethyst.commons.claudecode.ItemStart
import com.vitorpamplona.amethyst.commons.claudecode.NewChatError
import com.vitorpamplona.amethyst.commons.claudecode.NostrWorkspaces
import com.vitorpamplona.amethyst.commons.claudecode.RepoCandidate
import com.vitorpamplona.amethyst.commons.claudecode.SentImage
import com.vitorpamplona.amethyst.commons.claudecode.containerModeOf
import com.vitorpamplona.amethyst.commons.claudecode.containers.AgentEnvironment
import com.vitorpamplona.amethyst.commons.claudecode.expandHome
import com.vitorpamplona.amethyst.commons.claudecode.workstreamModeOf
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentRole
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitWorkItem
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitWorkStart
import com.vitorpamplona.amethyst.commons.nip34Git.ui.agents.gitItemIcon
import com.vitorpamplona.amethyst.commons.nip34Git.ui.agents.gitItemLabel
import com.vitorpamplona.amethyst.commons.nip34Git.ui.agents.gitItemRoles
import com.vitorpamplona.amethyst.commons.nip34Git.ui.agents.gitRoleDescription
import com.vitorpamplona.amethyst.commons.nip34Git.ui.agents.gitRoleLabel
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.claude_code_add_repository
import com.vitorpamplona.amethyst.commons.resources.claude_code_browse
import com.vitorpamplona.amethyst.commons.resources.claude_code_container_chip
import com.vitorpamplona.amethyst.commons.resources.claude_code_container_login
import com.vitorpamplona.amethyst.commons.resources.claude_code_container_memory
import com.vitorpamplona.amethyst.commons.resources.claude_code_container_missing
import com.vitorpamplona.amethyst.commons.resources.claude_code_container_not_ready
import com.vitorpamplona.amethyst.commons.resources.claude_code_container_stopped
import com.vitorpamplona.amethyst.commons.resources.claude_code_container_token
import com.vitorpamplona.amethyst.commons.resources.claude_code_container_token_save
import com.vitorpamplona.amethyst.commons.resources.claude_code_error_not_a_folder
import com.vitorpamplona.amethyst.commons.resources.claude_code_error_not_a_repository
import com.vitorpamplona.amethyst.commons.resources.claude_code_error_start_failed
import com.vitorpamplona.amethyst.commons.resources.claude_code_error_worktree
import com.vitorpamplona.amethyst.commons.resources.claude_code_first_message_hint
import com.vitorpamplona.amethyst.commons.resources.claude_code_folder
import com.vitorpamplona.amethyst.commons.resources.claude_code_naming_workstream
import com.vitorpamplona.amethyst.commons.resources.claude_code_new_workstream
import com.vitorpamplona.amethyst.commons.resources.claude_code_repos_chip_more
import com.vitorpamplona.amethyst.commons.resources.claude_code_run_container
import com.vitorpamplona.amethyst.commons.resources.claude_code_run_here
import com.vitorpamplona.amethyst.commons.resources.claude_code_starting
import com.vitorpamplona.amethyst.commons.resources.claude_code_where_clones_desc
import com.vitorpamplona.amethyst.commons.resources.claude_code_where_container_desc
import com.vitorpamplona.amethyst.commons.resources.claude_code_where_folder
import com.vitorpamplona.amethyst.commons.resources.claude_code_where_folder_desc
import com.vitorpamplona.amethyst.commons.resources.claude_code_workspace_clone_failed
import com.vitorpamplona.amethyst.commons.resources.claude_code_worktree
import com.vitorpamplona.amethyst.commons.resources.claude_code_worktree_desc
import com.vitorpamplona.amethyst.commons.resources.git_agent_unlink
import com.vitorpamplona.amethyst.commons.resources.git_agent_unlink_desc
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.HoverTooltip
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.RoundedDropdownMenu
import com.vitorpamplona.amethyst.commons.ui.components.RoundedMenuSection
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.ShorterTopAppBar
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.io.File

/**
 * A new workstream, as an empty chat: one question, the chats' own composer, and under it a chip
 * for each choice (the repositories, where it runs, the permission mode, the agent), each opening
 * a menu. Enter names the workstream after the message, makes the clones, opens the chat and sends
 * it. Each workstream gets fresh clones of its own, so the agent runs hands-off ([workstreamModeOf]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NewWorkstreamPage(
    viewModel: ClaudeCodeSessionsViewModel,
    suggestedFolders: List<String>,
    /** What the user typed and picked: kept by the screen, so it outlives a tab switch in either layout. */
    draft: NewWorkstreamDraft,
    onClose: () -> Unit,
    onStarted: (String) -> Unit,
) {
    val groups by viewModel.repoGroups.collectAsStateWithLifecycle()
    // The defaults of a page just opened: the agent, place and repositories of the last workstream.
    remember(draft) {
        draft.fill(
            agentId = viewModel.preferredAgentId(),
            inContainer = viewModel.lastInContainer,
            environmentId = viewModel.lastEnvironment,
            repos = (groups.firstOrNull { it.name == ClaudeCodeService.LAST_GROUP } ?: groups.firstOrNull())?.urls.orEmpty(),
            folder = suggestedFolders.firstOrNull() ?: System.getProperty("user.home"),
        )
    }
    val error by viewModel.newChatError.collectAsStateWithLifecycle()
    val creating by viewModel.creating.collectAsStateWithLifecycle()
    val naming by viewModel.naming.collectAsStateWithLifecycle()
    val starting by viewModel.starting.collectAsStateWithLifecycle()
    // The chat a start opened: opened here, whenever the page is back to see it (after another tab, too).
    val startedChat by viewModel.startedChat.collectAsStateWithLifecycle()
    val openStarted by rememberUpdatedState(onStarted)
    LaunchedEffect(startedChat) {
        val key = startedChat ?: return@LaunchedEffect
        viewModel.consumeStartedChat()
        openStarted(key)
    }
    val loaded by viewModel.loaded.collectAsStateWithLifecycle()
    val installed by viewModel.installed.collectAsStateWithLifecycle()
    // The agent the last session started with, until the user picks another.
    var agentId by draft::agentId
    val agent = installed.firstOrNull { it.id == agentId } ?: installed.firstOrNull()
    val modes = agent?.capabilities?.modes?.filter { it in PICKABLE_MODES } ?: PICKABLE_MODES
    // Fresh clones, unless the user picks a folder of their own.
    var inFolder by draft::inFolder
    // Null until the user picks one: then the way a workstream or a folder starts on this agent.
    var pickedMode by remember { mutableStateOf<PermissionMode?>(null) }
    // Where a workstream runs: as the last one did. A container needs a runtime and a login for the agent inside.
    var inContainer by draft::inContainer
    var readinessCheck by remember { mutableStateOf(0) }
    val readiness by produceState<ContainerReadiness?>(null, readinessCheck) { value = viewModel.containerReadiness() }
    val environments by viewModel.environments.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.loadEnvironments() }
    var environmentId by draft::environmentId
    val environment = environments.firstOrNull { it.id == environmentId } ?: environments.firstOrNull()
    // The environment being edited: null while none is; a new one is an empty AgentEnvironment.
    var editing by remember { mutableStateOf<AgentEnvironment?>(null) }
    val containerReady = readiness == ContainerReadiness.Ready
    val mode =
        pickedMode?.takeIf { it in modes } ?: when {
            inFolder -> defaultModeOf(modes)

            // A review or triage reads, builds and commits small fixes on its own branch: the user approves the rest.
            draft.item?.role?.let { it != GitAgentRole.WORK } == true -> defaultModeOf(modes)

            inContainer && agent != null -> containerModeOf(agent)

            else -> workstreamModeOf(modes)
        }
    // The repositories of the last workstream to start with: most workstreams continue where the last left off.
    val repos = draft.repos
    var adding by draft::adding
    var folder by draft::folder
    // A folder in a repository starts on its own branch in a worktree, keeping the user's checkout
    // as it is; the switch is there to work in the folder itself.
    var worktree by draft::worktree
    // Null while git looks. A folder outside any repository has no worktree to offer.
    val inRepository by produceState<Boolean?>(null, folder) {
        value = null
        value = GitWorktrees.repositoryRoot(File(expandHome(folder))) != null
    }

    val candidates by viewModel.repoCandidates.collectAsStateWithLifecycle()
    val searchingGitHub by viewModel.searchingGitHub.collectAsStateWithLifecycle()
    // Lists the mirrors and runs `gh`: once, when the page opens.
    LaunchedEffect(Unit) { viewModel.loadRepoCatalog() }

    // The first message: the same composer every chat has, focused, since it is all most workstreams need.
    val composerText = draft.text
    // Kept with the draft, so the images attached stay when the page leaves and comes back.
    val attachments = draft.attachments
    LaunchedEffect(attachments) { attachments.restore() }
    var dropHover by remember { mutableStateOf(false) }
    val dropTarget = rememberImageDropTarget(attachments) { dropHover = it }
    val composerFocus = remember { FocusRequester() }
    // Only while the composer is there: a start in progress draws the chat instead.
    LaunchedEffect(starting == null) { if (starting == null) composerFocus.requestFocus() }
    // What was sent stays in the composer (which sends nothing meanwhile) while the workstream is named
    // and made, and is there to send again if it can't start.
    var sentText by draft::sentText
    LaunchedEffect(creating, error) {
        if (creating || error != null) sentText?.let { if (composerText.text.isBlank()) composerText.setTextAndPlaceCursorAtEnd(it) }
    }

    // What Enter clones: the chosen ones, and a URL still in the field (not a search).
    fun pendingRepos(): List<String> = (repos + if (looksLikeUrl(adding)) splitUrls(adding) else emptyList()).distinct()

    fun addTyped() {
        if (looksLikeUrl(adding)) splitUrls(adding).forEach { if (it !in repos) repos.add(it) }
        adding = ""
        viewModel.searchRepos("")
        viewModel.clearNewChatError()
    }

    val folderMode = inFolder
    val containerProblem = !folderMode && inContainer && readiness != null && !containerReady
    val canStart = !creating && if (folderMode) folder.isNotBlank() else pendingRepos().isNotEmpty() && (!inContainer || containerReady)

    fun go(
        text: String,
        images: List<ComposerImage>,
    ) {
        if (!canStart) return
        sentText = text
        val first = FirstMessage(text, images.map { it.input }, images.map { it.file })
        if (folderMode) {
            viewModel.newChat(folder, worktree && inRepository != false, mode, agent?.id, first)
        } else {
            addTyped()
            viewModel.lastInContainer = inContainer
            // The mode only when the user picked one: otherwise the workstream's own hands-off mode.
            val item = draft.item
            val itemMode = if (item != null && item.role != GitAgentRole.WORK) mode else null
            viewModel.newWorkstream(
                repos.toList(),
                item?.let { GitAgents.workstreamName(it) },
                agent?.id,
                pickedMode?.takeIf { it in modes } ?: itemMode,
                inContainer,
                environment?.id,
                first,
                item = item,
                start = draft.start,
            )
        }
    }

    val errorText = error?.let { newChatErrorText(it) }
    // One line under the chips: what is happening, or what went wrong. A missing repository says so on its own chip.
    val status: Pair<String, Boolean>? =
        when {
            creating -> null
            errorText != null -> errorText to true
            containerProblem -> stringRes(Res.string.claude_code_container_not_ready) to true
            else -> null
        }

    CompositionLocalProvider(LocalAgentName provides (agent?.shortName ?: LocalAgentName.current)) {
        Scaffold(
            topBar = {
                ShorterTopAppBar(
                    title = { Text(stringRes(Res.string.claude_code_new_workstream), style = MaterialTheme.typography.titleMedium, maxLines = 1) },
                    navigationIcon = {
                        HoverTooltip(stringRes(Res.string.cancel)) {
                            IconButton(onClick = onClose) { Icon(MaterialSymbols.Close, contentDescription = stringRes(Res.string.cancel)) }
                        }
                    },
                )
            },
        ) { padding ->
            val sent = starting
            if (sent != null) {
                // Go turns the page into the chat at once: the message, and what is being done before it goes out.
                StartingChat(sent, naming, Modifier.padding(padding))
                return@Scaffold
            }
            BoxWithConstraints(
                Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .dragAndDropTarget(shouldStartDragAndDrop = { it.hasFiles() }, target = dropTarget),
            ) {
                // In the upper third, and anchored there: opening a menu or adding a repository never moves it.
                val top = maxHeight * 0.22f
                Column(
                    Modifier
                        .align(Alignment.TopCenter)
                        .widthIn(max = ChatColumnMaxWidth)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(top = top, bottom = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        stringRes(Res.string.claude_code_first_message_hint, LocalAgentName.current),
                        style = MaterialTheme.typography.headlineSmall,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = Gutter),
                    )
                    Spacer(Modifier.height(16.dp))
                    Composer(
                        text = composerText,
                        commands = emptyList(),
                        attachments = attachments,
                        dropHover = dropHover,
                        focusRequester = composerFocus,
                        busy = false,
                        onSend = ::go,
                        onStop = {},
                        enabled = canStart,
                    )
                    FlowRow(
                        Modifier.fillMaxWidth().padding(start = Gutter, end = Gutter, top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        draft.item?.let { item ->
                            if (!folderMode) {
                                SetupChip(
                                    icon = gitItemIcon(item),
                                    label = gitItemLabel(item),
                                    accent = true,
                                    onClosed = { composerFocus.requestFocus() },
                                ) { close ->
                                    RoundedMenuSection {
                                        gitItemRoles(item).forEach { role ->
                                            MenuRow(gitRoleLabel(role, item), gitRoleDescription(role), descriptionMaxLines = 3, selected = item.role == role) {
                                                draft.switchRole(role)
                                                close()
                                            }
                                        }
                                        MenuRow(stringRes(Res.string.git_agent_unlink), stringRes(Res.string.git_agent_unlink_desc), descriptionMaxLines = 2, selected = false) {
                                            draft.item = null
                                            draft.startCommit = null
                                            close()
                                        }
                                    }
                                }
                            }
                        }
                        if (!folderMode) {
                            RepositoriesChip(
                                repos = repos,
                                candidates = candidates,
                                missing = pendingRepos().isEmpty(),
                                onClosed = { composerFocus.requestFocus() },
                            ) {
                                RepoPicker(
                                    repos = repos,
                                    candidates = candidates,
                                    groups = groups,
                                    searchingGitHub = searchingGitHub,
                                    adding = adding,
                                    onAddingChange = {
                                        adding = it
                                        viewModel.searchRepos(it)
                                        viewModel.clearNewChatError()
                                    },
                                    onAdd = ::addTyped,
                                    onPick = { url ->
                                        if (url !in repos) repos.add(url)
                                        viewModel.clearNewChatError()
                                    },
                                    onRemove = { repos.remove(it) },
                                    onUseGroup = { group ->
                                        repos.clear()
                                        repos.addAll(group.urls)
                                        viewModel.clearNewChatError()
                                    },
                                    onForgetGroup = { viewModel.deleteGroup(it.name) },
                                    onSaveGroup = { groupName ->
                                        addTyped()
                                        viewModel.saveGroup(groupName, repos.toList())
                                    },
                                )
                            }
                        }
                        SetupChip(
                            icon =
                                when {
                                    folderMode -> MaterialSymbols.Folder
                                    inContainer -> MaterialSymbols.Dns
                                    else -> MaterialSymbols.DesktopWindows
                                },
                            label =
                                when {
                                    folderMode -> folderName(expandHome(folder))
                                    inContainer -> environment?.let { stringRes(Res.string.claude_code_container_chip, it.name) } ?: stringRes(Res.string.claude_code_run_container)
                                    else -> stringRes(Res.string.claude_code_run_here)
                                },
                            warn = containerProblem || (folderMode && errorText != null),
                            tooltip = if (folderMode) expandHome(folder) else null,
                            onClosed = { composerFocus.requestFocus() },
                        ) { close ->
                            RoundedMenuSection {
                                MenuRow(stringRes(Res.string.claude_code_run_here), stringRes(Res.string.claude_code_where_clones_desc), descriptionMaxLines = 1, selected = !folderMode && !inContainer) {
                                    inFolder = false
                                    inContainer = false
                                    viewModel.clearNewChatError()
                                    close()
                                }
                                MenuRow(stringRes(Res.string.claude_code_run_container), stringRes(Res.string.claude_code_where_container_desc), descriptionMaxLines = 1, selected = !folderMode && inContainer) {
                                    inFolder = false
                                    inContainer = true
                                    readinessCheck++
                                    viewModel.clearNewChatError()
                                }
                                MenuRow(stringRes(Res.string.claude_code_where_folder), stringRes(Res.string.claude_code_where_folder_desc), descriptionMaxLines = 1, selected = folderMode) {
                                    inFolder = true
                                    viewModel.clearNewChatError()
                                }
                            }
                            // The details of the choice, under it: a container's login and environment, or the folder.
                            if (!folderMode && inContainer) {
                                RoundedMenuSection {
                                    ContainerDetails(
                                        readiness = readiness,
                                        environments = environments,
                                        environment = environment,
                                        memoryPressure = { env -> viewModel.memoryPressure(env) },
                                        onSaveToken = { token ->
                                            viewModel.saveContainerToken(token)
                                            readinessCheck++
                                        },
                                        onSelectEnvironment = { environmentId = it },
                                        onEditEnvironment = {
                                            close()
                                            editing = it ?: AgentEnvironment(id = "", name = "")
                                        },
                                    )
                                }
                            } else if (folderMode) {
                                RoundedMenuSection {
                                    Column(Modifier.width(MenuFormWidth).padding(horizontal = 4.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FolderField(viewModel, folder, { folder = it }, suggestedFolders, loaded, errorText)
                                        if (inRepository != false) {
                                            ToggleRow(
                                                title = stringRes(Res.string.claude_code_worktree),
                                                description = stringRes(Res.string.claude_code_worktree_desc),
                                                checked = worktree,
                                                onChange = { worktree = it },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        ModeChip(mode, { pickedMode = it }, modes)
                        if (installed.size > 1 && agent != null) {
                            SetupChip(icon = MaterialSymbols.SmartToy, label = agent.displayName, onClosed = { composerFocus.requestFocus() }) { close ->
                                RoundedMenuSection {
                                    installed.forEach { option ->
                                        MenuRow(option.displayName, selected = option.id == agent.id) {
                                            agentId = option.id
                                            close()
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 28.dp).padding(start = Gutter + 4.dp, end = Gutter, top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(InlineGap),
                    ) {
                        if (creating) {
                            // Naming asks the agent: a few seconds in which nothing else would move.
                            CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp)
                            Text(
                                stringRes(if (naming) Res.string.claude_code_naming_workstream else Res.string.claude_code_starting),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.grayText,
                            )
                        } else {
                            status?.let { (text, isError) ->
                                Text(
                                    text,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.grayText,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    editing?.let { env ->
        EnvironmentEditorDialog(
            initial = env.takeIf { it.id.isNotEmpty() },
            onSave = { changed ->
                viewModel.saveEnvironment(changed) { saved -> environmentId = saved.id }
                editing = null
            },
            onArchive = { id ->
                viewModel.archiveEnvironment(id)
                if (environmentId == id) environmentId = null
                editing = null
            },
            onDismiss = { editing = null },
        )
    }
}

/**
 * The chat a start is making, drawn as it will open: [sent] as its first message, a note above on
 * what happens first (naming the workstream, or starting), and a composer that waits. The chat
 * replaces it as soon as it exists, its clones then cloning in it.
 */
@Composable
private fun StartingChat(
    sent: FirstMessage,
    naming: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = ChatColumnMaxWidth).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp, color = MaterialTheme.colorScheme.grayText)
                Spacer(Modifier.width(InlineGap))
                Text(
                    stringRes(if (naming) Res.string.claude_code_naming_workstream else Res.string.claude_code_starting),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.grayText,
                )
            }
            val images = remember(sent) { sent.images.mapIndexed { i, image -> SentImage(image.name, sent.imageFiles.getOrNull(i)?.absolutePath) } }
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(Gutter),
            ) {
                Box(Modifier.padding(top = GroupGap - PartGap)) {
                    UserBubble(sent.text.trim(), images, ChatTextStyle, onLink = rememberChatLinks(null), onEdit = null, onOpenImage = { _, _ -> })
                }
            }
            Composer(
                text = rememberTextFieldState(),
                commands = emptyList(),
                attachments = remember { ComposerAttachments() },
                dropHover = false,
                focusRequester = remember { FocusRequester() },
                busy = false,
                onSend = { _, _ -> },
                onStop = {},
                enabled = false,
            )
        }
    }
}

/**
 * The new workstream page's form: what was typed and picked. The screen keeps it, saved at its own
 * place, because the page moves between the screen's layouts and state saved by position inside it
 * would come back empty when a tab returns in the other layout. Cleared when the page closes.
 */
@Stable
internal class NewWorkstreamDraft {
    val text = TextFieldState()

    /** Whether [fill] gave the page its defaults. */
    var filled = false
        private set
    var agentId by mutableStateOf<String?>(null)
    var inFolder by mutableStateOf(false)
    var inContainer by mutableStateOf(false)
    var environmentId by mutableStateOf<String?>(null)
    val repos = mutableStateListOf<String>()
    var adding by mutableStateOf("")
    var folder by mutableStateOf("")
    var worktree by mutableStateOf(true)
    var sentText by mutableStateOf<String?>(null)

    /** The images attached to the first message; saved with the draft as their files. */
    var attachments = ComposerAttachments()
        private set

    /** The issue or pull request the workstream is for, and the agent's role on it; null for one of the user's own. */
    var item by mutableStateOf<GitWorkItem?>(null)

    /** For a pull request: the tip its branch starts from, and where to fetch it. */
    var startCommit by mutableStateOf<String?>(null)
    var startFetchUrls by mutableStateOf<List<String>>(emptyList())

    val start: ItemStart? get() = startCommit?.let { ItemStart(it, startFetchUrls) }

    /** The first message of each role the item offers, so a role switch swaps one the user hasn't changed. */
    private var prompts: Map<GitAgentRole, String> = emptyMap()

    fun switchRole(role: GitAgentRole) {
        val current = item ?: return
        if (text.text.toString() == prompts[current.role]) prompts[role]?.let { text.setTextAndPlaceCursorAtEnd(it) }
        item = current.copy(role = role)
    }

    /**
     * A page opened from an issue or pull request: its repository and a first message about it,
     * the item linked with [role]. Replaces whatever the draft held.
     */
    fun startFrom(
        work: GitWorkStart,
        firstMessages: Map<GitAgentRole, String>,
        agentId: String?,
    ) {
        clear()
        filled = true
        prompts = firstMessages
        val firstMessage = firstMessages[work.item.role].orEmpty()
        this.agentId = agentId
        work.cloneUrl?.let { repos.add(it) }
        item = work.item
        startCommit = work.tip?.takeIf { !work.item.isIssue }
        startFetchUrls = work.fetchUrls
        text.setTextAndPlaceCursorAtEnd(firstMessage)
    }

    /** A page opened from a repository: its clone picked, nothing typed yet. */
    fun startFromRepository(
        cloneUrl: String?,
        agentId: String?,
    ) {
        clear()
        filled = true
        this.agentId = agentId
        cloneUrl?.let { repos.add(it) }
    }

    /** The defaults of a page just opened; a draft already filled keeps what the user chose. */
    fun fill(
        agentId: String?,
        inContainer: Boolean,
        environmentId: String?,
        repos: List<String>,
        folder: String,
    ) {
        if (filled) return
        filled = true
        this.agentId = agentId
        this.inContainer = inContainer
        this.environmentId = environmentId
        this.repos.addAll(repos)
        this.folder = folder
    }

    fun clear() {
        filled = false
        text.clearText()
        agentId = null
        inFolder = false
        inContainer = false
        environmentId = null
        repos.clear()
        adding = ""
        folder = ""
        worktree = true
        sentText = null
        item = null
        startCommit = null
        startFetchUrls = emptyList()
        prompts = emptyMap()
        attachments.take()
    }

    companion object {
        val Saver: Saver<NewWorkstreamDraft, Any> =
            listSaver(
                save = {
                    listOf(
                        it.filled,
                        it.text.text.toString(),
                        it.agentId,
                        it.inFolder,
                        it.inContainer,
                        it.environmentId,
                        it.repos.toList(),
                        it.adding,
                        it.folder,
                        it.worktree,
                        it.sentText,
                        it.item?.let { item -> Json.encodeToString(GitWorkItem.serializer(), item) },
                        it.startCommit,
                        it.startFetchUrls,
                        it.attachments.files.map(File::getPath),
                    )
                },
                restore = { saved ->
                    NewWorkstreamDraft().apply {
                        filled = saved[0] as Boolean
                        text.setTextAndPlaceCursorAtEnd(saved[1] as String)
                        agentId = saved[2] as String?
                        inFolder = saved[3] as Boolean
                        inContainer = saved[4] as Boolean
                        environmentId = saved[5] as String?
                        @Suppress("UNCHECKED_CAST")
                        repos.addAll(saved[6] as List<String>)
                        adding = saved[7] as String
                        folder = saved[8] as String
                        worktree = saved[9] as Boolean
                        sentText = saved[10] as String?
                        item = (saved.getOrNull(11) as String?)?.let { Json.decodeFromString(GitWorkItem.serializer(), it) }
                        startCommit = saved.getOrNull(12) as String?
                        @Suppress("UNCHECKED_CAST")
                        startFetchUrls = saved.getOrNull(13) as List<String>? ?: emptyList()
                        @Suppress("UNCHECKED_CAST")
                        attachments = ComposerAttachments((saved.getOrNull(14) as List<String>?).orEmpty().map(::File))
                    }
                },
            )
    }
}

/** How wide a chip's menu is when it holds fields rather than rows. */
private val MenuFormWidth = 340.dp

/**
 * A choice under the composer, as the chat's mode and model chips are: an icon and what is chosen,
 * opening [menu] (given a way to close it). [warn] marks it when the choice keeps the workstream from starting.
 */
@Composable
private fun SetupChip(
    icon: MaterialSymbol,
    label: String,
    warn: Boolean = false,
    /** Asks to be filled in: the one choice still missing, not a problem. */
    accent: Boolean = false,
    tooltip: String? = null,
    /** After the menu closes: the page puts the typing back in the composer. */
    onClosed: () -> Unit = {},
    menu: @Composable ColumnScope.(close: () -> Unit) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val close = {
        open = false
        onClosed()
    }
    val color =
        when {
            warn -> MaterialTheme.colorScheme.error
            accent -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.grayText
        }
    Box {
        val chip =
            @Composable {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (warn || accent) color.copy(alpha = 0.12f) else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                        .clickable { open = true }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(if (warn) MaterialSymbols.Warning else icon, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(label, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp))
                    Icon(MaterialSymbols.ExpandMore, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
                }
            }
        if (tooltip != null) HoverTooltip(tooltip) { chip() } else chip()
        RoundedDropdownMenu(expanded = open, onDismissRequest = close) {
            menu(close)
        }
    }
}

/** The repositories chip: the first one's name and how many more, or a nudge to pick one; [picker] in its menu. */
@Composable
private fun RepositoriesChip(
    repos: List<String>,
    candidates: List<RepoCandidate>,
    missing: Boolean,
    onClosed: () -> Unit,
    picker: @Composable () -> Unit,
) {
    val first = repos.firstOrNull()
    val label =
        when {
            first == null -> {
                stringRes(Res.string.claude_code_add_repository)
            }

            else -> {
                val name = candidates.firstOrNull { NostrWorkspaces.normalize(it.url) == NostrWorkspaces.normalize(first) }?.label ?: AgentWorkspaces.ownerAndName(first)
                if (repos.size > 1) stringRes(Res.string.claude_code_repos_chip_more, name, repos.size - 1) else name
            }
        }
    SetupChip(icon = if (missing) MaterialSymbols.Add else MaterialSymbols.Code, label = label, accent = missing, tooltip = repos.takeIf { it.isNotEmpty() }?.joinToString("\n"), onClosed = onClosed) {
        RoundedMenuSection {
            Box(Modifier.width(MenuFormWidth).padding(horizontal = 4.dp, vertical = 8.dp)) { picker() }
        }
    }
}

/** What the agent in a container still needs, said in the Where menu: a runtime, a running one, or a login. */
@Composable
private fun containerReadinessText(readiness: ContainerReadiness?): String =
    when (readiness) {
        ContainerReadiness.NotInstalled -> stringRes(Res.string.claude_code_container_missing)
        ContainerReadiness.NotRunning -> stringRes(Res.string.claude_code_container_stopped)
        ContainerReadiness.NoLogin -> stringRes(Res.string.claude_code_container_login)
        ContainerReadiness.Ready, null -> stringRes(Res.string.claude_code_where_container_desc)
    }

/** A container's side of the Where menu: what it still needs (with the token field), its environment, and the memory it would share. */
@Composable
private fun ContainerDetails(
    readiness: ContainerReadiness?,
    environments: List<AgentEnvironment>,
    environment: AgentEnvironment?,
    memoryPressure: suspend (AgentEnvironment) -> Pair<Int, Int>?,
    onSaveToken: suspend (String) -> Unit,
    onSelectEnvironment: (String) -> Unit,
    onEditEnvironment: (AgentEnvironment?) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var token by remember { mutableStateOf("") }
    Column(Modifier.width(MenuFormWidth).padding(horizontal = 4.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (readiness != null && readiness != ContainerReadiness.Ready) {
            InlineHint(containerReadinessText(readiness))
        }
        if (readiness == ContainerReadiness.NoLogin) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FormTextField(
                    value = token,
                    onValueChange = { token = it },
                    placeholder = stringRes(Res.string.claude_code_container_token),
                    modifier = Modifier.weight(1f),
                    // VisualTransformation is deprecated along with the value-based text fields this one still is.
                    visualTransformation = @Suppress("DEPRECATION") PasswordVisualTransformation(),
                )
                TextButton(enabled = token.isNotBlank(), onClick = {
                    scope.launch {
                        onSaveToken(token)
                        token = ""
                    }
                }) { Text(stringRes(Res.string.claude_code_container_token_save)) }
            }
        }
        if (environments.isNotEmpty() && readiness != ContainerReadiness.NotInstalled) {
            EnvironmentPicker(environments = environments, selected = environment?.id, onSelect = onSelectEnvironment, onEdit = onEditEnvironment)
        }
        val pressure by produceState<Pair<Int, Int>?>(null, environment, readiness) {
            value = if (readiness == ContainerReadiness.Ready && environment != null) memoryPressure(environment) else null
        }
        pressure?.let { (running, gb) -> InlineHint(pluralStringRes(Res.plurals.claude_code_container_memory, running, running, gb)) }
    }
}

/** A quiet warning under a field. */
@Composable
private fun InlineHint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
}

/** A folder already on this computer: typed, browsed to, or one sessions ran in before. */
@Composable
private fun FolderField(
    viewModel: ClaudeCodeSessionsViewModel,
    folder: String,
    onFolder: (String) -> Unit,
    suggestedFolders: List<String>,
    loaded: Boolean,
    error: String?,
) {
    val scope = rememberCoroutineScope()
    val browseTitle = stringRes(Res.string.claude_code_browse)
    LabeledField(Res.string.claude_code_folder, helper = error, isError = error != null) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FormTextField(
                value = folder,
                onValueChange = {
                    onFolder(it)
                    viewModel.clearNewChatError()
                },
                isError = error != null,
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                trailingIcon = {
                    HoverTooltip(browseTitle) {
                        IconButton(onClick = {
                            scope.launch {
                                pickFolder(browseTitle, folder)?.let {
                                    onFolder(it)
                                    viewModel.clearNewChatError()
                                }
                            }
                        }) { Icon(MaterialSymbols.Folder, contentDescription = browseTitle) }
                    }
                },
            )
            // The folders sessions ran in, one row that scrolls sideways. Its height is kept
            // while the list loads, so the dialog doesn't jump under the pointer.
            if (!loaded) {
                Spacer(Modifier.height(32.dp))
            } else if (suggestedFolders.size > 1) {
                Dense {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(InlineGap)) {
                        suggestedFolders.take(12).forEach { cwd ->
                            HoverTooltip(cwd) {
                                FilterChip(selected = folder == cwd, onClick = { onFolder(cwd) }, label = { Text(folderName(cwd), maxLines = 1) })
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Why a new session didn't start, in the user's words. */
@Composable
private fun newChatErrorText(error: NewChatError): String =
    when (error) {
        NewChatError.NotAFolder -> stringRes(Res.string.claude_code_error_not_a_folder)
        NewChatError.NotARepository -> stringRes(Res.string.claude_code_error_not_a_repository)
        is NewChatError.WorktreeFailed -> stringRes(Res.string.claude_code_error_worktree, error.message ?: "")
        is NewChatError.CloneFailed -> stringRes(Res.string.claude_code_workspace_clone_failed, error.message ?: "")
        is NewChatError.StartFailed -> stringRes(Res.string.claude_code_error_start_failed, LocalAgentName.current, error.message ?: "")
    }
