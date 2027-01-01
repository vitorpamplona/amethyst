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
package com.vitorpamplona.amethyst.commons.notifications

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.observables.CandidateSet
import com.vitorpamplona.amethyst.commons.notifications.dal.NotificationFeedFilter.Companion.NOTIFICATION_KINDS
import com.vitorpamplona.amethyst.commons.search.calendar.EpochDayCounter
import com.vitorpamplona.amethyst.commons.search.calendar.LocalClock
import com.vitorpamplona.amethyst.commons.search.calendar.SearchDate
import com.vitorpamplona.amethyst.commons.service.BundledInsert
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.amethyst.commons.util.showAmountInteger
import com.vitorpamplona.amethyst.commons.util.showAmountIntegerWithZero
import com.vitorpamplona.amethyst.commons.util.showCount
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip10Notes.BaseThreadedEvent
import com.vitorpamplona.quartz.nip18Reposts.GenericRepostEvent
import com.vitorpamplona.quartz.nip18Reposts.RepostEvent
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip40Expiration.isExpirationBefore
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.zap.Bolt12ZapEvent
import com.vitorpamplona.quartz.nipBCOnchainZaps.zap.OnchainZapEvent
import com.vitorpamplona.quartz.utils.BigDecimal
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.minus
import com.vitorpamplona.quartz.utils.plus
import com.vitorpamplona.quartz.utils.toDoubleValue
import kotlinx.collections.immutable.PersistentSet
import kotlinx.collections.immutable.persistentHashSetOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Time window shown by the notification summary counters in `UserReactionsRow`. */
enum class NotificationSummaryPeriod {
    LAST_24H,
    LAST_7D,
}

/**
 * The last seven days of activity, oldest first: [days] are offsets from today (-6..0) and each
 * series has one value per day. Headless, so `commonsUI` builds the chart's own model from it.
 */
@Immutable
data class NotificationChart(
    val days: List<Int>,
    val replies: List<Float>,
    val boosts: List<Float>,
    val reactions: List<Float>,
    val zaps: List<Float>,
)

