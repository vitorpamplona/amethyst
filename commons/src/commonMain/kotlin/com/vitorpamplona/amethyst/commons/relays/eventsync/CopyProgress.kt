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

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.utils.concurrent.PlatformLock
import com.vitorpamplona.quartz.utils.concurrent.withLock
import kotlinx.serialization.Serializable

/** The two ways a source is read: each is one filter, walked back in time on its own. */
@Serializable
enum class CopyWalk {
    /** What the user wrote, for the [CopyCategory.AUTHORED] targets. */
    AUTHORED,

    /** What `#p`s the user, for the [CopyCategory.MENTIONS] and [CopyCategory.DMS] targets. */
    TAGGED,
}

/** One reading of [source] for [target]: what [CopyProgress] keeps a position for. */
@Immutable
data class CopyLane(
    val walk: CopyWalk,
    val source: NormalizedRelayUrl,
    val target: NormalizedRelayUrl,
)

/**
 * How far each [CopyLane] of a copy got. A lane's position is a `created_at`: [CopyLane.target]
 * answered every event of the walk that [CopyLane.source] served above it, so a later reading can
 * start there and miss nothing. It moves at page ends only, and only past pages whose every event
 * was answered, so a crash, a cancel or a target that went away costs at most the pages in flight.
 *
 * An event several sources serve belongs to the lane of the first one that did; the others move
 * past it. That is safe because the first one does not until the target answered.
 *
 * Thread-safe: sources and relay answers run on different threads.
 */
class CopyProgress(
    positions: Map<CopyLane, Long> = emptyMap(),
) {
    internal class Page {
        var waiting = 0

        /** Some event of the page never reached the target: the lane can't move past it. */
        var holed = false

        /** Where the next page starts once this one ended; null while it is being read. */
        var end: Long? = null
    }

    internal class Lane(
        /** Null: nothing yet, read from the top. */
        var position: Long?,
    ) {
        val pages = ArrayDeque<Page>()

        val done get() = position == DONE
    }

    private val lock = PlatformLock()
    private val lanes = HashMap<CopyLane, Lane>().also { map -> positions.forEach { (lane, at) -> map[lane] = Lane(at) } }

    /** Targets that get nothing more until the next [startPass]. */
    private val closed = HashSet<NormalizedRelayUrl>()

    /** Every lane that got anywhere, with [DONE] for the finished ones. */
    fun positions(): Map<CopyLane, Long> =
        lock.withLock {
            buildMap { lanes.forEach { (lane, state) -> state.position?.let { put(lane, it) } } }
        }

    fun isDone(lane: CopyLane): Boolean = lock.withLock { lanes[lane]?.done == true }

    /** Opens every target again. Call it only when no event is waiting for an answer. */
    fun startPass() =
        lock.withLock {
            closed.clear()
            lanes.values.forEach { it.pages.clear() }
        }

    /** [target] gets nothing more in this pass: its lanes stay where they are, for a later one. */
    fun close(target: NormalizedRelayUrl) =
        lock.withLock {
            if (closed.add(target)) {
                lanes.forEach { (lane, state) -> if (lane.target == target) state.pages.lastOrNull()?.holed = true }
            }
        }

    fun isClosed(target: NormalizedRelayUrl): Boolean = lock.withLock { target in closed }

    /** Starts reading [source] for those of [targets] that still need it; null when none does. */
    fun start(
        walk: CopyWalk,
        source: NormalizedRelayUrl,
        targets: Set<NormalizedRelayUrl>,
    ): Reading? =
        lock.withLock {
            val reading = HashMap<NormalizedRelayUrl, Lane>()
            targets.forEach { target ->
                if (target in closed) return@forEach
                val lane = lanes.getOrPut(CopyLane(walk, source, target)) { Lane(null) }
                if (!lane.done) {
                    lane.pages.addLast(Page())
                    reading[target] = lane
                }
            }
            if (reading.isEmpty()) null else Reading(reading)
        }

    /** One walk over one source, for one or more targets, each from its own position. */
    inner class Reading internal constructor(
        private val reading: Map<NormalizedRelayUrl, Lane>,
    ) {
        /** Where to start: the position of the target that is furthest behind. Null is the top. */
        val from: Long? =
            if (reading.values.any { it.position == null }) null else reading.values.maxOf { it.position ?: 0 }

        // Under [lock]. Where the current page starts, as pageEnded gave it.
        private var pageStart = from ?: TOP

        /** Where the page being read starts. */
        val at: Long get() = lock.withLock { pageStart }

        /** The targets that are still being read for. */
        fun targets(): Set<NormalizedRelayUrl> = lock.withLock { reading.keys.filterTo(HashSet()) { it !in closed } }

        /** Of [targets], the ones that have not answered for [createdAt] yet, going by their position. */
        fun lacking(
            createdAt: Long,
            targets: Set<NormalizedRelayUrl>,
        ): Set<NormalizedRelayUrl> =
            lock.withLock {
                targets.filterTo(HashSet()) { target ->
                    val lane = reading[target]
                    lane != null && target !in closed && lane.position.let { it == null || createdAt <= it }
                }
            }

        /** An event of the current page is on its way to [targets]. Every one of them must be ended, once. */
        fun open(targets: Set<NormalizedRelayUrl>): Ticket =
            lock.withLock {
                Ticket(
                    targets.associateWith { target ->
                        reading
                            .getValue(target)
                            .pages
                            .last()
                            .also { it.waiting++ }
                    },
                )
            }

        /** The page is over, and the next one starts at [until] (inclusive). */
        fun pageEnded(until: Long) = endPage(until, more = true)

        /** The source has nothing older. */
        fun finished() = endPage(DONE, more = false)

        /** The walk stopped before the source's end: the page it was on has to be read again. */
        fun interrupted() = endPage(pageStart, more = false)

        private fun endPage(
            position: Long,
            more: Boolean,
        ) = lock.withLock {
            reading.values.forEach { lane ->
                lane.pages.last().end = position
                if (more) lane.pages.addLast(Page())
                advance(lane)
            }
            pageStart = position
        }

        /** One event's targets, and the page each of them owes it to. */
        inner class Ticket internal constructor(
            private val pages: Map<NormalizedRelayUrl, Page>,
        ) {
            /** [target] is through with the event. When it was not [delivered], its lane stops here. */
            fun end(
                target: NormalizedRelayUrl,
                delivered: Boolean,
            ) {
                lock.withLock {
                    val page = pages[target] ?: return
                    page.waiting--
                    if (!delivered) page.holed = true
                    advance(reading.getValue(target))
                }
            }
        }
    }

    // Under [lock]. A lane further along than the walk (its position is lower) stays where it is.
    private fun advance(lane: Lane) {
        while (true) {
            val page = lane.pages.firstOrNull() ?: return
            val end = page.end ?: return
            if (page.holed || page.waiting > 0) return
            lane.pages.removeFirst()
            val position = lane.position
            if (end != TOP && (position == null || end < position)) lane.position = end
        }
    }

    companion object {
        /** The position of a lane read to its end. Below every `created_at`. */
        const val DONE = -1L

        /** Where a walk from the top starts. Above every `created_at`. */
        private const val TOP = Long.MAX_VALUE
    }
}
