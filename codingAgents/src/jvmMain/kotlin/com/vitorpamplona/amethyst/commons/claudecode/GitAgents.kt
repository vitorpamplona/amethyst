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
import com.vitorpamplona.amethyst.commons.nip34Git.observeGitRepositoryActivity
import com.vitorpamplona.amethyst.commons.nip34Git.status.GitStatuses
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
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

    override fun canStart(): Boolean = service.installed.value.any { it.executable() != null }

    override fun setPolicy(policy: GitAgentPolicy) {
        // Turning a part on later doesn't reach back to what came before the policy began.
        val since = policies.value[policy.repository]?.enabledAt ?: policy.enabledAt
        service.setGitPolicy(policy.copy(enabledAt = since))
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
        loadReviews()
        GitAgentReviews.persist = { reviews -> scope.launch(Dispatchers.IO) { saveReviews(reviews) } }
        jobs =
            listOf(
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
            )
    }

    @OptIn(FlowPreview::class)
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
                            cache
                                .observeGitRepositoryActivity(address.dTag)
                                .debounce(DEBOUNCE_MS)
                                .collect { consider(policy, address) }
                        }
                    }
                }
            }
    }

    /** Queues each of [address]'s items [policy] acts on and that no session took yet. */
    internal fun consider(
        policy: GitAgentPolicy,
        address: Address,
    ) {
        val account = account ?: return
        val authority = cache.gitAuthority
        val coordinates = authority.coordinatesToTag(address).map { it.toValue() }
        val notes = cache.filter(Filter(kinds = GitWorkItems.KINDS.toList(), tags = mapOf("a" to coordinates)))
        val known = sessions.value
        val queued = pending.value
        var added = false
        notes.forEach { note ->
            val event = note.event ?: return@forEach
            val handled =
                buildSet {
                    known.forEach { if (it.item.id == event.id) add(it.item.role) }
                    queued.forEach { if (it.queued.item.id == event.id) add(it.queued.item.role) }
                    GitAgentRole.entries.forEach { if (startedKey(event.id, it) in started) add(it) }
                }
            val candidate =
                GitAgentPolicies.Candidate(
                    kind = event.kind,
                    createdAt = event.createdAt,
                    byMaintainer = authority.isMemberAt(event.pubKey, event, event.createdAt),
                    byFollow = account.isFollowing(event.pubKey),
                    byMe = event.pubKey == account.signer.pubKey,
                    labels = GitAgentPolicies.maintainerLabels(note, authority),
                    isOpen = !GitStatuses.isClosedOrResolved(note, authority),
                    isSeriesReply = (event as? GitPatchEvent)?.let { !it.isSeriesRoot() } == true,
                )
            val role = GitAgentPolicies.decide(policy, candidate, handled) ?: return@forEach
            val start = GitWorkItems.start(note, role, address, automated = true, authority = authority) ?: return@forEach
            if (start.cloneUrl == null) return@forEach
            pending.update { it + Pending(GitAgentQueued(start.item, System.currentTimeMillis() / 1000), start) }
            added = true
        }
        if (added) pump()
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
                    val agent = service.preferredAgent()?.takeIf { it.capabilities.hostTools || next.start.item.role != GitAgentRole.REVIEW } ?: return@withLock
                    if (overBudget(agent)) return@withLock
                    pending.update { list -> list.filter { it !== next } }
                    started.add(startedKey(next.start.item.id, next.start.item.role))
                    try {
                        launchSession(next.start, agent)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: IOException) {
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
            permissionMode = automatedMode(item.role, agent.capabilities.modes),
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
         * answer. A review or triage only reads (denied what isn't allowed); work goes in the
         * workstream's hands-off mode.
         */
        fun automatedMode(
            role: GitAgentRole,
            modes: List<PermissionMode>,
        ): PermissionMode =
            when (role) {
                GitAgentRole.REVIEW, GitAgentRole.TRIAGE -> {
                    when {
                        PermissionMode.DONT_ASK in modes -> PermissionMode.DONT_ASK
                        PermissionMode.PLAN in modes -> PermissionMode.PLAN
                        else -> PermissionMode.DEFAULT
                    }
                }

                GitAgentRole.WORK -> {
                    workstreamModeOf(modes)
                }
            }

        /** How long after launch the service's sessions are first read: out of the way of the first screen. */
        private const val START_DELAY_MS = 3_000L

        /** The one per process, bound to [ClaudeCodeService.shared]. */
        val shared: GitAgents by lazy { GitAgents(ClaudeCodeService.shared, CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() } }
    }
}
