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

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vitorpamplona.agents.ImageInput
import com.vitorpamplona.agents.PermissionDecision
import com.vitorpamplona.agents.PermissionMode
import com.vitorpamplona.agents.PermissionRequest
import com.vitorpamplona.agents.PlanUsage
import com.vitorpamplona.amethyst.commons.claudecode.containers.AgentEnvironment
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitWorkItem
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** A folder sessions ran in, with how many. */
@Immutable
data class ClaudeProject(
    val cwd: String,
    val sessions: Int,
)

/** Why starting a new chat failed, worded by the UI. */
@Immutable
sealed interface NewChatError {
    data object NotAFolder : NewChatError

    data object NotARepository : NewChatError

    data class WorktreeFailed(
        val message: String?,
    ) : NewChatError

    /** The chat could not start in the folder (the agent, or its first message): the error's words. */
    data class StartFailed(
        val message: String?,
    ) : NewChatError

    /** Cloning a repository for a workspace failed: git's words. */
    data class CloneFailed(
        val message: String?,
    ) : NewChatError
}

/** The session list: every saved session, the chats open here, and the folders they ran in. */
class ClaudeCodeSessionsViewModel(
    private val service: ClaudeCodeService,
) : ViewModel() {
    private val _projectFilter = MutableStateFlow<String?>(null)
    val projectFilter: StateFlow<String?> = _projectFilter.asStateFlow()

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    val loaded = service.loaded
    val executable = service.executable

    val projects: StateFlow<List<ClaudeProject>> =
        service.rows
            .map { rows ->
                rows
                    .mapNotNull { it.cwd }
                    .groupingBy { it }
                    .eachCount()
                    .map { (cwd, count) -> ClaudeProject(cwd, count) }
                    .sortedByDescending { it.sessions }
            }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val rows: StateFlow<List<ClaudeSessionRow>> =
        combine(service.rows, _projectFilter, _query) { rows, project, query ->
            rows.filter { row ->
                (project == null || row.cwd == project) &&
                    (query.isBlank() || row.title.contains(query, ignoreCase = true) || row.lastPrompt?.contains(query, ignoreCase = true) == true)
            }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _newChatError = MutableStateFlow<NewChatError?>(null)
    val newChatError: StateFlow<NewChatError?> = _newChatError.asStateFlow()

    private val _creating = MutableStateFlow(false)
    val creating: StateFlow<Boolean> = _creating.asStateFlow()

    /** Whether a new workstream is being named after its first message, before its clones start. */
    private val _naming = MutableStateFlow(false)
    val naming: StateFlow<Boolean> = _naming.asStateFlow()

    /**
     * What a start in progress says first: the new workstream page shows it as the chat's first
     * message at once, while the workstream is named and made. Null when nothing is starting.
     */
    private val _starting = MutableStateFlow<FirstMessage?>(null)
    val starting: StateFlow<FirstMessage?> = _starting.asStateFlow()

    /**
     * The key of the chat the last start opened, until the page that started it opens it
     * ([consumeStartedChat]). Held here rather than called back, so a start that ends while the page
     * is away (another tab) still opens its chat when the user comes back.
     */
    private val _startedChat = MutableStateFlow<String?>(null)
    val startedChat: StateFlow<String?> = _startedChat.asStateFlow()

    /** False once the user left the start's page: its chat then just shows up in the list. */
    @Volatile
    private var startWanted = false

    private fun beginStart(firstMessage: FirstMessage?) {
        startWanted = true
        _startedChat.value = null
        _starting.value = firstMessage
    }

    private fun started(key: String) {
        if (startWanted) _startedChat.value = key else _starting.value = null
    }

    /** A start that didn't open a chat: the page goes back to its form, with what was sent. */
    private fun startEnded() {
        if (_startedChat.value == null) _starting.value = null
    }

    /** The page opened the chat [startedChat] names. */
    fun consumeStartedChat() {
        _startedChat.value = null
        _starting.value = null
    }

    /** The user left the new workstream page: a start still running opens no chat when it ends. */
    fun forgetStart() {
        startWanted = false
        consumeStartedChat()
    }

    /**
     * Re-reads the sessions every few seconds, so ones started in a terminal show up, for as
     * long as the caller runs it: the screen, while it is shown, not while a chat covers it.
     */
    suspend fun poll() {
        while (currentCoroutineContext().isActive) {
            service.refresh()
            delay(REFRESH_MS)
        }
    }

    fun filterProject(cwd: String?) {
        _projectFilter.value = cwd
    }

    fun search(text: String) {
        _query.value = text
    }

    fun rename(
        row: ClaudeSessionRow,
        title: String,
    ) {
        viewModelScope.launch {
            try {
                service.rename(row, title)
            } catch (e: IOException) {
                Log.w(TAG, "Could not rename the session", e)
            }
        }
    }

    /** Archives the row's session, or brings it back: the list shows it at once, the cleanup runs on the service's scope. */
    fun archive(
        row: ClaudeSessionRow,
        archived: Boolean,
    ) {
        service.archive(row, archived)
    }

    fun delete(row: ClaudeSessionRow) {
        viewModelScope.launch {
            try {
                service.delete(row)
            } catch (e: IOException) {
                Log.w(TAG, "Could not delete the session", e)
            }
        }
    }

    fun clearNewChatError() {
        _newChatError.value = null
    }

    /** The agents installed on this computer, to start a session with. */
    val installed = service.installed

    /** The repositories to pick from for a new workstream, shared with "Add repository" ([RepoPickerModel]). */
    val repoPicker = RepoPickerModel(service, viewModelScope)

    /** Whether a workstream can run in a container now, and what's missing when it can't. Blocking: asks the runtime. */
    suspend fun containerReadiness(): ContainerReadiness =
        withContext(Dispatchers.IO) {
            val containers = service.agentContainers
            when {
                containers.runtime() == null -> ContainerReadiness.NotInstalled
                containers.info() == null -> ContainerReadiness.NotRunning
                !containers.credentials.hasClaudeLogin() -> ContainerReadiness.NoLogin
                else -> ContainerReadiness.Ready
            }
        }

    /** Keeps the Claude Code token agents in containers log in with (`claude setup-token`). */
    suspend fun saveContainerToken(token: String) =
        withContext(Dispatchers.IO) {
            try {
                service.agentContainers.credentials.saveClaudeToken(token)
            } catch (e: IOException) {
                Log.w(TAG, "Could not save the container token", e)
            }
        }

    private val _environments = MutableStateFlow<List<AgentEnvironment>>(emptyList())

    /** The container environments, archived ones out. */
    val environments: StateFlow<List<AgentEnvironment>> = _environments.asStateFlow()

    fun loadEnvironments() {
        viewModelScope.launch(Dispatchers.IO) {
            _environments.value =
                service.agentContainers.environments
                    .list()
                    .filter { !it.archived }
        }
    }

    /** Saves [environment], new or changed; [onSaved] gets it with its id. */
    fun saveEnvironment(
        environment: AgentEnvironment,
        onSaved: (AgentEnvironment) -> Unit = {},
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val saved = service.agentContainers.environments.save(environment)
                _environments.value =
                    service.agentContainers.environments
                        .list()
                        .filter { !it.archived }
                withContext(Dispatchers.Main) { onSaved(saved) }
            } catch (e: IOException) {
                Log.w(TAG, "Could not save the environment", e)
            }
        }
    }

    fun archiveEnvironment(id: String) {
        viewModelScope.launch(Dispatchers.IO) {
            service.agentContainers.environments.archive(id)
            _environments.value =
                service.agentContainers.environments
                    .list()
                    .filter { !it.archived }
        }
    }

    /** Running container workstreams and the runtime's memory in GB, when one more of [environment] would overcommit it. */
    suspend fun memoryPressure(environment: AgentEnvironment): Pair<Int, Int>? = withContext(Dispatchers.IO) { service.agentContainers.memoryPressure(environment) }

    /** The environment the last container workstream used. */
    val lastEnvironment: String? get() = service.agentWorkspaces.lastEnvironment

    /** Where the last workstream ran: New Session offers the same. */
    var lastInContainer: Boolean
        get() = service.agentWorkspaces.lastInContainer
        set(value) {
            service.agentWorkspaces.lastInContainer = value
        }

    /** The repository groups saved before, the last used first. */
    val repoGroups: StateFlow<List<RepoGroup>> get() = repoPicker.repoGroups

    /** Whether GitHub is being searched for what was typed. */
    val searchingGitHub: StateFlow<Boolean> get() = repoPicker.searchingGitHub

    /** The repositories to pick from for what is typed ([RepoPickerModel.repoCandidates]). */
    val repoCandidates: StateFlow<List<RepoCandidate>> get() = repoPicker.repoCandidates

    fun saveGroup(
        name: String,
        urls: List<String>,
    ) = repoPicker.saveGroup(name, urls)

    fun deleteGroup(name: String) = repoPicker.deleteGroup(name)

    fun loadRepoCatalog() = repoPicker.loadRepoCatalog()

    fun searchRepos(text: String) = repoPicker.searchRepos(text)

    /** The agent a new session starts with unless the user picks another: the last one used. */
    fun preferredAgentId(): String? = service.preferredAgent()?.id

    /** Ends the row's session and removes the workspace of clones it works in. */
    fun deleteWorkspace(row: ClaudeSessionRow) {
        val workspace = row.workspace ?: return
        viewModelScope.launch {
            try {
                service.deleteWorkspace(workspace)
            } catch (e: IOException) {
                Log.w(TAG, "Could not remove the workspace", e)
            }
        }
    }

    /**
     * A new workstream called [name] on fresh clones of [urls]: its chat opens at once ([startedChat]) while
     * they clone, which can take minutes the first time a repository is used. With no [name] it is named
     * after [firstMessage] first ([naming] says while); the message goes out once the clones are in.
     */
    fun newWorkstream(
        urls: List<String>,
        name: String?,
        agentId: String? = null,
        /** Null for the workstream's own hands-off mode ([workstreamModeOf], [containerModeOf]). */
        permissionMode: PermissionMode? = null,
        /** In a container of its own instead of on this computer. */
        inContainer: Boolean = false,
        /** The container's environment; null for Default. */
        environmentId: String? = null,
        /** What the chat says first. */
        firstMessage: FirstMessage? = null,
        /** The issue or pull request it is for, and the agent's role on it. */
        item: GitWorkItem? = null,
        /** For a pull request: the tip its branch starts from. */
        start: ItemStart? = null,
    ) {
        if (_creating.value) return
        _creating.value = true
        _newChatError.value = null
        beginStart(firstMessage)
        val given = name?.trim()?.ifEmpty { null }
        viewModelScope.launch {
            try {
                val agent = agentId?.let { service.backend(it) } ?: service.backend
                val mode = permissionMode ?: if (inContainer) containerModeOf(agent) else workstreamModeOf(agent.capabilities.modes)
                if (inContainer) service.agentWorkspaces.lastEnvironment = environmentId
                // Without a name, the service asks the agent for one first: most of the wait before the chat opens.
                _naming.value = given == null && firstMessage != null
                started(service.newWorkstream(urls, given, agent, inContainer, mode, environmentId, firstMessage, item, start).key)
            } catch (e: IOException) {
                Log.w(TAG, "Could not create the workstream", e)
                _newChatError.value = NewChatError.CloneFailed(e.message)
            } finally {
                _naming.value = false
                startEnded()
                _creating.value = false
            }
        }
    }

    /**
     * Starts a chat in [folder], or in a new worktree of the repository it is in when
     * [inWorktree], and opens it ([startedChat]).
     */
    fun newChat(
        folder: String,
        inWorktree: Boolean,
        permissionMode: PermissionMode,
        agentId: String? = null,
        /** What the chat says first. */
        firstMessage: FirstMessage? = null,
    ) {
        val dir = File(expandHome(folder))
        if (!dir.isDirectory) {
            _newChatError.value = NewChatError.NotAFolder
            return
        }
        if (_creating.value) return
        _creating.value = true
        beginStart(firstMessage)
        viewModelScope.launch {
            try {
                val cwd =
                    if (inWorktree) {
                        val repo = GitWorktrees.repositoryRoot(dir)
                        if (repo == null) {
                            _newChatError.value = NewChatError.NotARepository
                            return@launch
                        }
                        try {
                            GitWorktrees.create(repo)
                        } catch (e: IOException) {
                            _newChatError.value = NewChatError.WorktreeFailed(e.message)
                            return@launch
                        }
                    } else {
                        dir
                    }
                _newChatError.value = null
                val chat = service.newChat(cwd, permissionMode, agent = agentId?.let { service.backend(it) } ?: service.backend)
                firstMessage?.let { chat.send(it.text, it.images, it.imageFiles) }
                started(chat.key)
            } catch (e: IOException) {
                Log.w(TAG, "Could not start the chat", e)
                _newChatError.value = NewChatError.StartFailed(e.message)
            } finally {
                startEnded()
                _creating.value = false
            }
        }
    }

    companion object {
        private const val TAG = "ClaudeCodeSessions"
        private const val REFRESH_MS = 5_000L
    }
}

