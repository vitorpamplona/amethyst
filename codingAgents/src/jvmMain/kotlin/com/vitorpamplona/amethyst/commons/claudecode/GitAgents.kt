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

import com.vitorpamplona.agents.AgentBackend
import com.vitorpamplona.agents.PermissionMode
import com.vitorpamplona.amethyst.commons.gitRepo.dal.isSeriesRoot
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentActivity
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentPolicies
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentPolicy
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentQueued
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentReview
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentReviews
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentRole
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentSession
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentState
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitWorkItem
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitWorkItems
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitWorkStart
import com.vitorpamplona.amethyst.commons.nip34Git.authority.GitAuthority
import com.vitorpamplona.amethyst.commons.nip34Git.observeGitAnnouncements
import com.vitorpamplona.amethyst.commons.nip34Git.observeGitRepositoryActivity
import com.vitorpamplona.amethyst.commons.nip34Git.status.GitStatuses
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip34Git.issue.GitIssueEvent
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.Volatile
import kotlin.coroutines.cancellation.CancellationException

/**
 * The desktop's coding agents as the git screens see them ([GitAgentActivity]): the sessions each
 * issue or pull request has, from the workstreams' records; each repository's policy; and the
 * queue those policies fill. What a policy starts is a workstream like any other, in a mode that
 * asks nothing (it may run with nobody watching) and that publishes nothing: a review becomes a
 * draft ([GitAgentReviews]), work a branch the user publishes.
 */
