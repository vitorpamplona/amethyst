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

import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.agents.PermissionMode
import com.vitorpamplona.amethyst.commons.claudecode.ClaudeCodeService
import com.vitorpamplona.amethyst.commons.claudecode.ClaudeCodeSessionsViewModel
import com.vitorpamplona.amethyst.commons.claudecode.ContainerReadiness
import com.vitorpamplona.amethyst.commons.claudecode.FirstMessage
import com.vitorpamplona.amethyst.commons.claudecode.GitWorktrees
import com.vitorpamplona.amethyst.commons.claudecode.NewChatError
import com.vitorpamplona.amethyst.commons.claudecode.containerModeOf
import com.vitorpamplona.amethyst.commons.claudecode.containers.AgentEnvironment
import com.vitorpamplona.amethyst.commons.claudecode.expandHome
import com.vitorpamplona.amethyst.commons.claudecode.workstreamModeOf
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.claude_code_advanced
import com.vitorpamplona.amethyst.commons.resources.claude_code_browse
import com.vitorpamplona.amethyst.commons.resources.claude_code_container_login
import com.vitorpamplona.amethyst.commons.resources.claude_code_container_memory
import com.vitorpamplona.amethyst.commons.resources.claude_code_container_missing
import com.vitorpamplona.amethyst.commons.resources.claude_code_container_stopped
import com.vitorpamplona.amethyst.commons.resources.claude_code_container_token
import com.vitorpamplona.amethyst.commons.resources.claude_code_container_token_save
import com.vitorpamplona.amethyst.commons.resources.claude_code_error_not_a_folder
import com.vitorpamplona.amethyst.commons.resources.claude_code_error_not_a_repository
import com.vitorpamplona.amethyst.commons.resources.claude_code_error_worktree
import com.vitorpamplona.amethyst.commons.resources.claude_code_first_message_hint
import com.vitorpamplona.amethyst.commons.resources.claude_code_folder
import com.vitorpamplona.amethyst.commons.resources.claude_code_naming_workstream
import com.vitorpamplona.amethyst.commons.resources.claude_code_new_workstream
import com.vitorpamplona.amethyst.commons.resources.claude_code_run_container
import com.vitorpamplona.amethyst.commons.resources.claude_code_run_container_desc
import com.vitorpamplona.amethyst.commons.resources.claude_code_run_here
import com.vitorpamplona.amethyst.commons.resources.claude_code_run_on
import com.vitorpamplona.amethyst.commons.resources.claude_code_starting
import com.vitorpamplona.amethyst.commons.resources.claude_code_where
import com.vitorpamplona.amethyst.commons.resources.claude_code_where_clones
import com.vitorpamplona.amethyst.commons.resources.claude_code_where_folder
import com.vitorpamplona.amethyst.commons.resources.claude_code_workspace_clone_failed
import com.vitorpamplona.amethyst.commons.resources.claude_code_workspace_repos
import com.vitorpamplona.amethyst.commons.resources.claude_code_workstream_name
import com.vitorpamplona.amethyst.commons.resources.claude_code_workstream_name_auto
import com.vitorpamplona.amethyst.commons.resources.claude_code_workstream_name_desc
import com.vitorpamplona.amethyst.commons.resources.claude_code_worktree
import com.vitorpamplona.amethyst.commons.resources.claude_code_worktree_desc
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.HoverTooltip
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.ShorterTopAppBar
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import kotlinx.coroutines.launch
import java.io.File

