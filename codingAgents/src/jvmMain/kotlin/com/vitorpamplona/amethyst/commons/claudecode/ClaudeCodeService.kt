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
import com.vitorpamplona.agents.AgentBackend
import com.vitorpamplona.agents.AgentEvent
import com.vitorpamplona.agents.AgentLiveSession
import com.vitorpamplona.agents.AgentSessionInfo
import com.vitorpamplona.agents.AgentStartOptions
import com.vitorpamplona.agents.ContentBlock
import com.vitorpamplona.agents.HostToolServer
import com.vitorpamplona.agents.PermissionDecision
import com.vitorpamplona.agents.PermissionMode
import com.vitorpamplona.agents.TranscriptEntry
import com.vitorpamplona.amethyst.commons.claudecode.containers.AgentContainers
import com.vitorpamplona.amethyst.commons.claudecode.containers.ContainerLaunch
import com.vitorpamplona.amethyst.commons.claudecode.containers.SetupFailedException
import com.vitorpamplona.amethyst.commons.claudecode.containers.SetupState
import com.vitorpamplona.amethyst.commons.devices.DeviceToolServer
import com.vitorpamplona.amethyst.commons.devices.Devices
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentPolicy
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentReviews
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentRole
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitWorkItem
import com.vitorpamplona.amethyst.commons.util.appDataDir
import com.vitorpamplona.amethyst.commons.util.deleteRecursivelyQuietly
import com.vitorpamplona.claudecode.ClaudeBackend
import com.vitorpamplona.claudecode.session.ClaudeSessionStore
import com.vitorpamplona.codex.CodexBackend
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** A row of the session list: a saved session, a chat open in this app, or both. */
@Immutable
data class ClaudeSessionRow(
    /** What to open: the chat's key in [ClaudeCodeService]. */
    val key: String,
    val sessionId: String?,
    val title: String,
    val lastPrompt: String?,
    val cwd: String?,
    val gitBranch: String?,
    val lastModified: Long,
    /** Set while the chat is open in this app. */
    val appStatus: ChatStatus?,
    /** Set while another Claude Code process (a terminal) has the session open. */
    val openElsewhere: AgentLiveSession?,
    /** The repository (or folder) the session belongs to, worktrees included: the list's sections. */
    val project: String,
    /** Which agent the session is with ([AgentBackend.id]) and its name. */
    val agentId: String = "",
    val agentName: String = "",
    /** Its folder is gone (a removed worktree): kept for its history, out of the way. */
    val archived: Boolean = false,
    /** The workspace of fresh clones the session works in, when it has one. */
    val workspace: AgentWorkspace? = null,
    /** The user archived it (rather than its folder being gone): it can be brought back. */
    val userArchived: Boolean = false,
    /** The disk its workspace's clones use, once measured. */
    val workspaceSize: Long? = null,
    /** Its last turn here ended while the user wasn't looking: the agent waits for them. */
    val unseenFinish: Boolean = false,
    /** Its last turn here ended in an error. */
    val lastTurnFailed: Boolean = false,
    /** It waits on the user's answers to its questions ([ChatState.isAsking]). */
    val asking: Boolean = false,
    /** How many tasks its agent still runs in the background ([ChatState.backgroundTasks]). */
    val backgroundTasks: Int = 0,
) {
    /** The agent waits on the user: for an approval, or to read how its turn ended. */
    val needsYou: Boolean get() = needsUser(appStatus, unseenFinish, backgroundTasks)
}

/** A chat that wants the user: it waits on an approval, or its turn ended. */
@Immutable
data class ChatAttention(
    val key: String,
    val title: String,
    val kind: Kind,
    /** The agent, as a sentence names it ("Codex finished"). */
    val agent: String = "Claude",
) {
    enum class Kind {
        NEEDS_APPROVAL,

        /** The agent asked the user questions. */
        ASKS,
        FINISHED,

        /** The agent asked the user to open a pull request ([PublishToolServer]). */
        REQUESTS_PUBLISH,
    }
}

/** What a folder is part of: a NIP-34 repository, a git repository, or just itself. */
@Immutable
data class ProjectInfo(
    val name: String,
    val repo: NostrRepoRef?,
)

/**
 * The mode a workstream runs in: Claude's Auto; Codex, which has none, works freely inside its sandbox
 * and asks only to leave it. A workstream's clones are its own and pushes are blocked, so neither asks
 * about edits in them.
 */
fun workstreamModeOf(modes: List<PermissionMode>): PermissionMode =
    when {
        PermissionMode.AUTO in modes -> PermissionMode.AUTO
        PermissionMode.ACCEPT_EDITS in modes -> PermissionMode.ACCEPT_EDITS
        else -> PermissionMode.DEFAULT
    }

/**
 * The mode a container workstream's agent starts in: it can do anything inside the container and
 * nothing outside it, so nothing needs asking, as on Claude Code on the web.
 */
fun containerModeOf(agent: AgentBackend): PermissionMode =
    // Claude Code keeps bypass off its picker on this computer, but takes it at start: inside a container it is the web's mode.
    if (agent.id == ClaudeBackend.ID || PermissionMode.BYPASS in agent.capabilities.modes) PermissionMode.BYPASS else workstreamModeOf(agent.capabilities.modes)

/**
 * Claude Code on this computer: the sessions it saved and the chats open in the app. One per
 * process ([shared]), so the chats outlive the screens that show them.
 */
