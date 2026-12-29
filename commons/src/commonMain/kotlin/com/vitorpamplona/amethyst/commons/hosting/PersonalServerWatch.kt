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

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

/**
 * What [PersonalServerWatch] remembers between checks, per account: the server it watched, when
 * it last looked, since when it fails to answer, what it is showing and what the owner dismissed
 * (each kind up to the end of the incident they saw).
 */
@Serializable
data class WatchState(
    val host: String,
    val lastCheckAt: Long,
    val failingSince: Long? = null,
    val failedChecks: Int = 0,
    val alerts: List<ServerAlert> = emptyList(),
    val dismissedUpTo: Map<ServerAlert.Kind, Long> = emptyMap(),
)

/**
 * Looks at the owner's server from time to time, wherever the app runs, and keeps [alerts] for the
 * notification feed and the server screen. The server keeps its own health log
 * ([ServerHealth], a week of samples), so each check reads what happened since the last one,
 * a crunch at 3 a.m. included, however long the app was closed. Any device of the owner's can
 * look: it needs the account's key, not the host's token. Only the data transfer comes from the
 * host ([fetchTransfer]), on a device signed in to it: the host bills what it counts.
 */
class PersonalServerWatch(
    private val owner: HexKey,
    private val secrets: HostingSecrets,
    private val sync: DeploymentSync,
    private val fetchStatus: suspend (PersonalServerAddresses) -> Result<PersonalServerStatus>,
    private val fetchHealth: suspend (PersonalServerAddresses, Long) -> Result<ServerHealth>,
    /** What the host counted of the month's data transfer, or null when this device holds no token for it or the host doesn't say. */
    private val fetchTransfer: suspend (Deployment) -> TransferUsage? = { null },
    /** Whether the account can sign the owner's calls: a read-only login can't look. */
    private val canCheck: () -> Boolean,
    /** Whether the device reaches other relays: a server that doesn't answer an offline phone isn't down. */
    private val deviceOnline: (PersonalServerAddresses) -> Boolean = { true },
    private val intervalMs: Long = INTERVAL_MS,
    private val retryMs: Long = RETRY_MS,
    private val firstDelayMs: Long = FIRST_DELAY_MS,
    private val now: () -> Long = TimeUtils::now,
) {
    private val _alerts = MutableStateFlow<List<ServerAlert>>(emptyList())
    val alerts: StateFlow<List<ServerAlert>> = _alerts

    private val _transfer = MutableStateFlow<TransferUsage?>(null)

    /** The host's count from the last look, for the server screen. */
    val transfer: StateFlow<TransferUsage?> = _transfer

    private val lock = Mutex()
    private var loaded = false

    /** Checks now and then for as long as it runs: soon after start, then every [intervalMs], sooner while the server doesn't answer. */
    suspend fun run() {
        restore()
        delay(firstDelayMs)
        while (true) {
            val failing =
                try {
                    check()
                    (lock.withLock { secrets.watchState(owner) }?.failingSince != null)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Checking the server failed", e)
                    false
                }
            delay(if (failing) retryMs else intervalMs)
        }
    }

    /** One look: the server's status and its health since the last look, turned into [alerts]. */
    suspend fun check() =
        lock.withLock {
            val deployment = deployment()
            val addresses = deployment?.addresses
            if (addresses == null || !canCheck()) {
                show(emptyList())
                return@withLock
            }
            val at = now()
            val key = watchKey(deployment) ?: return@withLock
            // A state saved under the domain, before the key was the IP, still counts.
            val saved = secrets.watchState(owner)?.takeIf { it.host == key || it.host == addresses.host }?.copy(host = key)
            val since = maxOf(saved?.lastCheckAt?.minus(OVERLAP_SECONDS) ?: (at - FIRST_LOOK_SECONDS), at - MAX_LOOK_SECONDS)
            var state = saved ?: WatchState(key, at - FIRST_LOOK_SECONDS)

            val status = fetchStatus(addresses)
            val found = ArrayList<ServerAlert>()
            val conditions = HashSet<ServerAlert.Kind>()
            status.onSuccess { s ->
                state = state.copy(failingSince = null, failedChecks = 0)
                if (s.diskLow) conditions += ServerAlert.Kind.DISK
                s.update
                    ?.result
                    ?.takeIf { !it.succeeded }
                    ?.let { r -> r.at?.let { found += ServerAlert(ServerAlert.Kind.UPDATE_FAILED, it, it) } }
                // A geode from before health has no such method: its status is all there is.
                fetchHealth(addresses, since).onSuccess { found += ServerHealthRules.incidents(it) }
            }
            status.onFailure {
                // Fresh from setup, or a device without a network: no news, not bad news.
                val settingUp = deployment.createdAt > at - SETUP_SECONDS
                if (!settingUp && deviceOnline(addresses)) {
                    state = state.copy(failingSince = state.failingSince ?: at, failedChecks = state.failedChecks + 1)
                    val down = state.failingSince ?: at
                    if (state.failedChecks >= DOWN_CHECKS && at - down >= DOWN_SECONDS) conditions += ServerAlert.Kind.UNREACHABLE
                }
            }
            val conditionAlerts =
                conditions.map { kind ->
                    val previous = state.alerts.firstOrNull { it.kind == kind }
                    ServerAlert(kind, previous?.since ?: (if (kind == ServerAlert.Kind.UNREACHABLE) state.failingSince ?: at else at), at)
                } + listOfNotNull(transferAlert(deployment, state, at))
            state = merge(state, found, conditionAlerts, at)
            secrets.saveWatchState(owner, state)
            show(state.alerts)
        }

    /**
     * The transfer condition now, from the host's count. When the host can't be asked, what the
     * last look found holds, so a dismissed alert doesn't come back after a failed call.
     */
    private suspend fun transferAlert(
        deployment: Deployment,
        state: WatchState,
        at: Long,
    ): ServerAlert? {
        val previous = state.alerts.firstOrNull { it.kind == ServerAlert.Kind.TRANSFER }
        val usage =
            try {
                fetchTransfer(deployment)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Reading the data transfer from the host failed", e)
                return previous ?: ServerAlert(ServerAlert.Kind.TRANSFER, at, at).takeIf { ServerAlert.Kind.TRANSFER in state.dismissedUpTo }
            }
        _transfer.value = usage
        return usage?.let { TransferRules.alert(it, at) }?.let { it.copy(since = previous?.since ?: it.since) }
    }

    /** The owner saw [alert] and doesn't want it again: until a new incident of its kind, or for a condition, until it clears. */
    suspend fun dismiss(alert: ServerAlert) =
        lock.withLock {
            val state = secrets.watchState(owner) ?: return@withLock show(_alerts.value - alert)
            val upTo = maxOf(state.dismissedUpTo[alert.kind] ?: 0, alert.last)
            val next = state.copy(alerts = state.alerts.filterNot { it.kind == alert.kind }, dismissedUpTo = state.dismissedUpTo + (alert.kind to upTo))
            secrets.saveWatchState(owner, next)
            show(next.alerts)
        }

    /** The owner fixed [kinds] (a bigger size): they go, and what came before now no longer counts. */
    suspend fun fixed(kinds: Set<ServerAlert.Kind>) =
        lock.withLock {
            val state = secrets.watchState(owner) ?: return@withLock
            val at = now()
            val next =
                state.copy(
                    alerts = state.alerts.filterNot { it.kind in kinds },
                    dismissedUpTo = state.dismissedUpTo + kinds.associateWith { at },
                )
            secrets.saveWatchState(owner, next)
            show(next.alerts)
        }

    private suspend fun restore() =
        lock.withLock {
            if (loaded) return@withLock
            loaded = true
            val deployment = deployment() ?: return@withLock
            val keys = setOfNotNull(watchKey(deployment), deployment.addresses?.host)
            secrets.watchState(owner)?.takeIf { it.host in keys }?.let { show(it.alerts) }
        }

    /**
     * Which server a saved state is about: the machine's IP, which a domain added or removed
     * doesn't change, so its alerts and dismissals carry over. A move is a new machine and a new state.
     */
    private fun watchKey(deployment: Deployment): String? = deployment.host

    private fun show(alerts: List<ServerAlert>) {
        _alerts.value = alerts.sortedBy { ORDER.indexOf(it.kind) }
    }

    /** The newer of this device's record and the one on the owner's relays. */
    private suspend fun deployment(): Deployment? {
        val local = secrets.record(owner)
        val remote = runCatching { sync.fetch() }.getOrNull()
        return (if (remote != null && (local == null || remote.at > local.at)) remote else local)?.deployment
    }

    companion object {
        const val INTERVAL_MS = 30 * 60_000L
        const val RETRY_MS = 5 * 60_000L
        const val FIRST_DELAY_MS = 60_000L

        /** Each look reads a little before the last one, so a problem that spans two looks is seen whole. */
        const val OVERLAP_SECONDS = 60 * 60L

        /** The first look on a device: a day back. */
        const val FIRST_LOOK_SECONDS = 24 * 60 * 60L

        /** All the server keeps. */
        const val MAX_LOOK_SECONDS = 7 * 24 * 60 * 60L

        /** Down only after two failed looks this far apart: one missed answer is a blip. */
        const val DOWN_CHECKS = 2
        const val DOWN_SECONDS = 10 * 60L

        /** A server this young may still be setting up. */
        const val SETUP_SECONDS = 30 * 60L

        /** Two incidents of a kind this close are one. */
        const val GAP_SECONDS = 15 * 60L

        /** The worst first: the card on top of the notifications shows them in this order. */
        val ORDER =
            listOf(
                ServerAlert.Kind.UNREACHABLE,
                ServerAlert.Kind.CRASHED,
                ServerAlert.Kind.DISK,
                ServerAlert.Kind.MEMORY,
                ServerAlert.Kind.CPU,
                ServerAlert.Kind.TRANSFER,
                ServerAlert.Kind.UPDATE_FAILED,
            )

        private const val TAG = "PersonalServerWatch"

        /**
         * [state] after a look that found [incidents] and the [conditions] that hold now: an
         * incident joins the alert of its kind (since the first, up to the last) unless the owner
         * dismissed it already; a condition shows while it holds, and its dismissal ends with it.
         */
        internal fun merge(
            state: WatchState,
            incidents: List<ServerAlert>,
            conditions: List<ServerAlert>,
            at: Long,
        ): WatchState {
            var alerts = state.alerts.filterNot { it.kind.isCondition }
            var dismissed = state.dismissedUpTo
            incidents.sortedBy { it.since }.forEach { incident ->
                val upTo = dismissed[incident.kind]
                if (upTo != null && incident.since <= upTo + GAP_SECONDS) {
                    // Seen and dismissed: it may have gone on since, still the same incident.
                    if (incident.last > upTo) dismissed = dismissed + (incident.kind to incident.last)
                    return@forEach
                }
                val current = alerts.firstOrNull { it.kind == incident.kind }
                alerts =
                    if (current == null) {
                        alerts + incident
                    } else {
                        alerts - current + current.copy(since = minOf(current.since, incident.since), last = maxOf(current.last, incident.last))
                    }
            }
            val holding = conditions.map { it.kind }.toSet()
            // A condition that cleared forgets its dismissal: the next time is news.
            dismissed = dismissed.filterKeys { !it.isCondition || it in holding }
            conditions.forEach { c -> if (c.kind !in dismissed) alerts = alerts + c }
            return state.copy(lastCheckAt = at, alerts = alerts, dismissedUpTo = dismissed)
        }
    }
}