class GitAgents(
    private val service: ClaudeCodeService,
    private val scope: CoroutineScope,
    private val reviewsFile: File = File(service.agentWorkspaces.root, REVIEWS_FILE),
    private val cache: EventCache = LocalCache,
) : GitAgentActivity {
    override val sessions: StateFlow<List<GitAgentSession>> =
        service.rows
            .map { rows -> rows.mapNotNull(::sessionOf) }
            .distinctUntilChanged()
            .stateIn(scope, SharingStarted.Eagerly, emptyList())

    override val policies: StateFlow<Map<String, GitAgentPolicy>> =
        service.preferences
            .map { it.gitPolicies }
            .distinctUntilChanged()
            .stateIn(scope, SharingStarted.Eagerly, service.preferences.value.gitPolicies)

    /** One queued item and what it starts from. */
    private class Pending(
        val queued: GitAgentQueued,
        val start: GitWorkStart,
    )

    private val pending = MutableStateFlow<List<Pending>>(emptyList())

    override val queue: StateFlow<List<GitAgentQueued>> =
        pending.map { list -> list.map { it.queued } }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    override val concurrency: Int = CONCURRENCY

    // [ClaudeCodeService.installed] holds only the agents whose program was found.
    override fun canStart(): Boolean = service.installed.value.isNotEmpty()

    override fun setPolicy(policy: GitAgentPolicy) {
        // Turning a part on later doesn't reach back to what came before the policy began.
        val since = policies.value[policy.repository]?.enabledAt ?: policy.enabledAt
        val saved = policy.copy(enabledAt = since)
        service.setGitPolicy(saved)
        // What it queued under the old one waits only if the new one still picks it.
        pending.update { list -> list.filter { it.queued.item.repository != saved.repository || stillWanted(saved, it.queued.item) } }
    }

    /** Whether [policy] still gives [item] its role, as [consider] would decide it now. */
    private fun stillWanted(
        policy: GitAgentPolicy,
        item: GitWorkItem,
    ): Boolean {
        if (!policy.isActive) return false
        val account = account ?: return true
        val note = cache.getNoteIfExists(item.id) ?: return false
        return GitAgentPolicies.decide(policy, candidateOf(note, account, cache.gitAuthority) ?: return false) == item.role
    }

    override fun removePolicy(repository: String) {
        service.removeGitPolicy(repository)
        pending.update { list -> list.filter { it.queued.item.repository != repository } }
    }

    override fun dequeue(itemId: HexKey) {
        pending.update { list -> list.filter { it.queued.item.id != itemId } }
    }

    /** The account whose follows and key the policies go by: the one on screen. */
    @Volatile
    private var account: Account? = null

    fun bind(account: Account) {
        this.account = account
    }

    fun unbind(account: Account) {
        if (this.account === account) this.account = null
    }

    /** The items a policy started a session for in this run, by `<id>:<role>`, until that session shows. */
    private val started = ConcurrentHashMap.newKeySet<String>()

    private var jobs: List<Job> = emptyList()

    /** Loads the saved reviews, keeps them saved, and starts watching the repositories with a policy. Once. */
    @Synchronized
    fun start() {
        if (jobs.isNotEmpty()) return
        jobs =
            listOf(
                // Read off the first frame, then one writer, always of the latest drafts: a write
                // per change could land out of order and save an older set over a newer one.
                scope.launch(Dispatchers.IO) {
                    loadReviews()
                    GitAgentReviews.reviews
                        .drop(1)
                        .conflate()
                        .collect { saveReviews(it.values) }
                },
                // The sessions and the policies are read with the service's list: once, soon after
                // launch, so the git screens show the sessions on their items and a policy sees what
                // is already running before it starts anything.
                scope.launch {
                    delay(START_DELAY_MS)
                    if (!service.loaded.value) service.refresh()
                },
                scope.launch { watchPolicies() },
                // A session that ends makes room for the next in line.
                scope.launch { sessions.collect { pump() } },
                // So does a plan's usage falling back under the budget, or an agent being installed.
                scope.launch { service.planUsage.usage.collect { pump() } },
                scope.launch { service.installed.collect { pump() } },
            )
    }

    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    private suspend fun watchPolicies() {
        // Not before the sessions are known: an item a session already works on is not queued again.
        service.loaded.first { it }
        policies
            .map { map -> map.values.filter { it.isActive } }
            .distinctUntilChanged()
            .collectLatest { active ->
                coroutineScope {
                    active.forEach { policy ->
                        val address = Address.parse(policy.repository) ?: return@forEach
                        launch {
                            // The repository's items as the cache keeps them, not a scan of the whole
                            // cache on each burst; read again when its coordinates (its announcements) change.
                            cache
                                .observeGitAnnouncements(address.dTag)
                                .map { cache.gitAuthority.coordinatesToTag(address).map { it.toValue() } }
                                .distinctUntilChanged()
                                .flatMapLatest { coordinates ->
                                    combine(
                                        cache.observeNotes(Filter(kinds = GitWorkItems.KINDS.toList(), tags = mapOf("a" to coordinates))),
                                        cache.observeGitRepositoryActivity(address.dTag),
                                    ) { notes, _ -> notes }
                                }.debounce(DEBOUNCE_MS)
                                .collect { notes -> consider(policy, address, notes) }
                        }
                    }
                }
            }
    }

    /** Queues each of [address]'s items [policy] acts on and that no session took yet. */
    internal fun consider(
        policy: GitAgentPolicy,
        address: Address,
        notes: List<Note>,
    ) {
        val account = account ?: return
        val authority = cache.gitAuthority
        // The roles each item already has, from the sessions, the queue and the starts in flight.
        val taken = HashMap<HexKey, MutableSet<GitAgentRole>>()
        sessions.value.forEach { taken.getOrPut(it.item.id) { HashSet() }.add(it.item.role) }
        pending.value.forEach { taken.getOrPut(it.queued.item.id) { HashSet() }.add(it.queued.item.role) }
        started.forEach { key -> GitAgentRole.entries.firstOrNull { key.endsWith(":$it") }?.let { taken.getOrPut(key.substringBefore(':')) { HashSet() }.add(it) } }
        val label = policy.workOnLabel?.trim()?.ifEmpty { null }
        var added = false
        notes.forEach { note ->
            val event = note.event ?: return@forEach
            // Older than the policy, only a maintainer's label can still hand it over: skip the rest cheaply.
            if (event.createdAt < policy.enabledAt && (label == null || event.kind != GitIssueEvent.KIND)) return@forEach
            val handled = taken[event.id].orEmpty()
            val candidate = candidateOf(note, account, authority) ?: return@forEach
            val role = GitAgentPolicies.decide(policy, candidate, handled) ?: return@forEach
            val start = GitWorkItems.start(note, role, address, automated = true, me = account.signer.pubKey, authority = authority) ?: return@forEach
            if (start.cloneUrl == null) return@forEach
            pending.update { it + Pending(GitAgentQueued(start.item, System.currentTimeMillis() / 1000), start) }
            added = true
        }
        if (added) pump()
    }

    /** The facts about [note] a policy decides on, for [account]. */
    private fun candidateOf(
        note: Note,
        account: Account,
        authority: GitAuthority,
    ): GitAgentPolicies.Candidate? {
        val event = note.event ?: return null
        return GitAgentPolicies.Candidate(
            kind = event.kind,
            createdAt = event.createdAt,
            byMaintainer = authority.isMemberAt(event.pubKey, event, event.createdAt),
            byFollow = account.isFollowing(event.pubKey),
            byMe = event.pubKey == account.signer.pubKey,
            labels = GitAgentPolicies.maintainerLabels(note, authority),
            isOpen = !GitStatuses.isClosedOrResolved(note, authority),
            isSeriesReply = (event as? GitPatchEvent)?.let { !it.isSeriesRoot() } == true,
        )
    }

    private val pumpLock = Mutex()

    /** Starts the next queued items while fewer than [concurrency] automated sessions run and the agent's plan has room. */
    private fun pump() {
        scope.launch {
            pumpLock.withLock {
                while (true) {
                    val visible = sessions.value
                    val shown = visible.map { startedKey(it.item.id, it.item.role) }.toSet()
                    started.removeAll(shown)
                    val running = visible.count { it.item.automated && it.state == GitAgentState.WORKING } + started.size
                    if (running >= concurrency) return@withLock
                    val next = pending.value.firstOrNull() ?: return@withLock
                    // A review or triage hands its draft back through the app's tool: an agent without host tools can't.
                    val agent = service.preferredAgent()?.takeIf { it.capabilities.hostTools || next.start.item.role == GitAgentRole.WORK } ?: return@withLock
                    if (overBudget(agent)) return@withLock
                    pending.update { list -> list.filter { it !== next } }
                    started.add(startedKey(next.start.item.id, next.start.item.role))
                    try {
                        launchSession(next.start, agent)
                    } catch (e: CancellationException) {
                        started.remove(startedKey(next.start.item.id, next.start.item.role))
                        throw e
                    } catch (e: Exception) {
                        // No session will show for it: give its slot back. It isn't queued again
                        // this run unless its activity changes, so a broken item doesn't loop.
                        started.remove(startedKey(next.start.item.id, next.start.item.role))
                        Log.w(TAG, "Could not start the agent for ${next.start.item.id}", e)
                    }
                }
            }
        }
    }

    private suspend fun launchSession(
        start: GitWorkStart,
        agent: AgentBackend,
    ) {
        val url = start.cloneUrl ?: return
        val item = start.item
        service.newWorkstream(
            urls = listOf(url),
            name = workstreamName(item),
            agent = agent,
            permissionMode = automatedMode(agent.capabilities.modes),
            firstMessage = FirstMessage(GitItemBriefs.automatedMessage(item, start.content)),
            item = item,
            start = start.tip?.takeIf { !item.isIssue }?.let { ItemStart(it, start.fetchUrls) },
        )
    }

    /** Whether [agent]'s plan is too close to its limit to spend on work nobody asked for now. */
    private fun overBudget(agent: AgentBackend): Boolean {
        val tightest =
            service.planUsage.usage.value[agent.id]
                ?.asOf(System.currentTimeMillis())
                ?.tightest ?: return false
        return tightest.limited || tightest.usedPercent >= BUDGET_PERCENT
    }

    private fun loadReviews() {
        if (!reviewsFile.isFile) return
        try {
            GitAgentReviews.load(json.decodeFromString(ListSerializer(GitAgentReview.serializer()), reviewsFile.readText()))
        } catch (e: IOException) {
            Log.w(TAG, "Could not read $reviewsFile", e)
        } catch (e: SerializationException) {
            Log.w(TAG, "Could not read $reviewsFile", e)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Could not read $reviewsFile", e)
        }
    }

    private val saveLock = Any()

    private fun saveReviews(reviews: Collection<GitAgentReview>) {
        val kept = reviews.sortedByDescending { it.createdAt }.take(MAX_REVIEWS)
        synchronized(saveLock) {
            try {
                val dir = reviewsFile.absoluteFile.parentFile
                if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Could not create $dir")
                val tmp = File(dir, reviewsFile.name + ".tmp")
                tmp.writeText(json.encodeToString(ListSerializer(GitAgentReview.serializer()), kept))
                if (!tmp.renameTo(reviewsFile)) {
                    if (reviewsFile.exists() && !reviewsFile.delete()) throw IOException("Could not replace $reviewsFile")
                    if (!tmp.renameTo(reviewsFile)) throw IOException("Could not save $reviewsFile")
                }
            } catch (e: IOException) {
                Log.w(TAG, "Could not save the agents' reviews", e)
            }
        }
    }

    companion object {
        private const val TAG = "GitAgents"
        const val REVIEWS_FILE = "git-reviews.json"

        /** How many automated sessions run at once. */
        const val CONCURRENCY = 2

        /** At this much of a plan's tightest window used, policies wait. */
        const val BUDGET_PERCENT = 80
        private const val MAX_REVIEWS = 200
        private const val DEBOUNCE_MS = 2_000L

        private val json = Json { ignoreUnknownKeys = true }

        private fun startedKey(
            id: HexKey,
            role: GitAgentRole,
        ) = "$id:$role"

        /** The session row of a workstream made for an item, as the git screens show it. */
        fun sessionOf(row: ClaudeSessionRow): GitAgentSession? {
            val item = row.workspace?.item ?: return null
            val state =
                when {
                    row.archived -> GitAgentState.ARCHIVED
                    row.needsYou -> GitAgentState.NEEDS_YOU
                    row.appStatus == ChatStatus.WORKING || row.appStatus == ChatStatus.STARTING -> GitAgentState.WORKING
                    else -> GitAgentState.IDLE
                }
            return GitAgentSession(row.key, row.title, row.agentName, item, state, row.lastModified)
        }

        /** A workstream's name for [item]: its role and title, so the folder and branch say what it is. */
        fun workstreamName(item: GitWorkItem): String {
            val verb =
                when (item.role) {
                    GitAgentRole.REVIEW -> "review"
                    GitAgentRole.TRIAGE -> "triage"
                    GitAgentRole.WORK -> if (item.isIssue) "fix" else "update"
                }
            return "$verb " + (item.title?.take(48) ?: item.id.take(8))
        }

        /**
         * The mode an automated session runs in: nobody may be watching, so nothing may wait on an
         * answer. Every role goes in the workstream's hands-off mode, as its branch is its own and
         * nothing leaves it: a review or triage commits its small fixes there, and the user sends them.
         */
        fun automatedMode(modes: List<PermissionMode>): PermissionMode = workstreamModeOf(modes)

        /** How long after launch the service's sessions are first read: out of the way of the first screen. */
        private const val START_DELAY_MS = 3_000L

        /** The one per process, bound to [ClaudeCodeService.shared]. */
        val shared: GitAgents by lazy { GitAgents(ClaudeCodeService.shared, CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() } }
    }
}
