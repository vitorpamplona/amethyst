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
package com.vitorpamplona.amethyst.commons.relays.eventsync

import androidx.compose.runtime.Stable
import com.vitorpamplona.amethyst.commons.relays.eventsync.EventSync.LiveSyncActivity.SourceRelayInfo
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.utils.concurrent.ConcurrentMap
import com.vitorpamplona.quartz.utils.currentTimeMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.coroutines.cancellation.CancellationException

/**
 * Relay Sync: copies the user's events across relays, through [EventCopier]:
 *  1. Downloads all events authored by the user and sends them to their outbox relays.
 *  2. Downloads all events that p-tag the user (non-DM) and sends them to their inbox relays.
 *  3. Downloads kind-4, kind-1059 and kind-21059 events that p-tag the user and sends them to DM relays.
 *
 * [start] runs that default over every relay in [relayDb]; [start] with a [CopySpec] runs a
 * narrower copy (chosen sources, targets per category, kinds, dates, NIP-77) through the same
 * state. Relay Move drives [copier] directly with its own state.
 *
 * Up to [EventCopier.MAX_CONCURRENT_RELAYS] relays are queried in parallel, each paginated on its
 * own (or reconciled over NIP-77 when [useNegentropy] is on). OK answers from destination relays
 * are attributed back to the source relay that contributed each event.
 *
 * Live activity is emitted via [liveActivity] so the UI can show a per-relay log of events
 * received and events accepted by destination relays.
 *
 * Scoped to the AccountViewModel so the sync survives navigation within the same session.
 */