/**
 * A new workstream, as a page shaped like the chat it becomes: what it works on in the middle, and
 * the composer at the bottom for its first message. Enter names the workstream after that message
 * (unless the user named it, in Advanced), then makes the clones, opens the chat and sends it.
 * Each workstream gets fresh clones of its own, so the agent runs hands-off ([workstreamModeOf]).
 * The faint button in the bar opens the rest: the name, the agent and the permission mode.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NewWorkstreamPage(
    viewModel: ClaudeCodeSessionsViewModel,
    suggestedFolders: List<String>,
    onClose: () -> Unit,
    onStarted: (String) -> Unit,
) {
    val error by viewModel.newChatError.collectAsStateWithLifecycle()
    val creating by viewModel.creating.collectAsStateWithLifecycle()
    val naming by viewModel.naming.collectAsStateWithLifecycle()
    val loaded by viewModel.loaded.collectAsStateWithLifecycle()
    val installed by viewModel.installed.collectAsStateWithLifecycle()
    var advanced by remember { mutableStateOf(false) }
    // The agent the last session started with, until the user picks another (in Advanced).
    var agentId by remember { mutableStateOf(viewModel.preferredAgentId()) }
    val agent = installed.firstOrNull { it.id == agentId } ?: installed.firstOrNull()
    val modes = agent?.capabilities?.modes?.filter { it in PICKABLE_MODES } ?: PICKABLE_MODES
    // Fresh clones, unless the user picks a folder of their own.
    var inFolder by remember { mutableStateOf(false) }
    // Null until the user picks one: then the way a workstream or a folder starts on this agent.
    var pickedMode by remember { mutableStateOf<PermissionMode?>(null) }
    // Where a workstream runs: as the last one did. A container needs a runtime and a login for the agent inside.
    var inContainer by remember { mutableStateOf(viewModel.lastInContainer) }
    var readinessCheck by remember { mutableStateOf(0) }
    val readiness by produceState<ContainerReadiness?>(null, readinessCheck) { value = viewModel.containerReadiness() }
    var token by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val environments by viewModel.environments.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.loadEnvironments() }
    var environmentId by remember { mutableStateOf(viewModel.lastEnvironment) }
    val environment = environments.firstOrNull { it.id == environmentId } ?: environments.firstOrNull()
    // The environment being edited: null while none is; a new one is an empty AgentEnvironment.
    var editing by remember { mutableStateOf<AgentEnvironment?>(null) }
    val containerReady = readiness == ContainerReadiness.Ready
    val mode =
        pickedMode?.takeIf { it in modes } ?: when {
            inFolder -> defaultModeOf(modes)
            inContainer && agent != null -> containerModeOf(agent)
            else -> workstreamModeOf(modes)
        }
    val groups by viewModel.repoGroups.collectAsStateWithLifecycle()
    // The repositories of the last workstream to start with: most workstreams continue where the last left off.
    val repos = remember { mutableStateListOf<String>().apply { addAll((groups.firstOrNull { it.name == ClaudeCodeService.LAST_GROUP } ?: groups.firstOrNull())?.urls.orEmpty()) } }
    var adding by remember { mutableStateOf("") }
    // Optional, in Advanced: left empty, the first message names the workstream.
    var name by remember { mutableStateOf("") }
    var folder by remember { mutableStateOf(suggestedFolders.firstOrNull() ?: System.getProperty("user.home")) }
    // A folder in a repository starts on its own branch in a worktree, keeping the user's checkout
    // as it is; the switch is there to work in the folder itself.
    var worktree by remember { mutableStateOf(true) }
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
    val composerText = rememberTextFieldState()
    val attachments = remember { ComposerAttachments() }
    var dropHover by remember { mutableStateOf(false) }
    val dropTarget = rememberImageDropTarget(attachments) { dropHover = it }
    val composerFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { composerFocus.requestFocus() }
    // What was sent stays in the composer (which sends nothing meanwhile) while the workstream is named
    // and made, and is there to send again if it can't start.
    var sentText by remember { mutableStateOf<String?>(null) }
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

    // Where is always a choice in the open: working in one's own folder is common, not advanced.
    val folderMode = inFolder
    val canStart = !creating && if (folderMode) folder.isNotBlank() else pendingRepos().isNotEmpty() && (!inContainer || containerReady)

    fun go(
        text: String,
        images: List<ComposerImage>,
    ) {
        if (!canStart) return
        sentText = text
        val first = FirstMessage(text, images.map { it.input }, images.map { it.file })
        if (folderMode) {
            viewModel.newChat(folder, worktree && inRepository != false, mode, agent?.id, first, onStarted)
        } else {
            addTyped()
            // Simple: the workstream's own hands-off mode; Advanced: the one the user chose.
            viewModel.lastInContainer = inContainer
            viewModel.newWorkstream(repos.toList(), name.takeIf { advanced }, agent?.id, mode.takeIf { advanced }, inContainer, environment?.id, first, onStarted)
        }
    }

    val errorText = error?.let { newChatErrorText(it) }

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
                    actions = {
                        AdvancedToggle(advanced) {
                            advanced = !advanced
                            viewModel.clearNewChatError()
                        }
                    },
                )
            },
        ) { padding ->
            Box(
                Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .dragAndDropTarget(shouldStartDragAndDrop = { it.hasFiles() }, target = dropTarget),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(Modifier.widthIn(max = ChatColumnMaxWidth).fillMaxSize()) {
                    // The choices, centered in what the composer leaves; they scroll on a short window.
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Column(
                            Modifier
                                .verticalScroll(rememberScrollState())
                                .widthIn(max = NewWorkstreamFormWidth)
                                .padding(horizontal = Gutter, vertical = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(FormGap),
                        ) {
                            LabeledField(Res.string.claude_code_where) {
                                SegmentedChoice(
                                    options = listOf(false, true),
                                    selected = inFolder,
                                    label = { stringRes(if (it) Res.string.claude_code_where_folder else Res.string.claude_code_where_clones) },
                                    onSelect = {
                                        inFolder = it
                                        viewModel.clearNewChatError()
                                    },
                                )
                            }
                            if (folderMode) {
                                FolderField(viewModel, folder, { folder = it }, suggestedFolders, loaded, errorText)
                                if (inRepository != false) {
                                    ToggleRow(
                                        title = stringRes(Res.string.claude_code_worktree),
                                        description = stringRes(Res.string.claude_code_worktree_desc),
                                        checked = worktree,
                                        onChange = { worktree = it },
                                    )
                                }
                            } else {
                                LabeledField(Res.string.claude_code_workspace_repos, helper = errorText, isError = errorText != null) {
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
                                ContainerChoice(
                                    inContainer = inContainer,
                                    readiness = readiness,
                                    token = token,
                                    onTokenChange = { token = it },
                                    onSaveToken = {
                                        scope.launch {
                                            viewModel.saveContainerToken(token)
                                            token = ""
                                            readinessCheck++
                                        }
                                    },
                                    onSelect = {
                                        inContainer = it
                                        readinessCheck++
                                        viewModel.clearNewChatError()
                                    },
                                )
                                val pressure by produceState<Pair<Int, Int>?>(null, inContainer, environment, readiness) {
                                    value = if (inContainer && readiness == ContainerReadiness.Ready && environment != null) viewModel.memoryPressure(environment) else null
                                }
                                pressure?.let { (running, gb) -> InlineHint(pluralStringRes(Res.plurals.claude_code_container_memory, running, running, gb)) }
                                if (inContainer && environments.isNotEmpty() && readiness != ContainerReadiness.NotInstalled) {
                                    EnvironmentPicker(
                                        environments = environments,
                                        selected = environment?.id,
                                        onSelect = { environmentId = it },
                                        onEdit = { editing = it ?: AgentEnvironment(id = "", name = "") },
                                    )
                                }
                                if (advanced) {
                                    LabeledField(Res.string.claude_code_workstream_name, helper = stringRes(Res.string.claude_code_workstream_name_desc)) {
                                        FormTextField(
                                            value = name,
                                            onValueChange = { name = it },
                                            placeholder = stringRes(Res.string.claude_code_workstream_name_auto),
                                        )
                                    }
                                }
                            }
                            if (advanced) {
                                // Which agent works on it, when more than one is installed; remembered for the next workstream.
                                AgentPicker(installed, agent?.id) { agentId = it }
                                PermissionField(modes, mode) { pickedMode = it }
                            }
                        }
                    }
                    if (creating) {
                        // Naming asks the agent: a few seconds in which nothing else would move.
                        Row(
                            Modifier.fillMaxWidth().padding(start = Gutter, end = Gutter, top = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(InlineGap),
                        ) {
                            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                            Text(
                                stringRes(if (naming) Res.string.claude_code_naming_workstream else Res.string.claude_code_starting),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.grayText,
                            )
                        }
                    }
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
                        placeholder = stringRes(Res.string.claude_code_first_message_hint, LocalAgentName.current),
                    )
                    Spacer(Modifier.height(12.dp))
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

/** The choices' column: narrower than the chat's, as a form reads. */
private val NewWorkstreamFormWidth = 560.dp

