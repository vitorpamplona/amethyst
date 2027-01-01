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
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException

/** One repository of the workspace on the pull requests screen. */
@Immutable
data class WorkspaceRepoRow(
    val status: WorkspaceRepoStatus,
    /** The pull request its branch opened, once there is one. */
    val pullRequest: PullRequestInfo?,
    /** Title and description for a new pull request: from its commits. */
    val draftTitle: String,
    val draftBody: String,
    /** The NIP-34 repository it was cloned from: its changes go back as a proposal. */
    val nostr: NostrRepoRef? = null,
    /** `owner/name` on GitHub, when it is there: where a pull request opens. */
    val gitHub: String? = null,
    /** The user can't push to it: the branch goes to their fork. */
    val viaFork: Boolean = false,
    /** The pull request the agent asked the user to open ([PublishToolServer]), until one is open or opened after it. */
    val request: PublishRequest? = null,
) {
    val name get() = status.repo.name
}

/** Why a repository's pull request didn't open: `gh`'s or git's words, and whether the push got through. */
@Immutable
data class PullRequestError(
    val reason: String,
    val pushed: Boolean,
) {
    /** The first line, for the card; the rest behind "Details". */
    val summary: String get() = reason.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: reason

    val hasDetails: Boolean get() = reason.trim().contains('\n')
}

