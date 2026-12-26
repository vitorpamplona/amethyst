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
package com.vitorpamplona.amethyst.commons.tor

import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import okio.FileSystem
import okio.IOException
import okio.Path
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/** Arti's log marker for "no usable guard could be found". */
private const val ALL_GUARDS_DOWN_MARKER = "AllGuardsDown"

/** How many [ALL_GUARDS_DOWN_MARKER] lines inside [GUARDS_DOWN_WINDOW_MS] mean the sample is rotten. */
private const val GUARDS_DOWN_THRESHOLD = 40

/** Window for [GUARDS_DOWN_THRESHOLD]. Wide enough that ordinary transient churn never trips it. */
private const val GUARDS_DOWN_WINDOW_MS = 60_000L

/** Cheap: an atomic read against a download that takes 12-34s. For an engine that cannot push. */
private const val BOOTSTRAP_POLL_MS = 500L

/**
 * With pushed status, how long [TorService.watchBootstrap] waits for a push before reading the
 * status anyway: a safety net, so a lost callback costs seconds, not a stuck Bootstrapping.
 */
private const val PUSHED_STATUS_BACKUP_POLL_MS = 5_000L

private const val DEFAULT_SOCKS_PORT = 17392
private const val MAX_PORT_RETRIES = 10

/**
 * Manages the in-process Arti Tor client through an [ArtiBridge]: the JNI
 * bindings on Android, the C ABI on iOS.
 *
 * The native TorClient is initialized once and persists for the app's
 * lifetime — its state file lock is never released until the process exits.
 * The SOCKS proxy can be started/stopped independently without affecting
 * the TorClient or its file locks.
 *
 * All native calls (including Android's System.loadLibrary, which the first
 * bridge call triggers) run on [ioDispatcher] to avoid blocking the main thread.
 *
 * @param engine the native Arti client. Process-global: one per process.
 * @param dataDir Arti's state and cache root (`<filesDir>/arti` on Android).
 * @param fileSystem where [dataDir] lives; the platform's real filesystem in production.
 * @param ioDispatcher where the blocking native calls and the file IO run.
 * @param nowMs wall clock for the diagnostic timings and the [guardsDownSignal] window.
 * @param listenerProbe whether something still accepts SOCKS5 on 127.0.0.1 at a port, for
 *   [recoverListener]. Null (Android) leaves the listener unchecked: only a platform that suspends
 *   the process and may reclaim its listening sockets (iOS) needs it.
 */