/** One chat: its state, and what the user can do in it. */
class ClaudeCodeChatViewModel(
    private val service: ClaudeCodeService,
    key: String,
) : ViewModel() {
    /** Null when [key] names no session (deleted, or from another machine's settings). */
    val chat: ClaudeChat? = service.chat(key)

    private val chatKey = key

    /** How much of the plan of this chat's agent is used: the account's, shared by all its chats. */
    val planUsage: StateFlow<PlanUsage?> =
        service.planUsage.usage
            .map { it[chat?.backend?.id] }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), service.planUsage.usage.value[chat?.backend?.id])

    /**
     * Reads the plan usage of this chat's agent again when it is old or a limit has reset since: free,
     * but it starts the agent's program, so the screen calls it now and then, not on every frame.
     */
    fun refreshPlanUsageIfStale() {
        chat?.backend?.let { service.planUsage.refreshIfStale(it) }
    }

    /** The environment this chat's container started from; null for a chat on this computer. */
    val environment: AgentEnvironment? =
        chat?.state?.value?.cwd?.let { cwd ->
            service.agentWorkspaces
                .of(File(cwd))
                ?.container
                ?.let { service.agentContainers.environments.get(it.environment) }
        }

    /** Saves a change to [environment]: its network level applies at the next connection, its variables at the next start. */
    fun saveEnvironment(environment: AgentEnvironment) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                service.agentContainers.environments.save(environment)
            } catch (e: IOException) {
                Log.w(TAG, "Could not save the environment", e)
            }
        }
    }

    /** Runs the container environment's setup again, after it failed. */
    fun retrySetup() = service.retrySetup(chatKey)

    /** Goes on without the failed setup. */
    fun skipSetup() = service.skipSetup(chatKey)

    private val _runningApp = MutableStateFlow(false)

    /** Whether a desktop app this chat started from its folder is still running. */
    val runningApp: StateFlow<Boolean> = _runningApp.asStateFlow()

    private val _runError = MutableStateFlow<String?>(null)
    val runError: StateFlow<String?> = _runError.asStateFlow()

    fun send(text: String) = chat?.send(text)

    /** Sends the last message again, after a turn that failed. */
    fun retry() = chat?.retry()

    /** Sends [text] with images already read for sending, and the files they came from. */
    fun send(
        text: String,
        images: List<ImageInput>,
        files: List<File?>,
    ) = chat?.send(text, images, files)

    fun approve(
        request: PermissionRequest,
        always: Boolean,
    ) = chat?.approve(request, always)

    fun deny(request: PermissionRequest) = chat?.deny(request)

    fun answerQuestions(
        request: PermissionRequest,
        answers: PermissionDecision.Answer,
    ) = chat?.answerQuestions(request, answers)

    fun dismissQuestions(request: PermissionRequest) = chat?.dismissQuestions(request)

    fun interrupt() = chat?.interrupt()

    fun setPermissionMode(mode: PermissionMode) = chat?.setPermissionMode(mode)

    fun endSession() = chat?.close()

    /** Opens a chat to ask [message] again differently, with the history before it. */
    fun editFrom(
        message: ChatItem.UserText,
        onReady: (String) -> Unit,
    ) {
        val key = chat?.key ?: return
        viewModelScope.launch {
            // Reads the session's file to find where to cut.
            val copy = withContext(Dispatchers.IO) { service.editFrom(key, message) }
            copy?.let { onReady(it.key) }
        }
    }

    fun setModel(value: String?) = chat?.setModel(value)

    /** Names the session, or, before it exists, the session it will become. */
    fun rename(title: String) {
        val key = chat?.key ?: return
        viewModelScope.launch {
            try {
                service.renameChat(key, title)
            } catch (e: IOException) {
                Log.w("ClaudeCodeChatViewModel", "Could not rename the session", e)
            }
        }
    }

    fun loadCliInfo() = chat?.loadCliInfo()

    /** The text a chat opened to ask a message again starts with, once. */
    fun takeDraft(): String? = chat?.draft?.also { chat.draft = null }

    /** The message typed and not sent yet, wherever this chat was last drawn. */
    var unsent: String
        get() = chat?.unsent.orEmpty()
        set(value) {
            chat?.unsent = value
        }

    /** The images attached to [unsent], as their files. */
    var unsentImages: List<File>
        get() = chat?.unsentImages.orEmpty()
        set(value) {
            chat?.unsentImages = value
        }

    /** Opens a copy of this session to go on with, while another Claude Code holds this one. */
    fun fork(onReady: (String) -> Unit) {
        val key = chat?.key ?: return
        service.fork(key)?.let { onReady(it.key) }
    }

    private val _cleanupError = MutableStateFlow<String?>(null)

    /** Why removing the worktree failed, as git said it. */
    val cleanupError: StateFlow<String?> = _cleanupError.asStateFlow()

    /**
     * Ends the session and removes its worktree: the proposal was merged. Without [force], a
     * worktree with uncommitted files stays and [cleanupError] says why.
     */
    fun removeWorktree(
        force: Boolean = false,
        onDone: () -> Unit,
    ) {
        val cwd = chat?.state?.value?.cwd ?: return
        viewModelScope.launch {
            try {
                _cleanupError.value = null
                chat.close()
                GitWorktrees.remove(File(cwd), force)
                onDone()
            } catch (e: IOException) {
                _cleanupError.value = e.message ?: cwd
            }
        }
    }

    /** Whether the chat's folder is an Amethyst checkout the app can be run from. */
    fun canRunApp(): Boolean =
        chat
            ?.state
            ?.value
            ?.cwd
            ?.let { AmethystCheckout.isCheckout(File(it)) } ?: false

    /** Starts the desktop app from the chat's folder, to try the session's changes. */
    fun runApp() {
        val cwd = chat?.state?.value?.cwd ?: return
        if (_runningApp.value) return
        viewModelScope.launch {
            try {
                _runError.value = null
                val process = AmethystCheckout.runDesktopApp(File(cwd))
                _runningApp.value = true
                process.onExit().thenRun { _runningApp.value = false }
            } catch (e: IOException) {
                Log.w(TAG, "Could not start the app from $cwd", e)
                _runError.value = e.message ?: cwd
            }
        }
    }

    companion object {
        private const val TAG = "ClaudeCodeChat"
    }
}

/** Whether a workstream can run in a container on this computer. */
enum class ContainerReadiness {
    /** No docker or podman here. */
    NotInstalled,

    /** Installed, but its daemon doesn't answer. */
    NotRunning,

    /** Running, but agents inside have no way to log in yet. */
    NoLogin,
    Ready,
}
