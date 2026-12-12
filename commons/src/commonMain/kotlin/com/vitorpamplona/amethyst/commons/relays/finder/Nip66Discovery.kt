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
package com.vitorpamplona.amethyst.commons.relays.finder

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllWithHooks
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip66RelayMonitor.discovery.RelayDiscoveryEvent
import com.vitorpamplona.quartz.nip66RelayMonitor.discovery.requirements
import com.vitorpamplona.quartz.nip66RelayMonitor.discovery.rtt
import com.vitorpamplona.quartz.nip66RelayMonitor.discovery.supportedNips
import com.vitorpamplona.quartz.nip66RelayMonitor.discovery.tags.RequirementTag
import com.vitorpamplona.quartz.nip66RelayMonitor.discovery.tags.RttType
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What NIP-66 monitors said about one relay in their kind 30166 records, merged across monitors.
 * These are the monitors' observations (plus the NIP-11 claims some of them copy), not ours.
 */
@Immutable
data class Nip66RelayReport(
    val relay: NormalizedRelayUrl,
    /** NIPs any monitor listed in an `N` tag. */
    val supportedNips: Set<Int> = emptySet(),
    /** Requirements any monitor listed in an `R` tag, negated ones as `!auth`. */
    val requirements: Set<String> = emptySet(),
    /** The fastest `rtt-open` a monitor measured, null when none did. */
    val rttOpenMs: Long? = null,
    /** How many monitor records mention the relay. */
    val reports: Int = 1,
) {
    val requiresAuth: Boolean? get() = requirement(RequirementTag.AUTH)

    val requiresPayment: Boolean? get() = requirement(RequirementTag.PAYMENT)

    private fun requirement(name: String): Boolean? =
        when {
            name in requirements -> true
            "!$name" in requirements -> false
            else -> null
        }

    fun merge(other: Nip66RelayReport) =
        Nip66RelayReport(
            relay = relay,
            supportedNips = supportedNips + other.supportedNips,
            requirements = requirements + other.requirements,
            rttOpenMs = listOfNotNull(rttOpenMs, other.rttOpenMs).minOrNull(),
            reports = reports + other.reports,
        )
}

/** NIP-66 discovery (kind 30166 from the monitor relays), shared by the Relay Finder and dev tools' relay probe. */
object Nip66Discovery {
    const val IDLE_MS = 6_000L
    const val DISCOVERY_DEADLINE_MS = 30_000L

    /** Checked 2026-10-20: each of these served ~400 relays from 11-13 monitors. */
    val MONITOR_RELAYS =
        listOf("wss://relay.nostr.watch", "wss://relaypag.es", "wss://monitorlizard.nostr1.com")
            .mapNotNull { RelayUrlNormalizer.normalizeOrNull(it) }
            .toSet()

    /** One 30166 record as a report; null when its `d` tag is not a relay url. */
    fun reportOf(tags: Array<Array<String>>): Nip66RelayReport? {
        val relay =
            tags
                .firstOrNull { it.size > 1 && it[0] == "d" }
                ?.get(1)
                ?.let { RelayUrlNormalizer.normalizeOrNull(it) }
                ?: return null
        return Nip66RelayReport(
            relay = relay,
            supportedNips = tags.supportedNips().toSet(),
            requirements = tags.requirements().mapTo(mutableSetOf()) { if (it.negated) "!" + it.value else it.value },
            rttOpenMs = tags.rtt(RttType.OPEN),
        )
    }

    /**
     * Relays NIP-66 monitors reported on in the last day, with what they said about each, in the
     * order they arrived. Stops at [DISCOVERY_DEADLINE_MS] with whatever came in by then. Runs on
     * [client]; the caller closes it.
     */
    suspend fun discover(
        client: INostrClient,
        monitors: Set<NormalizedRelayUrl> = MONITOR_RELAYS,
    ): Map<NormalizedRelayUrl, Nip66RelayReport> {
        val discovered = LinkedHashMap<NormalizedRelayUrl, Nip66RelayReport>()
        val reports =
            Filter(
                kinds = listOf(RelayDiscoveryEvent.KIND),
                since = TimeUtils.oneDayAgo(),
                limit = 2000,
            )
        withTimeoutOrNull(DISCOVERY_DEADLINE_MS) {
            // The hooks run one event at a time (the accessor drains a channel), so a plain map is safe.
            client.fetchAllWithHooks(monitors.associateWith { listOf(reports) }, idleTimeoutMs = IDLE_MS) { _, event ->
                reportOf(event.tags)?.let { report ->
                    discovered[report.relay] = discovered[report.relay]?.merge(report) ?: report
                }
                true
            }
        }
        return discovered
    }

    private val cacheLock = Mutex()
    private var cached: Map<NormalizedRelayUrl, Nip66RelayReport>? = null
    private var cachedAt: Long = 0

    /** The last discovery when it ran within [maxAgeSeconds], else null. */
    fun cachedOrNull(maxAgeSeconds: Long = TimeUtils.ONE_DAY.toLong()): Map<NormalizedRelayUrl, Nip66RelayReport>? = cached?.takeIf { TimeUtils.now() - cachedAt < maxAgeSeconds }

    /**
     * [discover], kept in memory for a day: the monitors' set changes slowly and a run waits on
     * three relays. Concurrent callers share one run. The client from [clientBuilder] is closed
     * here. An empty answer (offline, monitors down) is not cached.
     */
    suspend fun discoverCached(clientBuilder: () -> INostrClient): Map<NormalizedRelayUrl, Nip66RelayReport> =
        cacheLock.withLock {
            cachedOrNull()?.let { return@withLock it }
            val client = clientBuilder()
            val result =
                try {
                    discover(client)
                } finally {
                    client.close()
                }
            if (result.isNotEmpty()) {
                cached = result
                cachedAt = TimeUtils.now()
            }
            result
        }
}
