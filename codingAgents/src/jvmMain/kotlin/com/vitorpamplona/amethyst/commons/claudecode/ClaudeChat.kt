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
import com.vitorpamplona.agents.AgentConnection
import com.vitorpamplona.agents.AgentEvent
import com.vitorpamplona.agents.AgentInfo
import com.vitorpamplona.agents.AgentNotInstalledException
import com.vitorpamplona.agents.AgentStartOptions
import com.vitorpamplona.agents.BackgroundTask
import com.vitorpamplona.agents.HostToolServer
import com.vitorpamplona.agents.ImageInput
import com.vitorpamplona.agents.ModelChoice
import com.vitorpamplona.agents.PermissionDecision
import com.vitorpamplona.agents.PermissionMode
import com.vitorpamplona.agents.PermissionRequest
import com.vitorpamplona.agents.PlanUsage
import com.vitorpamplona.agents.SlashCommand
import com.vitorpamplona.agents.TranscriptEntry
import com.vitorpamplona.agents.fromFile
import com.vitorpamplona.amethyst.commons.claudecode.containers.ContainerLaunch
import com.vitorpamplona.amethyst.commons.claudecode.containers.SetupFailedException
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

enum class ChatStatus {
    /** A saved session shown from its file; no process yet. It starts on the first message. */
    NOT_STARTED,
    STARTING,

    /** A turn is running. */
    WORKING,

    /** A tool call waits for the user's answer. */
    NEEDS_APPROVAL,

    /** The process is up and waiting for the next message. */
    READY,

    /** The process ended; the next message starts it again on the same session. */
    ENDED,
}

/** Why a chat couldn't run, worded by the UI. */
@Immutable
sealed interface ChatError {
    /** No `claude` executable was found. */
    data object NotInstalled : ChatError

    data class StartFailed(
        val message: String?,
    ) : ChatError

    /** The process ended on its own with an error; [stderr] is its last output. */
    data class Exited(
        val code: Int?,
        val stderr: String,
    ) : ChatError

    /** The session's folder is gone (a removed worktree): it can be read, not continued. */
    data object FolderGone : ChatError

    /** Another Claude Code has the session open: a second process would mix its turns in. */
    data object HeldElsewhere : ChatError

    /** The workstream's repositories could not be cloned; [message] is git's. */
    data class CloneFailed(
        val message: String?,
    ) : ChatError

    /** The container environment's setup script failed; [log] is the end of its output. */
    data class SetupFailed(
        val log: String,
    ) : ChatError
}

/** What a container workstream is getting ready before its agent can start. */
enum class PrepareStep {
    /** Building the agent image: the first time only, minutes. */
    IMAGE,

    /** Making the container and its network. */
    CONTAINER,

    /** Running the environment's setup script. */
    SETUP,
}

/** A step of getting ready, with the last lines of its output. */
@Immutable
data class Preparing(
    val step: PrepareStep,
    val lines: List<String> = emptyList(),
)

/**
 * The agent waits on the user: for an approval, or to read how a turn they didn't watch ended.
 * The list's rows and the drawer's badge both ask this, so they can't disagree.
 */
fun needsUser(
    status: ChatStatus?,
    unseenFinish: Boolean,
    backgroundTasks: Int = 0,
): Boolean =
    status == ChatStatus.NEEDS_APPROVAL ||
        // A turn that ended on work still running in the background isn't the user's yet.
        (unseenFinish && status != ChatStatus.WORKING && status != ChatStatus.STARTING && backgroundTasks == 0)

/** What a chat is for: work on code in a folder, or the settings assistant (no files, only settings tools). */
enum class ChatKind { CODE, SETTINGS }

/**
 * The user came back to a chat after [leftAt]: the rows after [afterId] ([ChatItem.id]) arrived
 * while no screen showed it, or while the app's window was in the background.
 */
@Immutable
data class NewSince(
    val afterId: Long,
    val leftAt: Long,
)

@Immutable
data class ClaudeChatState(
    val sessionId: String?,
    val cwd: String,
    val title: String?,
    val items: List<ChatItem> = emptyList(),
    /** The plan the agent keeps with its task tools, read back from [items]. */
    val tasks: List<AgentTask> = emptyList(),
    /** Text of the reply being written, before its message is complete. */
    val streamingText: String = "",
    val pendingPermissions: List<PermissionRequest> = emptyList(),
    val status: ChatStatus = ChatStatus.NOT_STARTED,
    val permissionMode: PermissionMode = PermissionMode.DEFAULT,
    val model: String? = null,
    /** What the turns run in this app have cost so far, as the CLI reports it. */
    val costUsd: Double? = null,
    val error: ChatError? = null,
    val historyLoaded: Boolean = false,
    /** What the CLI says it is doing in the running turn ("Writing hello.txt"). */
    val activity: String? = null,
    /** When the running turn started, for an elapsed-time label. */
    val turnStartedAt: Long? = null,
    /** The folder's git state, when it is a git checkout. */
    val git: GitWorkInfo? = null,
    /**
     * A copy of another session that hasn't started yet: [sessionId] is still the source's, and
     * the first message branches it into a session of its own.
     */
    val forking: Boolean = false,
    /** How much of the model's context the conversation fills, and how much it has, as the CLI last said. */
    val contextTokens: Long? = null,
    val contextWindow: Long? = null,
    /**
     * What a pending call to one of the chat's own tools would do, by request id ("Theme: SYSTEM →
     * DARK"), as an [ApprovalCard] the UI words in the user's language: the approval card shows it
     * in place of the tool's input.
     */
    val permissionCards: Map<String, ApprovalCard> = emptyMap(),
    /** [permissionCards] for a tool that only describes itself in English ([HostToolServer.describe]). */
    val permissionNotes: Map<String, String> = emptyMap(),
    val kind: ChatKind = ChatKind.CODE,
    /** The slash commands the CLI offers in this folder, once it said. */
    val commands: List<SlashCommand> = emptyList(),
    /** The models the user can pick, once the CLI said. */
    val models: List<ModelChoice> = emptyList(),
    /** The model the user picked ([ModelChoice.value]), or null for the CLI's default. */
    val modelChoice: String? = null,
    /** How many repositories a new workstream is still cloning; a message sent meanwhile waits for them. */
    val cloning: Int? = null,
    /** A container workstream's step before cloning or after it (image, container, setup); null when none runs. */
    val preparing: Preparing? = null,
    /** When the last turn run here ended: from then on the agent waits for the user. */
    val turnEndedAt: Long? = null,
    /** How long that turn ran, when it was timed. */
    val lastTurnMillis: Long? = null,
    /** That turn ended while no screen showed the chat: the user hasn't seen how it ended. */
    val unseenFinish: Boolean = false,
    /** That turn ended in an error (the agent's, or its process dying), not with an answer. */
    val lastTurnFailed: Boolean = false,
    /** Where the user left the chat, when rows came in while they were away: until they write again. */
    val newSince: NewSince? = null,
    /**
     * What the agent still runs in the background (subagents, shells), as it last said. A turn can
     * end on these: then the agent is waiting on them, not on the user, and starts a turn of its own
     * when one reports back.
     */
    val backgroundTasks: List<BackgroundTask> = emptyList(),
) {
    val isBusy: Boolean get() = status == ChatStatus.STARTING || status == ChatStatus.WORKING || status == ChatStatus.NEEDS_APPROVAL

    /** The agent is starting or working, not waiting on the user. */
    val isWorking: Boolean get() = status == ChatStatus.STARTING || status == ChatStatus.WORKING

    /** What the agent waits on is an answer to its questions, not an approval. */
    val isAsking: Boolean get() = pendingPermissions.firstOrNull()?.questions != null

    val needsUser: Boolean get() = needsUser(status, unseenFinish, backgroundTasks.size)
}