@OptIn(ExperimentalAtomicApi::class)
@Stable
class EventSync(
    private val accountPubKey: HexKey,
    private val relayDb: () -> List<NormalizedRelayUrl>,
    private val outboxTargets: () -> Set<NormalizedRelayUrl>,
    private val inboxTargets: () -> Set<NormalizedRelayUrl>,
    private val dmTargets: () -> Set<NormalizedRelayUrl>,
    private val clientBuilder: () -> INostrClient,
    private val scope: CoroutineScope,
    /** Whether a relay's NIP-11 lists NIP-77; null when unknown (it is then tried). */
    nip77Hint: (NormalizedRelayUrl) -> Boolean? = { null },
) {
    companion object {
        /** Maximum number of relays queried at the same time. */
        const val MAX_CONCURRENT_RELAYS = EventCopier.MAX_CONCURRENT_RELAYS

        /** How long (ms) to wait for a single relay to reply per page before giving up. */
        const val RELAY_TIMEOUT_MS = EventCopier.RELAY_TIMEOUT_MS

        /** Maximum number of completed-relay entries kept in the activity log. */
        const val MAX_ACTIVITY_LOG = 5000
    }

    /** The copy engine. Relay Move and the Checkup's "Copy missing" run their own [CopySpec]s on it. */
    val copier = EventCopier(clientBuilder, nip77Hint)

    // -------------------------------------------------------------------------
    // Public state
    // -------------------------------------------------------------------------

    sealed class SyncState {
        object Idle : SyncState()

        data class Running(
            val relaysCompleted: MutableStateFlow<Int>,
            val totalRelays: MutableStateFlow<Int>,
            val eventsSent: MutableStateFlow<Int>,
            val eventsReceived: MutableStateFlow<Int>,
            val eventsAccepted: MutableStateFlow<Int>,
            val sinceFilter: Long? = null,
            val untilFilter: Long? = null,
        ) : SyncState() {
            constructor(relaysCompleted: Int, totalRelays: Int, eventsSent: Int, eventsReceived: Int, eventsAccepted: Int, sinceFilter: Long? = null, untilFilter: Long? = null) :
                this(
                    relaysCompleted = MutableStateFlow(relaysCompleted),
                    totalRelays = MutableStateFlow(totalRelays),
                    eventsSent = MutableStateFlow(eventsSent),
                    eventsReceived = MutableStateFlow(eventsReceived),
                    eventsAccepted = MutableStateFlow(eventsAccepted),
                    sinceFilter = sinceFilter,
                    untilFilter = untilFilter,
                )
        }

        data class Done(
            val totalEventsReceived: Int,
            val totalEventsSent: Int,
            val totalEventsAccepted: Int,
            val durationMs: Long,
            val sinceFilter: Long? = null,
            val untilFilter: Long? = null,
        ) : SyncState()

        data class Error(
            val message: String,
            val sinceFilter: Long? = null,
            val untilFilter: Long? = null,
        ) : SyncState()
    }

    /**
     * Per-relay activity snapshot emitted continuously while the sync runs.
     *
     * @param completedRelays  Last [MAX_ACTIVITY_LOG] relays that finished, sorted by most events
     *                         found (descending) so the most productive sources appear first.
     * @param outboxTargets  Relays receiving events authored by the user.
     * @param inboxTargets  Relays receiving events that mention the user.
     * @param dmTargets  Relays receiving DMs addressed to the user.
     */
    @Stable
    data class LiveSyncActivity(
        val runningRelays: Map<NormalizedRelayUrl, SourceRelayInfo> = emptyMap(),
        val completedRelays: Map<NormalizedRelayUrl, SourceRelayInfo> = emptyMap(),
        val outboxTargets: Map<NormalizedRelayUrl, DestinationRelayInfo> = emptyMap(),
        val inboxTargets: Map<NormalizedRelayUrl, DestinationRelayInfo> = emptyMap(),
        val dmTargets: Map<NormalizedRelayUrl, DestinationRelayInfo> = emptyMap(),
    ) {
        val sortedCompletedRelays =
            completedRelays.values.let {
                // precompute to avoid: Comparison method violates its general contract

                val orderCacheEventsFound = it.associateWith { it.eventsFound.value }
                val orderCacheCompleted = it.associateWith { it.status.value == ConnectionStatus.Completed }
                val orderComparator =
                    compareByDescending<SourceRelayInfo> {
                        orderCacheEventsFound[it]
                    }.thenByDescending {
                        orderCacheCompleted[it]
                    }

                it.sortedWith(orderComparator)
            }

        constructor(
            runningRelays: List<SourceRelayInfo>,
            completedRelays: List<SourceRelayInfo>,
            outboxTargets: List<DestinationRelayInfo>,
            inboxTargets: List<DestinationRelayInfo>,
            dmTargets: List<DestinationRelayInfo>,
        ) : this(
            runningRelays.associateBy { it.relay },
            completedRelays.associateBy { it.relay },
            outboxTargets.associateBy { it.relay },
            inboxTargets.associateBy { it.relay },
            dmTargets.associateBy { it.relay },
        )

        sealed interface ConnectionStatus {
            object Connecting : ConnectionStatus

            object Querying : ConnectionStatus

            class Error(
                val msg: String,
            ) : ConnectionStatus

            object Completed : ConnectionStatus
        }

        /**
         * @param eventsFound  Total events received from this relay across all pages.
         * @param eventsAccepted  Events from this relay that destination relays accepted as new
         *                        (OK true). Reflects the count at relay-completion time; late
         *                        OK responses may not be included.
         */
        @Stable
        data class SourceRelayInfo(
            val relay: NormalizedRelayUrl,
            val status: MutableStateFlow<ConnectionStatus>,
            val eventsFound: MutableStateFlow<Int>,
            val eventsAccepted: MutableStateFlow<Int>,
            val pageUntil: MutableStateFlow<Long?> = MutableStateFlow(null),
        ) {
            constructor(relay: NormalizedRelayUrl, status: ConnectionStatus, eventsFound: Int, eventsAccepted: Int, untilPage: Long? = null) :
                this(
                    relay = relay,
                    status = MutableStateFlow(status),
                    eventsFound = MutableStateFlow(eventsFound),
                    eventsAccepted = MutableStateFlow(eventsAccepted),
                    pageUntil = MutableStateFlow(untilPage),
                )
        }

        /**
         * @param relay  The destination relay URL.
         * @param eventsSent  Number of events sent to this relay.
         * @param eventsAccepted  Number of OK=true responses received from this relay.
         */
        @Stable
        data class DestinationRelayInfo(
            val relay: NormalizedRelayUrl,
            val eventsSent: MutableStateFlow<Int>,
            val eventsAccepted: MutableStateFlow<Int>,
        ) {
            constructor(relay: NormalizedRelayUrl, eventsSent: Int, eventsAccepted: Int) :
                this(relay, MutableStateFlow(eventsSent), MutableStateFlow(eventsAccepted))
        }
    }

    /** An event sent to targets that have not all answered yet. */
    private class InFlight(
        /** What it went out for, so a send or an OK is credited to the right destination section. */
        val categories: Set<CopyCategory>,
    ) {
        /** The source relay is credited once per event, on its first acceptance anywhere. */
        val creditedToSource = AtomicBoolean(false)
    }

    private val _syncState = MutableStateFlow<SyncState>(SyncState.Idle)
    val syncState: StateFlow<SyncState> = _syncState

    private val _liveActivity = MutableStateFlow(LiveSyncActivity())
    val liveActivity: StateFlow<LiveSyncActivity> = _liveActivity

    private fun emitLiveSnapshot(
        runningRelays: Set<NormalizedRelayUrl> = emptySet(),
        completedRelays: Set<NormalizedRelayUrl> = emptySet(),
        liveOutboxTargets: Set<NormalizedRelayUrl> = emptySet(),
        liveInboxTargets: Set<NormalizedRelayUrl> = emptySet(),
        liveDmTargets: Set<NormalizedRelayUrl> = emptySet(),
    ) {
        _liveActivity.value =
            LiveSyncActivity(
                runningRelays =
                    runningRelays.associateWith {
                        SourceRelayInfo(
                            relay = it,
                            status = MutableStateFlow(LiveSyncActivity.ConnectionStatus.Connecting),
                            eventsFound = MutableStateFlow<Int>(0),
                            eventsAccepted = MutableStateFlow<Int>(0),
                        )
                    },
                completedRelays =
                    completedRelays.associateWith {
                        SourceRelayInfo(
                            relay = it,
                            status = MutableStateFlow(LiveSyncActivity.ConnectionStatus.Connecting),
                            eventsFound = MutableStateFlow<Int>(0),
                            eventsAccepted = MutableStateFlow<Int>(0),
                        )
                    },
                outboxTargets =
                    liveOutboxTargets.associateWith { relay ->
                        LiveSyncActivity.DestinationRelayInfo(
                            relay = relay,
                            eventsSent = MutableStateFlow<Int>(0),
                            eventsAccepted = MutableStateFlow<Int>(0),
                        )
                    },
                inboxTargets =
                    liveInboxTargets.associateWith { relay ->
                        LiveSyncActivity.DestinationRelayInfo(
                            relay = relay,
                            eventsSent = MutableStateFlow<Int>(0),
                            eventsAccepted = MutableStateFlow<Int>(0),
                        )
                    },
                dmTargets =
                    liveDmTargets.associateWith { relay ->
                        LiveSyncActivity.DestinationRelayInfo(
                            relay = relay,
                            eventsSent = MutableStateFlow<Int>(0),
                            eventsAccepted = MutableStateFlow<Int>(0),
                        )
                    },
            )
    }

    // -------------------------------------------------------------------------
    // Control functions
    // -------------------------------------------------------------------------

    /** User-selected date range for the sync filter (epoch seconds). */
    val sinceSecs = MutableStateFlow<Long?>(null)
    val untilSecs = MutableStateFlow<Long?>(null)

    /** Only these kinds, or every kind when null. */
    val kindsFilter = MutableStateFlow<List<Int>?>(null)

    /** Try NIP-77 with every source and target before paging (see [EventCopier]). */
    val useNegentropy = MutableStateFlow(false)

    private var syncJob: Job? = null

    /** The default sync: every known relay to every outbox, inbox and DM relay of the account. */
    fun start() {
        if (_syncState.value is SyncState.Running) return
        _liveActivity.value = LiveSyncActivity()
        val capturedSince = sinceSecs.value
        val capturedUntil = untilSecs.value
        syncJob =
            scope.launch(Dispatchers.IO) {
                runSync(capturedSince, capturedUntil)
            }
    }

    /** Runs a narrower copy ([CopySpec]'s own sources and targets) through this screen's state. */
    fun start(spec: CopySpec) {
        if (_syncState.value is SyncState.Running) return
        _liveActivity.value = LiveSyncActivity()
        syncJob =
            scope.launch(Dispatchers.IO) {
                runCopy(spec)
            }
    }

    fun cancel() {
        syncJob?.cancel()
    }

    /** The spec [start] runs: today's Relay Sync, every known relay to every target. */
    fun defaultSpec(
        filterSince: Long? = null,
        filterUntil: Long? = null,
    ) = CopySpec(
        pubKey = accountPubKey,
        sources = relayDb(),
        targets = CopyTargets(authored = outboxTargets(), mentions = inboxTargets(), dms = dmTargets()),
        kinds = kindsFilter.value,
        since = filterSince,
        until = filterUntil,
        useNegentropy = useNegentropy.value,
    )

    // -------------------------------------------------------------------------
    // Sync logic
    // -------------------------------------------------------------------------
    suspend fun runSync(
        filterSince: Long? = null,
        filterUntil: Long? = null,
    ) = runCopy(defaultSpec(filterSince, filterUntil))

    suspend fun runCopy(spec: CopySpec) {
        val filterSince = spec.since
        val filterUntil = spec.until
        val startTime = currentTimeMillis()

        _liveActivity.value = LiveSyncActivity()

        if (spec.sources.isEmpty()) {
            _syncState.value =
                SyncState.Error("No known relays found. Browse some content first to discover relays.", filterSince, filterUntil)
            return
        }

        if (spec.targets.isEmpty()) {
            _syncState.value = SyncState.Error("No outbox, inbox, or DM relays configured.", filterSince, filterUntil)
            return
        }

        emitLiveSnapshot(
            emptySet(),
            emptySet(),
            spec.targets.authored,
            spec.targets.mentions,
            spec.targets.dms,
        )

        // Dropped once an event settles: a sync can forward hundreds of thousands of them.
        val inFlight = ConcurrentMap<HexKey, InFlight>()

        val runningState =
            SyncState.Running(
                relaysCompleted = 0,
                totalRelays = spec.sources.distinct().size,
                eventsSent = 0,
                eventsReceived = 0,
                eventsAccepted = 0,
                sinceFilter = filterSince,
                untilFilter = filterUntil,
            )

        fun destinations(category: CopyCategory): Map<NormalizedRelayUrl, LiveSyncActivity.DestinationRelayInfo> {
            val live = _liveActivity.value
            return when (category) {
                CopyCategory.AUTHORED -> live.outboxTargets
                CopyCategory.MENTIONS -> live.inboxTargets
                CopyCategory.DMS -> live.dmTargets
            }
        }

        val observer =
            object : CopyObserver {
                override fun onSourceStart(relay: NormalizedRelayUrl) {
                    _liveActivity.update {
                        it.copy(
                            runningRelays =
                                it.runningRelays +
                                    Pair(relay, SourceRelayInfo(relay, LiveSyncActivity.ConnectionStatus.Connecting, 0, 0)),
                        )
                    }
                }

                override fun onSourceQuerying(relay: NormalizedRelayUrl) {
                    val currentStatus = _liveActivity.value.runningRelays[relay]?.status
                    if (currentStatus?.value != LiveSyncActivity.ConnectionStatus.Querying) {
                        currentStatus?.tryEmit(LiveSyncActivity.ConnectionStatus.Querying)
                    }
                }

                override fun onSourceError(
                    relay: NormalizedRelayUrl,
                    message: String,
                ) {
                    val currentStatus = _liveActivity.value.runningRelays[relay]?.status
                    if (currentStatus?.value !is LiveSyncActivity.ConnectionStatus.Error) {
                        currentStatus?.tryEmit(LiveSyncActivity.ConnectionStatus.Error(message))
                    }
                }

                override fun onSourcePage(
                    relay: NormalizedRelayUrl,
                    until: Long,
                ) {
                    _liveActivity.value.runningRelays[relay]
                        ?.pageUntil
                        ?.tryEmit(until)
                }

                override fun onSourceComplete(relay: NormalizedRelayUrl) {
                    _liveActivity.update {
                        val newCompleted = it.runningRelays[relay]
                        it.copy(
                            runningRelays = it.runningRelays.minus(relay),
                            completedRelays =
                                if (newCompleted != null) {
                                    it.completedRelays.plus(relay to newCompleted)
                                } else {
                                    it.completedRelays
                                },
                        )
                    }

                    val status = _liveActivity.value.completedRelays[relay]?.status

                    if (status?.value !is LiveSyncActivity.ConnectionStatus.Error) {
                        status?.tryEmit(LiveSyncActivity.ConnectionStatus.Completed)
                    }

                    runningState.relaysCompleted.update { it + 1 }
                }

                override fun onEventFound(
                    event: Event,
                    source: NormalizedRelayUrl,
                    categories: Set<CopyCategory>,
                    isNew: Boolean,
                ) {
                    runningState.eventsReceived.update { it + 1 }
                    val live = _liveActivity.value
                    live.runningRelays[source]?.eventsFound?.update { it + 1 }
                    live.completedRelays[source]?.eventsFound?.update { it + 1 }
                }

                override fun onPublished(
                    event: Event,
                    categories: Set<CopyCategory>,
                    targets: Set<NormalizedRelayUrl>,
                ) {
                    inFlight[event.id] = InFlight(categories)
                }

                override fun onSent(
                    eventId: HexKey,
                    target: NormalizedRelayUrl,
                ) {
                    val categories = inFlight[eventId]?.categories ?: return
                    categories.forEach { category ->
                        destinations(category)[target]?.eventsSent?.update { it + 1 }
                    }
                    runningState.eventsSent.update { it + 1 }
                }

                override fun onTargetResult(
                    eventId: HexKey,
                    target: NormalizedRelayUrl,
                    outcome: CopyOutcome,
                    source: NormalizedRelayUrl?,
                ) {
                    if (outcome != CopyOutcome.COPIED) return
                    val event = inFlight[eventId] ?: return
                    if (source != null && event.creditedToSource.compareAndSet(expectedValue = false, newValue = true)) {
                        // The last answers arrive after the source has been read to the end.
                        val live = _liveActivity.value
                        (live.runningRelays[source] ?: live.completedRelays[source])
                            ?.eventsAccepted
                            ?.update { it + 1 }
                    }
                    event.categories.forEach { category ->
                        val relayTarget = destinations(category)[target]
                        if (relayTarget != null) {
                            relayTarget.eventsAccepted.update { it + 1 }
                            runningState.eventsAccepted.update { it + 1 }
                        }
                    }
                }

                override fun onSettled(eventId: HexKey) {
                    inFlight.remove(eventId)
                }
            }

        _syncState.emit(runningState)

        try {
            copier.copy(spec, observer)

            _syncState.value =
                SyncState.Done(
                    totalEventsReceived = runningState.eventsReceived.value,
                    totalEventsSent = runningState.eventsSent.value,
                    totalEventsAccepted = runningState.eventsAccepted.value,
                    durationMs = currentTimeMillis() - startTime,
                    sinceFilter = filterSince,
                    untilFilter = filterUntil,
                )
        } catch (e: Exception) {
            _syncState.value =
                SyncState.Done(
                    totalEventsReceived = runningState.eventsReceived.value,
                    totalEventsSent = runningState.eventsSent.value,
                    totalEventsAccepted = runningState.eventsAccepted.value,
                    durationMs = currentTimeMillis() - startTime,
                    sinceFilter = filterSince,
                    untilFilter = filterUntil,
                )

            if (e is CancellationException) throw e
            _syncState.value = SyncState.Error(e.message ?: "Unknown error", filterSince, filterUntil)
        }
    }
}