@Stable
class NotificationSummaryState(
    val account: Account,
    /**
     * The account's notification candidates (`AccountFeedContentStates.notificationCandidates`):
     * the first count reads them instead of every note in the cache. Only what the Notifications
     * tab can show ([NOTIFICATION_KINDS]) is counted, there and as notes arrive.
     */
    private val notificationCandidates: CandidateSet? = null,
    private val now: () -> Long = TimeUtils::now,
    /** Emits when collected and as time passes: "the last 24 hours" moves with no new notification. */
    private val ticks: Flow<Unit> = everyQuarterHour(now),
) {
    val user: User = account.userProfile()

    private val reactions = MutableStateFlow<Map<String, Int>>(emptyMap())
    private val boosts = MutableStateFlow<Map<String, Int>>(emptyMap())
    private val zaps = MutableStateFlow<Map<String, BigDecimal>>(emptyMap())
    private val replies = MutableStateFlow<Map<String, Int>>(emptyMap())

    // Hourly buckets (epochHour = createdAt / ONE_HOUR) for accurate rolling 24h totals.
    private val hourlyReactions = MutableStateFlow<Map<Long, Int>>(emptyMap())
    private val hourlyBoosts = MutableStateFlow<Map<Long, Int>>(emptyMap())
    private val hourlyZaps = MutableStateFlow<Map<Long, BigDecimal>>(emptyMap())
    private val hourlyReplies = MutableStateFlow<Map<Long, Int>>(emptyMap())

    private val _summaryPeriod = MutableStateFlow(NotificationSummaryPeriod.LAST_24H)
    val summaryPeriod = _summaryPeriod.asStateFlow()

    fun setSummaryPeriod(period: NotificationSummaryPeriod) {
        _summaryPeriod.value = period
    }

    private var _chartData = MutableStateFlow<NotificationChart?>(null)
    val chartData = _chartData.asStateFlow()

    /** [chartData], moving on to the next day by itself. */
    val chart: Flow<NotificationChart?> = combine(_chartData, ticks) { shown, _ -> shown?.let { buildChart() } }.distinctUntilChanged()

    // Persistent: it holds every notification counted, and a bundle adds a few to it.
    // Under [counting].
    private var takenIntoAccount: PersistentSet<HexKey> = persistentHashSetOf()

    val todaysReplyCount = replies.map { showCount(it[today()]) }.distinctUntilChanged()
    val todaysBoostCount = boosts.map { showCount(it[today()]) }.distinctUntilChanged()
    val todaysReactionCount = reactions.map { showCount(it[today()]) }.distinctUntilChanged()
    val todaysZapAmount = zaps.map { showAmountInteger(it[today()]) }.distinctUntilChanged()

    val summaryReplyCount =
        combine(summaryPeriod, hourlyReplies, replies, ticks) { period, hourly, daily, _ ->
            showCount(sumCountForPeriod(period, hourly, daily, now(), localDay())).ifEmpty { "0" }
        }.distinctUntilChanged()

    val summaryBoostCount =
        combine(summaryPeriod, hourlyBoosts, boosts, ticks) { period, hourly, daily, _ ->
            showCount(sumCountForPeriod(period, hourly, daily, now(), localDay())).ifEmpty { "0" }
        }.distinctUntilChanged()

    val summaryReactionCount =
        combine(summaryPeriod, hourlyReactions, reactions, ticks) { period, hourly, daily, _ ->
            showCount(sumCountForPeriod(period, hourly, daily, now(), localDay())).ifEmpty { "0" }
        }.distinctUntilChanged()

    val summaryZapAmount =
        combine(summaryPeriod, hourlyZaps, zaps, ticks) { period, hourly, daily, _ ->
            showAmountIntegerWithZero(sumAmountForPeriod(period, hourly, daily, now(), localDay()))
        }.distinctUntilChanged()

    // Buckets are local calendar days, keyed yyyy-MM-dd. [days] is built once per pass: it reads
    // the zone rules once, and a pass buckets every notification in the cache.
    private fun formatDate(
        createAt: Long,
        days: EpochDayCounter,
    ): String = SearchDate.civilFromDays(days.epochDay(createAt)).ymd()

    private fun localDay(): SearchDate = SearchDate.civilFromDays(LocalClock.epochDayCounter().epochDay(now()))

    fun today(): String = localDay().ymd()

    /** Which count a notification goes to. */
    private enum class Stat { REACTION, BOOST, ZAP, REPLY }

    /** The count [event] adds one to for [me], or null when it isn't a notification for them. */
    private fun statOf(
        event: Event,
        me: HexKey,
    ): Stat? =
        when {
            event.kind !in NOTIFICATION_KINDS -> null

            event is ReactionEvent -> if (event.pubKey != me && me in event.originalAuthor()) Stat.REACTION else null

            event is RepostEvent -> if (event.pubKey != me && me in event.originalAuthorKeys()) Stat.BOOST else null

            event is GenericRepostEvent -> if (event.pubKey != me && me in event.originalAuthorKeys()) Stat.BOOST else null

            // The user might be sending their own receipts, so the receipt's author isn't checked.
            event is ZapReceiptEvent -> if (me in event.zappedAuthor()) Stat.ZAP else null

            event is OnchainZapEvent -> if (event.recipient() == me && event.claimedAmountInSats() != null) Stat.ZAP else null

            event is Bolt12ZapEvent -> if (event.recipient() == me && event.amount() != null) Stat.ZAP else null

            event is BaseThreadedEvent && event.pubKey != me && me in event.mentionKeys() -> if (isQuoteOf(event, me)) Stat.BOOST else Stat.REPLY

            else -> null
        }

    private fun zapAmountOf(event: Event): BigDecimal =
        when (event) {
            is ZapReceiptEvent -> event.amount ?: BigDecimal(0)
            is OnchainZapEvent -> BigDecimal(event.claimedAmountInSats() ?: 0L)
            is Bolt12ZapEvent -> BigDecimal((event.amount() ?: 0L) / 1000)
            else -> BigDecimal(0)
        }

    /** The counts of one pass: a first count starts empty, a bundle from copies of what is shown. */
    private inner class Tally(
        val reactions: MutableMap<String, Int> = mutableMapOf(),
        val boosts: MutableMap<String, Int> = mutableMapOf(),
        val zaps: MutableMap<String, BigDecimal> = mutableMapOf(),
        val replies: MutableMap<String, Int> = mutableMapOf(),
        val hourlyReactions: MutableMap<Long, Int> = mutableMapOf(),
        val hourlyBoosts: MutableMap<Long, Int> = mutableMapOf(),
        val hourlyZaps: MutableMap<Long, BigDecimal> = mutableMapOf(),
        val hourlyReplies: MutableMap<Long, Int> = mutableMapOf(),
        taken: PersistentSet<HexKey> = persistentHashSetOf(),
        val hourlyCutoff: Long,
    ) {
        private val days = LocalClock.epochDayCounter()
        private val taken = taken.builder()

        fun add(
            event: Event,
            stat: Stat,
        ) {
            // The same event can be in two notes of one pass, a version and its address.
            if (!taken.add(event.id)) return
            val netDate = formatDate(event.createdAt, days)
            // Only the retained hours: a first count walks years of notifications.
            val epochHour = if (event.createdAt >= hourlyCutoff) event.createdAt / TimeUtils.ONE_HOUR else null
            when (stat) {
                Stat.REACTION -> {
                    addOne(reactions, hourlyReactions, netDate, epochHour)
                }

                Stat.BOOST -> {
                    addOne(boosts, hourlyBoosts, netDate, epochHour)
                }

                Stat.REPLY -> {
                    addOne(replies, hourlyReplies, netDate, epochHour)
                }

                Stat.ZAP -> {
                    val delta = zapAmountOf(event)
                    zaps[netDate] = (zaps[netDate] ?: BigDecimal(0)) + delta
                    if (epochHour != null) hourlyZaps[epochHour] = (hourlyZaps[epochHour] ?: BigDecimal(0)) + delta
                }
            }
        }

        /** Takes [event] back out, if it was counted. */
        fun remove(
            event: Event,
            stat: Stat,
        ) {
            if (!taken.remove(event.id)) return
            val netDate = formatDate(event.createdAt, days)
            val epochHour = event.createdAt / TimeUtils.ONE_HOUR
            when (stat) {
                Stat.REACTION -> {
                    removeOne(reactions, hourlyReactions, netDate, epochHour)
                }

                Stat.BOOST -> {
                    removeOne(boosts, hourlyBoosts, netDate, epochHour)
                }

                Stat.REPLY -> {
                    removeOne(replies, hourlyReplies, netDate, epochHour)
                }

                Stat.ZAP -> {
                    val delta = zapAmountOf(event)
                    zaps[netDate]?.let { zaps[netDate] = it - delta }
                    hourlyZaps[epochHour]?.let { hourlyZaps[epochHour] = it - delta }
                }
            }
        }

        private fun removeOne(
            daily: MutableMap<String, Int>,
            hourly: MutableMap<Long, Int>,
            netDate: String,
            epochHour: Long,
        ) {
            daily[netDate]?.let { daily[netDate] = (it - 1).coerceAtLeast(0) }
            hourly[epochHour]?.let { hourly[epochHour] = (it - 1).coerceAtLeast(0) }
        }

        private fun addOne(
            daily: MutableMap<String, Int>,
            hourly: MutableMap<Long, Int>,
            netDate: String,
            epochHour: Long?,
        ) {
            daily[netDate] = (daily[netDate] ?: 0) + 1
            if (epochHour != null) hourly[epochHour] = (hourly[epochHour] ?: 0) + 1
        }

        suspend fun publish() {
            val state = this@NotificationSummaryState
            state.takenIntoAccount = taken.build()
            state.hourlyReactions.emit(hourlyReactions)
            state.hourlyReplies.emit(hourlyReplies)
            state.hourlyZaps.emit(hourlyZaps)
            state.hourlyBoosts.emit(hourlyBoosts)
            state.reactions.emit(reactions)
            state.replies.emit(replies)
            state.zaps.emit(zaps)
            state.boosts.emit(boosts)

            refreshChartModel()
        }
    }

    // A first count and a bundle both build on what the other published: one at a time, or the later
    // one to publish drops what the other counted.
    private val counting = Mutex()

    /** Counts everything the cache holds, in place of what was counted before. */
    suspend fun initializeSuspend() = counting.withLock { countAll() }

    /** Takes the deleted among [removedNotes] out of the counts. */
    suspend fun removeFromStatsSuspend(removedNotes: Set<Set<Note>>) = counting.withLock { uncount(removedNotes) }

    /**
     * Deleted by its author, or expired. Not every note that leaves the cache: one it only let go of
     * to free memory was a notification all the same.
     */
    private fun isGone(event: Event) = LocalCache.hasBeenDeleted(event) || event.isExpirationBefore(TimeUtils.now())

    suspend fun addToStatsSuspend(newBlockNotes: Set<Set<Note>>) = counting.withLock { count(newBlockNotes) }

    private suspend fun countAll() {
        val me = user.pubkeyHex
        val tally = Tally(hourlyCutoff = now() - HOURLY_RETENTION_SECONDS)

        // From the account's notification candidates, which hold every note that can reach it,
        // once their first walk is done; else a walk over the cache.
        val visit = { note: Note ->
            val event = note.event
            if (event != null) statOf(event, me)?.let { if (!isGone(event)) tally.add(event, it) }
        }
        val candidates = notificationCandidates?.snapshot()
        if (candidates != null) candidates.forEach { visit(it) } else LocalCache.notes.forEach { _, note -> visit(note) }

        tally.publish()
    }

    private suspend fun count(newBlockNotes: Set<Set<Note>>) {
        val me = user.pubkeyHex

        // Most bundles hold nothing for this user: find that out before copying the counts.
        val fresh = ArrayList<Pair<Event, Stat>>()
        newBlockNotes.forEach { newNotes ->
            newNotes.forEach { note ->
                val event = note.event
                if (event != null && event.id !in takenIntoAccount) statOf(event, me)?.let { if (!isGone(event)) fresh.add(event to it) }
            }
        }
        if (fresh.isEmpty()) return

        val tally = tallyOfShown()
        fresh.forEach { (event, stat) -> tally.add(event, stat) }
        tally.publish()
    }

    private suspend fun uncount(removedNotes: Set<Set<Note>>) {
        val me = user.pubkeyHex
        val gone = ArrayList<Pair<Event, Stat>>()
        removedNotes.forEach { notes ->
            notes.forEach { note ->
                val event = note.event
                if (event != null && event.id in takenIntoAccount && isGone(event)) statOf(event, me)?.let { gone.add(event to it) }
            }
        }
        if (gone.isEmpty()) return

        val tally = tallyOfShown()
        gone.forEach { (event, stat) -> tally.remove(event, stat) }
        tally.publish()
    }

    /** Copies of what is shown, to change and publish. */
    private fun tallyOfShown(): Tally {
        val hourlyCutoff = now() - HOURLY_RETENTION_SECONDS
        val minRetainedHour = hourlyCutoff / TimeUtils.ONE_HOUR
        return Tally(
            reactions = reactions.value.toMutableMap(),
            boosts = boosts.value.toMutableMap(),
            zaps = zaps.value.toMutableMap(),
            replies = replies.value.toMutableMap(),
            hourlyReactions = hourlyReactions.value.filterKeys { it >= minRetainedHour }.toMutableMap(),
            hourlyBoosts = hourlyBoosts.value.filterKeys { it >= minRetainedHour }.toMutableMap(),
            hourlyZaps = hourlyZaps.value.filterKeys { it >= minRetainedHour }.toMutableMap(),
            hourlyReplies = hourlyReplies.value.filterKeys { it >= minRetainedHour }.toMutableMap(),
            taken = takenIntoAccount,
            hourlyCutoff = hourlyCutoff,
        )
    }

    private suspend fun refreshChartModel() = _chartData.emit(buildChart())

    private fun buildChart(): NotificationChart {
        val today = localDay()
        val days = LAST_SEVEN_DAY_OFFSETS.map { today.plusDays(it).ymd() }

        return NotificationChart(
            days = LAST_SEVEN_DAY_OFFSETS,
            replies = days.map { replies.value[it]?.toFloat() ?: 0f },
            boosts = days.map { boosts.value[it]?.toFloat() ?: 0f },
            reactions = days.map { reactions.value[it]?.toFloat() ?: 0f },
            zaps = days.map { zaps.value[it]?.toDoubleValue()?.toFloat() ?: 0f },
        )
    }

    companion object {
        private const val HOURLY_RETENTION_SECONDS = 2 * TimeUtils.ONE_DAY
        private val LAST_SEVEN_DAY_OFFSETS = listOf(-6, -5, -4, -3, -2, -1, 0)

        // Every hour and every midnight, wherever the zone puts it, falls on one of these.
        private const val QUARTER_HOUR_SECONDS = 15L * 60

        private fun everyQuarterHour(now: () -> Long): Flow<Unit> =
            flow {
                while (true) {
                    emit(Unit)
                    delay((QUARTER_HOUR_SECONDS - now() % QUARTER_HOUR_SECONDS) * 1000)
                }
            }

        internal fun sumCountForPeriod(
            period: NotificationSummaryPeriod,
            hourly: Map<Long, Int>,
            daily: Map<String, Int>,
            nowSeconds: Long = TimeUtils.now(),
            today: SearchDate = LocalClock.today(),
        ): Int =
            when (period) {
                NotificationSummaryPeriod.LAST_24H -> {
                    val minHour = (nowSeconds / TimeUtils.ONE_HOUR) - 23L
                    hourly.entries.sumOf { (hour, count) -> if (hour >= minHour) count else 0 }
                }

                NotificationSummaryPeriod.LAST_7D -> {
                    LAST_SEVEN_DAY_OFFSETS.sumOf { offset -> daily[today.plusDays(offset).ymd()] ?: 0 }
                }
            }

        internal fun sumAmountForPeriod(
            period: NotificationSummaryPeriod,
            hourly: Map<Long, BigDecimal>,
            daily: Map<String, BigDecimal>,
            nowSeconds: Long = TimeUtils.now(),
            today: SearchDate = LocalClock.today(),
        ): BigDecimal =
            when (period) {
                NotificationSummaryPeriod.LAST_24H -> {
                    val minHour = (nowSeconds / TimeUtils.ONE_HOUR) - 23L
                    var total = BigDecimal(0)
                    hourly.forEach { (hour, amount) ->
                        if (hour >= minHour) total += amount
                    }
                    total
                }

                NotificationSummaryPeriod.LAST_7D -> {
                    var total = BigDecimal(0)
                    LAST_SEVEN_DAY_OFFSETS.forEach { offset ->
                        daily[today.plusDays(offset).ymd()]?.let { total += it }
                    }
                    total
                }
            }
    }

    // determine if the min max are so close that they render to the same number.
    fun shouldShowDecimals(
        min: Double,
        max: Double,
    ): Boolean {
        val step = (max - min) / 8

        var previous = showAmountInteger(BigDecimal(min.toString()))
        for (i in 1..7) {
            val current = showAmountInteger(BigDecimal((min + (i * step)).toString()))
            if (previous == current) {
                return true
            }
            previous = current
        }

        return false
    }

    private val bundlerInsert = BundledInsert<Set<Note>>(250, Dispatchers.IO)

    fun invalidateInsertData(newItems: Set<Note>) {
        bundlerInsert.invalidateList(newItems) { addToStatsSuspend(it) }
    }

    private val bundlerDelete = BundledInsert<Set<Note>>(250, Dispatchers.IO)

    /** [removed] left the cache: the deleted among them leave the counts. */
    fun invalidateDeletedData(removed: Set<Note>) {
        bundlerDelete.invalidateList(removed) { removeFromStatsSuspend(it) }
    }

    fun destroy() {
        bundlerInsert.cancel()
        bundlerDelete.cancel()
        Log.d("Init") { "OnCleared: ${this::class.simpleName}" }
    }
}