/**
 * One Claude Code conversation in the app: its history, and the CLI process that continues it.
 * Lives in [ClaudeCodeService], not in a screen, so a turn keeps running while the user reads
 * something else and the chat shows its progress when they come back.
 */
class ClaudeChat internal constructor(
    /** The chat's key in the service: the session id, or a temporary id for a new chat. */
    val key: String,
    resumeSessionId: String?,
    cwd: File,
    title: String?,
    permissionMode: PermissionMode,
    model: String?,
    /** The agent the chat talks to: its saved sessions, and how to start it. */
    val backend: AgentBackend,
    private val scope: CoroutineScope,
    private val onSessionChanged: () -> Unit,
    /** Reads the folder's git state; tests replace it. */
    private val inspectGit: suspend (File) -> GitWorkInfo? = { GitWorkspace.inspect(it) },
    /** The agent workstream [File] is in, if any: its pushes are guarded, to the branches made for it. */
    private val workstreamOf: (File) -> AgentWorkspace? = { null },
    /** The push scope each session first started with, kept across app restarts. */
    private val pushScopes: PushScopeStore = PushScopeStore.NONE,
    /** The push rules a guarded session starts with, for its repositories and its scope; tests replace it. */
    private val pushRulesFor: (repos: List<File>, scope: PushScope, hooksOf: List<File>) -> PushGuard.PushRules = { repos, scope, hooksOf ->
        PushGuard.environment(repos = repos, scope = scope, repoHooks = RepoAgentHooks.gitHookScript(hooksOf))
    },
    /** What to tell the agent about the folder it works in (a workstream's clones), if anything. */
    private val folderBrief: (File) -> String? = { null },
    /** Starts as a copy of [resumeSessionId]: its history, and a session of its own from the first message. */
    fork: Boolean = false,
    /** Whether another Claude Code process has this session open now. Called off the main thread. */
    private val heldElsewhere: (sessionId: String) -> Boolean = { false },
    /** Tools the app runs itself in this chat ([HostToolServer]), e.g. the settings assistant's. */
    private val mcpServers: List<HostToolServer> = emptyList(),
    /** Changes to how the agent starts for this chat: which tools it has, its instructions. */
    private val launchOptions: (AgentStartOptions) -> AgentStartOptions = { it },
    kind: ChatKind = ChatKind.CODE,
    /**
     * With [fork]: the copy is cut just before this message (its uuid), to ask it again
     * differently. The CLI cuts at the message's parent ([TranscriptEntry.parentUuid]).
     */
    private val forkBefore: TranscriptEntry? = null,
    /**
     * False when the session never said where it ran (a saved file with no cwd): [cwd] is then
     * only somewhere to show, and the chat refuses to start rather than resume there.
     */
    private val folderKnown: Boolean = true,
    /** The notes an app tool's result names, kept with its row ([ChatItem.ToolCall.notes]). */
    private val notesOf: (tool: String, result: String) -> List<Note> = { _, _ -> emptyList() },
    /**
     * Runs before the agent starts: brings back the folder's clones when its workstream was freed,
     * telling the callback how many repositories it makes. A failure ends the chat with its words.
     */
    private val restoreFolder: suspend (File, (Int) -> Unit) -> Unit = { _, _ -> },
    /** The time, for how long the user was away; tests replace it. */
    private val clock: () -> Long = System::currentTimeMillis,
    /**
     * The container the agent runs in for this folder, started if it was stopped; null to run it on
     * this computer. Throws [IOException] when the container can't run.
     */
    private val containerFor: suspend (File) -> ContainerLaunch? = { null },
    /** The agent said how much of the account's plan is used: for the service, which keeps it per agent. */
    private val onPlanUsage: (PlanUsage) -> Unit = {},
    /**
     * The first message of a new chat with no name went out: for the service, which asks the agent
     * for a title ([SessionTitles]). Called once, and never for a resumed session or a copy.
     */
    private val onFirstPrompt: (String) -> Unit = {},
) {
    private val workDir = cwd

    /**
     * The newest row when the last screen stopped showing the chat, and when: where the user left it.
     * [markSeen]: the chat showed its [ClaudeChatState.newSince] for [SEEN_MS] or more before, so
     * what that mark points at has been read.
     */
    private class Departure(
        val lastSeenId: Long,
        val at: Long,
        val markSeen: Boolean,
    )

    @Volatile
    private var departure: Departure? = null

    /** When the screens showing the chat started to, while one does. */
    @Volatile
    private var viewingSince = 0L

    /** Whether the agent may run in [workDir]: a folder the session named, and still there. */
    private fun canRunHere() = folderKnown && workDir.isDirectory

    /** Text for the composer when the chat first shows (a message to ask again); the screen takes it once. */
    @Volatile
    var draft: String? = null

    /**
     * What the user has typed and not sent yet. Kept on the chat, not in the screen, so a chat
     * drawn somewhere else (a tab moved out, the assistant's dock panel popped into a window of its
     * own, a chat opened again later) shows the same unfinished message.
     */
    @Volatile
    var unsent: String = ""

    /** The images attached to [unsent], as their files: the screen reads them again to show them. */
    @Volatile
    var unsentImages: List<File> = emptyList()

    /** What `--model` starts the process with; [setModel] changes it, and the running process. */
    @Volatile
    private var model: String? = model
    private val transcript = ChatTranscript(notesOf = notesOf)
    private val lock = Mutex()

    /** The user sent `/clear`, and the session it starts hasn't been reported yet. */
    @Volatile
    private var clearRequested = false

    /** Sessions this chat cleared away from: each stays on disk as a conversation of its own. */
    private val clearedFrom: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** The sessions this chat left with `/clear`: their rows open their own history, not this chat. */
    val clearedSessions: Set<String> get() = clearedFrom

    /** How many screens show the chat now: a turn that ends while one does is seen. */
    private val viewers = AtomicInteger(0)

    /** The last message as it went out, images and all: what [retry] sends again. */
    private class SentPrompt(
        val text: String,
        val images: List<ImageInput>,
        val files: List<File?>,
    )

    @Volatile private var lastSent: SentPrompt? = null

    /** Sends on their way but not yet running as a turn: a second Try again meanwhile would send twice. */
    private val sendsInFlight = AtomicInteger(0)

    /** When the user last sent a message here: one sent after an archive brings the user back to it. */
    @Volatile
    var lastSentAt = 0L
        private set

    /** The process was ended on purpose ([stopWhenIdle]): its end is no failure for the user to see. */
    @Volatile
    private var stoppedOnPurpose: AgentConnection? = null
    private var connection: AgentConnection? = null

    /**
     * Whether [connection] runs as the user's own account on this computer. A container's agent,
     * or one given a home of its own, may be signed in to another, so its plan usage isn't theirs.
     */
    @Volatile
    private var ownAccount = true

    /** Until the CLI names the copy's own session, the process starts with `--fork-session`. */
    private var forkOnStart = fork && resumeSessionId != null

    /** Set by [kill]: a process that finishes starting afterwards is stopped at once. */
    @Volatile
    private var killed = false

    /** What the session may push ([PushGuard]), fixed at its first start and reused by every later one. */
    @Volatile
    private var pushScope: PushScope? = null

    /** Set while a new workstream's repositories clone ([waitFor]): the agent starts in the folder once they are in. */
    @Volatile
    private var preparation: Deferred<Unit>? = null

    /** Done once a resumed session's history is in: a prompt sent earlier waits, so it lands after it. */
    private val historyReady = CompletableDeferred<Unit>().apply { if (resumeSessionId == null) complete(Unit) }

    /** Streamed text, gathered here and shown every [STREAM_PUBLISH_MS] rather than on every delta. */
    private val streamBuffer = StringBuilder()
    private var streamPublishedAt = 0L

    /** The name a new chat was given, for the CLI's session once it exists. */
    @Volatile
    private var titleToApply: String? = if (resumeSessionId == null) title else null

    /** Whether [onFirstPrompt] is still to come: only a new chat that has no name yet asks. */
    @Volatile
    private var titleWanted: Boolean = resumeSessionId == null && title.isNullOrBlank()

    private val _state =
        MutableStateFlow(
            ClaudeChatState(
                sessionId = resumeSessionId,
                cwd = cwd.absolutePath,
                title = title,
                permissionMode = permissionMode,
                model = model,
                modelChoice = model,
                historyLoaded = resumeSessionId == null,
                forking = fork && resumeSessionId != null,
                kind = kind,
            ),
        )
    val state: StateFlow<ClaudeChatState> = _state.asStateFlow()

    init {
        refreshGit()
        if (resumeSessionId != null) {
            scope.launch(Dispatchers.IO) {
                try {
                    val history = backend.transcript(resumeSessionId).let { all -> if (forkBefore != null) all.cutBefore(forkBefore.uuid) else all }
                    val subagents = backend.subagentTranscripts(resumeSessionId)
                    lock.withLock {
                        transcript.addHistory(history)
                        transcript.addSubagentHistory(subagents)
                        publish { it.copy(historyLoaded = true) }
                    }
                } finally {
                    historyReady.complete(Unit)
                }
            }
        }
    }

    private val _reviewed = MutableStateFlow<Set<String>>(emptySet())

    /** Review comments on the linked proposal already sent to Claude (event ids). */
    val reviewed: StateFlow<Set<String>> = _reviewed.asStateFlow()

    /** Sends reviewers' comments on the proposal as the next message, once each. */
    fun addressReview(
        ids: Collection<String>,
        prompt: String,
    ) {
        _reviewed.update { it + ids }
        send(prompt)
        // Kept on the branch, so the next session (or the next start of the app) doesn't offer them again.
        val branch = _state.value.git?.branch ?: return
        scope.launch {
            try {
                GitWorkspace.markReviewed(workDir, branch, ids)
            } catch (e: IOException) {
                Log.w(TAG, "Could not remember the reviewed comments", e)
            }
        }
    }

    /**
     * A screen shows the chat, in a window the user is in, until the returned function runs. What
     * the agent finished before is seen now; what it finishes meanwhile is seen as it happens.
     *
     * Coming back after [AWAY_MS] or more to rows that arrived meanwhile marks where the user left
     * ([ClaudeChatState.newSince]), for the screen to show what is new. Otherwise a mark the user
     * already had on screen for [SEEN_MS] goes away: they read what was new before they left. A mark
     * they left right after it appeared (a file dialog, a glance at another app) stays.
     */
    fun viewing(): () -> Unit {
        val now = clock()
        val left =
            if (viewers.getAndIncrement() == 0) {
                viewingSince = now
                departure.also { departure = null }
            } else {
                null
            }
        _state.update { state ->
            val newest = state.items.lastOrNull()?.id
            val newSince =
                when {
                    left == null -> state.newSince
                    now - left.at >= AWAY_MS && newest != null && newest > left.lastSeenId -> NewSince(left.lastSeenId, left.at)
                    left.markSeen -> null
                    else -> state.newSince
                }
            if (newSince == state.newSince && !state.unseenFinish) state else state.copy(unseenFinish = false, newSince = newSince)
        }
        val released = AtomicBoolean(false)
        return {
            if (released.compareAndSet(false, true) && viewers.decrementAndGet() == 0) {
                val at = clock()
                val current = _state.value
                departure =
                    Departure(
                        lastSeenId = current.items.lastOrNull()?.id ?: -1,
                        at = at,
                        markSeen = current.newSince != null && at - viewingSince >= SEEN_MS,
                    )
            }
        }
    }

    /**
     * Sends the user's last message again, for a turn that ended in an error: as it went out, images
     * included. False when it can't go out the same way (a saved session that kept no image, or an
     * image that can't be read): the caller offers its text to send by hand. A retry while one is
     * already on its way does nothing.
     */
    fun retry(): Boolean {
        if (_state.value.isBusy || sendsInFlight.get() > 0) return true
        lastSent?.let {
            send(it.text, it.images, it.files)
            return true
        }
        val last = _state.value.items.lastOrNull { it is ChatItem.UserText } as? ChatItem.UserText ?: return true
        if (last.images.isEmpty()) {
            send(last.text)
            return true
        }
        // A reopened chat shows its images from files written out of the session: they go again.
        val files = last.images.map { image -> image.file?.let(::File)?.takeIf { it.isFile } ?: return false }
        // Counted from now, so a second retry before the images are read does nothing.
        sendsInFlight.incrementAndGet()
        scope.launch {
            try {
                // Reading can shrink a large image: never on the caller's (the UI's) thread.
                val images = withContext(Dispatchers.IO) { files.map(ImageInput::fromFile) }
                send(last.text, images, files)
            } catch (e: IOException) {
                // The turn stays failed, so Try again is still offered.
                Log.w(TAG, "Could not read a saved image to send again", e)
            } finally {
                sendsInFlight.decrementAndGet()
            }
        }
        return true
    }

    /** The user hasn't seen how a turn ended unless a screen showed the chat as it did. */
    private fun unseen(): Boolean = viewers.get() == 0

    /**
     * Makes the chat wait for [cloning] before the agent starts: the workstream's [repositories] are
     * cloning into its folder. A failure ends the chat with git's words.
     */
    fun waitFor(
        cloning: Deferred<Unit>,
        repositories: Int,
    ) {
        preparation = cloning
        publish { it.copy(cloning = repositories) }
        scope.launch {
            try {
                cloning.await()
                publish { it.copy(cloning = null, preparing = null) }
                refreshGit()
            } catch (e: CancellationException) {
                throw e
            } catch (e: SetupFailedException) {
                publish { it.copy(cloning = null, preparing = null, status = ChatStatus.ENDED, error = ChatError.SetupFailed(e.log)) }
            } catch (e: Exception) {
                publish { it.copy(cloning = null, preparing = null, status = ChatStatus.ENDED, error = ChatError.CloneFailed(e.message)) }
            }
        }
    }

    /** Shows [step] of a container workstream getting ready, adding [line] to what it says; null [step] when it is done. */
    fun preparing(
        step: PrepareStep?,
        line: String? = null,
    ) {
        publish { state ->
            if (step == null) {
                state.copy(preparing = null)
            } else {
                val lines = if (state.preparing?.step == step) state.preparing.lines else emptyList()
                state.copy(preparing = Preparing(step, if (line.isNullOrBlank()) lines else (lines + line.take(LINE_SHOWN)).takeLast(LINES_SHOWN)))
            }
        }
    }

    /** The environment's setup failed (again): the chat says so with its output, and waits for the user. */
    fun setupFailed(log: String) {
        publish { it.copy(preparing = null, status = ChatStatus.ENDED, error = ChatError.SetupFailed(log)) }
    }

    /** The setup that ended the chat is settled (run again, or gone without): the chat can start. */
    fun setupSettled() {
        publish { if (it.error is ChatError.SetupFailed) it.copy(error = null, status = ChatStatus.READY, preparing = null) else it }
    }

    /** Re-reads the folder's git state: after a turn, and when the chat is shown. */
    fun refreshGit() {
        scope.launch {
            val info = inspectGit(workDir)
            _state.update { it.copy(git = info) }
            info?.reviewed?.let { saved -> _reviewed.update { it + saved } }
        }
    }

    /**
     * Sends a message, starting the process first if it isn't running. [images] go with it
     * (read with [ImageInput.fromFile]); [imageFiles] are where they came from, to show them.
     */
    fun send(
        text: String,
        images: List<ImageInput> = emptyList(),
        imageFiles: List<File?> = emptyList(),
    ) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() && images.isEmpty()) return
        // The CLI answers `/clear` by starting a new session: the next one to start is the cleared one.
        if (trimmed == CLEAR_COMMAND) clearRequested = true
        val sent = images.mapIndexed { i, image -> SentImage(image.name, imageFiles.getOrNull(i)?.absolutePath) }
        lastSent = SentPrompt(trimmed, images, imageFiles)
        lastSentAt = System.currentTimeMillis()
        sendsInFlight.incrementAndGet()
        scope.launch {
            try {
                sendNow(trimmed, images, sent)
            } finally {
                sendsInFlight.decrementAndGet()
            }
        }
    }

    private suspend fun sendNow(
        trimmed: String,
        images: List<ImageInput>,
        sent: List<SentImage>,
    ) {
        historyReady.await()
        // Every way of sending lands here (the composer, review comments, questions from the
        // Changes screen), so this is where a session held elsewhere is kept read-only.
        val current = _state.value
        val id = current.sessionId
        if (id != null && !current.forking && connection == null && heldElsewhere(id)) {
            publish { it.copy(error = ChatError.HeldElsewhere) }
            return
        }
        lock.withLock {
            transcript.addPrompt(trimmed, sent)
            // A slash command says nothing about the conversation: the first real message names it.
            if (titleWanted && trimmed.isNotEmpty() && !trimmed.startsWith("/")) {
                titleWanted = false
                if (_state.value.title.isNullOrBlank()) onFirstPrompt(trimmed)
            }
            publish {
                it.copy(
                    status = ChatStatus.WORKING,
                    error = null,
                    activity = null,
                    turnStartedAt = it.turnStartedAt ?: System.currentTimeMillis(),
                    unseenFinish = false,
                    lastTurnFailed = false,
                    // Writing again is being caught up: what was new is just the conversation now.
                    newSince = null,
                )
            }
        }
        // A workstream still cloning: the prompt shows now, and goes out once its folder is ready.
        try {
            preparation?.await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Said here too: this prompt marked the chat as working after [waitFor] ended it.
            endTurnWithError(ChatError.CloneFailed(e.message)) { it.copy(cloning = null) }
            return
        }
        // A freed workstream: its clones come back first, shown as cloning.
        try {
            var restored = false
            restoreFolder(workDir) { repositories ->
                restored = true
                publish { it.copy(cloning = repositories) }
            }
            if (restored) {
                publish { it.copy(cloning = null) }
                refreshGit()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            endTurnWithError(ChatError.CloneFailed(e.message)) { it.copy(cloning = null) }
            return
        }
        val c = ensureStarted() ?: return
        try {
            c.send(trimmed, images)
        } catch (e: IOException) {
            Log.w(TAG, "Could not send to ${backend.displayName}", e)
            endTurnWithError(ChatError.StartFailed(e.message))
        }
    }

    fun approve(
        request: PermissionRequest,
        always: Boolean,
    ) = answer(request, PermissionDecision.Allow(updatedPermissions = if (always) request.suggestions else null))

    fun deny(request: PermissionRequest) = answer(request, PermissionDecision.Deny("The user declined this tool call."))

    /** Answers the agent's questions ([PermissionRequest.questions]). */
    fun answerQuestions(
        request: PermissionRequest,
        answers: PermissionDecision.Answer,
    ) = answer(request, answers)

    /** Closes the agent's questions unanswered; the agent goes on without them. */
    fun dismissQuestions(request: PermissionRequest) = answer(request, PermissionDecision.Deny("The user dismissed the questions without answering them."))

    /** The app's own questions ([confirm]) the user said yes to. */
    private val confirmed: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /**
     * Asks the user about [card] in this chat and waits for the answer: the app's own question,
     * for a [tool] of its own that must not run on the agent's word. It holds in every permission
     * mode, since the agent's program has no part in it. False when the user declines, stops the
     * turn, or the turn ends first.
     */
    suspend fun confirm(
        tool: String,
        input: JsonObject,
        card: ApprovalCard,
    ): Boolean {
        val id = "$OWN_REQUEST${UUID.randomUUID()}"
        val request =
            PermissionRequest(
                requestId = id,
                toolName = tool,
                displayName = null,
                description = null,
                title = null,
                input = input,
                toolUseId = null,
                decisionReason = null,
                blockedPath = null,
                suggestions = JsonArray(emptyList()),
                suppressAlwaysAllow = true,
                defaultToNo = true,
                agentId = null,
            )
        try {
            publish { it.copy(pendingPermissions = it.pendingPermissions + request, status = ChatStatus.NEEDS_APPROVAL, permissionCards = it.permissionCards + (id to card.tidied())) }
            // Whatever ends the question takes it off the list: an answer, Stop, the turn's or the process's end.
            _state.first { state -> state.pendingPermissions.none { it.requestId == id } }
            return confirmed.remove(id)
        } finally {
            confirmed.remove(id)
            publish { state ->
                val left = state.pendingPermissions.filter { it.requestId != id }
                val answered = left.isEmpty() && state.status == ChatStatus.NEEDS_APPROVAL
                state.copy(pendingPermissions = left, permissionCards = state.permissionCards - id, status = if (answered) ChatStatus.WORKING else state.status)
            }
        }
    }

    private fun answer(
        request: PermissionRequest,
        decision: PermissionDecision,
    ) {
        if (request.requestId.startsWith(OWN_REQUEST)) {
            // Not the agent's question: nothing goes to it, [confirm] is waiting.
            if (decision is PermissionDecision.Allow && _state.value.pendingPermissions.any { it.requestId == request.requestId }) confirmed.add(request.requestId)
            publish { state ->
                val left = state.pendingPermissions.filter { it.requestId != request.requestId }
                state.copy(pendingPermissions = left, status = if (left.isEmpty() && state.status == ChatStatus.NEEDS_APPROVAL) ChatStatus.WORKING else state.status)
            }
            return
        }
        scope.launch {
            val c = connection ?: return@launch
            publish { state ->
                val left = state.pendingPermissions.filter { it.requestId != request.requestId }
                state.copy(pendingPermissions = left, status = if (left.isEmpty()) ChatStatus.WORKING else ChatStatus.NEEDS_APPROVAL)
            }
            try {
                c.respond(request, decision)
            } catch (e: IOException) {
                Log.w(TAG, "Could not answer Claude Code", e)
            }
        }
    }

    /** Stops the running turn; the process stays up for the next message. */
    fun interrupt() {
        scope.launch {
            val c = connection ?: return@launch
            publish { it.copy(pendingPermissions = emptyList()) }
            c.interrupt()
        }
    }

    /**
     * Uses [value] (a [ModelChoice.value], null for the default) from the next message on: the
     * running process switches at once, and a new one starts with it.
     */
    fun setModel(value: String?) {
        model = value
        publish { it.copy(modelChoice = value) }
        scope.launch {
            val c = connection ?: return@launch
            try {
                c.setModel(value)
            } catch (e: IOException) {
                Log.w(TAG, "Could not switch the model", e)
            }
        }
    }

    /**
     * Learns the CLI's commands and models before the first message, so the composer can offer
     * them: from an earlier start in the same folder, or by starting the CLI briefly.
     */
    fun loadCliInfo() {
        if (_state.value.commands.isNotEmpty() || connection != null) return
        scope.launch(Dispatchers.IO) {
            val info = cliInfoCache[infoKey()] ?: probe() ?: return@launch
            remember(info)
            lock.withLock { publish { if (it.commands.isEmpty()) it.copy(commands = info.commands, models = info.models) else it } }
        }
    }

    private suspend fun probe(): AgentInfo? {
        if (!canRunHere() || killed) return null
        val options = AgentStartOptions(cwd = workDir, hostTools = mcpServers, probeOnly = true).let(launchOptions)
        val c =
            try {
                backend.start(options, scope)
            } catch (e: AgentNotInstalledException) {
                return null
            } catch (e: IOException) {
                Log.w(TAG, "Could not ask Claude Code for its commands", e)
                return null
            }
        // No message was sent, so no session is saved: closing stdin just ends it.
        return c.info.also { c.close() }
    }

    /** Each agent offers its own commands and models, per folder. */
    private fun infoKey() = backend.id + ":" + workDir.absolutePath

    private fun remember(info: AgentInfo) {
        cliInfoCache[infoKey()] = info
    }

    fun setPermissionMode(mode: PermissionMode) {
        publish { it.copy(permissionMode = mode) }
        scope.launch { connection?.setPermissionMode(mode) }
    }

    /** Renames through the running process when there is one, so the CLI keeps the title. */
    internal suspend fun renameLive(title: String): Boolean {
        val renamed = connection?.rename(title) ?: return false
        if (renamed) publish { it.copy(title = title) }
        return renamed
    }

    internal fun titleChanged(title: String) = publish { it.copy(title = title) }

    /** A name for a session that doesn't exist yet: shown now, given to the session when the CLI creates it. */
    internal fun nameBeforeStart(title: String) {
        titleWanted = false
        titleToApply = title
        publish { it.copy(title = title) }
    }

    /**
     * Gives the session the push scope [change] makes of its own, and ends its process after the
     * running turn: the next message resumes the session with a guard that knows it. The scope
     * lives in the process's environment, where the agent can't change it.
     */
    internal fun regrantPush(change: (PushScope) -> PushScope) {
        pushScope = pushScope?.let(change)
        // Closing the process's input mid-turn would lose the answers the turn still waits on: the
        // reply to the tool call that asked for this, a permission prompt. A running turn ends first.
        if (_state.value.isBusy) restartAfterTurn = true else close()
    }

    /** [regrantPush] came during a turn: the process ends once it does. */
    @Volatile
    private var restartAfterTurn = false

    /** Ends the process after the running turn. */
    fun close() {
        scope.launch { connection?.close() }
    }

    /**
     * Ends the process, and what it still runs in the background, once the agent stops working:
     * the session was archived. A turn waiting on the user (a permission, a question) ends too, as
     * nobody is going to answer it. Unlike [kill], the next message starts the process again.
     */
    suspend fun stopWhenIdle(
        /** When the session was archived: a message the user sent since means they are back in it. */
        archivedAt: Long,
        /** Asked again just before the stop: false when the session was brought back meanwhile. */
        stillWanted: () -> Boolean = { true },
    ): Boolean {
        fun userIsBack() = lastSentAt > archivedAt || !stillWanted()

        // A message sent before the archive and not started yet is work too: it runs first.
        fun idle() = !_state.value.isWorking && sendsInFlight.get() == 0
        while (true) {
            // Looked at again now and then: being brought back, or a send ending, changes no status.
            while (!idle() && !userIsBack()) {
                withTimeoutOrNull(IDLE_RECHECK_MS) { _state.first { !it.isWorking && sendsInFlight.get() == 0 } }
            }
            if (userIsBack()) return false
            val stopped =
                lock.withLock {
                    // A turn that started meanwhile (the agent's own, a subagent reporting back) runs to its end first.
                    if (!idle() || userIsBack()) return@withLock false
                    val c = connection ?: return@withLock true
                    // Stopped already, and not yet seen to end: once is enough.
                    if (stoppedOnPurpose === c) return@withLock true
                    stoppedOnPurpose = c
                    // Waits for the process to exit: not on the main thread.
                    withContext(Dispatchers.IO) { c.kill() }
                    true
                }
            if (stopped) return true
        }
    }

    /**
     * Ends the process now (app exit, session deleted), and one still starting as soon as it is
     * up. Blocks briefly while the process exits: call it off the main thread.
     */
    fun kill() {
        killed = true
        connection?.kill()
    }

    private suspend fun ensureStarted(): AgentConnection? =
        lock.withLock {
            connection?.let { if (it.isRunning) return@withLock it }
            if (killed) return@withLock null
            // A removed worktree, or a session that never named its folder: resuming elsewhere
            // (the home folder) would run the session there.
            if (!canRunHere()) {
                endTurnWithError(ChatError.FolderGone)
                return@withLock null
            }
            publish { it.copy(status = ChatStatus.STARTING) }
            val current = _state.value
            val container =
                try {
                    containerFor(workDir)
                } catch (e: SetupFailedException) {
                    // Settled before only by the user's Retry or Go on without it: the card that offers them.
                    publish { it.copy(preparing = null, status = ChatStatus.ENDED, error = ChatError.SetupFailed(e.log)) }
                    return@withLock null
                } catch (e: IOException) {
                    Log.w(TAG, "Could not start the workstream's container", e)
                    endTurnWithError(ChatError.StartFailed(e.message))
                    return@withLock null
                }
            val options = if (container != null) containerOptions(current, container) else hostOptions(current)
            val started =
                try {
                    backend.start(options, scope)
                } catch (e: AgentNotInstalledException) {
                    endTurnWithError(ChatError.NotInstalled)
                    return@withLock null
                } catch (e: IOException) {
                    Log.w(TAG, "Could not start Claude Code", e)
                    endTurnWithError(ChatError.StartFailed(e.message))
                    return@withLock null
                }
            if (killed) {
                started.kill()
                return@withLock null
            }
            connection = started
            ownAccount = options.container == null && options.environment.keys.none { it in ACCOUNT_HOMES }
            val info = started.info
            if (info != null) remember(info)
            publish { it.copy(status = ChatStatus.WORKING, commands = info?.commands ?: it.commands, models = info?.models ?: it.models) }
            scope.launch { collect(started) }
            started
        }

    /**
     * How the agent starts in a container: the image's agent at the same path, with the clones as
     * its folders and the container's variables. No push guard: the container holds no credential,
     * and pushes go through the app's GitHub proxy, which applies the same rules.
     */
    private fun containerOptions(
        current: ClaudeChatState,
        container: ContainerLaunch,
    ) = AgentStartOptions(
        cwd = workDir,
        resumeSessionId = current.sessionId,
        forkSession = forkOnStart,
        forkAt = if (forkOnStart) forkBefore?.parentUuid else null,
        model = model,
        permissionMode = current.permissionMode,
        blockedCommands = NO_MERGING,
        commandGuard = SessionCommandGuard,
        // A virtual screen and a run folder of this chat's own: tools/desktop-run in two chats of one container don't meet.
        environment = container.environment + displayOf(key),
        container = container.exec,
        additionalDirectories = container.clones,
        hostTools = mcpServers,
        instructions = folderBrief(workDir),
    ).let(launchOptions)

    /** How the agent starts on this computer, its pushes guarded in a nostr checkout or a workstream. */
    private suspend fun hostOptions(current: ClaudeChatState): AgentStartOptions {
        // A nostr checkout, or an agent workstream: its pushes go through the guard, merging is the user's.
        // A session once guarded stays so, with the scope it first started with, whatever the folder has become.
        val workstream = workstreamOf(workDir)
        val known = pushScope ?: current.sessionId?.let { id -> withContext(Dispatchers.IO) { pushScopes.load(id) } }
        val nostrCheckout = known != null || workstream != null || (current.git ?: inspectGit(workDir))?.repo != null
        // Clones below the folder the agent starts in: Claude Code loads neither their instructions nor their hooks itself.
        // Listed with the push rules, the only sessions that have any (a workstream is always guarded).
        var clones = emptyList<File>()
        val pushRules =
            if (nostrCheckout) {
                withContext(Dispatchers.IO) {
                    val repos = repos(workDir)
                    clones = repos.filter { it != workDir }
                    val scope = PushGuard.scopeFor(known, current.sessionId, pushScopes) { PushGuard.capture(repos, workstream) }
                    pushScope = scope
                    // The folder's own hooks Claude Code already runs before the push: only the clones' run from git.
                    pushRulesFor(repos, scope, clones)
                }
            } else {
                null
            }
        return AgentStartOptions(
            cwd = workDir,
            resumeSessionId = current.sessionId,
            forkSession = forkOnStart,
            forkAt = if (forkOnStart) forkBefore?.parentUuid else null,
            model = model,
            permissionMode = current.permissionMode,
            // As on Claude Code on the web: the agent pushes branches and opens pull requests when asked;
            // merging, tags, deleting branches and moving the default branch stay the user's.
            blockedCommands = if (nostrCheckout) NO_MERGING else emptyList(),
            // The same, read finer and in every permission mode: gh api writes, flags anywhere, the guard's own config.
            commandGuard = if (nostrCheckout) SessionCommandGuard else null,
            // The SDK too, so a Gradle build the agent runs finds it as a terminal's would.
            environment = AndroidSdk.environment() + pushRules?.environment.orEmpty(),
            // The git the guard was checked with, ahead of an older one the agent's PATH may find first.
            pathFirst = pushRules?.pathFirst.orEmpty(),
            // A workstream's chat runs above its clones, where the agent would never load their own
            // instructions and skills: each clone is added as a folder of the session's own.
            additionalDirectories = if (workstream != null) clones else emptyList(),
            hostTools = mcpServers,
            instructions = listOfNotNull(folderBrief(workDir), pushRules?.note).joinToString("\n\n").ifEmpty { null },
        ).let(launchOptions)
    }

    private suspend fun collect(c: AgentConnection) {
        c.events.collect { event -> lock.withLock { onEvent(event) } }
        // stdout closed: the process ended.
        val code = c.close()
        lock.withLock {
            // A newer process already took over (the user sent a message as this one died): its
            // turn is not this one's to end.
            if (connection !== c) return@withLock
            connection = null
            val onPurpose = stoppedOnPurpose === c
            if (onPurpose) stoppedOnPurpose = null
            val wasBusy = _state.value.isBusy
            val error = if (code != null && code != 0 && wasBusy) ChatError.Exited(code, c.stderrTail().takeLast(STDERR_SHOWN)) else null
            if (wasBusy && onPurpose) {
                // Waiting on the user when the session was archived: nobody was going to answer. It
                // ends quietly, not as a failure that asks for the user.
                finishTurn(failed = false, tellUser = false) { it.copy(status = ChatStatus.ENDED, backgroundTasks = emptyList()) }
            } else if (wasBusy) {
                // A turn the process's end cut short is over too, and failed: the user has to look.
                transcript.addNotice(NoticeKind.PROCESS_ENDED)
                finishTurn(failed = true) { it.copy(status = ChatStatus.ENDED, error = error ?: it.error, backgroundTasks = emptyList()) }
            } else {
                // The background tasks lived in the process: they are gone with it.
                publish { it.copy(status = ChatStatus.ENDED, pendingPermissions = emptyList(), streamingText = "", activity = null, turnStartedAt = null, backgroundTasks = emptyList()) }
            }
        }
        onSessionChanged()
    }

    private fun onEvent(event: AgentEvent) {
        when (event) {
            is AgentEvent.SessionStarted -> {
                val isNewSession = _state.value.sessionId != event.sessionId
                // The conversation the user cleared: its rows go, and the session it was stays on disk.
                val previous = _state.value.sessionId
                val cleared = isNewSession && clearRequested && previous != null
                if (cleared) {
                    clearRequested = false
                    clearedFrom += previous
                    transcript.clear()
                    transcript.addNotice(NoticeKind.CLEARED)
                }
                // The copy has its own session now: later starts resume it, not the source.
                if (isNewSession) forkOnStart = false
                // The new session (or the copy) keeps the push scope it started with, for its later starts.
                if (isNewSession) pushScope?.let { kept -> scope.launch(Dispatchers.IO) { pushScopes.save(event.sessionId, kept) } }
                publish {
                    // A turn the agent started by itself (a background subagent reported back).
                    val ownTurn = it.status == ChatStatus.READY
                    it.copy(
                        status = if (ownTurn) ChatStatus.WORKING else it.status,
                        turnStartedAt = if (ownTurn) System.currentTimeMillis() else it.turnStartedAt,
                        forking = it.forking && !isNewSession,
                        sessionId = event.sessionId,
                        contextTokens = if (cleared) null else it.contextTokens,
                        model = event.model ?: it.model,
                        permissionMode = event.permissionMode ?: it.permissionMode,
                    )
                }
                if (isNewSession) onSessionChanged()
                titleToApply?.let { name ->
                    titleToApply = null
                    scope.launch { if (!renameLive(name)) Log.w(TAG) { "Could not name the session $name" } }
                }
            }

            is AgentEvent.Reply -> {
                transcript.addAssistantBlocks(event.content)
                streamBuffer.setLength(0)
                val used = event.contextTokens
                publish { it.copy(streamingText = "", contextTokens = used ?: it.contextTokens) }
            }

            is AgentEvent.ToolResults -> {
                transcript.addUserBlocks(event.content, typedByUser = false)
                publish { it }
            }

            is AgentEvent.Subagent -> {
                // A subagent's own messages go inside the call that started it.
                if (event.fromAgent) transcript.addSubagentAssistant(event.toolUseId, event.content) else transcript.addSubagentUser(event.toolUseId, event.content)
                publish { it }
            }

            AgentEvent.ReplyStarted -> {
                streamBuffer.setLength(0)
                publish { it.copy(streamingText = "") }
            }

            is AgentEvent.ReplyDelta -> {
                // Many small deltas a second: each would re-lay the whole reply out.
                streamBuffer.append(event.text)
                val now = System.currentTimeMillis()
                if (now - streamPublishedAt >= STREAM_PUBLISH_MS) {
                    streamPublishedAt = now
                    val text = streamBuffer.toString()
                    publish { it.copy(streamingText = text) }
                }
            }

            is AgentEvent.ApprovalRequested -> {
                val asked = event.request
                // A call to one of this chat's own tools: say what it would do, from the tool itself.
                val own =
                    mcpServers.firstNotNullOfOrNull { server ->
                        val prefix = server.qualifiedName("")
                        if (asked.toolName.startsWith(prefix)) server to asked.toolName.removePrefix(prefix) else null
                    }
                val card = own?.let { (server, tool) -> (server as? ApprovalCards)?.card(tool, asked.input) }
                val note = if (card == null) own?.let { (server, tool) -> server.describe(tool, asked.input) } else null
                // A post or a payment is asked about each time: no "don't ask again", and No by default.
                val permission =
                    if (own != null && own.first.alwaysAsks(own.second)) {
                        asked.copy(suggestions = JsonArray(emptyList()), parsedSuggestions = emptyList(), suppressAlwaysAllow = true, defaultToNo = true)
                    } else {
                        asked
                    }
                publish {
                    it.copy(
                        pendingPermissions = it.pendingPermissions + permission,
                        status = ChatStatus.NEEDS_APPROVAL,
                        permissionCards = if (card != null) it.permissionCards + (permission.requestId to card) else it.permissionCards,
                        permissionNotes = if (note != null) it.permissionNotes + (permission.requestId to note) else it.permissionNotes,
                    )
                }
                // What the card needs from the relays (a recipient's DM relays) loads now; the card
                // says it again while the call still waits.
                if (card != null) {
                    val (server, tool) = own
                    scope.launch {
                        withTimeoutOrNull(ApprovalCards.PREPARE_TIMEOUT_MS) { (server as? ApprovalCards)?.prepare(tool, asked.input) }
                        val again = (server as? ApprovalCards)?.card(tool, asked.input)?.tidied() ?: return@launch
                        publish { state -> if (state.pendingPermissions.any { it.requestId == permission.requestId }) state.copy(permissionCards = state.permissionCards + (permission.requestId to again)) else state }
                    }
                }
            }

            is AgentEvent.ApprovalWithdrawn -> {
                publish { state ->
                    val left = state.pendingPermissions.filter { it.requestId != event.requestId }
                    state.copy(pendingPermissions = left, status = if (left.isEmpty() && state.status == ChatStatus.NEEDS_APPROVAL) ChatStatus.WORKING else state.status)
                }
            }

            is AgentEvent.Activity -> {
                publish { it.copy(activity = event.text) }
            }

            is AgentEvent.PlanUsageUpdated -> {
                if (ownAccount) onPlanUsage(event.usage)
            }

            is AgentEvent.ContextUsage -> {
                publish { it.copy(contextTokens = event.tokens ?: it.contextTokens, contextWindow = event.window ?: it.contextWindow) }
            }

            is AgentEvent.PlanUpdated -> {
                transcript.setPlan(event.steps)
                publish { it }
            }

            is AgentEvent.SubagentRunning -> {
                transcript.setSubagentRunning(event.toolUseId, event.running)
                publish { it }
            }

            is AgentEvent.BackgroundTasks -> {
                publish { it.copy(backgroundTasks = event.tasks) }
                // The sessions list shows whether a finished turn still waits on these.
                onSessionChanged()
            }

            is AgentEvent.TurnEnded -> {
                when {
                    event.interrupted -> transcript.addNotice(NoticeKind.INTERRUPTED)
                    event.failure != null -> transcript.addNotice(NoticeKind.TURN_FAILED, event.failure)
                }
                // A turn the user stopped needs no telling.
                finishTurn(failed = event.failure != null, tellUser = !event.interrupted) {
                    it.copy(status = ChatStatus.READY, costUsd = event.costUsd ?: it.costUsd, contextWindow = event.contextWindow ?: it.contextWindow)
                }
                refreshGit()
                onSessionChanged()
                if (restartAfterTurn) {
                    restartAfterTurn = false
                    close()
                }
            }
        }
    }

    /**
     * Ends the running turn, however it ended: an answer, an error from the agent, the process
     * dying, or a start that never happened. Times it, says whether it [failed], and marks it for
     * the user when no screen showed it end ([tellUser]).
     */
    private fun finishTurn(
        failed: Boolean,
        tellUser: Boolean = true,
        change: (ClaudeChatState) -> ClaudeChatState,
    ) {
        val now = System.currentTimeMillis()
        publish {
            val started = it.turnStartedAt
            change(it).copy(
                activity = null,
                streamingText = "",
                pendingPermissions = emptyList(),
                turnStartedAt = null,
                turnEndedAt = now,
                lastTurnMillis = started?.let { start -> now - start },
                unseenFinish = tellUser && unseen(),
                lastTurnFailed = failed,
            )
        }
        // Opened as the turn ended: [viewing] may have cleared the flag before this set it.
        if (!unseen()) _state.update { if (it.unseenFinish) it.copy(unseenFinish = false) else it }
    }

    /** A turn that ended before the agent could answer: it couldn't start, a clone failed, the message didn't go out. */
    private fun endTurnWithError(
        error: ChatError,
        change: (ClaudeChatState) -> ClaudeChatState = { it },
    ) = finishTurn(failed = true) { change(it).copy(status = ChatStatus.ENDED, error = error) }

    /** Applies [change] and refreshes the rows from the transcript. */
    private fun publish(change: (ClaudeChatState) -> ClaudeChatState) {
        _state.update { change(it).copy(items = transcript.snapshot(), tasks = transcript.tasks()) }
    }

    companion object {
        /** Starts the request ids of the app's own questions ([confirm]); the agents number theirs otherwise. */
        private const val OWN_REQUEST = "amethyst-confirm-"

        /** The CLI command that empties the conversation and starts a new session. */
        const val CLEAR_COMMAND = "/clear"

        /** How often [stopWhenIdle] looks again at what no status change announces. */
        private const val IDLE_RECHECK_MS = 500L

        /** The variables that point an agent at another account's sign-in: Claude Code's and Codex's. */
        val ACCOUNT_HOMES = setOf("CLAUDE_CONFIG_DIR", "CODEX_HOME")

        /** The X display and desktop-run folder of chat [key] inside its container. */
        fun displayOf(key: String): Map<String, String> {
            val display = ":${100 + (key.hashCode() and 0x7fffffff) % 400}"
            return mapOf("DISPLAY" to display, "AMETHYST_DISPLAY" to display, "AMETHYST_RUN_DIR" to "/tmp/amethyst-run-${key.filter { it.isLetterOrDigit() }.take(24)}")
        }

        private const val LINES_SHOWN = 6
        private const val LINE_SHOWN = 300

        private const val TAG = "ClaudeChat"

        /** How long away counts as having left: shorter (a file dialog, a glance elsewhere) doesn't mark what's new. */
        const val AWAY_MS = 30_000L

        /** How long a chat shows its "new since" mark before what it points at counts as read. */
        const val SEEN_MS = 3_000L

        /** What the CLI offered in each folder: commands and models change rarely, and asking starts a process. */
        private val cliInfoCache = ConcurrentHashMap<String, AgentInfo>()

        /** The history before the message [uuid], or all of it when it isn't there. */
        internal fun List<TranscriptEntry>.cutBefore(uuid: String): List<TranscriptEntry> {
            val at = indexOfFirst { it.uuid == uuid }
            return if (at < 0) this else subList(0, at)
        }

        private const val STREAM_PUBLISH_MS = 50L

        /**
         * What a session on a nostr repository or in a workstream may not run (command prefixes):
         * merging a pull request or proposal (the app does, once the user approves: [MergeToolServer]), marking or closing one, publishing the repository's
         * announcement or state (its branches and tags, signed), releases (tags), moving the
         * default branch outside git push, and skipping the push guard. Pushing a branch and
         * opening a pull request or proposal are allowed, as on Claude Code on the web.
         *
         * Prefixes catch a slip, not an agent set on getting around them: a reordered
         * `gh api … -X PUT …/merge` gets past them, which [SessionCommandGuard] catches; a script
         * the agent wrote gets past both.
         */
        val NO_MERGING =
            listOf(
                "gh pr merge",
                "gh pr review",
                "gh pr close",
                "gh release",
                "gh repo sync",
                "gh repo edit",
                "gh repo delete",
                "gh repo rename",
                "gh repo archive",
                "gh api -X PUT",
                "gh api -XPUT",
                "gh api --method PUT",
                "git push --no-verify",
                "ngit pr merge",
                "ngit merge",
                "ngit pr close",
                "ngit pr applied",
                "ngit sync",
                "ngit init",
                "ngit repo",
                "ngit release",
                "ngit account export",
                "amy git init",
                "amy git announce",
                "amy git state",
                "amy git merge",
                "amy git applied",
                "amy git merged",
                "amy git resolved",
                "amy git close",
            )
        private const val STDERR_SHOWN = 2_000

        /**
         * Git config, through the environment, that sends the session's pushes to a transport
         * that doesn't exist: an empty `pushInsteadOf` prefix matches every URL, and one per
         * URL in [remoteUrls] outranks the user's own rewrites (git takes the longest prefix, so
         * `url.git@github.com:.pushInsteadOf https://github.com/` would otherwise win). Unlike
         * [NO_MERGING]'s command rules, `git -C . push`, `/usr/bin/git push`, a script or
         * `--no-verify` don't get around it. The app's own push runs in its own process and is
         * untouched. Fetching still works.
         *
         * It guards against a push by habit or by mistake, not against an agent set on pushing:
         * git config the session writes itself wins (a `remote.<name>.pushurl` skips
         * `pushInsteadOf`, a local rewrite as long as ours ties and is read first), as does a
         * token passed on the command line. Only the permission prompts stand in the way of that.
         *
         * Added after any config [parent] already passes this way (a proxy's URL rewrites,
         * credential settings), which a fresh count would drop.
         */
        fun noPushEnvironment(
            parent: Map<String, String> = System.getenv(),
            remoteUrls: Collection<String> = emptyList(),
        ): Map<String, String> {
            val n = parent["GIT_CONFIG_COUNT"]?.toIntOrNull()?.coerceAtLeast(0) ?: 0
            val prefixes = listOf("") + remoteUrls.filter { it.isNotBlank() }.distinct()
            return buildMap {
                put("GIT_CONFIG_COUNT", (n + prefixes.size).toString())
                prefixes.forEachIndexed { i, prefix ->
                    put("GIT_CONFIG_KEY_${n + i}", "url.$NO_PUSH_URL.pushInsteadOf")
                    put("GIT_CONFIG_VALUE_${n + i}", prefix)
                }
            }
        }

        private const val NO_PUSH_URL = "publishing-is-the-users-step-in-amethyst://"

        /** The repository in [dir], or the clones one folder down (a workspace's). */
        fun repos(dir: File): List<File> = (listOf(dir) + dir.listFiles().orEmpty().filter { it.isDirectory }).filter { File(it, ".git").exists() }

        /** The remote URLs of [repos] of [dir], push URLs included, as [noPushEnvironment] wants them. */
        fun remoteUrls(dir: File): List<String> = repos(dir).flatMap { GitWorkspace.remoteUrls(it) }.distinct()
    }
}
