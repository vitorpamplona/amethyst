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
package com.vitorpamplona.amethyst.commons.relays.move

import com.vitorpamplona.amethyst.commons.relays.checkup.CheckStatus
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopyCategory
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopyObserver
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopyOutcome
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.plusAssign

/**
 * Counts one Move copy as [com.vitorpamplona.amethyst.commons.relays.eventsync.EventCopier] runs
 * it. Written from relay threads, read on a tick by [RelayMove], so every field is atomic and a
 * snapshot is a few loads.
 */
@OptIn(ExperimentalAtomicApi::class)
internal class MoveCopyTracker(
    private val destination: NormalizedRelayUrl,
    sources: List<NormalizedRelayUrl>,
) : CopyObserver {
    private class Source(
        val relay: NormalizedRelayUrl,
        val order: Int,
    ) {
        /** 0 waiting, 1 running, 2 done, 3 failed. */
        val phase = AtomicInt(0)
        val found = AtomicInt(0)
        val newEvents = AtomicInt(0)
        val pages = AtomicInt(0)
        val pageUntil = AtomicReference<Long?>(null)
        val negentropy = AtomicInt(0)

        fun snapshot() =
            MoveSourceProgress(
                relay = relay,
                status =
                    when (phase.load()) {
                        1 -> CheckStatus.RUNNING
                        2 -> CheckStatus.GOOD
                        3 -> CheckStatus.BAD
                        else -> CheckStatus.NOT_TESTED
                    },
                newEvents = newEvents.load(),
                pageUntil = pageUntil.load(),
                pages = pages.load(),
                found = found.load(),
                negentropy = negentropy.load() == 1,
            )
    }

    private val byRelay = sources.mapIndexed { i, relay -> relay to Source(relay, i) }.toMap()
    private val copied = AtomicInt(0)
    private val alreadyThere = AtomicInt(0)
    private val refused = AtomicInt(0)
    private val total = AtomicInt(0)

    fun copied() = copied.load()

    fun alreadyThere() = alreadyThere.load()

    fun refused() = refused.load()

    fun total() = total.load()

    /** A source being read over NIP-77 right now, if any. */
    fun reconcilingSource(): NormalizedRelayUrl? = byRelay.values.firstOrNull { it.phase.load() == 1 && it.negentropy.load() == 1 }?.relay

    /** Running first, then finished by most new events, then waiting, in source order. */
    fun sources(): ImmutableList<MoveSourceProgress> =
        byRelay.values
            .map { it.order to it.snapshot() }
            .sortedWith(
                compareBy<Pair<Int, MoveSourceProgress>> { rank(it.second.status) }
                    .thenByDescending { it.second.newEvents }
                    .thenBy { it.first },
            ).map { it.second }
            .toImmutableList()

    private fun rank(status: CheckStatus) =
        when (status) {
            CheckStatus.RUNNING -> 0
            CheckStatus.GOOD, CheckStatus.WARN -> 1
            CheckStatus.BAD -> 2
            CheckStatus.NOT_TESTED -> 3
        }

    override fun onSourceStart(relay: NormalizedRelayUrl) {
        byRelay[relay]?.phase?.store(1)
    }

    override fun onSourceError(
        relay: NormalizedRelayUrl,
        message: String,
    ) {
        byRelay[relay]?.phase?.store(3)
    }

    override fun onSourceNegentropy(
        relay: NormalizedRelayUrl,
        active: Boolean,
    ) {
        byRelay[relay]?.negentropy?.store(if (active) 1 else 0)
    }

    override fun onSourcePage(
        relay: NormalizedRelayUrl,
        until: Long,
    ) {
        val source = byRelay[relay] ?: return
        source.pages.plusAssign(1)
        source.pageUntil.store(until)
    }

    override fun onSourceComplete(relay: NormalizedRelayUrl) {
        val source = byRelay[relay] ?: return
        source.negentropy.store(0)
        // A failed connection stays failed.
        if (!source.phase.compareAndSet(1, 2) && !source.phase.compareAndSet(0, 2)) return
    }

    override fun onEventFound(
        event: Event,
        source: NormalizedRelayUrl,
        categories: Set<CopyCategory>,
        isNew: Boolean,
    ) {
        byRelay[source]?.found?.plusAssign(1)
        if (isNew) total.plusAssign(1)
    }

    override fun onSkippedEverywhere(
        id: HexKey,
        source: NormalizedRelayUrl,
    ) {
        byRelay[source]?.found?.plusAssign(1)
        total.plusAssign(1)
    }

    override fun onTargetResult(
        eventId: HexKey,
        target: NormalizedRelayUrl,
        outcome: CopyOutcome,
        source: NormalizedRelayUrl?,
    ) {
        if (target != destination) return
        when (outcome) {
            CopyOutcome.COPIED -> {
                copied.plusAssign(1)
                source?.let { byRelay[it]?.newEvents?.plusAssign(1) }
            }

            CopyOutcome.ALREADY_THERE -> {
                alreadyThere.plusAssign(1)
            }

            CopyOutcome.REFUSED -> {
                refused.plusAssign(1)
            }
        }
    }
}