class ClaudeCodeService(
    /** The agents the chats can talk to; the first is the default. */
    val backends: List<AgentBackend> = listOf(ClaudeBackend(ClaudeSessionStore(indexFile = File(appDataDir, SESSION_INDEX_FILE))), CodexBackend()),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    /** Each session's own clones of a group of repositories. */
    val agentWorkspaces: AgentWorkspaces = AgentWorkspaces(),
    /** Where the settings assistant's sessions run: a folder of its own, so a session saved there is the assistant's. */
    val assistantDir: File = File(appDataDir, ASSISTANT_FOLDER),
    /** The assistant on the user's own AI key, for when no agent program here can run it. */
    val online: OnlineAgentBackend = OnlineAgentBackend(OnlineSessionStore(File(appDataDir, ONLINE_SESSIONS_FOLDER).toOkioPath())),
    /** Whether coding chats get the Android device tools: when an Android SDK is installed here. */
    private val deviceTools: Boolean = Devices.supported,
    /** The containers workstreams run in, when the user picks one for a new workstream. */
    val agentContainers: AgentContainers =
        AgentContainers(agentWorkspaces.root, mirrorOf = { url -> runBlocking { agentWorkspaces.refreshMirror(url) } }),
    /** Stops the emulators and simulators an owner ([deviceOwner]) started. */
    private val releaseDevices: (owner: String) -> Unit = { Devices.shared.releaseOwner(it) },
) {
    /** Every agent whose sessions the list shows: the coding agents, and the assistant's online one. */
    private val allAgents: List<AgentBackend> get() = backends + online

    constructor(
        backend: AgentBackend,
        scope: CoroutineScope,
        agentWorkspaces: AgentWorkspaces,
        releaseDevices: (owner: String) -> Unit = {},
    ) : this(listOf(backend), scope, agentWorkspaces, deviceTools = false, releaseDevices = releaseDevices)

    /** The default agent: Claude Code. */
    val backend: AgentBackend get() = backends.first()

    /** Which agent saved each session, as of the last [refresh]. */
    private val owners = ConcurrentHashMap<String, AgentBackend>()

    private fun backendOf(sessionId: String?): AgentBackend = sessionId?.let { owners[it] } ?: backend

    fun backend(id: String): AgentBackend? = allAgents.firstOrNull { it.id == id }

    /** How much of each agent's plan is used, fed by every chat and read anew on demand. */
    val planUsage: PlanUsageStore = PlanUsageStore(scope)

    /** Reads the plan usage of the installed coding agents, unless it was read within the last minute. */
    fun refreshPlanUsage(force: Boolean = false) = planUsage.refresh(installed.value, force)

    private val _installed = MutableStateFlow<List<AgentBackend>>(emptyList())

    /** The agents installed on this computer, as of the last [refresh]. */
    val installed: StateFlow<List<AgentBackend>> = _installed.asStateFlow()

    /** The item of each workstream whose chat is open while its clones are made, by folder. */
    private val pendingItems = ConcurrentHashMap<String, GitWorkItem>()

    private val chats = MutableStateFlow<Map<String, ClaudeChat>>(emptyMap())
    private val watchers = ConcurrentHashMap<String, Job>()
    private val saved = MutableStateFlow<List<AgentSessionInfo>>(emptyList())
    private val elsewhere = MutableStateFlow<Map<String, AgentLiveSession>>(emptyMap())

    /** Session folders that are gone, checked on each [refresh] rather than on every list rebuild. */
    @Volatile
    private var goneFolders: Set<String> = emptySet()

    private val _rows = MutableStateFlow<List<ClaudeSessionRow>>(emptyList())

    /** Every session, newest first. Call [refresh] to re-read the disk. */
    val rows: StateFlow<List<ClaudeSessionRow>> = _rows.asStateFlow()

    private val projects = ConcurrentHashMap<String, ProjectInfo>()

    private val _attention = MutableSharedFlow<ChatAttention>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Chats asking for the user, as it happens: what an OS notification tells them about. */
    val attention: SharedFlow<ChatAttention> = _attention.asSharedFlow()

    private val _needsYou = MutableStateFlow(0)

    /** How many chats wait on the user right now: on an approval, or with a turn they haven't seen end. */
    val needsYou: StateFlow<Int> = _needsYou.asStateFlow()

    /**
     * [item]'s brief, with its link and text when the cache holds it: the first message only points
     * to the item, so the agent reads what it says here.
     */
    private fun itemBrief(item: GitWorkItem): String {
        val note = LocalCache.getNoteIfExists(item.id)
        return GitItemBriefs.brief(item, link = note?.toNostrUri(), content = note?.event?.content)
    }

    private fun projectOf(cwd: String?): String = cwd?.let { projects[it]?.name ?: folderProject(File(it)) } ?: ""

    /**
     * A folder's project when git can't say (it was removed): for the app's own worktrees,
     * `<repo>-worktrees/<branch>`, the repository; else the folder's name.
     */
    private fun folderProject(dir: File): String =
        dir.absoluteFile.parentFile
            ?.name
            ?.removeSuffix(WORKTREES_SUFFIX)
            ?.takeIf {
                dir.absoluteFile.parentFile.name
                    .endsWith(WORKTREES_SUFFIX) && it.isNotEmpty()
            }
            ?: dir.name.ifEmpty { dir.path }

    /**
     * The project of a folder: its nostr repository's name, or the name of the main checkout
     * its worktree belongs to, or the folder's own name. Null when the folder doesn't exist.
     */
    private fun computeProject(cwd: String): ProjectInfo? {
        val dir = File(cwd)
        // Not cached: a worktree removed now may be made again, in a repository.
        if (!dir.isDirectory) return null
        val common = GitWorkspace.git(dir, "rev-parse", "--path-format=absolute", "--git-common-dir")?.trim()
        val mainCheckout = common?.let { File(it).parentFile }
        val branch = GitWorkspace.git(dir, "branch", "--show-current")?.trim()?.takeIf { it.isNotEmpty() }
        val repo =
            branch?.let { NostrRepoRef.fromConfig(GitWorkspace.git(dir, "config", "--get", "branch.$it.${GitWorkspace.KEY_REPO}")?.trim()) }
                ?: GitWorkspace.nostrRemoteRepo(dir)
        return ProjectInfo(repo?.identifier ?: mainCheckout?.name ?: dir.name, repo)
    }

    /**
     * The workspaces as of the last [refresh] or change: rows look theirs up without reading the
     * disk. Changed only through [MutableStateFlow.update]: frees, restores and pull request checks
     * change it from several threads, and none may undo another's change.
     */
    private val workspacesState = MutableStateFlow<List<AgentWorkspace>>(emptyList())

    /** Workstreams whose clones live in a container, bound once so the app's git finds them there. */
    private val boundContainers = ConcurrentHashMap.newKeySet<String>()

    private fun bindContainers(list: List<AgentWorkspace>) {
        list.forEach { ws -> ws.container?.let { if (boundContainers.add(ws.id)) agentContainers.bind(File(ws.dir), it) } }
        if (list.any { it.container != null }) watchIdleContainers()
    }

    init {
        // Codex threads that ran in a container are saved in its workstream's Codex home: listed beside the host's.
        backends.filterIsInstance<CodexBackend>().forEach { codex ->
            codex.otherHomes = { workspacesState.value.filter { it.container != null }.map { agentContainers.codexHomeOf(it.id) } }
        }
    }

    /** When a chat last worked in each container workstream, by its id. */
    private val containerActivity = ConcurrentHashMap<String, Long>()

    /** Container workstreams whose setup script is running: busy, though no chat is. */
    private val settingUp = ConcurrentHashMap.newKeySet<String>()

    /** Whether anything of the app's runs in [workspace]'s container: a chat's turn, its setup, a build gate. */
    private fun containerBusy(workspace: AgentWorkspace): Boolean = isBusy(workspace) || setupOrBuildRunning(workspace)

    /** Whether [workspace]'s environment setup or a build gate in it runs now: work no chat's status shows. */
    private fun setupOrBuildRunning(workspace: AgentWorkspace): Boolean {
        if (workspace.id in settingUp) return true
        val running = gates.values.filter { it.stateNow() is GateState.Running }
        if (running.isEmpty()) return false
        // A gate's root is a real path ([buildGateAt]): the workstream's folder is compared as one too.
        val dir =
            try {
                File(workspace.dir).canonicalPath
            } catch (_: IOException) {
                workspace.dir
            }
        return running.any { gate ->
            val path = gate.root.path
            path == dir || path.startsWith(dir + File.separator)
        }
    }

    @Volatile
    private var idleWatch: Job? = null

    /**
     * Stops a container workstream's container once none of its chats has worked for
     * [CONTAINER_IDLE_MS], as the web pauses an idle VM: its files stay in the volume, and the next
     * message starts it again ([containerFor]). What it ran in the background ends.
     */
    private fun watchIdleContainers() {
        if (idleWatch?.isActive == true) return
        idleWatch =
            scope.launch(Dispatchers.IO) {
                while (true) {
                    delay(IDLE_CHECK_MS)
                    val now = System.currentTimeMillis()
                    workspacesState.value.filter { it.container != null }.forEach { ws ->
                        if (containerBusy(ws)) {
                            containerActivity[ws.id] = now
                            return@forEach
                        }
                        val last = containerActivity.getOrPut(ws.id) { now }
                        if (now - last < CONTAINER_IDLE_MS) return@forEach
                        if (stopContainer(ws)) Log.d(TAG) { "Stopped the idle container of ${ws.id}" }
                    }
                }
            }
    }

    /**
     * Stops [workspace]'s container, its files kept in the volume: what it ran goes with it, the
     * displays desktop apps drew on included. Idle chats end first, so their next message starts
     * the agent and the container again. Whether it stopped. Blocking.
     */
    private fun stopContainer(workspace: AgentWorkspace): Boolean {
        val name = workspace.container?.name ?: return false
        val runtime = agentContainers.runtime() ?: return false
        if (runtime.state(name) != "running") return false
        chatsIn(workspace).forEach { it.close() }
        val result = runtime.stop(name)
        if (!result.ok) Log.w(TAG) { "Could not stop the container of ${workspace.id}: ${result.output.trim()}" }
        return result.ok
    }

    /**
     * The container a chat in [dir] starts its agent in, started when it was stopped; null for a
     * folder whose files are on this computer.
     */
    private suspend fun containerFor(dir: File): ContainerLaunch? {
        val workspace = agentWorkspaces.of(dir) ?: return null
        val container = workspace.container ?: return null
        containerActivity[workspace.id] = System.currentTimeMillis()
        watchIdleContainers()
        if (container.setup == SetupState.FAILED) throw SetupFailedException(agentContainers.setupLog(workspace.id))
        agentContainers.ensureRunning(workspace)
        return ContainerLaunch(
            exec = agentContainers.execTarget(container),
            clones = workspace.repos.map { File(workspace.dir, it.name) },
            environment = agentContainers.execEnvironment(workspace),
        )
    }

    private val knownWorkspaces: List<AgentWorkspace> get() = workspacesState.value

    /** Puts [updated] in place of the workspace of its id. */
    private fun replaceWorkspace(updated: AgentWorkspace) = workspacesState.update { list -> list.map { if (it.id == updated.id) updated else it } }

    /** The workstream [cwd] is in, as of the last refresh or change; for screens, which must not read the disk. */
    fun workspaceAt(cwd: String?): AgentWorkspace? = workspaceOf(cwd)

    private fun workspaceOf(cwd: String?): AgentWorkspace? {
        cwd ?: return null
        val path = File(cwd).absoluteFile.normalize().path
        return knownWorkspaces.firstOrNull { path == it.dir || path.startsWith(it.dir + File.separator) }
    }

    /** When each workspace's pull requests were last asked of GitHub, by its id. */
    private val prCheckedAt = ConcurrentHashMap<String, Long>()

    @Volatile
    private var prCheck: Job? = null

    /**
     * Asks GitHub, now and then, about the pull requests of the workspaces whose branch went to
     * their remote: so a merged one shows as merged in the list. In the background; never blocks.
     */
    private fun checkPullRequests() {
        if (prCheck?.isActive == true) return
        val now = System.currentTimeMillis()
        // A workspace whose every pull request is merged or closed has nothing more to learn.
        val due =
            knownWorkspaces.filter { ws ->
                now - (prCheckedAt[ws.id] ?: 0L) > PR_CHECK_MS && !ws.repos.all { ws.pullRequests[it.name]?.isOpen == false }
            }
        if (due.isEmpty()) return
        prCheck =
            scope.launch {
                val gh = GitHubPullRequests.find()
                var changed = false
                due.forEach { workspace ->
                    prCheckedAt[workspace.id] = System.currentTimeMillis()
                    workspace.repos.forEach { repo ->
                        val saved = workspace.pullRequests[repo.name]
                        // A Nostr proposal's state is its latest status, read from its repository's relays.
                        if (saved != null && NostrProposalPublisher.isNostr(saved.url)) {
                            if (saved.isOpen) {
                                val now = nostrProposals.state(saved.url, nostrRepoOf(File(workspace.dir, repo.name), repo))
                                if (now != null && now.state != saved.state) {
                                    recordPullRequest(workspace.id, repo.name, now, notify = false)
                                    changed = true
                                }
                            }
                            return@forEach
                        }
                        gh ?: return@forEach
                        // Only GitHub has pull requests to ask `gh` about.
                        val upstream = GitHubPullRequests.gitHubRepo(repo.url) ?: return@forEach
                        val clone = File(workspace.dir, repo.name)
                        // A freed workstream has no clone: `gh` runs in its folder, and asks by URL or by repository.
                        val dir = if (clone.isDirectory) clone else File(workspace.dir)
                        // A branch never pushed has no pull request to look for.
                        val pushed = saved != null || withContext(Dispatchers.IO) { GitWorkspace.git(clone, "rev-parse", "--verify", "--quiet", "refs/remotes/origin/${repo.branch}") } != null
                        if (pushed && saved?.isOpen != false) {
                            val pr = GitHubPullRequests.state(dir, repo.branch, gh, upstream, knownUrl = saved?.url)
                            // No answer is not "no pull request": gh may be offline. Keep what was seen.
                            if (pr != null && (saved?.state != pr.state || saved.url != pr.url || saved.isDraft != pr.isDraft)) {
                                recordPullRequest(workspace.id, repo.name, pr, notify = false)
                                changed = true
                            }
                        }
                    }
                }
                if (changed) rebuildRows()
            }
    }

    /**
     * Saves what the agent asked to publish from [repo] in workspace [id], or clears it (null) once
     * the user opened or dismissed it: the list and the Pull requests screen show it.
     */
    fun recordPublishRequest(
        id: String,
        repo: String,
        request: PublishRequest?,
    ) {
        val updated = agentWorkspaces.recordPublishRequest(id, repo, request) ?: return
        replaceWorkspace(updated)
        rebuildRows()
    }

    /** Saves what GitHub said about [repo]'s pull request in workspace [id], for the list's badge. */
    fun recordPullRequest(
        id: String,
        repo: String,
        pr: PullRequestInfo?,
        notify: Boolean = true,
    ) {
        val updated = agentWorkspaces.recordPullRequest(id, repo, pr) ?: return
        replaceWorkspace(updated)
        if (notify) rebuildRows()
    }

    /**
     * Ends the chats working in [workspace] and removes its clones and record; the mirrors stay.
     * The sessions' histories stay too, listed with the archived ones.
     */
    suspend fun deleteWorkspace(
        workspace: AgentWorkspace,
        /** False when the caller removes several and refreshes once after. */
        thenRefresh: Boolean = true,
    ) {
        val inside =
            chats.value.values.filter { chat ->
                val path = File(chat.state.value.cwd).absoluteFile.normalize().path
                path == workspace.dir || path.startsWith(workspace.dir + File.separator)
            }
        // Waits for the processes to exit: not on the main thread.
        withContext(Dispatchers.IO) { inside.forEach { it.kill() } }
        inside.forEach { chat ->
            watchers.remove(chat.key)?.cancel()
            chats.update { it - chat.key }
        }
        recountNeedsYou()
        // Its clones are in the container's volume: they go with it.
        workspace.container?.let { agentContainers.remove(File(workspace.dir), it) }
        agentWorkspaces.delete(workspace)
        workspacesState.update { list -> list.filter { it.id != workspace.id } }
        // Its emulator copies held only its work.
        releaseDevices(workspace.id)
        if (thenRefresh) refresh()
    }

    /** The agent to offer first for a new session: the one the last session started with, if installed. */
    fun preferredAgent(): AgentBackend? {
        val installed = _installed.value
        return agentWorkspaces.lastAgent?.let { id -> installed.firstOrNull { it.id == id } } ?: installed.firstOrNull()
    }

    private fun rememberAgent(agent: AgentBackend) {
        if (agentWorkspaces.lastAgent != agent.id) agentWorkspaces.lastAgent = agent.id
    }

    private val _preferences = MutableStateFlow(AgentPreferences())

    /** The user's choices about workspaces, as last read or changed. */
    val preferences: StateFlow<AgentPreferences> = _preferences.asStateFlow()

    /** Turns the automatic cleanup of finished workspaces on or off. */
    fun setAutoCleanup(on: Boolean) {
        savePreferences { it.copy(autoCleanup = on) }
    }

    /** Saves what agents do by themselves in [policy]'s repository; a policy that does nothing is removed. */
    fun setGitPolicy(policy: GitAgentPolicy) {
        savePreferences { prefs ->
            prefs.copy(gitPolicies = if (policy.isActive) prefs.gitPolicies + (policy.repository to policy) else prefs.gitPolicies - policy.repository)
        }
    }

    fun removeGitPolicy(repository: String) {
        savePreferences { it.copy(gitPolicies = it.gitPolicies - repository) }
    }

    /**
     * Saves [change] to the preferences and shows it, as one step: two changes at once (archives on
     * the service's scope, a push scope) would otherwise publish an older copy last.
     */
    private fun savePreferences(change: (AgentPreferences) -> AgentPreferences): AgentPreferences = synchronized(agentWorkspaces) { agentWorkspaces.updatePreferences(change).also { _preferences.value = it } }

    /** The disk each workspace's clones use, by its id, and when that was measured. */
    private val workspaceSizes = ConcurrentHashMap<String, Pair<Long, Long>>()

    @Volatile
    private var sizing: Job? = null

    /** Measures the workspaces whose size is unknown or old, in the background, then shows it. */
    private fun measureWorkspaces(force: Boolean = false) {
        if (sizing?.isActive == true) return
        val now = System.currentTimeMillis()
        val due = knownWorkspaces.filter { force || now - (workspaceSizes[it.id]?.second ?: 0L) > SIZE_CHECK_MS }
        if (due.isEmpty()) return
        sizing =
            scope.launch {
                due.forEach { workspaceSizes[it.id] = agentWorkspaces.sizeOf(it) to System.currentTimeMillis() }
                rebuildRows()
            }
    }

    /** The disk [workspace]'s clones use, measured now. */
    suspend fun measure(workspace: AgentWorkspace): Long = agentWorkspaces.sizeOf(workspace).also { workspaceSizes[workspace.id] = it to System.currentTimeMillis() }

    /** The workspaces whose work is done: every pull request merged or closed. */
    fun finishedWorkspaces(): List<AgentWorkspace> = knownWorkspaces.filter { it.finishedAt != null }

    /** The chats open in [workspace]'s folder. */
    private fun chatsIn(workspace: AgentWorkspace): List<ClaudeChat> =
        chats.value.values.filter { chat ->
            val path = File(chat.state.value.cwd).absoluteFile.normalize().path
            path == workspace.dir || path.startsWith(workspace.dir + File.separator)
        }

    /** Whether a chat is busy in [workspace]: it must not be removed under the agent. */
    private fun isBusy(workspace: AgentWorkspace): Boolean = chatsIn(workspace).any { it.state.value.isBusy }

    /** One free or restore at a time per workstream, by its id: neither runs under the other. */
    private val workspaceLocks = ConcurrentHashMap<String, Mutex>()

    private fun lockOf(workspace: AgentWorkspace): Mutex = workspaceLocks.getOrPut(workspace.id) { Mutex() }

    /** [workspace] as last saved or changed here: a screen may hold an older copy. */
    private fun latest(workspace: AgentWorkspace): AgentWorkspace = knownWorkspaces.firstOrNull { it.id == workspace.id } ?: workspace

    /**
     * Frees the clones of [workspaces] that are safe to free ([freeWorkspace]): no busy chat, no
     * work a bundle can't carry. Their sessions are archived; a message to one brings the clones
     * back. Returns those freed.
     */
    suspend fun cleanUp(workspaces: List<AgentWorkspace>): List<AgentWorkspace> {
        val freed = workspaces.filter { !latest(it).isFreed && freeWorkspace(it) }
        if (freed.isNotEmpty()) {
            val ids = freed.mapTo(HashSet()) { it.id }
            archiveLock.withLock {
                val appArchived = preferences.value.archivedSessions
                val toArchive =
                    saved.value
                        .filter { workspaceOf(it.cwd)?.id in ids && !it.archived && it.sessionId !in appArchived }
                        .map { it.sessionId }
                // When: a message the user sent before it is not one that brings the session back.
                val now = System.currentTimeMillis()
                toArchive.forEach { archivedSince[it] = now }
                setArchived(toArchive, archived = true)
            }
            refresh()
        }
        return freed
    }

    /**
     * Gives [workspace]'s disk back ([AgentWorkspaces.free]) unless a chat is busy in it or it
     * holds work only its folder has; then nothing changes, its chats included. Else the idle chats
     * there end first; their next message brings the clones back ([restoreBeforeStart]). Whether
     * it is freed.
     */
    private suspend fun freeWorkspace(workspace: AgentWorkspace): Boolean =
        lockOf(workspace).withLock {
            val current = latest(workspace)
            if (current.isFreed) return@withLock true
            // A container's clones aren't on this computer to free: the container stops when idle instead.
            if (current.container != null) return@withLock false
            // A message sent meanwhile marks its chat busy before it waits for this lock.
            if (isBusy(current) || agentWorkspaces.cannotFree(current)) return@withLock false
            // Idle, each ends at once; the folder they started in stays, only the clones go.
            chatsIn(current).forEach { it.close() }
            try {
                val freed = agentWorkspaces.free(current)
                replaceWorkspace(freed)
                // Idle long enough to give its disk back: its emulator copies go too.
                releaseDevices(freed.id)
                workspaceSizes[freed.id] = 0L to System.currentTimeMillis()
                true
            } catch (e: IOException) {
                // UnsavedWorkException included: work that appeared since the check.
                Log.w(TAG, "Kept the clones of ${current.dir}", e)
                // As the disk has it: a free that failed late may have saved the record as freed.
                val onDisk = withContext(Dispatchers.IO) { agentWorkspaces.get(current.id) }
                onDisk?.let(::replaceWorkspace)
                if (onDisk?.isFreed == true) workspaceSizes.remove(onDisk.id)
                onDisk?.isFreed == true
            }
        }

    /**
     * Adds [url] to [workspace] on the user's word, with push access: a clone on a branch of the
     * workstream's own ([AgentWorkspaces.addRepo]), and every session in the workstream granted
     * its remotes and branch ([PushGuard.extend]). A session that has a scope keeps it saved,
     * and a live one restarts after its running turn, so its next message resumes with the clone
     * as a folder of its own, its instructions, and a guard that lets it push there.
     */
    suspend fun addRepository(
        workspace: AgentWorkspace,
        url: String,
    ): AgentWorkspace =
        scope
            .async(Dispatchers.IO) {
                lockOf(workspace).withLock {
                    val updated = agentWorkspaces.addRepo(latest(workspace), url, RepoCatalog.nostrRepoOf(url.trim()))
                    val repo = updated.repos.last()
                    val clone = File(updated.dir, repo.name)
                    val grant = { scope: PushScope -> PushGuard.extend(scope, clone, repo) }
                    val live = chatsIn(updated)
                    val sessions =
                        (
                            saved.value.filter { workspaceOf(it.cwd)?.id == updated.id }.map { it.sessionId } +
                                live.mapNotNull { it.state.value.sessionId }
                        ).toSet()
                    // Saved first: a chat that restarts reads its scope from memory, else from here.
                    sessions.forEach { id -> pushScopeStore.load(id)?.let { pushScopeStore.save(id, grant(it)) } }
                    live.forEach { it.regrantPush(grant) }
                    // In a container, the GitHub proxy is what lets the new repository through.
                    if (updated.container != null) agentContainers.grant(updated)
                    replaceWorkspace(updated)
                    updated
                }
            }.await()
            .also {
                rebuildRows()
                measureWorkspaces()
            }

    /**
     * Makes a freed [workspace]'s clones again ([AgentWorkspaces.restore]), on the service's scope:
     * a screen closed meanwhile doesn't stop it halfway. Under the workstream's lock: a second
     * caller waits for the first, then finds it restored. Throws [IOException] when it can't.
     */
    suspend fun restoreWorkspace(workspace: AgentWorkspace): AgentWorkspace {
        if (!latest(workspace).isFreed && !lockOf(workspace).isLocked) return latest(workspace)
        return scope
            .async(Dispatchers.IO) {
                lockOf(workspace).withLock {
                    val current = latest(workspace)
                    if (!current.isFreed) return@withLock current
                    agentWorkspaces.restore(current).also { restored ->
                        replaceWorkspace(restored)
                        workspaceSizes.remove(restored.id)
                    }
                }
            }.await()
            .also {
                rebuildRows()
                measureWorkspaces()
            }
    }

    /**
     * For a chat in [cwd]: when its workstream is freed, or being freed, brings the clones back
     * before the agent starts, telling [restoring] how many repositories it makes. The chat is
     * already busy, so no new free starts after this looks.
     */
    private suspend fun restoreBeforeStart(
        cwd: File,
        restoring: (Int) -> Unit,
    ) {
        val workspace = workspaceOf(cwd.path) ?: return
        // A free in progress finishes first: then whether the clones are there is known.
        val current = lockOf(workspace).withLock { latest(workspace) }
        if (!current.isFreed) return
        restoring(current.repos.size)
        restoreWorkspace(current)
    }

    @Volatile
    private var lastAutoCleanup = 0L

    /**
     * When the user lets it ([AgentPreferences.autoCleanup]): a day after a workspace's pull
     * requests are all merged or closed, or after the user last brought it back, its clones go
     * ([AgentWorkspace.idleSince]); and mirrors nobody used for long go too. At most once an hour.
     */
    private fun autoCleanup() {
        val now = System.currentTimeMillis()
        if (now - lastAutoCleanup < AUTO_CLEANUP_EVERY_MS) return
        lastAutoCleanup = now
        if (!preferences.value.autoCleanup) return
        val due = dueForCleanup(now)
        scope.launch {
            if (due.isNotEmpty()) {
                val removed = cleanUp(due)
                if (removed.isNotEmpty()) Log.i(TAG) { "Freed ${removed.size} finished workspaces" }
            }
            val mirrors = agentWorkspaces.removeUnusedMirrors()
            if (mirrors > 0) Log.i(TAG) { "Removed $mirrors unused mirrors" }
        }
    }

    /** The workstreams whose clones nobody needed for [CLEANUP_AFTER_MS] as of [now]: what the automatic cleanup frees. */
    internal fun dueForCleanup(now: Long): List<AgentWorkspace> = knownWorkspaces.filter { ws -> !ws.isFreed && idleSince(ws)?.let { now - it > CLEANUP_AFTER_MS } == true }

    /**
     * Since when nobody used [workspace]'s clones: its work done, or brought back
     * ([AgentWorkspace.idleSince]), or a session there last moved, whichever came last. Null while
     * its work isn't done, or a chat there is working now.
     */
    private fun idleSince(workspace: AgentWorkspace): Long? {
        val done = workspace.idleSince ?: return null
        if (isBusy(workspace)) return null
        val lastSession =
            saved.value
                .filter { workspaceOf(it.cwd)?.id == workspace.id }
                .maxOfOrNull { it.lastModified } ?: 0L
        return maxOf(done, lastSession)
    }

    /**
     * Archives the row's session, or brings it back ([setArchived]). The list shows it moved at
     * once; the rest runs on the service's scope, so it goes on when the screen goes away. The last
     * click wins: changes are saved one at a time, and one a newer click overtook isn't saved.
     *
     * Archived, what the session started is stopped once its agent stops working
     * ([cleanUpArchived]). Brought back, it is listed again as it is: its next message starts the
     * agent again, and a freed workstream's clones come back with it. The job does both. A
     * workstream no session is left in is archived on its record ([archiveWorkspace]); null for a
     * chat with no session yet.
     */
    fun archive(
        row: ClaudeSessionRow,
        archived: Boolean,
    ): Job? {
        if (row.sessionId == null && row.key.startsWith(WORKSPACE_KEY)) return archiveWorkspace(row, archived)
        val sessionId = row.sessionId ?: return null
        val request = ArchiveRequest(archived)
        // The newest click's job replaces the last one: a cleanup must not stop what the user is
        // back to. Cancelled before this click shows, so the old job never acts on the new state.
        archiveJobs.remove(sessionId)?.cancel()
        if (archived) archivedSince[sessionId] = System.currentTimeMillis() else archivedSince.remove(sessionId)
        archiving.update { it + (sessionId to request) }
        rebuildRows()
        val job =
            scope.launch {
                var saved = false
                try {
                    saved =
                        archiveLock.withLock {
                            // A newer click came while this one waited: that one saves.
                            if (archiving.value[sessionId] !== request) return@withLock false
                            // The agent's own archive is in what it lists; the app's is in the preferences.
                            if (setArchived(listOf(sessionId), archived)) refresh()
                            // Its workstream's record follows, so the archive outlives the sessions.
                            withContext(Dispatchers.IO) { recordWorkspaceArchives() }
                            true
                        }
                } catch (e: IOException) {
                    Log.w(TAG, "Could not archive the session", e)
                } finally {
                    archiving.update { if (it[sessionId] === request) it - sessionId else it }
                    rebuildRows()
                }
                if (saved && archived) cleanUpArchived(row, sessionId)
            }
        archiveJobs[sessionId] = job
        job.invokeOnCompletion { archiveJobs.remove(sessionId, job) }
        return job
    }

    /** One archive or unarchive click: compared by identity, so a newer click of the same value is another one. */
    private class ArchiveRequest(
        val archived: Boolean,
    )

    /** Sessions archived or brought back whose change isn't saved yet: the list shows them moved already. */
    private val archiving = MutableStateFlow<Map<String, ArchiveRequest>>(emptyMap())

    /** The archive job of each session, cleanup included, by its id. */
    private val archiveJobs = ConcurrentHashMap<String, Job>()

    /** One archive change saved at a time: the agent's archive and the preferences see them in click order. */
    private val archiveLock = Mutex()

    /** When each session was archived in this run: a message sent to it since brings the user back to it. */
    private val archivedSince = ConcurrentHashMap<String, Long>()

    /** When this service started: a session archived before then was archived before any message of this run. */
    private val startedAt = System.currentTimeMillis()

    /** Whether [sessionId] is archived now, a change not saved yet included. */
    private fun isArchivedNow(
        sessionId: String,
        saved: Set<String> = archivedSessionIds(),
    ): Boolean = archiving.value[sessionId]?.archived ?: (sessionId in saved)

    /** The sessions archived as saved: by their agent, or by the app. */
    private fun archivedSessionIds(): Set<String> =
        saved.value
            .filter { it.archived }
            .mapTo(HashSet(preferences.value.archivedSessions)) { it.sessionId }

    /**
     * Stops what [sessionId] started, once its agent stops working: its process and the background
     * tasks it ran, then the emulators and simulators it started. In a workstream those are
     * shared by its sessions, so they stop only once every one of them is archived and idle, with
     * the workstream's container (its displays and processes go with it) and, when the user lets
     * the app give disk back on its own ([AgentPreferences.autoCleanup]), its clones
     * ([freeWorkspace]). A session the user goes back to (a message, or brought back) keeps it all.
     */
    private suspend fun cleanUpArchived(
        row: ClaudeSessionRow,
        sessionId: String,
    ) {
        val chat = chats.value[row.key]
        if (chat != null && !stopArchived(chat, sessionId)) return
        // A chat outside a workstream owns its copies ([deviceOwner]).
        releaseDevices(row.key)
        // The folder the chat screen named the owner by: the saved one may be the same folder by
        // another path (macOS saves /tmp as /private/tmp).
        val workspace = workspaceOf(chat?.state?.value?.cwd) ?: workspaceOf(row.cwd) ?: return
        if (!everySessionArchived(workspace) || !stopEveryChatIn(workspace)) return
        // A setup script or a build gate runs to its end first: stopping the container would cut it.
        while (setupOrBuildRunning(workspace)) delay(ARCHIVE_CLEANUP_POLL_MS)
        // The wait may have been long: a message sent meanwhile to an archived chat restarted it.
        if (!everySessionArchived(workspace) || !stopEveryChatIn(workspace)) return
        releaseDevices(workspace.id)
        if (workspace.container != null) {
            withContext(Dispatchers.IO) { stopContainer(workspace) }
        } else if (preferences.value.autoCleanup && freeWorkspace(workspace)) {
            rebuildRows()
        }
    }

    /**
     * Archives a workstream no session is left in, or brings it back: its record is all that holds
     * it ([AgentWorkspace.archivedAt]). The list shows it moved at once; the record is saved on the
     * service's scope.
     */
    private fun archiveWorkspace(
        row: ClaudeSessionRow,
        archived: Boolean,
    ): Job? {
        val workspace = row.workspace?.let(::latest) ?: return null
        replaceWorkspace(workspace.copy(archivedAt = if (archived) workspace.archivedAt ?: System.currentTimeMillis() else null))
        rebuildRows()
        return scope.launch {
            try {
                withContext(Dispatchers.IO) { agentWorkspaces.recordArchived(workspace.id, archived) }?.let(::replaceWorkspace)
            } catch (e: IOException) {
                Log.w(TAG, "Could not archive the workstream", e)
            }
            rebuildRows()
        }
    }

    /**
     * Records on each workstream whether every session in it is archived. One no session is left
     * in keeps what its record says: its agent deleted the old ones (Claude Code after 30 days),
     * and the record is what keeps an archived workstream from coming back as a new one. A chat
     * starting a session there brings it back. Reads and writes the records: off the main thread.
     */
    private fun recordWorkspaceArchives() =
        synchronized(workspaceArchiveLock) {
            val archivedIds = archivedSessionIds()
            val sessionsOf = saved.value.groupBy({ workspaceOf(it.cwd)?.id }, { it.sessionId })
            knownWorkspaces.forEach { workspace ->
                val chats = chatsIn(workspace)
                val starting = chats.any { it.state.value.sessionId == null && it.state.value.isBusy }
                val ids = sessionsOf[workspace.id].orEmpty() + chats.mapNotNull { it.state.value.sessionId }
                if (ids.isEmpty() && !starting) return@forEach
                val archived = !starting && ids.all { isArchivedNow(it, archivedIds) }
                if (archived == (workspace.archivedAt != null)) return@forEach
                try {
                    agentWorkspaces.recordArchived(workspace.id, archived)?.let(::replaceWorkspace)
                } catch (e: IOException) {
                    Log.w(TAG, "Could not record the archive of ${workspace.id}", e)
                }
            }
        }

    /** One [recordWorkspaceArchives] at a time: a refresh and an archive click both run it. */
    private val workspaceArchiveLock = Any()

    /**
     * Stops each chat in [workspace], every one archived, once idle; false when one is one the user
     * went back to, or one with no session yet still works.
     */
    private suspend fun stopEveryChatIn(workspace: AgentWorkspace): Boolean {
        for (other in chatsIn(workspace)) {
            val otherId = other.state.value.sessionId
            if (otherId == null) {
                if (other.state.value.isBusy) return false
            } else if (!stopArchived(other, otherId)) {
                return false
            }
        }
        return true
    }

    /** Stops [chat] of archived [sessionId] once idle ([ClaudeChat.stopWhenIdle]); false when the user went back to it. */
    private suspend fun stopArchived(
        chat: ClaudeChat,
        sessionId: String,
    ): Boolean {
        if (!isArchivedNow(sessionId)) return false
        return chat.stopWhenIdle(archivedSince[sessionId] ?: startedAt) { isArchivedNow(sessionId) }
    }

    /**
     * Archives [sessionIds], or brings them back: with each agent's own archive when it keeps one,
     * else with the app's. Whether an agent's own archive took any, which only a [refresh] shows.
     */
    private suspend fun setArchived(
        sessionIds: Collection<String>,
        archived: Boolean,
    ): Boolean {
        var byAgent = false
        val appSide =
            sessionIds.filterNot { id ->
                val agent = backendOf(id)
                (agent.capabilities.archive && withContext(Dispatchers.IO) { agent.archive(id, archived) }).also { if (it) byAgent = true }
            }
        if (appSide.isNotEmpty()) {
            withContext(Dispatchers.IO) {
                savePreferences { prefs ->
                    prefs.copy(archivedSessions = if (archived) prefs.archivedSessions + appSide else prefs.archivedSessions - appSide.toSet())
                }
            }
        }
        return byAgent
    }

    /**
     * Whether every session in [workspace] is archived: each saved one, and each chat open there.
     * A chat that never started a session counts unless it is starting one.
     */
    private fun everySessionArchived(workspace: AgentWorkspace): Boolean {
        val archivedIds = archivedSessionIds()
        return saved.value.filter { workspaceOf(it.cwd)?.id == workspace.id }.all { isArchivedNow(it.sessionId, archivedIds) } &&
            chatsIn(workspace).all { chat ->
                chat.state.value.sessionId
                    ?.let { isArchivedNow(it, archivedIds) } ?: !chat.state.value.isBusy
            }
    }

    private val _executable = MutableStateFlow<File?>(null)

    /** The `claude` the chats run, or null when it isn't installed (or not found yet). */
    val executable: StateFlow<File?> = _executable.asStateFlow()

    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    /** Re-reads the saved sessions and which ones are open elsewhere. */
    suspend fun refresh() {
        withContext(Dispatchers.IO) {
            val found = backends.filter { it.executable() != null }
            _installed.value = found
            _executable.value = found.firstNotNullOfOrNull { it.executable() }
            // Every agent: Claude's saved sessions are files, readable even without `claude`.
            saved.value =
                allAgents
                    .flatMap { agent ->
                        try {
                            agent.listSessions().onEach { owners[it.sessionId] = agent }
                        } catch (e: IOException) {
                            Log.w(TAG, "Could not list ${agent.displayName} sessions", e)
                            emptyList()
                        }
                    }.sortedByDescending { it.lastModified }
                    // One entry per session: an agent can list one twice (Codex lists live and
                    // archived threads apart, and each workstream container's home besides its own).
                    .distinctBy { it.sessionId }
            goneFolders =
                saved.value
                    .mapNotNull { it.cwd }
                    .distinct()
                    .filterTo(HashSet()) { !File(it).isDirectory }
            (saved.value.mapNotNull { it.cwd } + chats.value.values.map { it.state.value.cwd })
                .distinct()
                .filter { !projects.containsKey(it) }
                .forEach { cwd -> computeProject(cwd)?.let { projects[cwd] = it } }
            elsewhere.value = liveSessions()
            workspacesState.value = agentWorkspaces.list().also(::bindContainers)
            // Read and shown as one step with [savePreferences]: a save meanwhile isn't hidden by this older copy.
            synchronized(agentWorkspaces) { _preferences.value = agentWorkspaces.preferences() }
            // Before the agent deletes old sessions: an archived workstream must stay archived without them.
            recordWorkspaceArchives()
            // Off the UI thread too: the list's screen calls this as it opens and every few seconds
            // after, and building the rows walks every session against every workspace. Loaded
            // only once they are built, so the list never shows "no sessions" in between.
            rebuildRows()
            _loaded.value = true
            checkPullRequests()
            measureWorkspaces()
            autoCleanup()
        }
    }

    fun refreshInBackground() {
        scope.launch { refresh() }
    }

    /** The session a row's [key] names: a session a chat cleared away from carries [CLEARED_KEY]. */
    private fun sessionOf(key: String): String = key.removePrefix(CLEARED_KEY)

    /** The chat for [key]: an open one, or a saved session opened from its file. */
    fun chat(key: String): ClaudeChat? {
        chats.value[key]?.let { return it }
        if (key.startsWith(WORKSPACE_KEY)) return workspaceChat(key)
        val sessionId = sessionOf(key)
        // A session a chat cleared away from opens on its own, never as the chat that left it.
        if (sessionId == key) {
            chats.value.values
                .firstOrNull { it.state.value.sessionId == key }
                ?.let { return it }
        }
        val info =
            saved.value.firstOrNull { it.sessionId == sessionId }
                ?: allAgents.firstNotNullOfOrNull { agent -> agent.session(sessionId)?.also { owners[it.sessionId] = agent } }
                ?: return null
        // A folder that is gone stays the chat's folder: the history reads, and the chat refuses
        // to start rather than resume in some other folder. A session that never named one shows
        // the home folder, and refuses the same way.
        // The assistant's session reopens as the assistant: its tools, and none of the coding ones.
        if (isAssistantFolder(info.cwd)) return openAssistant(key, info.sessionId, info.title)
        val cwd = info.cwd?.let { File(it) }
        return open(
            key,
            info.sessionId,
            cwd ?: File(System.getProperty("user.home")),
            info.title,
            savedModeOf(info.sessionId),
            null,
            agent = backendOf(info.sessionId),
            folderKnown = cwd != null,
        )
    }

    /**
     * A chat for a workspace whose session never started (no message was sent before the app
     * closed): the one open in it, or a new one with the agent it was made for.
     */
    private fun workspaceChat(key: String): ClaudeChat? {
        val workspace = knownWorkspaces.firstOrNull { WORKSPACE_KEY + it.id == key } ?: return null
        chats.value.values
            .firstOrNull { it.state.value.cwd == workspace.dir }
            ?.let { return it }
        val agent = workspace.agentId?.let { backend(it) } ?: backend
        // Hands-off, as when it was made: its clones are its own.
        return newChat(File(workspace.dir), workstreamModeOf(agent.capabilities.modes), title = workspace.title, agent = agent)
    }

    /**
     * A new chat in [cwd]; its process starts with the first message. A [title] names the
     * session from the start, instead of its first message.
     */
    fun newChat(
        cwd: File,
        permissionMode: PermissionMode = PermissionMode.DEFAULT,
        model: String? = null,
        title: String? = null,
        agent: AgentBackend = backend,
        folderKnown: Boolean = true,
    ): ClaudeChat {
        rememberAgent(agent)
        return open("new-${UUID.randomUUID()}", null, cwd, title?.trim()?.ifEmpty { null }, permissionMode, model, agent = agent)
    }

    /**
     * A new workstream called [name]: a chat in a folder of its own, open at once, while fresh clones of
     * [urls] are made into it on a new branch each. The agent starts once they are in, in its
     * most hands-off mode ([workstreamModeOf]): the clones are the workstream's alone, and pushes are the user's.
     * With no [name], it is named after [firstMessage] ([nameWorkstream]), which goes out once the clones are in.
     * Throws [IOException] only when the folder can't be made; a failed clone shows in the chat.
     */
    suspend fun newWorkstream(
        urls: List<String>,
        name: String?,
        agent: AgentBackend = backend,
        /** In a container of its own, its clones in the container's volume, instead of on this computer. */
        inContainer: Boolean = false,
        permissionMode: PermissionMode = if (inContainer) containerModeOf(agent) else workstreamModeOf(agent.capabilities.modes),
        /** The container's environment ([AgentEnvironments]); null for Default. */
        environmentId: String? = null,
        /** What the chat says first, sent once the clones are in. */
        firstMessage: FirstMessage? = null,
        /** The issue or pull request it is for, and the agent's role on it. */
        item: GitWorkItem? = null,
        /** For a pull request: the tip its branch starts from. */
        start: ItemStart? = null,
    ): ClaudeChat {
        val clean = urls.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (clean.isEmpty()) throw IOException("No repositories")
        val given = name?.trim()?.ifEmpty { null }
        val named = given ?: firstMessage?.let { nameWorkstream(it.text, agent) }
        val dir = agentWorkspaces.claim(named, clean)
        // The chat opens before its record exists: its item is known by folder until then.
        item?.let { pendingItems[dir.absolutePath] = it }
        // A name the user gave is the chat's too; a made-up one only names the folder and branch,
        // and the chat shows its first message, as every chat with no name of its own does.
        val chat = newChat(dir, permissionMode, title = given, agent = agent)
        // On the service's scope: the workstream keeps cloning while the user reads something else.
        val cloning =
            scope.async(Dispatchers.IO) {
                // A repository Amethyst knows from a NIP-34 announcement can take a proposal back.
                val nostrRepos = clean.mapNotNull { url -> RepoCatalog.nostrRepoOf(url)?.let { url to it } }.toMap()
                val container =
                    if (inContainer) {
                        try {
                            chat.preparing(PrepareStep.CONTAINER)
                            agentContainers.create(dir.name, dir, environmentId) { line -> chat.preparing(PrepareStep.IMAGE, line) }.also { chat.preparing(null) }
                        } catch (e: Throwable) {
                            // Nothing was cloned yet: the folder goes, as a failed clone's does.
                            if (!FileSystem.SYSTEM.deleteRecursivelyQuietly(dir.toOkioPath())) Log.w(TAG) { "Could not remove $dir" }
                            throw e
                        }
                    } else {
                        null
                    }
                if (container != null) boundContainers.add(dir.name)
                val workspace =
                    try {
                        agentWorkspaces.create(clean, named, agentId = agent.id, nostrRepos = nostrRepos, claimed = dir, container = container, item = item, start = start)
                    } catch (e: Throwable) {
                        container?.let { agentContainers.remove(dir, it) }
                        pendingItems.remove(dir.absolutePath)
                        throw e
                    }
                if (container != null) agentContainers.grant(workspace)
                // Offered first next time; only once they cloned, so a mistyped URL isn't.
                agentWorkspaces.saveGroup(RepoGroup(LAST_GROUP, workspace.repos.map { it.url }))
                workspacesState.update { list -> listOf(workspace) + list.filter { it.id != workspace.id } }
                pendingItems.remove(dir.absolutePath)
                rebuildRows()
                if (container?.setup == SetupState.PENDING) setUp(workspace, chat)
            }
        chat.waitFor(cloning, clean.size)
        // After [ClaudeChat.waitFor]: the message shows now and goes out once the clones are in.
        firstMessage?.let { chat.send(it.text, it.images, it.imageFiles) }
        return chat
    }

    /**
     * A name for a workstream that starts with [prompt]: asked of [agent] on its quick model, with no
     * tools and nothing saved, or the prompt's first words when it can't answer in [timeoutMs].
     * Null when neither makes a name (a slash command alone): the folder is then named after its repository.
     */
    suspend fun nameWorkstream(
        prompt: String,
        agent: AgentBackend = backend,
        timeoutMs: Long = NAMING_TIMEOUT_MS,
    ): String? {
        if (prompt.isBlank()) return null
        // A folder of its own, empty: the agent reads nothing there, and Codex's saved copy is listed under it alone.
        val dir = File(agentWorkspaces.root, NAMING_FOLDER)
        val ready = withContext(Dispatchers.IO) { dir.mkdirs() || dir.isDirectory }
        val reply =
            if (ready && agent.executable() != null) {
                val options =
                    AgentStartOptions(
                        cwd = dir,
                        model = agent.capabilities.quickModel,
                        permissionMode = if (PermissionMode.PLAN in agent.capabilities.modes) PermissionMode.PLAN else PermissionMode.DEFAULT,
                        onlyHostTools = true,
                        persist = false,
                    )
                askOnce(agent, options, WorkstreamNames.namingPrompt(prompt), timeoutMs, ownSessionId = null)
            } else {
                if (!ready) Log.w(TAG) { "Could not create $dir" }
                null
            }
        return WorkstreamNames.fromReply(reply) ?: WorkstreamNames.fromPrompt(prompt)
    }

    /**
     * A title for a session that starts with [prompt], like the ones the CLI gives the sessions it
     * runs in a terminal: asked of [agent] on its quick model, with no tools and nothing saved.
     * Null when it can't answer in [timeoutMs] or says something that is no title: the chat is
     * then still called by its first line ([firstPromptLine]).
     */
    suspend fun titleSession(
        prompt: String,
        agent: AgentBackend = backend,
        timeoutMs: Long = NAMING_TIMEOUT_MS,
    ): String? {
        if (prompt.isBlank()) return null
        val dir = File(agentWorkspaces.root, NAMING_FOLDER)
        val ready = withContext(Dispatchers.IO) { dir.mkdirs() || dir.isDirectory }
        if (!ready) {
            Log.w(TAG) { "Could not create $dir" }
            return null
        }
        if (agent.executable() == null) return null
        val options =
            AgentStartOptions(
                cwd = dir,
                model = agent.capabilities.quickModel,
                permissionMode = if (PermissionMode.PLAN in agent.capabilities.modes) PermissionMode.PLAN else PermissionMode.DEFAULT,
                onlyHostTools = true,
                persist = false,
            )
        return SessionTitles.fromReply(askOnce(agent, options, SessionTitles.namingPrompt(prompt), timeoutMs, ownSessionId = null))
    }

    /** Names the new chat [key] after its first [prompt], unless the user named it while the agent thought. */
    private suspend fun titleNewChat(
        key: String,
        prompt: String,
        agent: AgentBackend,
    ) {
        val title = titleSession(prompt, agent) ?: return
        val chat = chats.value[key] ?: return
        if (!chat.state.value.title
                .isNullOrBlank()
        ) {
            return
        }
        try {
            renameChat(key, title)
        } catch (e: IOException) {
            Log.w(TAG, "Could not title the session", e)
        }
    }

    /**
     * Runs [workspace]'s environment setup, showing its output in [chat], and records how it went.
     * Throws [SetupFailedException] when it fails: the chat shows it with its way on ([retrySetup], [skipSetup]).
     */
    private suspend fun setUp(
        workspace: AgentWorkspace,
        chat: ClaudeChat,
    ) {
        chat.preparing(PrepareStep.SETUP)
        settingUp.add(workspace.id)
        try {
            agentContainers.runSetup(workspace) { line -> chat.preparing(PrepareStep.SETUP, line) }
            agentWorkspaces.updateContainer(workspace.id) { it.copy(setup = SetupState.DONE) }?.let(::replaceWorkspace)
        } catch (e: SetupFailedException) {
            agentWorkspaces.updateContainer(workspace.id) { it.copy(setup = SetupState.FAILED) }?.let(::replaceWorkspace)
            throw e
        } finally {
            settingUp.remove(workspace.id)
            containerActivity[workspace.id] = System.currentTimeMillis()
            chat.preparing(null)
        }
    }

    /** Runs the setup of chat [key]'s workstream again, after it failed. */
    fun retrySetup(key: String) {
        val chat = chats.value[key] ?: return
        val workspace = agentWorkspaces.of(File(chat.state.value.cwd)) ?: return
        scope.launch(Dispatchers.IO) {
            try {
                setUp(workspace, chat)
                chat.setupSettled()
            } catch (e: SetupFailedException) {
                chat.setupFailed(e.log)
            } catch (e: IOException) {
                Log.w(TAG, "Could not run the setup again", e)
            }
        }
    }

    /** Goes on in chat [key]'s workstream without its failed setup. */
    fun skipSetup(key: String) {
        val chat = chats.value[key] ?: return
        val workspace = agentWorkspaces.of(File(chat.state.value.cwd)) ?: return
        agentWorkspaces.updateContainer(workspace.id) { it.copy(setup = SetupState.SKIPPED) }?.let(::replaceWorkspace)
        chat.setupSettled()
    }

    /**
     * A new chat that starts from [key]'s history and branches off it with its first message:
     * the way to go on with a session another Claude Code holds, without both writing to it.
     */
    fun fork(key: String): ClaudeChat? {
        val source = chats.value[key]?.state?.value
        val sessionId = source?.sessionId ?: saved.value.firstOrNull { it.sessionId == sessionOf(key) }?.sessionId ?: return null
        val cwd = source?.cwd ?: saved.value.firstOrNull { it.sessionId == sessionId }?.cwd ?: return null
        val agent = chats.value[key]?.backend ?: backendOf(sessionId)
        return open("fork-${UUID.randomUUID()}", sessionId, File(cwd), null, source?.permissionMode ?: savedModeOf(sessionId), null, fork = true, agent = agent)
    }

    /**
     * A new chat to ask [message] again differently: a copy of [key]'s session cut just before
     * that message, or, when it has nothing before it (or isn't in the saved history), a fresh
     * session in the same folder. Its text waits in the new chat's composer ([ClaudeChat.draft]).
     * Blocking: reads the session's file.
     */
    fun editFrom(
        key: String,
        message: ChatItem.UserText,
    ): ClaudeChat? {
        val chat = chats.value[key]
        val source = chat?.state?.value
        val sessionId = source?.sessionId ?: saved.value.firstOrNull { it.sessionId == sessionOf(key) }?.sessionId ?: return null
        val cwd = source?.cwd ?: saved.value.firstOrNull { it.sessionId == sessionId }?.cwd ?: return null
        val mode = source?.permissionMode ?: savedModeOf(sessionId)
        val model = source?.modelChoice
        // The same prompt can be sent more than once: the one with as many before it as on screen.
        val repeats = source?.items?.takeWhile { it.id != message.id }?.count { it is ChatItem.UserText && it.text == message.text } ?: 0
        val agent = chat?.backend ?: backendOf(sessionId)
        val prompt = promptsIn(agent.transcript(sessionId)).filter { it.second == message.text }.getOrNull(repeats)?.first
        val copy =
            if (prompt?.parentUuid == null) {
                open("new-${UUID.randomUUID()}", null, File(cwd), null, mode, model, agent = agent)
            } else {
                open("fork-${UUID.randomUUID()}", sessionId, File(cwd), null, mode, model, fork = true, forkBefore = prompt, agent = agent)
            }
        copy.draft = message.text
        return copy
    }

    /** The mode [sessionId] was last left in here, if its agent still offers it; else the default. */
    private fun savedModeOf(sessionId: String): PermissionMode =
        PermissionMode
            .fromWire(_preferences.value.sessionModes[sessionId])
            ?.takeIf { it in backendOf(sessionId).capabilities.modes }
            ?: PermissionMode.DEFAULT

    /**
     * Each guarded session's push scope, kept with the preferences so a restart doesn't capture it
     * again. Read from the file, not [_preferences], which may not be loaded yet. Called off the main thread.
     */
    private val pushScopeStore =
        object : PushScopeStore {
            override fun load(sessionId: String): PushScope? = agentWorkspaces.preferences().pushScopes[sessionId]

            override fun save(
                sessionId: String,
                scope: PushScope,
            ) {
                savePreferences { it.copy(pushScopes = it.pushScopes + (sessionId to scope)) }
            }
        }

    /** Keeps the mode [sessionId] is in, so it reopens in it after a restart ([savedModeOf]). */
    private suspend fun rememberMode(
        sessionId: String,
        mode: PermissionMode,
    ) {
        val wire = mode.wire.takeIf { mode != PermissionMode.DEFAULT }
        if (_preferences.value.sessionModes[sessionId] == wire) return
        withContext(Dispatchers.IO) {
            savePreferences { prefs ->
                prefs.copy(sessionModes = if (wire == null) prefs.sessionModes - sessionId else prefs.sessionModes + (sessionId to wire))
            }
        }
    }

    /** The saved prompts the user typed, with their text as the chat shows it. */
    private fun promptsIn(history: List<TranscriptEntry>): List<Pair<TranscriptEntry, String>> =
        history.mapNotNull { entry ->
            if (entry.role != TranscriptEntry.Role.USER) return@mapNotNull null
            val text = entry.content.firstNotNullOfOrNull { (it as? ContentBlock.Text)?.text?.trim() } ?: return@mapNotNull null
            if (text.isEmpty() || text.startsWith("<") || text.startsWith("[")) null else entry to text
        }

    private fun open(
        key: String,
        sessionId: String?,
        cwd: File,
        title: String?,
        mode: PermissionMode,
        model: String?,
        fork: Boolean = false,
        forkBefore: TranscriptEntry? = null,
        mcpServers: List<HostToolServer> = emptyList(),
        launchOptions: (AgentStartOptions) -> AgentStartOptions = { it },
        kind: ChatKind = ChatKind.CODE,
        agent: AgentBackend = backend,
        folderKnown: Boolean = true,
        notesOf: (tool: String, result: String) -> List<Note> = { _, _ -> emptyList() },
    ): ClaudeChat {
        // The app's tools, when they reach the agent: not Codex's in a container, served where it can't reach.
        val hostTools = agent.capabilities.hostTools && (agent.capabilities.hostToolsInContainer || agentWorkspaces.of(cwd)?.container == null)
        // In a workstream, an agent that takes the app's tools can ask the user to publish its work;
        // in a Nostr repository's own checkout too, its proposals signed with the user's account ([NostrCheckouts]).
        val inWorkstreams = agentWorkspaces.isInWorkstreams(cwd)
        val publish = if (hostTools && (inWorkstreams || (kind == ChatKind.CODE && NostrCheckouts.mayBe(cwd)))) publishTool(key, cwd) else null
        // ...and, in a workstream, ask for another repository, which the app asks the user about each time.
        val workstreamTools =
            if (publish != null && inWorkstreams) WorkstreamToolServer(cwd, { dir -> workspaceOf(dir.path) ?: agentWorkspaces.of(dir) }, confirmIn(key), ::addRepository) else null
        // Merging is blocked in guarded sessions' own commands: the app does it, and asks the user itself.
        val merge = if (kind == ChatKind.CODE && hostTools) mergeTool(key) else null
        // So are closing, releasing, deleting a branch and the like: the same way, each with the user's yes.
        val repository = if (merge != null) repositoryTool(key) else null
        // A review or triage session hands its draft back for the user to sign or post, never publishing it.
        val itemOf = { workspaceOf(cwd.path)?.item ?: pendingItems[cwd.absoluteFile.normalize().path] ?: pendingItems[cwd.absolutePath] }
        val review =
            if (kind == ChatKind.CODE && hostTools && itemOf()?.role.let { it == GitAgentRole.REVIEW || it == GitAgentRole.TRIAGE }) {
                ReviewToolServer(item = itemOf, commit = { null }, agentName = agent.shortName, sessionKey = { key }, onReview = GitAgentReviews::put)
            } else {
                null
            }
        // With an Android SDK or Xcode here, a coding agent can drive the device panel's emulator, phone or simulator.
        val device =
            if (kind == ChatKind.CODE && hostTools && deviceTools) {
                DeviceToolServer(Devices.shared, Devices.runners, owner = { deviceOwner(key, cwd.path) }, ownerLabel = { deviceOwnerLabel(key, cwd.path) }, folder = cwd)
            } else {
                null
            }
        val preApproved =
            listOfNotNull(
                publish?.qualifiedName(PublishToolServer.REQUEST),
                publish?.qualifiedName(PublishToolServer.OPEN),
                workstreamTools?.qualifiedName(WorkstreamToolServer.ADD_REPOSITORY),
                merge?.qualifiedName(MergeToolServer.MERGE),
                review?.qualifiedName(ReviewToolServer.SUBMIT),
            ) + repository?.preApproved.orEmpty() + device?.let { DeviceToolServer.PRE_APPROVED.map(it::qualifiedName) }.orEmpty()
        val chat =
            ClaudeChat(
                key,
                sessionId,
                cwd,
                title,
                mode,
                model,
                agent,
                scope,
                onSessionChanged = { refreshInBackground() },
                fork = fork,
                heldElsewhere = ::isHeldElsewhere,
                mcpServers = mcpServers + listOfNotNull(publish, workstreamTools, merge, repository, device, review),
                launchOptions =
                    if (preApproved.isEmpty()) {
                        launchOptions
                    } else {
                        // Publishing runs only when the user asked for it in the chat (the brief says so): asking again adds nothing.
                        // Merging and the other repository actions ask in the app itself ([ClaudeChat.confirm]), whatever the mode: the agent's program need not.
                        // The device's looking and touching need no asking either: the user gave the chat that device.
                        { options -> launchOptions(options).let { it.copy(preApprovedTools = it.preApprovedTools + preApproved) } }
                    },
                kind = kind,
                forkBefore = forkBefore,
                notesOf = notesOf,
                workstreamOf = { agentWorkspaces.of(it) },
                pushScopes = pushScopeStore,
                restoreFolder = ::restoreBeforeStart,
                containerFor = ::containerFor,
                onPlanUsage = { planUsage.report(agent.id, it) },
                // A coding chat is titled the way the CLI titles its own sessions; the settings chat is not listed.
                onFirstPrompt = { prompt -> if (kind == ChatKind.CODE) scope.launch { titleNewChat(key, prompt, agent) } },
                folderBrief = { dir ->
                    val workspace =
                        agentWorkspaces.of(dir)?.let { ws ->
                            listOfNotNull(
                                withNostrLinks(ws).brief(hostTools = publish != null),
                                // Claude Code loads a clone's CLAUDE.md, the clones being folders of its session ([ClaudeChat]).
                                ws.instructionsBrief(loadsClaudeMd = agent.id == ClaudeBackend.ID),
                                publish?.let { PublishToolServer.BRIEF },
                                workstreamTools?.let { WorkstreamToolServer.BRIEF },
                                ws.item?.let(::itemBrief),
                            ).joinToString("\n")
                        } ?: publish?.let { NostrCheckouts.workspace(dir) }?.let { listOf(NostrCheckouts.brief(it), PublishToolServer.BRIEF).joinToString("\n") }
                    listOfNotNull(workspace, merge?.let { MergeToolServer.BRIEF }, repository?.let { RepositoryToolServer.BRIEF }, device?.let { DeviceToolServer.BRIEF }).joinToString("\n").ifEmpty { null }
                },
                folderKnown = folderKnown,
            )
        chats.update { it + (key to chat) }
        watchers[key] =
            scope.launch {
                // The mode the user picks outlives the app. A copy still on its source's id
                // ([ClaudeChatState.forking]) is not that session, and the settings chat is not a session to reopen.
                if (kind == ChatKind.CODE) {
                    launch {
                        chat.state
                            .map { Triple(it.sessionId, it.permissionMode, it.forking) }
                            .distinctUntilChanged()
                            .collect { (sessionId, mode, forking) -> if (sessionId != null && !forking) rememberMode(sessionId, mode) }
                    }
                }
                // The list only shows these; streamed text must not rebuild it.
                launch {
                    chat.state
                        .map { listOf(it.sessionId, it.title, it.status, it.unseenFinish, it.lastTurnFailed) to it.items.firstPromptLine() }
                        .distinctUntilChanged()
                        .collect {
                            if (chats.value[key] === chat) rebuildRows()
                            recountNeedsYou()
                        }
                }
                var last: ChatStatus? = null
                chat.state
                    .map { it.status }
                    .distinctUntilChanged()
                    .collect { status ->
                        val wasRunning = last == ChatStatus.WORKING || last == ChatStatus.NEEDS_APPROVAL
                        when {
                            status == ChatStatus.NEEDS_APPROVAL -> if (chat.state.value.isAsking) ChatAttention.Kind.ASKS else ChatAttention.Kind.NEEDS_APPROVAL
                            wasRunning && (status == ChatStatus.READY || status == ChatStatus.ENDED) -> ChatAttention.Kind.FINISHED
                            else -> null
                        }?.let { _attention.tryEmit(ChatAttention(chat.key, titleOf(chat.state.value), it, chat.backend.shortName)) }
                        last = status
                        recountNeedsYou()
                    }
            }
        return chat
    }

    /**
     * Whose device a chat uses: its workstream's, so the workstream's chats share one emulator copy
     * and other workstreams get their own; a chat outside a workstream has its own.
     */
    fun deviceOwner(
        key: String,
        cwd: String?,
    ): String = workspaceOf(cwd)?.id ?: key

    /** What the device picker calls [deviceOwner]: the workstream's title, else the chat's. */
    fun deviceOwnerLabel(
        key: String,
        cwd: String?,
    ): String? =
        workspaceOf(cwd)?.title ?: chats.value[key]
            ?.state
            ?.value
            ?.let(::titleOf)

    /** The publish tool of the chat [key] working in [cwd]: its requests are saved with the workstream, and the user is told. */
    internal fun publishTool(
        key: String,
        cwd: File,
    ) = PublishToolServer(
        folder = cwd,
        workspaceOf = { dir -> workspaceOf(dir.path) ?: agentWorkspaces.of(dir) ?: NostrCheckouts.workspace(dir) },
        status = { agentWorkspaces.status(it) },
        request = { workspace, repo, request ->
            recordPublishRequest(workspace.id, repo.name, request)
            val chat = chats.value[key]
            _attention.tryEmit(ChatAttention(key, chat?.state?.value?.let(::titleOf) ?: workspace.title, ChatAttention.Kind.REQUESTS_PUBLISH, chat?.backend?.shortName ?: "Claude"))
        },
        open = { workspace, repo, request, via -> openPullRequest(workspace, repo, request, via) },
        update = { workspace, repo, url -> updatePullRequest(workspace, repo, url) },
    )

    /** The Nostr account merges are signed with: the one on screen, bound by the desktop's shell. */
    @Volatile
    private var nostrSession: NostrMerger.Session? = null

    /** Signs Nostr merges with [session]'s account from now on. */
    fun bindNostr(session: NostrMerger.Session) {
        nostrSession = session
    }

    /** [session]'s account left the screen; another one bound since stays. */
    fun unbindNostr(session: NostrMerger.Session) {
        if (nostrSession === session) nostrSession = null
    }

    /** Sends Nostr proposals with the account signed in now ([bindNostr]). */
    internal val nostrProposals = NostrProposalPublisher { nostrSession }

    /** The NIP-34 repository [repo]'s clone [dir] is: the record's, else its branch's git setting, else a `nostr://` remote. */
    internal fun nostrRepoOf(
        dir: File,
        repo: WorkspaceRepo,
    ): NostrRepoRef? =
        repo.nostr
            ?: NostrRepoRef.fromConfig(GitWorkspace.git(dir, "config", "--get", "branch.${repo.branch}.${GitWorkspace.KEY_REPO}")?.trim())
            ?: GitWorkspace.nostrRemoteRepo(dir)

    /** [workspace] with each repository's Nostr link filled in from its clone, for a record made before the record kept it. */
    private fun withNostrLinks(workspace: AgentWorkspace): AgentWorkspace =
        if (workspace.repos.all { it.nostr != null }) {
            workspace
        } else {
            workspace.copy(repos = workspace.repos.map { repo -> if (repo.nostr != null) repo else repo.copy(nostrRepo = nostrRepoOf(File(workspace.dir, repo.name), repo)?.toConfig()) })
        }

    /** The merge tool of the chat [key]: the user is asked there. */
    private fun mergeTool(key: String) =
        MergeToolServer(
            mergers = { listOf(GitHubMerger(onMerged = ::recordState), NostrMerger(onMerged = { id -> recordNostrState(id, "MERGED") }, session = { nostrSession })) },
            confirm = confirmIn(key),
        )

    private fun repositoryTool(key: String) =
        RepositoryToolServer(
            GitHubActions(onClosed = ::recordState),
            NostrActions({ nostrSession }, onClosed = { id, resolved -> recordNostrState(id, if (resolved) "MERGED" else "CLOSED") }),
            confirmIn(key),
        )

    /** Asks the user in the chat [key]; no chat, no yes. */
    private fun confirmIn(key: String): suspend (String, JsonObject, ApprovalCard) -> Boolean = { tool, arguments, card -> chats.value[key]?.confirm(tool, arguments, card) ?: false }

    /** A pull request a workstream opened was merged or closed here: its row says so now, not at the next check. */
    private fun recordState(pr: PullRequestInfo) {
        workspacesState.value.forEach { workspace ->
            workspace.pullRequests.forEach { (repo, saved) -> if (saved.url.equals(pr.url, ignoreCase = true)) recordPullRequest(workspace.id, repo, pr) }
        }
    }

    /** A Nostr proposal the app's own tools merged or closed, recorded now rather than at the next check. */
    private fun recordNostrState(
        id: HexKey,
        state: String,
    ) {
        workspacesState.value.forEach { workspace ->
            workspace.pullRequests.forEach { (repo, saved) ->
                if (NostrProposalPublisher.eventIdOf(saved.url) == id) recordPullRequest(workspace.id, repo, PullRequestInfo(saved.url, state, false, System.currentTimeMillis()))
            }
        }
    }

    /** One publish at a time per clone, whoever starts it: the agent's tool or the Pull requests screen. */
    private val publishLocks = ConcurrentHashMap<String, Mutex>()

    internal fun publishLock(dir: File): Mutex =
        publishLocks.computeIfAbsent(
            try {
                dir.canonicalPath
            } catch (_: IOException) {
                dir.absolutePath
            },
        ) { Mutex() }

    /** What the repository's own checks said before its branch leaves: what blocked it, or what to pass on. */
    internal class Checked(
        val blocked: PublishOutcome.Blocked?,
        val notes: List<String> = emptyList(),
    )

    /**
     * The repository's own checks on [dir]'s work before [branch] is pushed: its agent hooks
     * ([RepoAgentHooks]), then its pre-push checks ([BuildGate]), the ones the screen waits for.
     * A pass on this work counts; a run already going on older work (started from the screen) is
     * waited for, then the checks run again on this work.
     */
    internal suspend fun checksBeforePush(
        dir: File,
        branch: String,
    ): Checked {
        val hooks = RepoAgentHooks.runBeforePush(dir, "origin", branch)
        hooks.blocked?.let { return Checked(PublishOutcome.Blocked("the repository's agent hooks", it)) }
        val gate = buildGateAt(dir)
        repeat(GATE_RUNS) {
            gate.recheck()
            if (gate.stateNow().allowsPublishing) return Checked(null, hooks.notes)
            gate.start()
            // Bounded: a hung check would otherwise hold the clone's publish lock, and the screen's button, forever.
            val ended = withTimeoutOrNull(GATE_LIMIT_MS) { while (gate.stateNow() is GateState.Running) delay(GATE_POLL_MS) }
            if (ended == null) return Checked(PublishOutcome.Blocked("the pre-push checks", "They ran past ${GATE_LIMIT_MS / 60_000} minutes; they keep running on the Pull requests screen.", forUser = true))
            when (val state = gate.stateNow()) {
                is GateState.Failed -> return Checked(PublishOutcome.Blocked("the pre-push checks (.git-hooks/pre-push)", state.tail.trim().takeLast(GATE_TAIL_CHARS)))

                is GateState.Cancelled -> return Checked(PublishOutcome.Blocked("the pre-push checks", "The user stopped them.", forUser = true))

                // Passed, or Outdated: the run checked other work, and the next one checks this.
                else -> if (state.allowsPublishing) return Checked(null, hooks.notes)
            }
        }
        return Checked(PublishOutcome.Blocked("the pre-push checks", "The work kept changing while they ran: commit everything, leave it be, and call again."))
    }

    /**
     * Opens [repo]'s pull request for the agent, as the user's click on the Pull requests screen
     * would, once the user asked the agent to: the repository's checks ([checksBeforePush]) first,
     * then the user's push and `gh`. The pull request is recorded, and answers any request the
     * agent made before.
     */
    internal suspend fun openPullRequest(
        workspace: AgentWorkspace,
        repo: WorkspaceRepo,
        request: PublishRequest,
        /** Where it goes; null for the repository's own place ([PublishPlace.choose]). */
        via: PublishPlace? = null,
        gh: File? = GitHubPullRequests.find(),
    ): PublishOutcome {
        val dir = File(workspace.dir, repo.name)
        if (!dir.isDirectory) return PublishOutcome.Blocked("the workstream", "${repo.name} has no clone here: the workstream was freed.", forUser = true)
        val (place, refused) = PublishPlace.choose(repo, nostrRepoOf(dir, repo), via)
        if (place == null) return PublishOutcome.Blocked("where it goes", refused.orEmpty())
        if (place == PublishPlace.NOSTR) return openProposal(workspace, repo, dir, request)
        gh ?: return PublishOutcome.Blocked("gh", "The GitHub CLI (gh) is not installed on this computer, so no pull request can be opened from here.", forUser = true)
        return publishLock(dir).withLock {
            // Opened meanwhile, by the agent or the screen: there is no second one to open.
            latest(workspace).pullRequests[repo.name]?.takeIf { it.isOpen }?.let { open ->
                return@withLock PublishOutcome.Blocked("an open pull request", "${repo.name} already has one: ${open.url}", forUser = true)
            }
            val checked = checksBeforePush(dir, repo.branch)
            checked.blocked?.let { return@withLock it }
            val upstream = GitHubPullRequests.gitHubRepo(repo.url)
            when (val result = GitHubPullRequests.open(dir, repo.baseBranch, repo.branch, request.title, request.body, request.draft, upstream = upstream, gh = gh)) {
                is GitHubPullRequests.Result.Failed -> {
                    when {
                        result.pushed -> PublishOutcome.Blocked("gh pr create", result.reason, pushed = true)

                        // Forking is done on the user's GitHub account: nothing the agent can mend.
                        result.reason.startsWith(GitHubPullRequests.FORK_FAILED) -> PublishOutcome.Blocked("forking the repository", result.reason, forUser = true)

                        else -> PublishOutcome.Blocked("the push", result.reason)
                    }
                }

                is GitHubPullRequests.Result.Opened -> {
                    // The new one is the branch's now, over any merged or closed before it, and answers any request.
                    recordPullRequest(workspace.id, repo.name, PullRequestInfo(result.url, "OPEN", request.draft, System.currentTimeMillis()))
                    // A checkout has no record: its branch remembers it, so the next publish updates it ([NostrCheckouts]).
                    if (workspace.id.startsWith(NostrCheckouts.ID_PREFIX)) {
                        withContext(Dispatchers.IO) { GitWorkspace.git(dir, "config", "branch.${repo.branch}.${GitWorkspace.KEY_GITHUB_PR}", result.url) }
                            ?: Log.w(TAG) { "could not remember ${result.url} in ${repo.name}" }
                    }
                    recordPublishRequest(workspace.id, repo.name, null)
                    PublishOutcome.Opened(result.url, result.fork, checked.notes)
                }
            }
        }
    }

    /**
     * Sends [repo]'s branch as a Nostr proposal ([NostrProposalPublisher]), after the same checks a
     * GitHub pull request waits for, and records it with the workstream as its open pull request.
     * With [proposalId] (the open one), its next version.
     */
    private suspend fun openProposal(
        workspace: AgentWorkspace,
        repo: WorkspaceRepo,
        dir: File,
        request: PublishRequest,
        proposalId: String? = null,
    ): PublishOutcome {
        val nostr = nostrRepoOf(dir, repo) ?: return PublishOutcome.Blocked("where it goes", "${repo.name} is not a Nostr repository Amethyst knows.")
        return publishLock(dir).withLock {
            if (proposalId == null) {
                latest(workspace).pullRequests[repo.name]?.takeIf { it.isOpen }?.let { open ->
                    return@withLock PublishOutcome.Blocked("an open pull request", "${repo.name} already has one: ${open.url}", forUser = true)
                }
            }
            val checked = checksBeforePush(dir, repo.branch)
            checked.blocked?.let { return@withLock it }
            // The branch's own link names the proposal a checkout made on the Propose screen.
            val linked = proposalId ?: GitWorkspace.git(dir, "config", "--get", "branch.${repo.branch}.${GitWorkspace.KEY_PROPOSAL}")?.trim()?.takeIf { it.isNotEmpty() }
            when (val sent = nostrProposals.publish(dir, nostr, repo.branch, repo.baseBranch, request.title, request.body, linked, cloneUrl = repo.url)) {
                is NostrProposalPublisher.Result.Blocked -> {
                    PublishOutcome.Blocked("the Nostr proposal", sent.reason, forUser = sent.forUser)
                }

                is NostrProposalPublisher.Result.Ended -> {
                    recordPullRequest(workspace.id, repo.name, PullRequestInfo(sent.url, sent.state, false, System.currentTimeMillis()))
                    ended(sent.url, sent.state)
                }

                is NostrProposalPublisher.Result.Sent -> {
                    recordPullRequest(workspace.id, repo.name, PullRequestInfo(sent.url, "OPEN", false, System.currentTimeMillis()))
                    if (proposalId == null) recordPublishRequest(workspace.id, repo.name, null)
                    val notes = if (request.draft) checked.notes + "Nostr proposals have no drafts: it went out as a ready one." else checked.notes
                    PublishOutcome.Opened(sent.url, notes = notes, updated = proposalId != null || linked != null, nostr = sent.route.words)
                }
            }
        }
    }

    /**
     * Sends [repo]'s new commits to its open pull request ([url]): the same checks, then a push of
     * the branch to where it went before (the user's fork, when it went there), as the user's own
     * git. The agent's own push can't reach a fork added after its session started.
     */
    internal suspend fun updatePullRequest(
        workspace: AgentWorkspace,
        repo: WorkspaceRepo,
        url: String,
    ): PublishOutcome {
        val dir = File(workspace.dir, repo.name)
        if (!dir.isDirectory) return PublishOutcome.Blocked("the workstream", "${repo.name} has no clone here: the workstream was freed.", forUser = true)
        // A Nostr proposal takes a new version: a new event, signed and sent as the first was.
        NostrProposalPublisher.eventIdOf(url)?.let { id -> return openProposal(workspace, repo, dir, PublishRequest("", "", false, System.currentTimeMillis()), proposalId = id) }
        return publishLock(dir).withLock {
            // Merged or closed since it was last seen: a push would go nowhere anyone looks.
            val now = GitHubPullRequests.state(dir, repo.branch, upstream = GitHubPullRequests.gitHubRepo(repo.url), knownUrl = url)
            if (now != null && !now.isOpen) {
                recordPullRequest(workspace.id, repo.name, now)
                if (workspace.id.startsWith(NostrCheckouts.ID_PREFIX)) {
                    withContext(Dispatchers.IO) { GitWorkspace.git(dir, "config", "--unset", "branch.${repo.branch}.${GitWorkspace.KEY_GITHUB_PR}") }
                }
                return@withLock ended(url, now.state)
            }
            val checked = checksBeforePush(dir, repo.branch)
            checked.blocked?.let { return@withLock it }
            val push =
                withContext(Dispatchers.IO) {
                    // To the remote the branch went to before (the user's fork, maybe), and only the
                    // workstream's own branch, named here: a push refspec the clone's config holds is
                    // the agent's to write, and must not move another branch with the user's git.
                    val remote = GitWorkspace.git(dir, "config", "--get", "branch.${repo.branch}.remote")?.trim()?.takeIf { it.isNotEmpty() && it != "." } ?: "origin"
                    val ref = "refs/heads/${repo.branch}"
                    GitWorkspace.run(dir, listOf("git", "push", "--set-upstream", remote, "$ref:$ref"), timeoutSeconds = GitHubPullRequests.PUSH_TIMEOUT_SECONDS, environment = AndroidSdk.environment())
                }
            if (push.code != 0) PublishOutcome.Blocked("the push", push.output.trim().takeLast(GATE_TAIL_CHARS)) else PublishOutcome.Opened(url, notes = checked.notes, updated = true)
        }
    }

    /** What the agent is told when the pull request it would update was merged or closed meanwhile. */
    private fun ended(
        url: String,
        state: String,
    ) = PublishOutcome.Blocked(
        "the pull request",
        "$url was ${if (state == "MERGED") "merged" else "closed"}, so it takes no new commits. Tell the user; if they want this work " +
            "in a new pull request, call ${PublishToolServer.OPEN} again with its title and description.",
        forUser = true,
    )

    private fun recountNeedsYou() {
        _needsYou.value = chats.value.values.count { it.state.value.needsUser }
    }

    /**
     * Whether a Claude Code process other than this app's own has [sessionId] open, read from the
     * CLI's registry now rather than from the last [refresh]: a terminal may have just opened it.
     */
    private fun liveSessions(): Map<String, AgentLiveSession> =
        backends
            .filter { it.capabilities.liveSessions }
            .flatMap { agent ->
                try {
                    agent.liveSessions().entries
                } catch (e: IOException) {
                    Log.w(TAG, "Could not read the running ${agent.displayName} sessions", e)
                    emptySet()
                }
            }.associate { it.key to it.value }

    private fun isHeldElsewhere(sessionId: String): Boolean {
        val agent = backendOf(sessionId)
        if (!agent.capabilities.liveSessions) return false
        val live =
            try {
                agent.liveSessions()[sessionId]
            } catch (e: IOException) {
                Log.w(TAG, "Could not read the running ${agent.displayName} sessions", e)
                null
            } ?: return false
        return ProcessHandle.current().descendants().noneMatch { it.pid() == live.pid }
    }

    /**
     * Re-reads only which sessions other processes hold: cheap (a few small files), for the
     * screens that show a session's read-only state while the full [refresh] isn't running.
     */
    suspend fun refreshLive() {
        withContext(Dispatchers.IO) {
            elsewhere.value = liveSessions()
        }
        rebuildRows()
    }

    /**
     * Names the chat [key]. A session that exists is renamed the way the CLI does it; a chat
     * whose session doesn't exist yet (new, or a copy before its first message) keeps the name
     * and gives it to the session once the CLI creates it, never to the copy's source.
     */
    suspend fun renameChat(
        key: String,
        title: String,
    ) {
        val clean = title.trim().ifEmpty { return }
        val chat = chats.value[key] ?: return
        val state = chat.state.value
        val sessionId = state.sessionId
        if (sessionId == null || state.forking) {
            chat.nameBeforeStart(clean)
            return
        }
        if (!chat.renameLive(clean)) {
            withContext(Dispatchers.IO) { backendOf(sessionId).rename(sessionId, clean) }
            chat.titleChanged(clean)
        }
        refresh()
    }

    private fun titleOf(state: ClaudeChatState): String =
        state.title?.takeIf { it.isNotBlank() }
            ?: state.items.firstPromptLine()
            ?: folderProject(File(state.cwd))

    suspend fun rename(
        row: ClaudeSessionRow,
        title: String,
    ) {
        val clean = title.trim().ifEmpty { return }
        // An open chat knows whether its session exists yet, and renames a live process itself.
        if (chats.value[row.key] != null) return renameChat(row.key, clean)
        val sessionId = row.sessionId ?: return
        withContext(Dispatchers.IO) { backendOf(sessionId).rename(sessionId, clean) }
        refresh()
    }

    /**
     * The copies [askAside] made, never listed: an agent that can't run one unsaved (Codex) saves
     * it from its first message until it is deleted, minutes later for a long answer. Kept after the delete, as a refresh
     * that read the disk before it would otherwise list the copy again until the next one.
     */
    private val asideCopies: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /**
     * Asks [key]'s agent [prompt] on a copy of its session, so the answer knows the conversation,
     * and gives the reply's text, or null when the agent can't start or says nothing. The copy
     * has no tools, runs read-only and is refused every approval. Claude Code never saves it; an
     * agent that must save it has it deleted afterwards, and the list never shows it, even while
     * it runs ([asideCopies]). Cancelling stops the agent; the copy is deleted all the same.
     */
    suspend fun askAside(
        key: String,
        prompt: String,
        timeoutMs: Long = ASIDE_TIMEOUT_MS,
    ): String? {
        val chat = chats.value[key] ?: chat(key) ?: return null
        val state = chat.state.value
        val agent = chat.backend
        val options =
            AgentStartOptions(
                cwd = File(state.cwd),
                resumeSessionId = state.sessionId,
                // A copy: the session itself stays as it is, even while a turn runs in it.
                forkSession = state.sessionId != null,
                model = state.modelChoice,
                permissionMode = if (PermissionMode.PLAN in agent.capabilities.modes) PermissionMode.PLAN else PermissionMode.DEFAULT,
                onlyHostTools = true,
                // Claude Code then writes no copy at all; Codex saves it, and it is deleted below.
                persist = false,
            )
        return askOnce(agent, options, prompt, timeoutMs, ownSessionId = state.sessionId)
    }

    /**
     * Starts [agent] with [options], sends [prompt], and gives the reply's text, or null when it can't start
     * or says nothing in [timeoutMs]. Every approval is refused; a session it saved other than
     * [ownSessionId] is deleted afterwards and never listed ([asideCopies]).
     */
    private suspend fun askOnce(
        agent: AgentBackend,
        options: AgentStartOptions,
        prompt: String,
        timeoutMs: Long,
        ownSessionId: String?,
    ): String? {
        val connection =
            try {
                agent.start(options, scope)
            } catch (e: IOException) {
                Log.w(TAG, "Could not start ${agent.displayName} to ask aside", e)
                return null
            }
        var copyId: String? = null
        var answer: String? = null
        var ended: AgentEvent.TurnEnded? = null
        try {
            withTimeout(timeoutMs) {
                coroutineScope {
                    val reading =
                        launch {
                            connection.events
                                .takeWhile { event ->
                                    // Kept: how the turn ended says why there was no answer.
                                    if (event is AgentEvent.TurnEnded) ended = event
                                    event !is AgentEvent.TurnEnded
                                }.collect { event ->
                                    when (event) {
                                        is AgentEvent.SessionStarted -> {
                                            if (event.sessionId != ownSessionId) {
                                                copyId = event.sessionId
                                                // Saved while the agent writes: a refresh meanwhile would list it.
                                                if (asideCopies.add(event.sessionId)) rebuildRows()
                                            }
                                        }

                                        is AgentEvent.Reply -> {
                                            event.content
                                                .filterIsInstance<ContentBlock.Text>()
                                                .joinToString("") { it.text }
                                                .takeIf { it.isNotBlank() }
                                                ?.let { answer = it }
                                        }

                                        is AgentEvent.ApprovalRequested -> {
                                            connection.respond(event.request, PermissionDecision.Deny(ASIDE_NO_TOOLS))
                                        }

                                        else -> {}
                                    }
                                }
                        }
                    connection.send(prompt)
                    reading.join()
                }
            }
        } catch (e: TimeoutCancellationException) {
            Log.w(TAG, "${agent.displayName} took too long to answer aside", e)
        } catch (e: IOException) {
            Log.w(TAG, "${agent.displayName} stopped while answering aside", e)
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                connection.kill()
                // An unsaved copy has nothing to delete.
                copyId?.let { id -> if (agent.session(id) != null && !agent.delete(id)) Log.w(TAG) { "Could not delete the aside copy $id" } }
            }
        }
        if (answer == null) {
            val turn = ended
            Log.w(TAG) {
                when {
                    turn == null -> "${agent.displayName} stopped before answering aside"
                    turn.failure != null -> "${agent.displayName}'s aside turn failed: ${turn.failure}"
                    turn.interrupted -> "${agent.displayName}'s aside turn was interrupted"
                    else -> "${agent.displayName} ended its aside turn without any text"
                }
            }
        }
        return answer
    }

    /** Ends the session's chat here and deletes its file. */
    suspend fun delete(row: ClaudeSessionRow) {
        chats.value[row.key]?.let { chat ->
            // Waits for the process to exit: not on the main thread.
            withContext(Dispatchers.IO) { chat.kill() }
            watchers.remove(row.key)?.cancel()
            chats.update { it - row.key }
            // A chat outside a workstream owns its emulator copy: it goes with the chat.
            releaseDevices(row.key)
            // Its own status watcher is gone: a chat deleted while waiting must leave the count.
            recountNeedsYou()
            rebuildRows()
        }
        val sessionId = row.sessionId
        if (sessionId != null) {
            withContext(Dispatchers.IO) { backendOf(sessionId).delete(sessionId) }
            rememberMode(sessionId, PermissionMode.DEFAULT)
            withContext(Dispatchers.IO) {
                if (sessionId in agentWorkspaces.preferences().pushScopes) {
                    savePreferences { it.copy(pushScopes = it.pushScopes - sessionId) }
                }
            }
        }
        refresh()
    }

    /** Where NIP-34 repositories are kept on this computer. */
    val workspaces = NostrWorkspaces()

    /** The folders sessions ran in, newest first: where a repository's checkout is looked for. */
    fun knownFolders(): List<File> =
        saved.value
            .mapNotNull { it.cwd }
            .distinct()
            .map(::File)

    /**
     * The settings assistant: a chat whose only tools are [settings] (no files, no shell, none of
     * the user's own MCP servers), in a folder of its own. Reading a setting runs without asking;
     * every change waits for the user's approval. It stays one conversation: the chat open now, or
     * after a restart the newest session saved in [assistantDir], or else a new one.
     */
    suspend fun settingsAssistant(
        settings: SettingsToolServer,
        title: String,
        account: AccountToolServer? = null,
        access: OnlineAgentBackend.Access? = null,
        screen: ScreenToolServer? = null,
        extra: List<HostToolServer> = emptyList(),
    ): ClaudeChat {
        bindAssistant(settings, account, access, screen, extra)
        settingsAssistantKey?.let { key -> chats.value[key]?.let { return it } }
        // Finding the agent program reads the disk (each PATH folder): not on the caller's thread.
        val agent = withContext(Dispatchers.IO) { assistantAgent() }
        // Read here rather than from the last [refresh]: the assistant may open before the list ever has.
        val newest =
            withContext(Dispatchers.IO) {
                try {
                    agent.listSessions().firstOrNull { isAssistantFolder(it.cwd) }?.also { owners[it.sessionId] = agent }
                } catch (e: IOException) {
                    Log.w(TAG, "Could not list ${agent.displayName} sessions", e)
                    null
                }
            }
        val chat =
            newest?.let { info ->
                chats.value.values.firstOrNull { it.state.value.sessionId == info.sessionId }
                    ?: openAssistant(info.sessionId, info.sessionId, info.title, agent)
            } ?: openAssistant("settings-${UUID.randomUUID()}", null, title, agent)
        settingsAssistantKey = chat.key
        return chat
    }

    /**
     * Points every assistant chat at [settings] and [account]: the account and navigation of the
     * screen showing one now. Until a screen binds them, a tool call answers that Amethyst is out
     * of reach.
     */
    fun bindAssistant(
        settings: SettingsToolServer,
        account: AccountToolServer?,
        access: OnlineAgentBackend.Access? = null,
        screen: ScreenToolServer? = null,
        extra: List<HostToolServer> = emptyList(),
    ) {
        settingsTools.target = settings
        accountTools.target = account
        screenTools.target = screen
        extra.forEach { server -> (extraTools + codingTools).firstOrNull { it.name == server.name }?.target = server }
        if (access != null) online.access = access
    }

    /** The open assistant chat's key, once [settingsAssistant] has opened it. */
    val assistantKey: String? get() = settingsAssistantKey

    /** Whether the chat [key] names is the assistant: open as one, or saved in its folder. */
    fun isAssistantChat(key: String): Boolean {
        chats.value[key]?.let { return it.state.value.kind == ChatKind.SETTINGS }
        chats.value.values
            .firstOrNull { it.state.value.sessionId == key }
            ?.let { return it.state.value.kind == ChatKind.SETTINGS }
        return saved.value.any { it.sessionId == sessionOf(key) && isAssistantFolder(it.cwd) }
    }

    /** Whether [cwd] is the assistant's own folder, where only its sessions run. */
    fun isAssistantFolder(cwd: String?): Boolean = cwd != null && File(cwd).absoluteFile.normalize() == assistantDir.absoluteFile.normalize()

    /**
     * Who runs the assistant: an agent program on this computer that takes the app's tools (Claude
     * Code), else the user's own AI key, else Claude Code all the same (the chat then says it isn't installed).
     */
    private fun assistantAgent(): AgentBackend =
        backends.firstOrNull { it.capabilities.hostTools && it.executable() != null }
            ?: online.takeIf { it.isAvailable() }
            ?: backends.firstOrNull { it.capabilities.hostTools }
            ?: backend

    private fun openAssistant(
        key: String,
        sessionId: String?,
        title: String?,
        /** Who runs it; null: the agent that saved [sessionId]. */
        chosen: AgentBackend? = null,
    ): ClaudeChat {
        if (!assistantDir.isDirectory && !assistantDir.mkdirs()) Log.w(TAG) { "Could not create $assistantDir" }
        val agent = chosen ?: sessionId?.let { backendOf(it) }?.takeIf { it.capabilities.hostTools } ?: assistantAgent()
        // Only Claude Code takes readable folders: another agent isn't told of a checkout it can't read.
        val checkout = sourceCheckout.takeIf { agent.id == ClaudeBackend.ID }
        return open(
            key,
            sessionId,
            assistantDir,
            title,
            PermissionMode.DEFAULT,
            null,
            kind = ChatKind.SETTINGS,
            mcpServers = listOf(settingsTools, accountTools, screenTools) + extraTools + codingTools,
            notesOf = { tool, result -> (accountTools.target as? AccountToolServer)?.notesIn(tool, result).orEmpty() },
            agent = agent,
            launchOptions = { options ->
                options.copy(
                    onlyHostTools = true,
                    readableFolders = checkout?.folders.orEmpty(),
                    preApprovedTools =
                        listOf(SettingsToolServer.SEARCH, SettingsToolServer.GET, SettingsToolServer.OPEN).map(settingsTools::qualifiedName) +
                            AccountToolServer.READ_ONLY_TOOLS.map(accountTools::qualifiedName) +
                            ScreenToolServer.READ_ONLY_TOOLS.map(screenTools::qualifiedName) +
                            AssistantTools.SPECS.flatMap { spec -> spec.readOnly.map(spec::qualifiedName) } +
                            CodingSessionToolServer.READ_ONLY_TOOLS.map(codingTools::qualifiedName),
                    instructions = AssistantTools.SYSTEM_PROMPT + " " + CodingSessionToolServer.BRIEF + (checkout?.let { " " + it.instructions() } ?: ""),
                )
            },
        )
    }

    /** The source checkout the assistant may read, looked for once. */
    private val sourceCheckout: AmethystSourceCheckout? by lazy { AmethystSourceCheckout.find() }

    /** The tools of every assistant chat, bound to the screen that shows one ([bindAssistant]). */
    private val settingsTools = BoundToolServer(SettingsToolServer.NAME, SettingsToolServer.TOOLS)
    private val accountTools = BoundToolServer(AccountToolServer.NAME, AccountToolServer.TOOLS, AccountToolServer.ALWAYS_ASK)
    private val screenTools = BoundToolServer(ScreenToolServer.NAME, ScreenToolServer.TOOLS, ScreenToolServer.ALWAYS_ASK)
    private val extraTools = AssistantTools.SPECS.map { BoundToolServer(it.name, it.tools, it.alwaysAsk) }
    private val codingTools = BoundToolServer(CodingSessionToolServer.NAME, CodingSessionToolServer.TOOLS, CodingSessionToolServer.ALWAYS_ASK)

    /**
     * The assistant's coding-session tool, showing the session it opens through [show]: a new
     * workstream run by [preferredAgent], with the brief in its composer for the user to send.
     */
    fun codingSessionTools(show: (key: String) -> Unit) =
        CodingSessionToolServer(
            known = { withContext(Dispatchers.IO) { (RepoCatalog.local(agentWorkspaces) + RepoCatalog.nostr()).distinctBy { NostrWorkspaces.normalize(it.url) } } },
            agent = { preferredAgent()?.let { CodingSessionToolServer.AgentName(it.displayName) } },
            start = { urls, title, brief ->
                val agent = preferredAgent() ?: throw IOException("No coding agent is installed")
                val chat = newWorkstream(urls, title, agent = agent)
                // Not sent: the user reads the brief and sends it, as if they had typed it.
                chat.draft = brief
                chat.key
            },
            show = show,
        )

    @Volatile
    private var settingsAssistantKey: String? = null

    private val gates = ConcurrentHashMap<String, BuildGate>()

    /**
     * The build gate of the checkout whose top folder is [root]: one per checkout, whichever screen
     * asks, so a run goes on when its screen closes and its result counts for every way of publishing.
     */
    fun buildGateAt(root: File): BuildGate {
        // By the real path: git names a checkout behind a symlink (macOS's /var) by where it leads.
        val path =
            try {
                root.canonicalPath
            } catch (_: IOException) {
                root.absoluteFile.normalize().path
            }
        return gates.computeIfAbsent(path) { BuildGate(File(it), scope) }
    }

    /** The build gate of the checkout [dir] is in, anywhere inside it. */
    suspend fun buildGate(dir: File): BuildGate {
        val root = withContext(Dispatchers.IO) { GitWorkspace.git(dir, "rev-parse", "--show-toplevel") }?.trim()?.takeIf { it.isNotEmpty() }
        return buildGateAt(root?.let(::File) ?: dir)
    }

    /** Stops every process this app started. */
    fun shutdown() {
        chats.value.values.forEach { it.kill() }
        gates.values.forEach { it.cancel() }
        // As the web pauses its VMs: the containers stop with the app, their clones kept, and start with the next message.
        idleWatch?.cancel()
        agentContainers.stopAll(workspacesState.value.mapNotNull { it.container })
    }

    @Synchronized
    private fun rebuildRows() {
        val open = chats.value
        val openBySession =
            open.values
                // A fork that hasn't started still carries its source's id; the row is the source's.
                .filter { !it.state.value.forking }
                .mapNotNull { chat ->
                    chat.state.value.sessionId
                        ?.let { it to chat }
                }.toMap()
        // Sessions an open chat left with `/clear`: each a conversation of its own now. So is one
        // the chat moved off for any other reason (its agent came back as another session): the
        // chat keeps its key, the old session's id, and the old session needs a key of its own.
        val clearedAway = open.values.flatMapTo(HashSet()) { it.clearedSessions }
        open.forEach { (key, chat) ->
            val now = chat.state.value.sessionId
            if (now != null && now != key) clearedAway += key
        }
        val live = elsewhere.value
        val gone = goneFolders
        val appArchived = preferences.value.archivedSessions
        val pendingArchive = archiving.value.mapValues { it.value.archived }
        // Walking the process tree reads every process on the machine: only when a session is
        // open elsewhere and the question is whether that is one of this app's own.
        val ownPids by lazy {
            ProcessHandle
                .current()
                .descendants()
                .map { it.pid() }
                .toList()
                .toSet()
        }

        val fromDisk =
            saved.value.filter { it.sessionId !in asideCopies }.map { info ->
                val chat = openBySession[info.sessionId]
                val workspace = workspaceOf(info.cwd)
                // Its clones are gone for now: no size to show; the next message brings them back.
                val freed = workspace?.isFreed == true
                ClaudeSessionRow(
                    key = chat?.key ?: if (info.sessionId in clearedAway) CLEARED_KEY + info.sessionId else info.sessionId,
                    sessionId = info.sessionId,
                    title = chat?.state?.value?.title ?: info.title,
                    lastPrompt = info.lastPrompt,
                    cwd = info.cwd,
                    gitBranch = info.gitBranch,
                    lastModified = info.lastModified,
                    appStatus = chat?.state?.value?.status,
                    unseenFinish = chat?.state?.value?.unseenFinish == true,
                    lastTurnFailed = chat?.state?.value?.lastTurnFailed == true,
                    asking = chat?.state?.value?.isAsking == true,
                    backgroundTasks =
                        chat
                            ?.state
                            ?.value
                            ?.backgroundTasks
                            ?.size ?: 0,
                    openElsewhere = live[info.sessionId]?.takeIf { it.pid !in ownPids },
                    project = projectOf(info.cwd),
                    archived = info.cwd in gone || (pendingArchive[info.sessionId] ?: (info.archived || info.sessionId in appArchived)),
                    userArchived = pendingArchive[info.sessionId] ?: (info.archived || info.sessionId in appArchived),
                    workspace = workspace,
                    workspaceSize = workspace?.takeIf { !freed }?.let { workspaceSizes[it.id]?.first },
                    agentId = backendOf(info.sessionId).id,
                    agentName = backendOf(info.sessionId).displayName,
                )
            }
        val savedIds = saved.value.mapTo(HashSet()) { it.sessionId }
        // New chats before their file exists.
        val unsaved =
            open.values
                .filter { chat ->
                    chat.state.value.forking ||
                        chat.state.value.sessionId
                            .let { it == null || it !in savedIds }
                }.map { chat ->
                    val state = chat.state.value
                    // Archived before its agent lists it: the row shows it, like a saved one's.
                    val userArchived =
                        state.sessionId
                            ?.takeIf { !state.forking }
                            ?.let { pendingArchive[it] ?: (it in appArchived) } ?: false
                    ClaudeSessionRow(
                        key = chat.key,
                        // A fork that hasn't started still holds its source's id: the row must not
                        // let a rename or a delete reach the source's file.
                        sessionId = state.sessionId.takeIf { !state.forking },
                        title = state.title ?: state.items.firstPromptLine() ?: "",
                        lastPrompt = null,
                        cwd = state.cwd,
                        gitBranch = state.git?.branch,
                        lastModified = System.currentTimeMillis(),
                        appStatus = state.status,
                        unseenFinish = state.unseenFinish,
                        lastTurnFailed = state.lastTurnFailed,
                        asking = state.isAsking,
                        backgroundTasks = state.backgroundTasks.size,
                        openElsewhere = null,
                        project = projectOf(state.cwd),
                        workspace = workspaceOf(state.cwd),
                        workspaceSize = workspaceOf(state.cwd)?.let { workspaceSizes[it.id]?.first },
                        agentId = chat.backend.id,
                        agentName = chat.backend.displayName,
                        archived = userArchived,
                        userArchived = userArchived,
                    )
                }
        // Workspaces no session works in: made, but the app closed before their first message.
        // Listed so they can be opened, or deleted, rather than sit unseen on disk.
        val rowDirs = (unsaved + fromDisk).mapNotNull { it.cwd?.let { cwd -> File(cwd).absoluteFile.normalize().path } }
        val idle =
            knownWorkspaces
                .filter { ws -> rowDirs.none { it == ws.dir || it.startsWith(ws.dir + File.separator) } }
                .map { ws ->
                    val agent = ws.agentId?.let { backend(it) } ?: backend
                    ClaudeSessionRow(
                        key = WORKSPACE_KEY + ws.id,
                        sessionId = null,
                        title = ws.title,
                        lastPrompt = null,
                        cwd = ws.dir,
                        gitBranch = ws.repos.firstOrNull()?.branch,
                        lastModified = ws.createdAt,
                        appStatus = null,
                        openElsewhere = null,
                        project = ws.title,
                        workspace = ws,
                        workspaceSize = workspaceSizes[ws.id]?.first,
                        agentId = agent.id,
                        agentName = agent.displayName,
                        // Its sessions archived, then deleted by their agent: it stays under Archived.
                        archived = ws.archivedAt != null,
                        userArchived = ws.archivedAt != null,
                    )
                }
        val rows = (unsaved + fromDisk + idle).sortedByDescending { it.lastModified }
        // The list keys its items by the row's key, and a repeated one takes the window down.
        val unique = rows.distinctBy { it.key }
        if (unique.size < rows.size) Log.w(TAG) { "Dropped ${rows.size - unique.size} session rows with a repeated key" }
        _rows.value = unique
    }

    companion object {
        /** A container workstream stops after this long with no chat working in it. */
        const val CONTAINER_IDLE_MS = 15 * 60_000L
        private const val IDLE_CHECK_MS = 60_000L

        /** How often an archive's cleanup looks again at a setup script or a build it waits on. */
        private const val ARCHIVE_CLEANUP_POLL_MS = 2_000L

        private const val TAG = "ClaudeCodeService"

        /** How long [askAside] waits for an answer. */
        private const val ASIDE_TIMEOUT_MS = 180_000L

        /** How long [nameWorkstream] waits for the agent before naming the workstream from the prompt itself. */
        private const val NAMING_TIMEOUT_MS = 20_000L
        private const val NAMING_FOLDER = ".naming"
        private const val ASIDE_NO_TOOLS = "No tools here: answer from the conversation and the message alone."

        /** The repositories of the last workspace, offered first next time. */
        const val LAST_GROUP = "Last used"
        private const val WORKTREES_SUFFIX = "-worktrees"
        private const val PR_CHECK_MS = 10 * 60_000L
        private const val GATE_POLL_MS = 1_000L

        /** A run on older work, then one on this work. */
        private const val GATE_RUNS = 2

        /**
         * How long a publish waits on one run of the pre-push checks. Amethyst's (every module's
         * tests, then lint) can pass an hour on a busy machine. Codex's wait on an app tool,
         * `CodexModes.HOST_TOOL_TIMEOUT_SEC`, stays above [GATE_RUNS] of these.
         */
        private const val GATE_LIMIT_MS = 3 * 60 * 60_000L
        private const val GATE_TAIL_CHARS = 4_000
        private const val SIZE_CHECK_MS = 10 * 60_000L
        private const val AUTO_CLEANUP_EVERY_MS = 60 * 60_000L

        /** How long after its last pull request closes a workspace is kept: time to look back. */
        const val CLEANUP_AFTER_MS = 24 * 60 * 60_000L

        /** What the list read of Claude Code's session files, so a launch reads only what changed. */
        private const val SESSION_INDEX_FILE = "claude-session-index.json"

        /** The settings assistant's folder under the app's data: its sessions are the ones saved there. */
        const val ASSISTANT_FOLDER = "claude-settings-assistant"

        /** Where the assistant's sessions on the user's own AI key are saved, under the app's data. */
        const val ONLINE_SESSIONS_FOLDER = "assistant-sessions"

        /** The key of a workspace's row when no session works in it yet. */
        const val WORKSPACE_KEY = "workspace:"

        /**
         * Before a session a live chat left with `/clear`: its row opens that session's history,
         * while the chat goes on in the new one.
         */
        const val CLEARED_KEY = "cleared:"

        /** The app's one service. Its processes end with the app. */
        val shared: ClaudeCodeService by lazy {
            ClaudeCodeService().also { service ->
                Runtime.getRuntime().addShutdownHook(Thread({ service.shutdown() }, "claude-code-shutdown"))
            }
        }
    }
}
