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
package com.vitorpamplona.amethyst.commons.hosting

import com.vitorpamplona.amethyst.commons.search.calendar.LocalClock
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/**
 * Creating and watching one account's personal server, step by step, so every screen of it is a
 * [Step]. Each step can be resumed: the [Deployment] is saved the moment the host returns a
 * machine, so a phone that dies halfway finds the machine (and its bill) again on the next start.
 */
class PersonalServerHosting(
    private val owner: HexKey,
    private val providers: List<HostingProvider>,
    private val secrets: HostingSecrets,
    private val http: HostingHttp,
    private val settings: () -> PersonalServerSettings,
    private val fetchStatus: suspend (PersonalServerAddresses) -> Result<PersonalServerStatus>,
    private val requestUpdate: suspend (PersonalServerAddresses, String) -> Result<Unit> = { _, _ -> Result.failure(UnsupportedOperationException("no update")) },
    private val sync: DeploymentSync = DeploymentSync.None,
    private val recipe: ServerRecipe = ServerRecipes.GEODE_PERSONAL,
    private val pollMs: Long = 10_000,
    private val serverTimeoutMs: Long = 20 * 60_000,
    private val updateTimeoutMs: Long = 10 * 60_000,
    private val registry: ImageRegistry = ImageRegistry(http),
    /** The recipe's image pinned to the digest its tag names now, for setups and updates. */
    private val release: RecipeRelease = RecipeRelease(recipe, registry),
    /** The device's IANA time zone, the hint for which region to suggest. */
    private val zoneId: () -> String? = { LocalClock.zoneId() },
    /** The account's lists and default file server, which a new server joins on its first answer. */
    private val lists: PersonalServerAccountLists = PersonalServerAccountLists.None,
    /** The owner-only calls a move makes on the old and the new server, and the domain's. */
    private val rpc: PersonalServerRpc = PersonalServerRpc.None,
    /** How long [checkDomain] waits for the domain's record to reach the server before it says "not yet". */
    private val domainTimeoutMs: Long = 5 * 60_000,
) {
    private val mover = PersonalServerMove(rpc, fetchStatus, pollMs)

    sealed interface Step {
        data object Loading : Step

        /** No server yet: pick a host. */
        data class PickProvider(
            val providers: List<HostingProvider>,
        ) : Step

        /** A server that already exists (made on another device, or by hand): the user types its address. */
        data class Connect(
            val checking: Boolean = false,
            val error: ConnectError? = null,
            /** What the server said, for [ConnectError.NOT_OWNER]. */
            val detail: String? = null,
        ) : Step

        /** Create an account if needed, then paste a token. */
        data class SignIn(
            val provider: HostingProvider,
            val checking: Boolean = false,
            val error: String? = null,
        ) : Step

        data class PickPlan(
            val provider: HostingProvider,
            val account: HostingAccount,
            val plans: List<HostingPlan>,
            /** The size and region to suggest, from [plans]; null when none has a region. */
            val recommendation: PlanRecommendation? = null,
            /** What the storage volume made with the server costs a month, at [provider]s with volumes, when it says. */
            val volumePriceCents: Long? = null,
            val error: String? = null,
            /** The image the setup would pull that its registry doesn't have: nothing was created. */
            val missingImage: String? = null,
        ) : Step

        /** Waiting on the host for the machine, then on the machine for the server. */
        data class Creating(
            val deployment: Deployment,
            val phase: Phase,
            /** What the machine says of its setup, once it says anything. */
            val setup: SetupReport? = null,
            /** Where to pay the host's invoice, while the host waits for it to start the machine. */
            val paymentUrl: String? = null,
        ) : Step

        /**
         * The new server ([deployment]) copies the old one ([Deployment.movingFrom]), then takes its
         * place in the account's lists and copies what arrived meanwhile. [transfer] is the new
         * server's last report.
         */
        data class Moving(
            val deployment: Deployment,
            val transfer: ServerTransfer? = null,
            val error: String? = null,
            /** Why it stopped, when it did: the screen says what to do about it. */
            val problem: PersonalServerMove.Problem? = null,
        ) : Step {
            val from: Deployment get() = requireNotNull(deployment.movingFrom)
        }

        data class Running(
            val deployment: Deployment,
            val status: PersonalServerStatus?,
            val error: String? = null,
            /** Waiting for the host to switch to the recipe's image. */
            val updating: Boolean = false,
            /**
             * Whether this device holds the host's token. A server made on another device runs
             * fine without it; destroying it needs a sign-in here.
             */
            val signedInHere: Boolean = true,
            /** Destroying the old server after a move ([destroyOld]): the host takes a while to answer. */
            val destroyingOld: Boolean = false,
        ) : Step

        /** Something stopped the setup; [deployment] is set when a machine exists (and is billed). */
        data class Failed(
            val message: String,
            val deployment: Deployment?,
            /** The machine's own report, when its setup stopped: the stage and the log's last lines. */
            val setup: SetupReport? = null,
        ) : Step
    }

    enum class Phase { MACHINE, SERVER }

    enum class ConnectError {
        /** Not a host name or address. */
        BAD_ADDRESS,

        /** Nothing answers NIP-11 over HTTPS there. */
        NOT_ANSWERING,

        /** It answers, but its owner-only `stats` refuses this key: someone else's server, or not geode. */
        NOT_OWNER,
    }

    private val _step = MutableStateFlow<Step>(Step.Loading)

    private val _moving = MutableStateFlow<Deployment?>(null)

    /** The server a move is picking a new home for, before the new one exists; null otherwise. */
    val moving: StateFlow<Deployment?> = _moving.asStateFlow()

    private val _joined = MutableStateFlow<PersonalServerJoin?>(null)

    /** What the server's first answer changed in the account, until the user undoes or dismisses it. */
    val joined: StateFlow<PersonalServerJoin?> = _joined.asStateFlow()
    val step: StateFlow<Step> = _step.asStateFlow()

    /** A setup or a move seen from outside its screen ([work]): what the popup says. */
    data class Work(
        val kind: Kind,
        val step: Step,
        /** Put away by its ×: a running one goes on, out of sight, until it ends. */
        val hidden: Boolean = false,
    ) {
        enum class Kind {
            SETTING_UP,
            MOVING,

            /** Done while it was being followed: the server answers. */
            READY,

            /** It stopped and needs the user: a failed setup, or a move that stopped. */
            STOPPED,
        }

        val ended: Boolean get() = kind == Kind.READY || kind == Kind.STOPPED
    }

    private val _work = MutableStateFlow<Work?>(null)

    /** The setup or move under way, then how it ended until the user sees it; null otherwise. */
    val work: StateFlow<Work?> = _work.asStateFlow()

    private val _watched = MutableStateFlow(0)

    /** How many server screens show it now: the popup stays away while one does. */
    val watched: StateFlow<Int> = _watched.asStateFlow()

    /**
     * Set once the user saw how the last setup or move ended (on its screen, or by the popup's ×),
     * so a later step of the same stopped work doesn't bring the popup back. A new setup or move
     * clears it.
     */
    private val endSeen = MutableStateFlow(false)

    /**
     * A server screen showing; the returned function says it closed. An end the screen shows,
     * one there when it opened or one that comes while it is open, counts as seen.
     */
    fun watch(): () -> Unit {
        _watched.update { it + 1 }
        seeEnd()
        var closed = false
        return {
            if (!closed) {
                closed = true
                seeEnd()
                _watched.update { (it - 1).coerceAtLeast(0) }
            }
        }
    }

    /** The popup's ×: a running one goes out of sight until it ends, an ended one goes. */
    fun hideWork() {
        if (_work.value?.ended == true) seeEnd()
        _work.update { it?.copy(hidden = true) }
    }

    /**
     * The screen showed how it ended. [step] counts too, not just [work]: the step can end a moment
     * before [followWork] turns it into an ended work.
     */
    private fun seeEnd() {
        val ending =
            when (val step = _step.value) {
                is Step.Running, is Step.Failed -> true
                is Step.Moving -> step.error != null || step.problem != null
                else -> false
            }
        if (ending) endSeen.value = true
        _work.update { work ->
            if (work != null && (work.ended || ending)) {
                endSeen.value = true
                null
            } else {
                work
            }
        }
    }

    private var started: Job? = null

    /**
     * Runs [run] in [scope], once: a scope that outlives the screen, so a setup or a move goes on
     * with the screen closed. False when it already ran.
     */
    fun start(scope: CoroutineScope): Boolean {
        if (started?.isActive == true) return false
        started =
            scope.launch {
                launch { followWork() }
                run()
            }
        return true
    }

    /** Keeps [work] in step with [step]: a setup or move while it runs, then how it ended. */
    private suspend fun followWork() {
        var working = false
        _step.collect { step ->
            val kind =
                when (step) {
                    is Step.Creating -> Work.Kind.SETTING_UP
                    is Step.Moving -> if (step.error != null || step.problem != null) Work.Kind.STOPPED else Work.Kind.MOVING
                    is Step.Running -> Work.Kind.READY.takeIf { working }
                    is Step.Failed -> Work.Kind.STOPPED.takeIf { working }
                    else -> null
                }
            working = kind == Work.Kind.SETTING_UP || kind == Work.Kind.MOVING
            if (working) endSeen.value = false
            // An end that happens on the screen is seen there: the popup needn't say it again.
            if (kind != null && !working && _watched.value > 0) endSeen.value = true
            _work.update { last ->
                when {
                    kind != null && !working && endSeen.value -> null

                    kind != null -> Work(kind, step, hidden = last?.kind == kind && last.hidden)

                    // An end stays until it's seen, while the server it is about still shows.
                    last != null && last.ended && (step is Step.Running || step is Step.Failed) -> last.copy(step = step)

                    else -> null
                }
            }
        }
    }

    /** The adapter a saved deployment was made with. */
    fun provider(id: String): HostingProvider? = providers.firstOrNull { it.id == id }

    /** The last record [load] or [run] saw from the relays, so the same one isn't handled twice. */
    private var seenRemote: DeploymentRecord? = null

    /**
     * Where to start: the newer of this device's record and the one on the user's relays (a server
     * made, or destroyed, on another device), else the host list. The winner is kept on both sides.
     */
    suspend fun load() {
        val local = secrets.record(owner)
        val remote = sync.fetch()
        seenRemote = remote
        if (remote != null && (local == null || remote.at > local.at)) return adopt(remote)
        // The relays hold an older copy: this device made the change offline, or its publish failed.
        // Nothing seen is not older: the relays' copy may just not have arrived yet.
        if (local != null && remote != null && remote.at < local.at) sync.publish(local)
        open(local?.deployment)
    }

    /**
     * [load], then the records that arrive from the user's relays while this lives (the account's
     * startup subscription may still be loading, or another device changes the server). A newer
     * one takes over unless the user is in the middle of a step; an older one gets this device's.
     */
    suspend fun run() =
        coroutineScope {
            var current = launch { load() }
            sync.updates.collect { remote ->
                if (remote == null || remote == seenRemote) return@collect
                seenRemote = remote
                val local = secrets.record(owner)
                if (local != null && remote.at < local.at) {
                    sync.publish(local)
                } else if ((local == null || remote.at > local.at) && idle()) {
                    current.cancelAndJoin()
                    current = launch { adopt(remote) }
                }
            }
        }

    /** Steps a record from another device may replace: none where the user is typing or choosing. */
    private fun idle(): Boolean =
        when (val step = _step.value) {
            is Step.Running -> !step.updating && !step.destroyingOld

            is Step.Loading, is Step.Creating, is Step.Failed -> true

            // Picking a host for a move is a step the user is in.
            is Step.PickProvider -> _moving.value == null

            else -> false
        }

    private suspend fun adopt(remote: DeploymentRecord) {
        secrets.saveRecord(owner, remote)
        open(remote.deployment)
    }

    private suspend fun open(deployment: Deployment?) {
        if (deployment == null) {
            _step.value = Step.PickProvider(providers)
            return
        }
        resume(deployment)
    }

    /** Saves [deployment] (null: there is none any more) here and on the user's relays. */
    private suspend fun keep(deployment: Deployment?) {
        val record = DeploymentRecord(deployment, TimeUtils.nowMillis())
        secrets.saveRecord(owner, record)
        sync.publish(record)
    }

    /**
     * Opens [provider]'s sign-in, or with a token this device already keeps for it (a server
     * destroyed, a create stopped), goes straight on to its plans. A token the host no longer takes
     * lands back on the sign-in with the host's answer.
     */
    suspend fun pickProvider(provider: HostingProvider) {
        val saved = secrets.token(provider.id, owner)
        if (saved == null) {
            _step.value = Step.SignIn(provider)
            return
        }
        signIn(provider, saved)
    }

    fun startConnect() {
        _step.value = Step.Connect()
    }

    /**
     * Takes over a server that already runs: proves it is this owner's by reading its owner-only
     * `stats` (NIP-86 over NIP-98, signed by the owner's key), then keeps it like a created one,
     * except that it has no host account here, so it can be forgotten but not destroyed.
     */
    suspend fun connect(address: String) {
        // A server picked for a move is rented, and one rented here stays on record until destroyed:
        // connecting another would drop it, and its bill, from every device.
        if (_moving.value != null) return run { _step.value = Step.PickProvider(providers) }
        secrets.deployment(owner)?.takeIf { it.isManaged }?.let { return resume(it) }
        val host = hostOf(address) ?: return run { _step.value = Step.Connect(error = ConnectError.BAD_ADDRESS) }
        _step.value = Step.Connect(checking = true)
        val deployment =
            Deployment(
                providerId = Deployment.EXISTING,
                machineId = "",
                planId = "",
                regionId = "",
                recipeId = recipe.id,
                recipeVersion = "",
                monthlyPriceCents = 0,
                currency = "",
                createdAt = TimeUtils.now(),
                host = host,
            )
        if (!answers(deployment)) return run { _step.value = Step.Connect(error = ConnectError.NOT_ANSWERING, detail = host) }
        val addresses = deployment.addresses ?: return
        fetchStatus(addresses).fold(
            onSuccess = { status ->
                val kept = deployment.copy(recipeVersion = status.version.orEmpty())
                keep(kept)
                _step.value = Step.Running(kept, status)
            },
            onFailure = { _step.value = Step.Connect(error = ConnectError.NOT_OWNER, detail = it.message) },
        )
    }

    /** Forgets the server on this device only; the server and its bill stay as they are. */
    suspend fun forget() {
        keep(null)
        _step.value = Step.PickProvider(providers)
    }

    /** Out of a sign-in or connect: back to the server when there is one, else to the host list. */
    suspend fun back() {
        // Inside a move's host picking: back to its host list, still moving.
        if (_moving.value != null) return run { _step.value = Step.PickProvider(providers) }
        val saved = secrets.deployment(owner)
        if (saved == null) _step.value = Step.PickProvider(providers) else resume(saved)
    }

    /**
     * Starts moving the running server to a new one: the host list again, and a new server made
     * from it copies this one before taking its place. Nothing changes until the new one exists.
     */
    fun startMove() {
        val running = _step.value as? Step.Running ?: return
        if (running.deployment.addresses == null) return
        _moving.value = running.deployment
        _step.value = Step.PickProvider(providers)
    }

    /** Leaves a move before the new server exists: back to the server as it is. */
    suspend fun stopPickingMove() {
        val from = _moving.value ?: return
        _moving.value = null
        resume(from)
    }

    /**
     * What a host this device is signed in to suggests for the server, so the host list can
     * compare them: its [PlanRecommendation] once its plans arrive, [failed] when they didn't.
     */
    data class HostOffer(
        val provider: HostingProvider,
        val recommendation: PlanRecommendation? = null,
        val loading: Boolean = false,
        val failed: Boolean = false,
        /** The plans the pick came from, which opening the host reuses while they are fresh. */
        internal val plans: List<HostingPlan> = emptyList(),
        internal val atMillis: Long = 0,
    )

    private val _offers = MutableStateFlow<List<HostOffer>>(emptyList())

    /** The hosts this device has a token for, in [providers]' order, each with its pick. */
    val offers: StateFlow<List<HostOffer>> = _offers.asStateFlow()

    /**
     * Asks every host this device has a token for, at once, for its plans and picks one for the
     * server from each, the same pick its plan step would suggest. Answers younger than
     * [OFFERS_FRESH_MS] stay; a host that fails says so on its row instead of holding up the rest.
     */
    suspend fun compareHosts() {
        val signedIn = providers.mapNotNull { provider -> secrets.token(provider.id, owner)?.let { provider to it } }
        val now = TimeUtils.nowMillis()
        val known = _offers.value.associateBy { it.provider.id }
        _offers.value =
            signedIn.map { (provider, _) ->
                known[provider.id]?.takeIf { it.loading || (!it.failed && now - it.atMillis < OFFERS_FRESH_MS) } ?: HostOffer(provider, loading = true)
            }
        coroutineScope {
            signedIn.forEach { (provider, token) ->
                if (_offers.value.firstOrNull { it.provider.id == provider.id }?.loading != true) return@forEach
                launch {
                    val offer =
                        try {
                            val plans = provider.plans(token, recipe.minMemoryMb)
                            HostOffer(provider, PlanRecommendation.of(plans.worthOffering(), zoneId()), plans = plans, atMillis = TimeUtils.nowMillis())
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.w(TAG, "Plans of ${provider.id} for the comparison failed", e)
                            HostOffer(provider, failed = true)
                        }
                    _offers.update { list -> list.map { if (it.provider.id == provider.id) offer else it } }
                }
            }
        }
    }

    /** Plans [compareHosts] fetched from [provider] in the last [OFFERS_FRESH_MS], or null. */
    private fun freshPlans(provider: HostingProvider): List<HostingPlan>? =
        _offers.value
            .firstOrNull { it.provider.id == provider.id && !it.loading && !it.failed && TimeUtils.nowMillis() - it.atMillis < OFFERS_FRESH_MS }
            ?.plans
            ?.takeIf { it.isNotEmpty() }

    /** Checks the token with the host and, when it works, keeps it and lists the plans. */
    suspend fun signIn(
        provider: HostingProvider,
        token: String,
    ) {
        val trimmed = token.trim()
        if (trimmed.isEmpty()) return
        _step.value = Step.SignIn(provider, checking = true)
        try {
            val account = provider.account(trimmed)
            secrets.saveToken(provider.id, owner, trimmed)
            // Signing in on a device that follows a server made elsewhere: back to it, now able to destroy it.
            val saved = secrets.deployment(owner)
            if (saved != null && saved.providerId == provider.id && _moving.value == null) return resume(saved)
            val plans = freshPlans(provider) ?: provider.plans(trimmed, recipe.minMemoryMb)
            val recommendation = PlanRecommendation.of(plans.worthOffering(), zoneId())
            val volumePrice =
                if (provider.volumes) {
                    runCatching {
                        provider.volumePriceCents(
                            trimmed,
                            recommendation?.region?.id ?: plans
                                .firstOrNull()
                                ?.regions
                                ?.firstOrNull()
                                ?.id
                                .orEmpty(),
                            DEFAULT_VOLUME_GB,
                        )
                    }.getOrNull()
                } else {
                    null
                }
            _step.value = Step.PickPlan(provider, account, plans, recommendation, volumePriceCents = volumePrice)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Sign-in at ${provider.id} failed", e)
            _step.value = Step.SignIn(provider, error = e.message ?: e::class.simpleName)
        }
    }

    /** Rents the machine and follows it until the server answers. */
    suspend fun create(
        provider: HostingProvider,
        plan: HostingPlan,
        region: HostingRegion,
        sshKey: SshPublicKey? = null,
    ) {
        val token = secrets.token(provider.id, owner) ?: return run { _step.value = Step.SignIn(provider) }
        val recipe = release.resolve()
        // A setup that can't download its image leaves a billed machine serving nothing. A registry
        // that can't be asked doesn't stop it: only one that says the image isn't there.
        val missing = recipe.images.firstOrNull { registry.exists(it) == false }
        if (missing != null) {
            val current = _step.value
            if (current is Step.PickPlan) _step.value = current.copy(error = null, missingImage = missing)
            return
        }
        // A full region is the host's, not the user's: the same size in the plan's next nearest
        // regions goes before the user hears of it.
        val tries = listOf(region) + nearestFirst(region, plan.regions.filter { it.id != region.id }).take(MORE_REGIONS)
        var volume: HostingVolume? = null
        var used = region
        var full = emptyList<HostingRegion>()
        var machine: Machine? = null
        for (place in tries) {
            used = place
            try {
                // The data's own disk first, in the same region, so the machine starts with it attached.
                if (provider.volumes) volume = provider.createVolume(token, place.id, DEFAULT_VOLUME_GB, "amethyst-data-${owner.take(8)}-${TimeUtils.now()}")
                val userData = SetupScript.render(recipe, settings(), volume?.device, sshKey)
                machine = provider.create(token, MachineRequest(name = "amethyst-${owner.take(8)}", planId = plan.id, regionId = place.id, userData = userData, volumeId = volume?.id))
                break
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Create at ${provider.id} in ${place.id} failed", e)
                // No machine, no use for its volume: it would be billed for nothing.
                volume?.let { v -> runCatching { provider.deleteVolume(token, v.id) }.onFailure { Log.w(TAG, "Could not delete volume ${v.id}", it) } }
                volume = null
                if (e is HostingException && e.noRoom) {
                    full = full + place
                    continue
                }
                return createFailed(e.message)
            }
        }
        if (machine == null) {
            return createFailed("${provider.name} has no room for this size in ${full.joinToString { it.name }} right now. Pick another size, or try again later.")
        }
        val movingFrom = _moving.value
        val deployment =
            Deployment(
                providerId = provider.id,
                machineId = machine.id,
                planId = plan.id,
                regionId = used.id,
                recipeId = recipe.id,
                recipeVersion = recipe.version,
                monthlyPriceCents = plan.monthlyPriceCents,
                currency = plan.currency,
                createdAt = TimeUtils.now(),
                transferGb = plan.transferGb,
                sshKey = sshKey?.line,
                host = machine.ipv4.takeUnless { provider.installsAfterCreate },
                // A move puts the new server where the old one was instead, once it holds everything.
                joinOnFirstAnswer = movingFrom == null,
                installPending = provider.installsAfterCreate,
                volumeId = volume?.id,
                volumeGb = volume?.sizeGb,
                volumeMonthlyCents = volume?.let { v -> runCatching { provider.volumePriceCents(token, used.id, v.sizeGb) }.getOrNull() },
                movingFrom = movingFrom,
                moveStage = movingFrom?.let { MoveStage.COPYING },
            )
        _moving.value = null
        keep(deployment)
        resume(deployment)
    }

    private fun createFailed(message: String?) {
        val current = _step.value
        _step.value = if (current is Step.PickPlan) current.copy(error = message) else Step.Failed(message ?: "", null)
    }

    /** [others] by distance from [from], the unlocated last. */
    private fun nearestFirst(
        from: HostingRegion,
        others: List<HostingRegion>,
    ): List<HostingRegion> {
        val here = RegionCoordinates.of(from) ?: return others
        return others.sortedBy { RegionCoordinates.of(it)?.kmTo(here) ?: Double.MAX_VALUE }
    }

    /** Picks up a saved [deployment] wherever it stopped. */
    suspend fun resume(deployment: Deployment) {
        val provider = if (deployment.isManaged) provider(deployment.providerId) ?: return fail("Unknown host ${deployment.providerId}", deployment) else null
        val token = provider?.let { secrets.token(it.id, owner) }
        // A server that answered before opens as running: its status read says whether it still does.
        if (deployment.setUp) {
            _step.value = Step.Running(deployment, null, signedInHere = provider == null || token != null)
            return refreshStatus()
        }
        if (provider == null) return follow(deployment)
        // Without the token here, a server that has its address is followed through the server itself.
        token ?: return if (deployment.host != null) follow(deployment, signedInHere = false) else run { _step.value = Step.SignIn(provider) }
        try {
            var current = deployment
            _step.value = Step.Creating(current, Phase.MACHINE)
            // The host gets the usual time to start the machine, counted from after it is paid.
            var started = TimeUtils.nowMillis()
            while (current.host == null) {
                val machine = provider.machine(token, current.machineId) ?: return gone(current)
                val ip = machine.ipv4
                // A stopped machine still takes its setup: the install powers it through a
                // reinstall. Off with nothing to install, nothing here turns it back on.
                val ready = machine.status == Machine.Status.RUNNING || (machine.status == Machine.Status.STOPPED && current.installPending)
                if (ip != null && machine.status == Machine.Status.STOPPED && !ready) {
                    return fail("The machine is off: turn it on at ${provider.name}, then tap Continue", current)
                }
                if (machine.status == Machine.Status.AWAITING_PAYMENT) {
                    started = TimeUtils.nowMillis()
                } else if (TimeUtils.nowMillis() - started > serverTimeoutMs) {
                    return fail("${provider.name} has not started the machine", current)
                }
                if (ip != null && ready) {
                    if (current.installPending) {
                        // The host took no startup script with the order: it goes on now, and
                        // the address is kept only once it has, so a stop halfway installs again.
                        _step.value = Step.Creating(current, Phase.MACHINE)
                        provider.install(token, current.machineId, SetupScript.render(release.resolve(), settings(), sshKey = current.sshKey?.let(SshPublicKey::parse)))
                    }
                    current = current.copy(host = ip, installPending = false)
                    keep(current)
                } else {
                    val paymentUrl = machine.paymentUrl.takeIf { machine.status == Machine.Status.AWAITING_PAYMENT }
                    val waiting = Step.Creating(current, Phase.MACHINE, paymentUrl = paymentUrl)
                    if (_step.value != waiting) _step.value = waiting
                    delay(pollMs)
                }
            }
            follow(current)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Following ${deployment.machineId} failed", e)
            fail(e.message ?: e::class.simpleName.orEmpty(), deployment)
        }
    }

    /**
     * Waits for the server at [deployment]'s address to answer, then reads its status. Meanwhile
     * the machine's [SetupReport] says how far it got, and stops the wait when the setup failed.
     */
    private suspend fun follow(
        deployment: Deployment,
        signedInHere: Boolean = true,
    ) {
        _step.value = Step.Creating(deployment, Phase.SERVER)
        val started = TimeUtils.nowMillis()
        while (!answers(deployment)) {
            val report = setupReport(deployment)
            if (report != null && report.failed) return run { _step.value = Step.Failed("", deployment, report) }
            if (TimeUtils.nowMillis() - started > serverTimeoutMs) return fail("The server did not answer at ${deployment.host}", deployment)
            if (report != null) _step.value = Step.Creating(deployment, Phase.SERVER, report)
            delay(pollMs)
        }
        if (deployment.movingFrom != null && deployment.moveStage != MoveStage.DONE) return move(deployment)
        val running = if (deployment.joinOnFirstAnswer) join(deployment) else deployment
        _step.value = Step.Running(running, null, signedInHere = signedInHere)
        refreshStatus()
    }

    /**
     * The move, from wherever it stopped: the new server copies the old one, takes its place in
     * the account's lists and file server, then copies what reached the old one meanwhile (people
     * whose apps still had the old address). The old server keeps running throughout.
     */
    private suspend fun move(deployment: Deployment) {
        val from = deployment.movingFrom?.addresses ?: return fail("The old server has no address", deployment)
        val to = deployment.addresses ?: return
        var current = deployment
        try {
            _step.value = Step.Moving(current)
            if (current.moveStage == MoveStage.COPYING) {
                mover.copy(from, to) { _step.value = Step.Moving(current, it) }
                lists.move(from, to)
                current = current.copy(moveStage = MoveStage.SWITCHED)
                keep(current)
            }
            val last = mover.copy(from, to) { _step.value = Step.Moving(current, it) }
            current = current.copy(moveStage = MoveStage.DONE)
            keep(current)
            Log.d(TAG) { "Moved ${from.host} to ${to.host}: ${last.events} events in the last pass" }
            _step.value = Step.Running(current, null)
            refreshStatus()
        } catch (e: CancellationException) {
            throw e
        } catch (e: PersonalServerMove.MoveException) {
            Log.w(TAG, "Moving ${from.host} to ${to.host} stopped", e)
            _step.value = Step.Moving(current, (_step.value as? Step.Moving)?.transfer, e.message, e.problem)
        } catch (e: Exception) {
            Log.w(TAG, "Moving ${from.host} to ${to.host} stopped", e)
            _step.value = Step.Moving(current, (_step.value as? Step.Moving)?.transfer, e.message ?: e::class.simpleName)
        }
    }

    /**
     * For a move stopped at [PersonalServerMove.Problem.OLD_SERVER_TOO_OLD]: switches the old
     * server to the recipe's release, waits for its host to report the switch, then goes on.
     */
    suspend fun updateOldAndRetry() {
        val moving = _step.value as? Step.Moving ?: return
        val old = moving.from.addresses ?: return
        val digest =
            release.resolve().imageDigest ?: run {
                _step.value = moving.copy(error = NO_RELEASE)
                return
            }
        _step.value = moving.copy(error = null, problem = null)
        // The server keeps its last outcome until the host writes the next: an earlier failure isn't this one's.
        val earlier = fetchStatus(old).getOrNull()?.update?.result
        requestUpdate(old, digest).onFailure {
            _step.value = moving.copy(error = it.message)
            return
        }
        val started = TimeUtils.nowMillis()
        while (TimeUtils.nowMillis() - started < updateTimeoutMs) {
            delay(pollMs)
            val update = fetchStatus(old).getOrNull()?.update ?: continue
            if (update.current == digest) return move(moving.deployment)
            val result = update.result
            if (result != null && result != earlier && result.digest == digest && !result.succeeded) {
                _step.value = moving.copy(error = result.reason ?: result.state)
                return
            }
        }
        _step.value = moving.copy(error = "The old server did not report the update")
    }

    /** Tries the move again from where it stopped. */
    suspend fun retryMove() {
        val moving = _step.value as? Step.Moving ?: return
        move(moving.deployment)
    }

    /**
     * Gives up a move halfway: destroys the new server (and its volume), and the old one is the
     * server again, in the lists it was in. After [MoveStage.SWITCHED] the lists name the new one,
     * so they go back to the old one first.
     */
    suspend fun cancelMove() {
        val moving = _step.value as? Step.Moving ?: return
        val new = moving.deployment
        val old = moving.from
        val provider = provider(new.providerId) ?: return
        val token = secrets.token(provider.id, owner) ?: return run { _step.value = Step.SignIn(provider) }
        try {
            listsBack(new, old)
            destroyMachine(provider, token, new)
            keep(old)
            resume(old)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Cancelling the move to ${new.host} failed", e)
            _step.value = moving.copy(error = e.message ?: e::class.simpleName)
        }
    }

    /**
     * The lists back on the old server before a move's new one goes. Whatever the stage says: the
     * lists can hold the new server before [MoveStage.SWITCHED] is saved (a switch that failed
     * halfway, the app closed in between).
     */
    private suspend fun listsBack(
        new: Deployment,
        old: Deployment,
    ) {
        val to = new.addresses ?: return
        val from = old.addresses ?: return
        if (lists.holding(to).isNotEmpty()) lists.move(to, from)
    }

    /** After a move: destroys the old server, which still bills, and forgets it. */
    suspend fun destroyOld() {
        val running = _step.value as? Step.Running ?: return
        val old = running.deployment.movingFrom ?: return
        try {
            if (old.isManaged) {
                val provider = provider(old.providerId) ?: return
                val token = secrets.token(provider.id, owner) ?: return run { _step.value = running.copy(error = "Sign in to ${provider.name} on this device to destroy the old server") }
                _step.value = running.copy(destroyingOld = true, error = null)
                destroyMachine(provider, token, old)
            }
            keepOld()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Destroying the old server ${old.host} failed", e)
            _step.value = running.copy(error = e.message ?: e::class.simpleName)
        }
    }

    /** After a move: forgets the old server here, which keeps running (and billing) at its host. */
    suspend fun keepOld() {
        val running = _step.value as? Step.Running ?: return
        val kept = running.deployment.copy(movingFrom = null, moveStage = null)
        keep(kept)
        _step.value = running.copy(deployment = kept, destroyingOld = false)
    }

    /** The machine, then its volume once the machine let go of it. */
    private suspend fun destroyMachine(
        provider: HostingProvider,
        token: String,
        deployment: Deployment,
    ) {
        provider.destroy(token, deployment.machineId)
        deployment.volumeId?.let { provider.deleteVolume(token, it) }
    }

    /**
     * Adds a server this device created to the account's lists and makes it the default file
     * server, then records that it did, so it happens once even if the change fails: the lists
     * card still offers the rest by hand.
     */
    private suspend fun join(deployment: Deployment): Deployment {
        val addresses = deployment.addresses ?: return deployment
        try {
            _joined.value = lists.join(addresses).takeIf { it.changedAnything }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Adding ${addresses.host} to the account's lists failed", e)
        }
        val joined = deployment.copy(joinOnFirstAnswer = false)
        keep(joined)
        return joined
    }

    /** Puts back what [joined] changed: the lists it added the server to and the default file server. */
    suspend fun undoJoin() {
        val joined = _joined.value ?: return
        val addresses = (_step.value as? Step.Running)?.deployment?.addresses ?: return
        _joined.value = null
        lists.leave(addresses, joined.lists, joined.previousFileServer)
    }

    fun dismissJoin() {
        _joined.value = null
    }

    /**
     * Forgets the token this device keeps for [provider] and opens its sign-in again: for a token
     * the host refuses for what it has to do (a key without the scope to order), or another account.
     */
    suspend fun useAnotherToken(provider: HostingProvider) {
        secrets.deleteToken(provider.id, owner)
        _step.value = Step.SignIn(provider)
    }

    /** The account lists that hold [deployment]'s server, which a destroy can take it out of. */
    fun listsHolding(deployment: Deployment?): Set<PersonalServerList> = deployment?.addresses?.let { lists.holding(it) } ?: emptySet()

    /** Opens the host's sign-in for the server this device follows without a token. */
    fun signInHere() {
        val running = _step.value as? Step.Running ?: return
        val provider = provider(running.deployment.providerId) ?: return
        _step.value = Step.SignIn(provider)
    }

    /** The relay's NIP-11 over HTTPS: the certificate is issued and geode is up. */
    private suspend fun answers(deployment: Deployment): Boolean {
        val addresses = deployment.addresses ?: return false
        return try {
            http.request("GET", addresses.blossom, headers = mapOf("Accept" to "application/nostr+json")).isSuccessful
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG) { "Not answering yet at ${addresses.blossom}: ${e.message}" }
            false
        }
    }

    /** The setup's report on plain HTTP, or null when the machine serves none (yet, or any more). */
    private suspend fun setupReport(deployment: Deployment): SetupReport? {
        val host = deployment.host ?: return null
        return try {
            val response = http.request("GET", "http://$host${SetupReport.PATH}", headers = mapOf("Accept" to "text/plain"))
            if (response.isSuccessful) SetupReport.parse(response.body) else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG) { "No setup report yet at $host: ${e.message}" }
            null
        }
    }

    /** Where giving the server the owner's domain got ([setDomain]); null when nothing is going on. */
    data class DomainCheck(
        val domain: String,
        val state: State,
        /** The server's or the network's answer, when [state] is [State.FAILED]. */
        val detail: String? = null,
    ) {
        enum class State {
            /** Not a domain name. */
            INVALID,

            /** Telling the server. */
            SAVING,

            /** Waiting for `https://<domain>/` to answer as this server: the A record, then the certificate. */
            WAITING,

            /** It didn't within [domainTimeoutMs]; the record may still be on its way. */
            NOT_YET,

            /** Pointing the lists and the file server at the domain. */
            SWITCHING,

            /** The server refused, or couldn't be reached. */
            FAILED,
        }
    }

    private val _domainCheck = MutableStateFlow<DomainCheck?>(null)
    val domainCheck: StateFlow<DomainCheck?> = _domainCheck.asStateFlow()

    /**
     * Gives the running server the owner's domain: the server learns it first, so it answers there
     * once the A record points at it, then [checkDomain] waits for that and moves the lists over.
     */
    suspend fun setDomain(raw: String) {
        val running = _step.value as? Step.Running ?: return
        val domain = PersonalServerDomain.parse(raw) ?: return run { _domainCheck.value = DomainCheck(raw.trim(), DomainCheck.State.INVALID) }
        val ip = running.deployment.ipAddresses ?: return
        _domainCheck.value = DomainCheck(domain, DomainCheck.State.SAVING)
        rpc.call(ip.inbox, PersonalServerDomain.METHOD, JsonArray(listOf(JsonPrimitive(domain)))).onFailure {
            _domainCheck.value = DomainCheck(domain, DomainCheck.State.FAILED, it.message)
            return
        }
        refreshStatus()
        checkDomain(domain)
    }

    /**
     * Waits for [domain] (by default the one the server holds and the app doesn't use yet) to answer
     * as this server, then points the account's lists and file server at it and keeps it.
     */
    suspend fun checkDomain(domain: String? = null) {
        val running = _step.value as? Step.Running ?: return
        val name = domain ?: running.status?.domain?.takeIf { it != running.deployment.domain } ?: return
        _domainCheck.value = DomainCheck(name, DomainCheck.State.WAITING)
        val self = running.status?.self
        val started = TimeUtils.nowMillis()
        while (!domainAnswers(name, self)) {
            if (TimeUtils.nowMillis() - started > domainTimeoutMs) {
                _domainCheck.value = DomainCheck(name, DomainCheck.State.NOT_YET)
                return
            }
            delay(pollMs)
        }
        _domainCheck.value = DomainCheck(name, DomainCheck.State.SWITCHING)
        val current = (_step.value as? Step.Running) ?: return
        val from = current.deployment.addresses
        val to = PersonalServerAddresses(name)
        try {
            if (from != null && from != to) lists.move(from, to)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Pointing the lists at $name failed", e)
        }
        val kept = current.deployment.copy(domain = name)
        keep(kept)
        _step.value = current.copy(deployment = kept)
        _domainCheck.value = null
        refreshStatus()
    }

    /** Back to the IP: the lists first, so no one loses the server, then the server forgets the name. */
    suspend fun removeDomain() {
        val running = _step.value as? Step.Running ?: return
        val ip = running.deployment.ipAddresses ?: return
        val name = running.deployment.domain ?: running.status?.domain ?: _domainCheck.value?.domain
        try {
            running.deployment.domain?.let { lists.move(PersonalServerAddresses(it), ip) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The lists still name the domain: the server keeps serving it until they don't.
            Log.w(TAG, "Pointing the lists back at ${ip.host} failed", e)
            _step.value = running.copy(error = e.message ?: e::class.simpleName)
            return
        }
        val kept = running.deployment.copy(domain = null)
        if (kept != running.deployment) keep(kept)
        _step.value = running.copy(deployment = kept)
        rpc.call(ip.inbox, PersonalServerDomain.METHOD, JsonArray(listOf(JsonNull))).onFailure {
            _domainCheck.value = DomainCheck(name.orEmpty(), DomainCheck.State.FAILED, it.message)
            return
        }
        _domainCheck.value = null
        refreshStatus()
    }

    fun dismissDomainCheck() {
        _domainCheck.value = null
    }

    private suspend fun domainAnswers(
        domain: String,
        self: String?,
    ): Boolean =
        try {
            PersonalServerDomain.answersAs(http, domain, self)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG) { "Not answering yet at $domain: ${e.message}" }
            false
        }

    suspend fun refreshStatus() {
        val running = _step.value as? Step.Running ?: return
        val addresses = running.deployment.addresses ?: return
        // The release to offer as an update, looked up before the status that shows the button.
        release.resolve()
        _step.value =
            fetchStatus(addresses).fold(
                onSuccess = { running.copy(status = it, error = null) },
                onFailure = { running.copy(error = it.message) },
            )
    }

    /**
     * The digest to update to, when the app's recipe pins one that [status]'s server doesn't run and
     * the server has the update unit. Null otherwise, which also covers a recipe still on a tag.
     */
    fun updateAvailable(status: PersonalServerStatus?): String? {
        val target = release.current.value
        val digest = target.imageDigest ?: return null
        val update = status?.update ?: return null
        if (ServerRecipes.isDowngrade(target, status.version)) return null
        return digest.takeIf { update.current != it }
    }

    /**
     * Asks the server to switch to the recipe's image, then follows it until the host reports the
     * switch: done when it runs the digest, or the host's reason when it rolled back. The server
     * restarts on the way, so failed reads in between are expected.
     */
    suspend fun update() {
        val running = _step.value as? Step.Running ?: return
        val addresses = running.deployment.addresses ?: return
        val digest = updateAvailable(running.status) ?: return
        _step.value = running.copy(updating = true, error = null)
        // The server keeps its last outcome until the host writes the next: an earlier failure isn't this one's.
        val earlier = fetchStatus(addresses).getOrNull()?.update?.result ?: running.status?.update?.result
        requestUpdate(addresses, digest).onFailure {
            _step.value = running.copy(error = it.message)
            return
        }
        val started = TimeUtils.nowMillis()
        while (TimeUtils.nowMillis() - started < updateTimeoutMs) {
            delay(pollMs)
            val status = fetchStatus(addresses).getOrNull() ?: continue
            val update = status.update ?: continue
            if (update.current == digest) {
                val kept = running.deployment.copy(recipeVersion = recipe.version)
                keep(kept)
                _step.value = running.copy(deployment = kept, status = status, updating = false, error = null)
                return
            }
            val result = update.result
            if (result != null && result != earlier && result.digest == digest && !result.succeeded) {
                _step.value = running.copy(status = status, updating = false, error = null)
                return
            }
        }
        _step.value = running.copy(error = "The server did not report the update", updating = false)
    }

    /**
     * Destroys the machine, which stops its bill, and forgets it. With [leaveLists], the server
     * also leaves the account's lists and stops being the default file server, so nothing points
     * at a relay that is gone.
     */
    suspend fun destroy(leaveLists: Boolean = false) {
        val deployment =
            when (val s = _step.value) {
                is Step.Running -> s.deployment
                is Step.Failed -> s.deployment
                is Step.Creating -> s.deployment
                is Step.Moving -> s.deployment
                else -> null
            } ?: return
        if (!deployment.isManaged) return forget()
        val provider = provider(deployment.providerId) ?: return
        val token = secrets.token(provider.id, owner) ?: return run { _step.value = Step.SignIn(provider) }
        try {
            // A move's new server that failed: the old one is the server again, in the lists first.
            val old = deployment.movingFrom?.takeIf { deployment.moveStage != MoveStage.DONE }
            if (old != null) listsBack(deployment, old)
            destroyMachine(provider, token, deployment)
            if (old != null) {
                keep(old)
                return resume(old)
            }
            keep(null)
            _joined.value = null
            if (leaveLists) leave(deployment)
            _step.value = Step.PickProvider(providers)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Destroying ${deployment.machineId} failed", e)
            fail(e.message ?: "", deployment)
        }
    }

    private suspend fun leave(deployment: Deployment) {
        val addresses = deployment.addresses ?: return
        try {
            lists.leave(addresses, lists.holding(addresses), null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Taking ${addresses.host} out of the account's lists failed", e)
        }
    }

    private suspend fun gone(deployment: Deployment) {
        // Destroyed on the host's own site: nothing is billed any more.
        keep(null)
        _step.value = Step.Failed("The machine is gone from ${deployment.providerId}", null)
    }

    private fun fail(
        message: String,
        deployment: Deployment?,
    ) {
        _step.value = Step.Failed(message, deployment)
    }

    companion object {
        /** How long [compareHosts]' answers stand: prices and stock don't change by the minute. */
        const val OFFERS_FRESH_MS = 10 * 60_000L

        private const val TAG = "PersonalServerHosting"

        /** [updateOldAndRetry]'s error when no release could be resolved to update the old server to. */
        const val NO_RELEASE = "the image registry didn't answer, so there's no release to update the old server to. Try again in a minute."

        /** How many more regions a create tries when the host has no room in the one picked. */
        private const val MORE_REGIONS = 2

        private val HOST = Regex("^[A-Za-z0-9.\\-]+(:[0-9]{1,5})?$")

        /**
         * The host (and port) in what the user typed: a bare name or address, or any of the
         * server's own URLs (`wss://host/dm`, `https://host/`). Null when it isn't one.
         */
        fun hostOf(address: String): String? {
            val host =
                address
                    .trim()
                    .substringAfter("://")
                    .substringBefore('/')
                    .lowercase()
            return host.takeIf { it.isNotEmpty() && HOST.matches(it) && !it.startsWith('.') && !it.startsWith('-') }
        }
    }
}

/**
 * The offer with the lowest monthly price, when at least two hosts answered and all in one
 * currency: Amethyst doesn't convert between currencies, so euros and dollars aren't ranked.
 */
fun List<PersonalServerHosting.HostOffer>.cheapest(): PersonalServerHosting.HostOffer? {
    val priced = filter { it.recommendation != null }
    if (priced.size < 2 || priced.map { it.recommendation!!.plan.currency }.distinct().size != 1) return null
    return priced.minBy { it.recommendation!!.plan.monthlyPriceCents }
}