/** A workspace session's repositories and their pull requests. */
class ClaudeCodeWorkspaceViewModel(
    private val service: ClaudeCodeService,
    key: String,
) : ViewModel() {
    val chat: ClaudeChat? = service.chat(key)
    val workspace: AgentWorkspace? =
        chat
            ?.state
            ?.value
            ?.cwd
            ?.let { service.agentWorkspaces.of(File(it)) }

    // What the last look found, shown at once when the screen comes back while a new look runs.
    private val _rows = MutableStateFlow(workspace?.let { lastRows[it.id] }.orEmpty())
    val rows: StateFlow<List<WorkspaceRepoRow>> = _rows.asStateFlow()

    /** Only while there is nothing to show yet: a refresh over shown rows replaces them when it ends. */
    private val _loading = MutableStateFlow(_rows.value.isEmpty())
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private val _restoring = MutableStateFlow(false)

    /** Set while a freed workstream's clones are made again, for what needs them ([withClones]). */
    val restoring: StateFlow<Boolean> = _restoring.asStateFlow()

    /** The repository whose pull request is being opened, and why the last one failed. */
    private val _opening = MutableStateFlow<String?>(null)
    val opening: StateFlow<String?> = _opening.asStateFlow()

    private val _errors = MutableStateFlow<Map<String, PullRequestError>>(emptyMap())

    /** By repository folder; the workspace's own (removing it) under "". */
    val errors: StateFlow<Map<String, PullRequestError>> = _errors.asStateFlow()

    /** Whether the user's `gh` is installed: without it, pull requests can't be opened from here. */
    val hasGh: Boolean = GitHubPullRequests.find() != null

    private var refreshing: Job? = null
    private var generation = 0

    /** Whether the workstream's clones are gone (freed): its checks wait for them to come back. */
    private val freed = MutableStateFlow(false)

    /** [repo]'s build gate: one per clone, the same one the Propose screen runs. */
    private fun gateOf(repo: String): BuildGate? = workspace?.let { service.buildGateAt(File(it.dir, repo)) }

    /** Each repository's checks, by folder, for the branch as it is now. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val gates: StateFlow<Map<String, GateState>> =
        combine(_rows.map { rows -> rows.map { it.name } }, freed, ::Pair)
            .distinctUntilChanged()
            .flatMapLatest { (names, isFreed) ->
                val gates = names.mapNotNull { name -> gateOf(name)?.let { name to it } }
                if (gates.isEmpty()) {
                    flowOf(emptyMap())
                } else {
                    combine(gates.map { (name, gate) -> gate.state.map { name to it } }) { states ->
                        // Without its clone a repository shows no script: its checks are still to run.
                        states.associate { (name, state) -> name to if (isFreed && state == GateState.None) GateState.NotRun else state }
                    }
                }
            }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Where [repo]'s last run of the checks wrote its whole output. */
    fun gateLogFile(repo: String): StateFlow<File?> = gateOf(repo)?.logFile ?: MutableStateFlow(null)

    /** [repo]'s last run of the checks, up to its last two million characters. */
    fun fullGateLog(repo: String): String = gateOf(repo)?.fullLog().orEmpty()

    /** Runs [repo]'s checks, in its clone: a freed workstream's come back first. */
    fun runGate(repo: String) {
        viewModelScope.launch {
            if (!ensureClones()) return@launch
            gateOf(repo)?.start()
        }
    }

    /** Stops [repo]'s checks. */
    fun cancelGate(repo: String) {
        gateOf(repo)?.cancel()
    }

    init {
        refresh()
    }

    /** Reads each repository's state again; a refresh still running gives way to this one. */
    fun refresh() {
        val known = workspace ?: return
        refreshing?.cancel()
        val self = ++generation
        refreshing =
            viewModelScope.launch {
                if (_rows.value.isEmpty()) _loading.value = true
                try {
                    // As the service knows it now: it may have been freed, or brought back, since the screen opened.
                    val ws = service.workspaceAt(known.dir) ?: known
                    // An equal list changes nothing on screen: StateFlow drops it.
                    _rows.value = if (ws.isFreed) freedRows(ws) else cloneRows(ws)
                    freed.value = ws.isFreed
                    // A commit since the checks ran outdates their pass.
                    if (!ws.isFreed) ws.repos.forEach { gateOf(it.name)?.recheck() }
                    lastRows[known.id] = _rows.value
                    checkProposals(ws)
                } finally {
                    // A refresh that gave way leaves the bar to the one that replaced it.
                    if (generation == self) _loading.value = false
                }
            }
    }

    private var proposalsCheck: Job? = null

    /** When each open Nostr proposal's relays were last read, by its link. */
    private val proposalCheckedAt = ConcurrentHashMap<String, Long>()

    /**
     * Reads the status of [ws]'s open Nostr proposals from their relays, all at once and off the
     * rows' way, at most once a [PROPOSAL_CHECK_MS] each, and shows the rows again when one changed.
     */
    private fun checkProposals(ws: AgentWorkspace) {
        if (proposalsCheck?.isActive == true) return
        val now = System.currentTimeMillis()
        val due =
            ws.repos.mapNotNull { repo ->
                val saved = ws.pullRequests[repo.name]?.takeIf { it.isOpen && NostrProposalPublisher.isNostr(it.url) } ?: return@mapNotNull null
                if (now - (proposalCheckedAt[saved.url] ?: 0L) < PROPOSAL_CHECK_MS) return@mapNotNull null
                repo to saved
            }
        if (due.isEmpty()) return
        proposalsCheck =
            viewModelScope.launch {
                val changed =
                    due
                        .map { (repo, saved) ->
                            async {
                                proposalCheckedAt[saved.url] = System.currentTimeMillis()
                                val repoRef = withContext(Dispatchers.IO) { service.nostrRepoOf(File(ws.dir, repo.name), repo) }
                                val read = service.nostrProposals.state(saved.url, repoRef)
                                if (read != null && read.state != saved.state) {
                                    service.recordPullRequest(ws.id, repo.name, read)
                                    true
                                } else {
                                    false
                                }
                            }
                        }.awaitAll()
                if (changed.any { it }) refresh()
            }
    }

    /** The repositories as their clones are now. */
    private suspend fun cloneRows(ws: AgentWorkspace): List<WorkspaceRepoRow> =
        service.agentWorkspaces.status(ws).map { status ->
            val dir = File(ws.dir, status.repo.name)
            val subjects =
                GitWorkspace
                    .git(dir, "log", "--format=%s", "origin/${status.repo.baseBranch}..HEAD")
                    ?.lines()
                    ?.filter { it.isNotBlank() }
                    .orEmpty()
            val nostr = GitWorkspace.git(dir, "config", "--get", "branch.${status.repo.branch}.${GitWorkspace.KEY_REPO}")?.trim()
            row(ws, status, dir, subjects, nostr)
        }

    /**
     * A freed workstream's repositories, from what it kept ([AgentWorkspaces.freedRepos]): seeing
     * them, and its pull requests, doesn't bring the clones back; opening one does.
     */
    private suspend fun freedRows(ws: AgentWorkspace): List<WorkspaceRepoRow> {
        val kept = withContext(Dispatchers.IO) { service.agentWorkspaces.freedRepos(ws) }
        // No clone: `gh` runs in the workstream's folder, and asks by URL or by repository.
        val folder = File(ws.dir)
        return ws.repos.map { repo ->
            val summary = kept[repo.name]
            row(ws, WorkspaceRepoStatus(repo, ahead = summary?.ahead ?: 0, uncommitted = 0), folder, summary?.subjects.orEmpty(), summary?.nostrRepo)
        }
    }

    private suspend fun row(
        ws: AgentWorkspace,
        status: WorkspaceRepoStatus,
        /** Where `git` and `gh` run for it: its clone, or the workstream's folder when freed. */
        dir: File,
        /** Its commits' subjects, newest first. */
        subjects: List<String>,
        nostr: String?,
    ): WorkspaceRepoRow {
        val gitHub = GitHubPullRequests.gitHubRepo(status.repo.url)
        val saved = ws.pullRequests[status.repo.name]
        val pr =
            if (saved != null && NostrProposalPublisher.isNostr(saved.url)) {
                // A Nostr proposal, as last seen: its relays are read after the rows show ([checkProposals]).
                PullRequestInfo(saved.url, saved.state, saved.isDraft, saved.checkedAt)
            } else if (gitHub == null && nostr != null) {
                // Only on Nostr: gh has nothing to find.
                null
            } else {
                GitHubPullRequests.state(dir, status.repo.branch, upstream = gitHub, knownUrl = saved?.url)
            }
        // The session list shows it from the saved record, without asking GitHub.
        if (pr != null) service.recordPullRequest(ws.id, status.repo.name, pr)
        // The agent's request, until a pull request is open: then it was answered, here or elsewhere.
        val request = ws.publishRequests[status.repo.name]
        val asked = pendingRequest(request, pr)
        if (request != null && asked == null) service.recordPublishRequest(ws.id, status.repo.name, null)
        return WorkspaceRepoRow(
            status = status,
            pullRequest = pr,
            draftTitle = asked?.title ?: subjects.lastOrNull() ?: ws.title,
            draftBody = asked?.body ?: subjects.reversed().joinToString("\n") { "- $it" },
            nostr = NostrRepoRef.fromConfig(nostr),
            gitHub = gitHub,
            viaFork = gitHub != null && pr == null && GitHubPullRequests.needsFork(GitHubPullRequests.permission(dir, gitHub)),
            request = asked,
        )
    }

    /** Declines the agent's request to publish [repo]: the form stays, with the commits' own title and description. */
    fun dismissRequest(repo: String) {
        val ws = workspace ?: return
        service.recordPublishRequest(ws.id, repo, null)
        refresh()
    }

    /**
     * Brings a freed workstream's clones back, for what needs them: opening a pull request,
     * seeing the changes, sending a proposal. False, with the reason shown, when they can't come.
     */
    private suspend fun ensureClones(): Boolean {
        val known = workspace ?: return false
        val ws = service.workspaceAt(known.dir) ?: known
        if (!ws.isFreed) return true
        _restoring.value = true
        _errors.update { it - "" }
        return try {
            service.restoreWorkspace(ws)
            refresh()
            true
        } catch (e: IOException) {
            Log.w("ClaudeCodeWorkspace", "Could not bring the clones back", e)
            _errors.update { it + ("" to PullRequestError(e.message ?: ws.dir, pushed = false)) }
            false
        } finally {
            _restoring.value = false
        }
    }

    /** Runs [action] (a screen that reads the clones) once they are there. */
    fun withClones(action: () -> Unit) {
        viewModelScope.launch { if (ensureClones()) action() }
    }

    /** Pushes the repository's branch and opens its pull request, on the user's click. */
    fun openPullRequest(
        repo: String,
        title: String,
        body: String,
        draft: Boolean,
    ) {
        val ws = workspace ?: return
        val row = _rows.value.firstOrNull { it.name == repo } ?: return
        if (_opening.value != null) return
        _opening.value = repo
        _errors.update { it - repo }
        viewModelScope.launch {
            try {
                // A freed workstream pushes from its clones: they come back first.
                if (!ensureClones()) return@launch
                // Only work the checks passed on goes out. The buttons wait for a pass already;
                // this looks again, for a commit since: the cheap look first, the gate's card says what is missing.
                val gate = gateOf(repo)
                gate?.recheck()
                if (gate != null && !gate.stateNow().allowsPublishing) return@launch
                // The same path the agent's publish takes ([PublishToolServer.OPEN]): the repository's
                // agent hooks, the checks, the push and gh, one at a time per clone, recorded.
                val request = PublishRequest(title.trim(), body.trim(), draft, System.currentTimeMillis())
                when (val outcome = service.openPullRequest(service.workspaceAt(ws.dir) ?: ws, row.status.repo, request, via = PublishPlace.GITHUB.takeIf { row.status.repo.onGitHub })) {
                    is PublishOutcome.Blocked -> {
                        _errors.update { it + (repo to PullRequestError(outcome.reason, outcome.pushed)) }
                        // gh may have failed because the pull request already exists: it shows.
                        if (outcome.pushed) refresh()
                    }

                    is PublishOutcome.Opened -> {
                        refresh()
                    }
                }
            } finally {
                _opening.value = null
            }
        }
    }

    private val _addingRepository = MutableStateFlow(false)

    /** A repository is being cloned into the workstream ([addRepository]). */
    val addingRepository: StateFlow<Boolean> = _addingRepository.asStateFlow()

    private val _addRepositoryError = MutableStateFlow<String?>(null)

    /** Why the last [addRepository] failed, in git's or the app's words. */
    val addRepositoryError: StateFlow<String?> = _addRepositoryError.asStateFlow()

    /** What "Add repository" offers: the same picker as a new workstream's ([RepoPickerModel]). */
    val repoPicker = RepoPickerModel(service, viewModelScope)

    /**
     * Adds [urls] to the workstream, one after another, with push access for its chats
     * ([ClaudeCodeService.addRepository]), then shows them; [onAdded] once all are there. The first
     * that fails stops the rest and says why; those added before it stay.
     */
    fun addRepositories(
        urls: List<String>,
        onAdded: () -> Unit,
    ) {
        val ws = workspace ?: return
        val clean = urls.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (_addingRepository.value || clean.isEmpty()) return
        _addingRepository.value = true
        _addRepositoryError.value = null
        viewModelScope.launch {
            try {
                clean.forEach { url -> service.addRepository(service.workspaceAt(ws.dir) ?: ws, url) }
                onAdded()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _addRepositoryError.value = e.message ?: e::class.simpleName
            } finally {
                _addingRepository.value = false
                refresh()
            }
        }
    }

    /** Asks the agent to commit what it changed in [repo], so the branch has something to propose. */
    fun askToCommit(repo: String) {
        chat?.send("Commit the changes in the `$repo` folder on the current branch, with a clear message. Don't push.")
    }

    /** Ends the session and removes its clones; the mirrors stay for the next one. */
    fun deleteWorkspace(onDone: () -> Unit) {
        val ws = workspace ?: return
        viewModelScope.launch {
            try {
                service.deleteWorkspace(ws)
                onDone()
            } catch (e: IOException) {
                Log.w("ClaudeCodeWorkspace", "Could not remove the workspace", e)
                _errors.update { it + ("" to PullRequestError(e.message ?: ws.dir, pushed = false)) }
            }
        }
    }

    companion object {
        /** How often the screen reads an open Nostr proposal's status from its relays. */
        private const val PROPOSAL_CHECK_MS = 60_000L

        /**
         * The agent's [request] while it still waits on the user, given the branch's pull request
         * [pr] as GitHub has it now: answered once one is open, or once one was opened after the
         * request. An earlier pull request, merged or closed before the agent asked, answers nothing.
         */
        internal fun pendingRequest(
            request: PublishRequest?,
            pr: PullRequestInfo?,
        ): PublishRequest? {
            if (request == null || pr == null) return request
            val answered = pr.isOpen || (pr.createdAt != null && pr.createdAt >= request.requestedAt)
            return request.takeIf { !answered }
        }

        /** Each workspace's rows as last seen, by workspace id, for as long as the app runs. */
        private val lastRows = ConcurrentHashMap<String, List<WorkspaceRepoRow>>()
    }
}