@Composable
private fun ContainerChoice(
    inContainer: Boolean,
    readiness: ContainerReadiness?,
    token: String,
    onTokenChange: (String) -> Unit,
    onSaveToken: () -> Unit,
    onSelect: (Boolean) -> Unit,
) {
    val helper =
        if (!inContainer) {
            null
        } else {
            when (readiness) {
                ContainerReadiness.NotInstalled -> stringRes(Res.string.claude_code_container_missing)
                ContainerReadiness.NotRunning -> stringRes(Res.string.claude_code_container_stopped)
                ContainerReadiness.NoLogin -> stringRes(Res.string.claude_code_container_login)
                ContainerReadiness.Ready -> stringRes(Res.string.claude_code_run_container_desc)
                null -> null
            }
        }
    val problem = inContainer && readiness != null && readiness != ContainerReadiness.Ready
    LabeledField(Res.string.claude_code_run_on, helper = helper, isError = problem) {
        SegmentedChoice(
            options = listOf(false, true),
            selected = inContainer,
            label = { stringRes(if (it) Res.string.claude_code_run_container else Res.string.claude_code_run_here) },
            onSelect = onSelect,
        )
    }
    if (inContainer && readiness == ContainerReadiness.NoLogin) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FormTextField(
                value = token,
                onValueChange = onTokenChange,
                placeholder = stringRes(Res.string.claude_code_container_token),
                modifier = Modifier.weight(1f),
                visualTransformation = PasswordVisualTransformation(),
            )
            TextButton(enabled = token.isNotBlank(), onClick = onSaveToken) { Text(stringRes(Res.string.claude_code_container_token_save)) }
        }
    }
}

/** A quiet warning under a field. */
@Composable
private fun InlineHint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
}

/** The way to the rest of the options: faint until hovered, lit while they show. */
@Composable
private fun AdvancedToggle(
    on: Boolean,
    onClick: () -> Unit,
) {
    val label = stringRes(Res.string.claude_code_advanced)
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    HoverTooltip(label) {
        Dense {
            IconButton(onClick = onClick, interactionSource = hover, modifier = Modifier.size(32.dp)) {
                Icon(
                    MaterialSymbols.Tune,
                    contentDescription = label,
                    tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.grayText.copy(alpha = if (hovered) 1f else 0.45f),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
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
    }