@OptIn(ExperimentalAtomicApi::class)
class TorService(
    private val engine: ArtiBridge,
    private val dataDir: Path,
    private val fileSystem: FileSystem,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val nowMs: () -> Long = TimeUtils::nowMillis,
    private val listenerProbe: (suspend (port: Int) -> Boolean)? = null,
) : TorBackend {
    /** Arti's recent per-host stream failures, for transports that cannot read its SOCKS reply. */
    val connectFailures = TorFailureLedger()

    private var socksPort = DEFAULT_SOCKS_PORT
    private val initialized = AtomicBoolean(false)
    private val proxyRunning = AtomicBoolean(false)

    /**
     * Wall-clock at which the current `initialize()` started, so the bootstrap log can
     * report the elapsed time to Active. -1 when no init is in flight.
     * Diagnostic only.
     */
    @Volatile private var bootstrapStartedAtMs: Long = -1L

    /**
     * How many native bootstrap attempts this process has made. Logged at INFO on every attempt so
     * a boot log answers "did Tor retry, and how often" — the question that separates a genuinely
     * slow first bootstrap from a lifecycle that stopped retrying altogether.
     */
    @Volatile private var bootstrapAttempts: Int = 0

    /** Poller promoting Bootstrapping -> Active. Cancelled by every reset so it can't outlive its client. */
    private var bootstrapWatcher: Job? = null

    /** Whether the engine pushes bootstrap status changes ([ArtiBridge.setStatusCallback]). */
    @Volatile private var statusPushed = false

    /**
     * A wake-up per pushed status change. [watchBootstrap] still reads the status from the engine
     * when it wakes, so the push only decides *when* to look, never what is true: the same live
     * readiness the poll read, without 500 ms ticks for the whole download.
     */
    private val statusChanges = Channel<Unit>(Channel.CONFLATED)

    /** What was last asked of the engine through [setDormant]; a fresh client starts awake. */
    private var dormant = false

    /**
     * Serializes every native lifecycle transition ([start], [stop], [reset],
     * [resetWithCleanState]). [ArtiBridge] is a process-global singleton over a
     * single native Arti client, and `initialize`/`destroy` are blocking native
     * calls that ignore coroutine cancellation. Without this lock a self-heal
     * `reset()` (or `onNetworkChange()`) can call `destroy()` while a `start()`
     * is mid-`initialize()`, tearing down the client ~0.5s after it bootstraps
     * and leaving the SOCKS listener up with no live client behind it — every
     * Tor dial then times out at the exit. The lock makes a reset wait for an
     * in-flight bootstrap to finish before tearing it down cleanly.
     */
    private val lifecycleMutex = Mutex()

    private val _status = MutableStateFlow<TorServiceStatus>(TorServiceStatus.Off)
    override val status: StateFlow<TorServiceStatus> = _status.asStateFlow()

    /**
     * True for exactly as long as [ArtiBridge.initialize] is running. See
     * [TorBackend.bootstrapInFlight] — this is what lets the stuck-Connecting watchdog tell a
     * bootstrap that is still working from a lifecycle that has given up.
     */
    private val _bootstrapInFlight = MutableStateFlow(false)
    override val bootstrapInFlight: StateFlow<Boolean> = _bootstrapInFlight.asStateFlow()

    private val _bootstrapProgress = MutableStateFlow(-1)
    override val bootstrapProgress: StateFlow<Int> = _bootstrapProgress.asStateFlow()

    /**
     * Every status change goes through here so the transition is logged exactly once, at INFO, with
     * the time since bootstrap started.
     *
     * Tor state is the single biggest determinant of whether a boot works — a stuck `Connecting`,
     * an `Active` that took 40s, and a silent drop back to `Off` are three completely different
     * bugs that used to look identical in the log, because the per-status detail lived only in
     * Arti's own DEBUG chatter. Self-transitions are not logged: the reset paths reassign `Off`
     * defensively and repeating it adds nothing.
     */
    private fun setStatus(next: TorServiceStatus) {
        val prev = _status.value
        _status.value = next
        if (prev::class == next::class && prev.toString() == next.toString()) return
        val since = if (bootstrapStartedAtMs > 0) " after ${nowMs() - bootstrapStartedAtMs}ms" else ""
        Log.i("TorService") { "${prev::class.simpleName} -> ${next::class.simpleName}$since" }
    }

    /**
     * Runtime detector for a rotten guard sample. Arti logs [ALL_GUARDS_DOWN_MARKER] every time it
     * fails to find a usable guard; [GUARDS_DOWN_THRESHOLD] of those inside [GUARDS_DOWN_WINDOW_MS]
     * means every guard in the sample is unreachable *right now* — which the on-disk check cannot
     * see, because an unreachable guard is not a `disabled` one (see
     * [ArtiGuardState.hasNoUsableGuards]).
     *
     * Counted here because the log callback is the only place Arti surfaces it; acted on by
     * [TorManager], which owns the reset cadence and its rate limiting. Both counters are only
     * touched from Arti's log thread.
     */
    private var guardsDownCount = 0

    private var guardsDownWindowStartMs = 0L

    private val _guardsDownSignal =
        MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    override val guardsDownSignal: Flow<Unit> = _guardsDownSignal.asSharedFlow()

    /**
     * Feeds one Arti log line to the [guardsDownSignal] detector. Cheap by design: this runs for
     * every log line, and a wedged Arti emits tens of thousands of them.
     */
    private fun trackGuardFailures(text: String) {
        if (!text.contains(ALL_GUARDS_DOWN_MARKER)) return

        val now = nowMs()
        if (now - guardsDownWindowStartMs > GUARDS_DOWN_WINDOW_MS) {
            guardsDownWindowStartMs = now
            guardsDownCount = 0
        }
        guardsDownCount++
        if (guardsDownCount >= GUARDS_DOWN_THRESHOLD) {
            guardsDownCount = 0
            guardsDownWindowStartMs = now
            Log.w("TorService") { "Arti reported $ALL_GUARDS_DOWN_MARKER $GUARDS_DOWN_THRESHOLD times in ${GUARDS_DOWN_WINDOW_MS}ms — guard sample is rotten at runtime" }
            _guardsDownSignal.tryEmit(Unit)
        }
    }

    private fun artiDataDir() = dataDir

    private fun firstLine(text: String): String {
        val newLine = text.indexOf('\n')
        return if (newLine > 1) text.substring(0, newLine) else text
    }

    /**
     * Diagnostic: total bytes of the consensus/descriptor cache, to correlate with bootstrap time —
     * a cold 0-byte cache costs 12-34s where a warm one costs ~6s, so it is the first thing you
     * want beside a slow bootstrap.
     *
     * Walks the whole cache directory, so it is called exactly once per attempt, from the INFO line
     * below. Read it there rather than adding another call.
     */
    private fun cacheSizeBytes(): Long {
        val cacheDir = artiDataDir() / "cache"
        if (!fileSystem.exists(cacheDir)) return 0
        // Diagnostic, evaluated inside a log line: a file Arti deletes mid-walk must not throw out
        // of start().
        return try {
            fileSystem.listRecursively(cacheDir).sumOf { path ->
                fileSystem.metadataOrNull(path)?.takeIf { it.isRegularFile }?.size ?: 0L
            }
        } catch (_: IOException) {
            -1L
        }
    }

    /**
     * The on-disk guard sample Arti persists between runs.
     * Path: `<filesDir>/arti/state/state/guards.json`.
     */
    private fun guardsFile() = artiDataDir() / "state" / "state" / "guards.json"

    /** Reads and parses [guardsFile], or null if it is absent/unreadable. */
    private fun readGuardsTree(): JsonElement? {
        val file = guardsFile()
        if (!fileSystem.exists(file)) return null
        return try {
            ArtiGuardState.parse(fileSystem.read(file) { readUtf8() })
        } catch (e: Exception) {
            Log.w("TorService") { "Could not inspect guards.json: ${e.message}" }
            null
        }
    }

    /**
     * Detects the wedged-guard-sample state behind the long-standing "can't
     * connect to Tor" bug (see [ArtiGuardState.hasNoUsableGuards]).
     *
     * On a flaky network, Arti records circuit failures past the first hop as
     * "indeterminate" (it can't tell whether the guard or a later hop was at
     * fault). Once a guard's indeterminate ratio crosses 0.7, Arti
     * *permanently* disables it (`TooManyIndeterminateFailures`). Disabled
     * guards are never re-enabled and never removed from the sample (kept for
     * the 60-day confirmed lifetime), and the sample is capped at
     * `max_sample_size` (60). Arti normally refills usable guards from the
     * network when they drop below `min_filtered_sample_size` (20), but once
     * the sample is full of unusable guards there is no room to add more — so
     * replenishment is permanently wedged and every circuit returns
     * `AllGuardsDown`. The state persists in `guards.json`, and bootstrap still
     * "succeeds" (it reads cached directory data), so none of the init-failure
     * self-heal paths ever fire and Tor is stuck across restarts.
     */
    private fun noUsableGuards(): Boolean = readGuardsTree()?.let { ArtiGuardState.hasNoUsableGuards(it) } ?: false

    /**
     * True when the persisted guard sample proves Tor bootstrapped successfully
     * on this install before (a confirmed guard on disk; see
     * [ArtiGuardState.hasConfirmedGuard]). [TorManager] seeds its in-memory
     * `hasEverBootstrapped` from this so a stuck bootstrap on a fresh process
     * wipes stale/poisoned state instead of nursing it as a first bootstrap.
     */
    override suspend fun hasBootstrappedBefore(): Boolean =
        withContext(ioDispatcher) {
            readGuardsTree()?.let { ArtiGuardState.hasConfirmedGuard(it) } ?: false
        }

    /**
     * Clears all Arti persistent data (state + cache). Used as a last resort
     * when initialization fails, to recover from corrupted state.
     */
    private fun clearAllArtiData() {
        val dataDir = artiDataDir()
        if (fileSystem.exists(dataDir)) {
            // Best effort, as java.io.File.deleteRecursively was: whatever could not be deleted is
            // left for Arti to validate, and the reset that asked for the wipe still goes ahead.
            try {
                fileSystem.deleteRecursively(dataDir)
                Log.d("TorService") { "Cleared all Arti data" }
            } catch (e: IOException) {
                Log.w("TorService", "Could not fully clear Arti data", e)
            }
        }
    }

    /**
     * Initialize the TorClient (once) and start the SOCKS proxy.
     * The native calls run on [ioDispatcher].
     */
    override suspend fun start() =
        lifecycleMutex.withLock {
            if (proxyRunning.load()) {
                // The proxy is already bound, so re-assert the state that matches reality rather
                // than falling back to Connecting.
                //
                // Connecting reports no port. Downgrading to it here would strand a perfectly good
                // listener: `activePortOrNull` goes null, every Tor-routed dial drops to the Orbot
                // default 9050 where nothing listens, and — because this returns without arming
                // [watchBootstrap] — nothing would ever promote it back. `TorManager` re-enters
                // this branch on any combine re-fire (torType/port/bypass change, resetEpoch bump,
                // or the status flow restarting after WhileSubscribed's 30s timeout), so it is very
                // much reachable.
                if (_status.value !is TorServiceStatus.Active) {
                    setStatus(TorServiceStatus.Bootstrapping(socksPort))
                    watchBootstrap(socksPort)
                }
                return@withLock
            }

            setStatus(TorServiceStatus.Connecting)

            withContext(ioDispatcher) {
                // Initialize TorClient once — this bootstraps the Tor network.
                // setLogCallback and initialize are the first native calls, which on
                // Android triggers System.loadLibrary on this IO thread.
                if (initialized.compareAndSet(false, true)) {
                    // Forward Arti's internal logs. The Active transition is NOT driven
                    // from here: the "Sufficiently bootstrapped" line is emitted from a
                    // tokio task that races startSocksProxy returning, so honoring it here
                    // (gated on proxyRunning) intermittently dropped the transition. start()
                    // now sets Active deterministically once the proxy is bound.
                    engine.setLogCallback { text ->
                        trackGuardFailures(text)
                        connectFailures.record(text)
                        // Arti's own warnings (forwarded from its tracing, rate-limited natively)
                        // are worth seeing in a release log; the wrapper's chatter is not.
                        if (text.startsWith("WARN ") || text.startsWith("ERROR [")) {
                            Log.w("TorService") { "Arti: ${firstLine(text)}" }
                        } else {
                            Log.d("TorService") { "Arti: ${firstLine(text)}" }
                        }
                    }
                    statusPushed = engine.setStatusCallback { _, _ -> statusChanges.trySend(Unit) }

                    // Preserve the consensus/descriptor cache across cold starts. We used to
                    // wipe it on every launch, which forced a full microdescriptor consensus
                    // re-download and turned a ~7s warm bootstrap into ~24s. That wipe was an
                    // early attempt at what turned out to be the wedged-guard problem (now
                    // handled by [noUsableGuards]); it never actually helped, since guards live
                    // in state/ — not cache/ — and Arti already validates consensus freshness
                    // and refetches whatever has expired. The reset/clean-state paths still call
                    // clearAllArtiData() for genuine corruption recovery.
                    Log.d("TorService") { "Preserving Arti cache for warm bootstrap" }

                    // Self-heal the wedged guard sample (see [noUsableGuards]): if
                    // the persisted sample has no usable guard left, Arti can
                    // neither build circuits nor replenish, and would return
                    // AllGuardsDown forever. Wipe the on-disk state so the next
                    // bootstrap rebuilds a fresh guard sample.
                    if (noUsableGuards()) {
                        Log.w("TorService") { "No usable Arti guards left on disk — wiping state to rebuild the guard sample" }
                        clearAllArtiData()
                    }

                    val dataDir = artiDataDir().toString()
                    Log.d("TorService") { "Initializing Arti with data dir: $dataDir" }

                    bootstrapStartedAtMs = nowMs()
                    bootstrapAttempts++
                    Log.i("TorService") { "Bootstrapping Arti (attempt $bootstrapAttempts, cache ${cacheSizeBytes()} bytes)" }
                    _bootstrapInFlight.value = true
                    val initResult =
                        try {
                            engine.initialize(dataDir)
                        } finally {
                            _bootstrapInFlight.value = false
                        }
                    Log.i("TorService") { "Arti bootstrap attempt $bootstrapAttempts returned $initResult after ${nowMs() - bootstrapStartedAtMs}ms" }

                    if (initResult != 0) {
                        // Every failure mode ends the same way: don't decide recovery here.
                        //
                        // A timeout has already torn down its half-built client natively, and
                        // retrying inline would hold lifecycleMutex for another full timeout. A
                        // hard failure used to be treated differently — wipe all Arti data, retry
                        // inline, then fall back to status Off — and both halves of that were
                        // wrong. The wipe treated every failure as corruption, so a bootstrap that
                        // failed for the most ordinary reason there is (no network) threw away a
                        // guard sample that was working fine. And Off is a terminal state for this
                        // lifecycle: the watchdog and the connection-failure dialog both only arm
                        // while status is Connecting, so a hard failure left Tor switched off with
                        // nothing ever retrying it.
                        //
                        // Leaving Connecting hands the decision to [TorManager], which already
                        // owns the escalation: a gentle client-drop before Tor has ever
                        // bootstrapped here, a clean-state wipe once a confirmed guard on disk
                        // proves the persisted state used to work and is therefore suspect.
                        Log.w("TorService") { "Arti client creation failed (error $initResult) — leaving Connecting for the self-heal watchdog to retry" }
                        initialized.store(false)
                        return@withContext
                    }
                }

                // stop() leaves the client dormant: wake it before it serves traffic again. (A
                // stream would wake it on its own; this also restarts its directory refreshes now.)
                if (dormant) applyDormant(false)

                // Start the SOCKS proxy, retrying on next port if address is in use. Both the JNI
                // and the C ABI now wait for the old listener to drop before binding, so a restart
                // keeps its port; the retry covers a port another process holds.
                var port = socksPort
                var started = false
                for (attempt in 0 until MAX_PORT_RETRIES) {
                    val proxyResult = engine.startSocksProxy(port)
                    if (proxyResult == 0) {
                        socksPort = port
                        started = true
                        break
                    }
                    Log.w("TorService") { "Port $port in use, trying ${port + 1}" }
                    port++
                }

                if (!started) {
                    // Same reasoning as the init-failure branch: Off is terminal for this
                    // lifecycle — neither the watchdog nor the connection-failure dialog arms on
                    // it — so reporting Off here would leave Tor silently disabled with nothing
                    // retrying and no way for the user to find out. Stay Connecting and let the
                    // watchdog retry; a port collision is usually transient.
                    Log.w("TorService") { "Failed to bind a SOCKS port after $MAX_PORT_RETRIES attempts — leaving Connecting for the self-heal watchdog to retry" }
                    return@withContext
                }

                proxyRunning.store(true)

                // Transition to Active deterministically here rather than relying on
                // the "Sufficiently bootstrapped" log callback. That callback is emitted
                // from a tokio task spawned inside the native startSocksProxy (see
                // arti-android-wrapper lib.rs), which races the native call returning and
                // this `proxyRunning.store(true)` above. When the task wins the race, the
                // callback's `proxyRunning.get()` guard is still false, the Active
                // transition is dropped, and status stays Connecting until the 60s
                // connection-failure dialog fires. The client is bootstrapped (initialize
                // returned 0) and the SOCKS proxy is bound, so this is the correct point
                // to declare Active — and we hold lifecycleMutex, so a concurrent
                // reset/stop can't clobber it.
                val startedAt = bootstrapStartedAtMs
                val elapsed = if (startedAt > 0) nowMs() - startedAt else -1
                // Routable, not yet bootstrapped. The proxy is bound so dials belong here rather
                // than at the dead 9050 fallback, but circuits cannot be built until the directory
                // download lands — which [watchBootstrap] turns into Active.
                setStatus(TorServiceStatus.Bootstrapping(socksPort))
                Log.i("TorService") { "Arti SOCKS proxy routable on port $socksPort after ${elapsed}ms (directory still downloading)" }
                watchBootstrap(socksPort)
            }
        }

    /**
     * Reads the native directory-download result and promotes [TorServiceStatus.Bootstrapping] to
     * [TorServiceStatus.Active] once circuits can actually be built.
     *
     * It reads Arti's live readiness rather than reacting to a log line: the previous
     * log-callback-driven transition raced `startSocksProxy` returning and silently dropped the
     * Active transition, stranding Tor at Connecting until the 60s dialog. A download that fails and
     * is retried by a later stream still promotes.
     *
     * When the engine pushes status changes it reads on each push (and every
     * [PUSHED_STATUS_BACKUP_POLL_MS] regardless); otherwise it polls every [BOOTSTRAP_POLL_MS].
     */
    private fun watchBootstrap(port: Int) {
        bootstrapWatcher?.cancel()
        bootstrapWatcher =
            scope.launch(ioDispatcher) {
                while (true) {
                    // Publish progress on the same tick we check readiness — one extra cheap
                    // native read, and it is what lets TorManager distinguish slow from stalled.
                    _bootstrapProgress.value = engine.bootstrapProgressPermille()
                    when (engine.isBootstrapped()) {
                        1 -> {
                            // Only promote if this is still the run we started watching for: a
                            // reset in between will have moved us to Off/Connecting already.
                            if (_status.value == TorServiceStatus.Bootstrapping(port)) {
                                setStatus(TorServiceStatus.Active(port))
                            }
                            return@launch
                        }

                        -1 -> {
                            // No native client behind the proxy — a reset is in flight, or init
                            // failed. Nothing to promote; leave the status where it is so
                            // TorManager's watchdog treats it as stuck and retries.
                            Log.w("TorService") { "No Arti client while watching bootstrap — leaving status for the self-heal watchdog" }
                            return@launch
                        }

                        else -> {
                            if (statusPushed) {
                                withTimeoutOrNull(PUSHED_STATUS_BACKUP_POLL_MS) { statusChanges.receive() }
                            } else {
                                delay(BOOTSTRAP_POLL_MS)
                            }
                        }
                    }
                }
            }
    }

    /**
     * Probes the SOCKS listener and binds it again when it no longer accepts. See
     * [TorBackend.recoverListener].
     *
     * Arti's accept loop ends on the first accept error, and nothing restarts it: on iOS that error
     * is what a listening socket the system reclaimed while the app was suspended produces. The
     * client behind it is unaffected (its circuits rebuild themselves), so this rebinds only the
     * listener, on the same port when it is free so the clients built for it keep working, else on
     * the next ones as [start] does. Under [lifecycleMutex], so it never races a start or a reset.
     */
    override suspend fun recoverListener(): ListenerRecovery {
        val probe = listenerProbe ?: return ListenerRecovery.NOT_CHECKED
        return lifecycleMutex.withLock {
            if (!proxyRunning.load()) {
                ListenerRecovery.NOT_RUNNING
            } else {
                withContext(ioDispatcher) { recoverListenerLocked(probe) }
            }
        }
    }

    private suspend fun recoverListenerLocked(probe: suspend (port: Int) -> Boolean): ListenerRecovery {
        val port = socksPort
        if (engine.isBootstrapped() == -1) {
            Log.w("TorService") { "No Arti client behind the SOCKS listener on port $port — needs a reset" }
            return ListenerRecovery.FAILED
        }
        if (probe(port)) {
            Log.d("TorService") { "SOCKS listener on port $port still accepts" }
            return ListenerRecovery.HEALTHY
        }

        Log.w("TorService") { "SOCKS listener on port $port no longer accepts (reclaimed while suspended?) — binding it again" }
        var candidate = port
        var bound: Int? = null
        for (attempt in 0 until MAX_PORT_RETRIES) {
            if (engine.startSocksProxy(candidate) == 0) {
                bound = candidate
                break
            }
            Log.w("TorService") { "Port $candidate in use, trying ${candidate + 1}" }
            candidate++
        }
        if (bound == null) {
            Log.w("TorService") { "Could not bind the SOCKS listener again after $MAX_PORT_RETRIES attempts — needs a reset" }
            return ListenerRecovery.FAILED
        }

        socksPort = bound
        if (bound != port) {
            // The port moved: say so, so every client built for the old one is rebuilt.
            when (_status.value) {
                is TorServiceStatus.Active -> {
                    setStatus(TorServiceStatus.Active(bound))
                }

                is TorServiceStatus.Bootstrapping -> {
                    setStatus(TorServiceStatus.Bootstrapping(bound))
                    watchBootstrap(bound)
                }

                else -> {}
            }
        }
        Log.i("TorService") { "SOCKS listener bound again on port $bound" }
        return ListenerRecovery.RESTARTED
    }

    /**
     * Stop the SOCKS proxy and release the port, and put the client to sleep: with no listener
     * nothing in the app can reach it, so its directory refreshes and guard probes would only spend
     * battery. The TorClient stays alive — no file lock issues on restart, and [start] wakes it.
     */
    override suspend fun stop() {
        lifecycleMutex.withLock {
            bootstrapWatcher?.cancel()
            bootstrapWatcher = null
            _bootstrapProgress.value = -1

            if (proxyRunning.compareAndSet(true, false)) {
                withContext(ioDispatcher) {
                    engine.stopSocksProxy()
                    Log.d("TorService") { "SOCKS proxy stopped" }
                    if (initialized.load()) applyDormant(true)
                }
            }

            setStatus(TorServiceStatus.Off)
        }
    }

    /**
     * New streams on fresh circuits and exits, keeping the client, its guards and its consensus.
     * Under [lifecycleMutex], so it never lands on a client a reset is tearing down.
     */
    override suspend fun rotateCircuits(): Boolean =
        lifecycleMutex.withLock {
            if (!initialized.load()) return@withLock false
            val result = withContext(ioDispatcher) { engine.rotateCircuits() }
            when (result) {
                0 -> {
                    Log.i("TorService") { "Rotated Tor circuits: new connections use fresh exits" }
                    true
                }

                ArtiBridge.UNSUPPORTED -> {
                    false
                }

                else -> {
                    Log.w("TorService") { "Could not rotate Tor circuits (error $result)" }
                    false
                }
            }
        }

    override suspend fun setDormant(dormant: Boolean) {
        lifecycleMutex.withLock {
            // Only a running client: start() wakes a stopped one, and a reset builds an awake one.
            if (!initialized.load() || !proxyRunning.load()) return@withLock
            // Waking is deduped: an awake client stays awake. Sleeping is always forwarded, since a
            // dormant Arti wakes itself on the next connection without telling us, so "dormant"
            // here only means "last asked to sleep", and the caller re-asks while idle.
            if (!dormant && !this.dormant) return@withLock
            withContext(ioDispatcher) { applyDormant(dormant) }
        }
    }

    /** Asks the engine; assumes [lifecycleMutex] is held and the call runs on [ioDispatcher]. */
    private fun applyDormant(dormant: Boolean) {
        when (val result = engine.setDormant(dormant)) {
            0 -> {
                // Log transitions only: a re-sleep of an idle client is routine.
                if (this.dormant != dormant) {
                    Log.i("TorService") { if (dormant) "Tor dormant: background work paused until the next connection" else "Tor awake" }
                }
                this.dormant = dormant
            }

            // An engine without dormancy just stays awake; remember the request so it is not
            // repeated on every change.
            ArtiBridge.UNSUPPORTED -> {
                this.dormant = dormant
            }

            else -> {
                Log.w("TorService") { "Could not set Tor dormant=$dormant (error $result)" }
            }
        }
    }

    /**
     * Drop the native TorClient so the next [start] runs full initialization
     * with a fresh bootstrap, new guards, and new circuits. Used by self-heal
     * paths in [TorManager] — network identity change, stuck-Connecting
     * recovery — when the in-memory Arti state is suspected of being broken.
     * The `arti/state/` directory on disk is preserved.
     */
    override suspend fun reset() {
        lifecycleMutex.withLock {
            resetLocked()
            setStatus(TorServiceStatus.Off)
        }
    }

    /**
     * Like [reset] but additionally wipes `arti/state/` so the next
     * initialization rebuilds guard selection from scratch. Used when stale
     * on-disk state (e.g. unreachable guards persisted from a previous
     * network) is the suspected cause of a bootstrap that never completes.
     */
    override suspend fun resetWithCleanState() {
        lifecycleMutex.withLock {
            resetLocked()
            withContext(ioDispatcher) {
                clearAllArtiData()
            }
            setStatus(TorServiceStatus.Off)
        }
    }

    /**
     * Tears down the native client. Assumes [lifecycleMutex] is already held so
     * the `destroy()` can never overlap a `start()`'s `initialize()`. Both
     * [reset] and [resetWithCleanState] funnel through here.
     */
    private suspend fun resetLocked() =
        withContext(ioDispatcher) {
            bootstrapWatcher?.cancel()
            bootstrapWatcher = null
            _bootstrapProgress.value = -1
            if (proxyRunning.compareAndSet(true, false)) {
                engine.stopSocksProxy()
            }
            engine.destroy()
            initialized.store(false)
            dormant = false
            Log.d("TorService") { "Tor service reset — next start will re-initialize" }
        }
}
