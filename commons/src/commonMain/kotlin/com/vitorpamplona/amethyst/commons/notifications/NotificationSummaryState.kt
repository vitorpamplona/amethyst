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
import com.vitorpamplona.amethyst.commons.util.showAmountInteger
import com.vitorpamplona.amethyst.commons.util.showCount
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip10Notes.BaseThreadedEvent
import com.vitorpamplona.quartz.nip18Reposts.GenericRepostEvent
import com.vitorpamplona.quartz.nip18Reposts.RepostEvent
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.zap.Bolt12ZapEvent
import com.vitorpamplona.quartz.nipBCOnchainZaps.zap.OnchainZapEvent
import com.vitorpamplona.quartz.utils.BigDecimal
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.plus
import com.vitorpamplona.quartz.utils.toDoubleValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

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

    private var takenIntoAccount = setOf<HexKey>()

    val todaysReplyCount = replies.map { showCount(it[today()]) }.distinctUntilChanged()
    val todaysBoostCount = boosts.map { showCount(it[today()]) }.distinctUntilChanged()
    val todaysReactionCount = reactions.map { showCount(it[today()]) }.distinctUntilChanged()
    val todaysZapAmount = zaps.map { showAmountInteger(it[today()]) }.distinctUntilChanged()

    val summaryReplyCount =
        combine(summaryPeriod, hourlyReplies, replies) { period, hourly, daily ->
            showCount(sumCountForPeriod(period, hourly, daily))
        }.distinctUntilChanged()

    val summaryBoostCount =
        combine(summaryPeriod, hourlyBoosts, boosts) { period, hourly, daily ->
            showCount(sumCountForPeriod(period, hourly, daily))
        }.distinctUntilChanged()

    val summaryReactionCount =
        combine(summaryPeriod, hourlyReactions, reactions) { period, hourly, daily ->
            showCount(sumCountForPeriod(period, hourly, daily))
        }.distinctUntilChanged()

    val summaryZapAmount =
        combine(summaryPeriod, hourlyZaps, zaps) { period, hourly, daily ->
            showAmountInteger(sumAmountForPeriod(period, hourly, daily))
        }.distinctUntilChanged()

    // Buckets are local calendar days, keyed yyyy-MM-dd. [days] is built once per pass: it reads
    // the zone rules once, and a pass buckets every notification in the cache.
    private fun formatDate(
        createAt: Long,
        days: EpochDayCounter,
    ): String = SearchDate.civilFromDays(days.epochDay(createAt)).ymd()

    fun today(): String = LocalClock.today().ymd()

    suspend fun initializeSuspend() {
        val days = LocalClock.epochDayCounter()
        val hourlyCutoff = TimeUtils.now() - HOURLY_RETENTION_SECONDS

        val currentUser = user.pubkeyHex

        val reactions = mutableMapOf<String, Int>()
        val boosts = mutableMapOf<String, Int>()
        val zaps = mutableMapOf<String, BigDecimal>()
        val replies = mutableMapOf<String, Int>()
        val hourlyReactions = mutableMapOf<Long, Int>()
        val hourlyBoosts = mutableMapOf<Long, Int>()
        val hourlyZaps = mutableMapOf<Long, BigDecimal>()
        val hourlyReplies = mutableMapOf<Long, Int>()
        val takenIntoAccount = mutableSetOf<HexKey>()

        // From the account's notification candidates, which hold every note that can reach it,
        // once their first walk is done; else a walk over the cache.
        val visit = { it: Note ->
            val noteEvent = it.event
            if (noteEvent != null && noteEvent.kind in NOTIFICATION_KINDS && !takenIntoAccount.contains(noteEvent.id)) {
                val createdAt = noteEvent.createdAt
                val trackHourly = createdAt >= hourlyCutoff
                val epochHour = createdAt / TimeUtils.ONE_HOUR
                when {
                    noteEvent is ReactionEvent -> {
                        if (noteEvent.originalAuthor().contains(currentUser) && noteEvent.pubKey != currentUser) {
                            val netDate = formatDate(createdAt, days)
                            reactions[netDate] = (reactions[netDate] ?: 0) + 1
                            if (trackHourly) hourlyReactions[epochHour] = (hourlyReactions[epochHour] ?: 0) + 1
                            takenIntoAccount.add(noteEvent.id)
                        }
                    }

                    noteEvent is RepostEvent -> {
                        if (noteEvent.originalAuthorKeys().contains(currentUser) && noteEvent.pubKey != currentUser) {
                            val netDate = formatDate(createdAt, days)
                            boosts[netDate] = (boosts[netDate] ?: 0) + 1
                            if (trackHourly) hourlyBoosts[epochHour] = (hourlyBoosts[epochHour] ?: 0) + 1
                            takenIntoAccount.add(noteEvent.id)
                        }
                    }

                    noteEvent is GenericRepostEvent -> {
                        if (noteEvent.originalAuthorKeys().contains(currentUser) && noteEvent.pubKey != currentUser) {
                            val netDate = formatDate(createdAt, days)
                            boosts[netDate] = (boosts[netDate] ?: 0) + 1
                            if (trackHourly) hourlyBoosts[epochHour] = (hourlyBoosts[epochHour] ?: 0) + 1
                            takenIntoAccount.add(noteEvent.id)
                        }
                    }

                    noteEvent is ZapReceiptEvent -> {
                        // the user might be sending his own receipts noteEvent.pubKey != currentUser
                        if (noteEvent.zappedAuthor().contains(currentUser)) {
                            val netDate = formatDate(createdAt, days)
                            val delta = noteEvent.amount ?: BigDecimal(0)
                            zaps[netDate] = (zaps[netDate] ?: BigDecimal(0)) + delta
                            if (trackHourly) hourlyZaps[epochHour] = (hourlyZaps[epochHour] ?: BigDecimal(0)) + delta
                            takenIntoAccount.add(noteEvent.id)
                        }
                    }

                    noteEvent is OnchainZapEvent -> {
                        if (noteEvent.recipient() == currentUser) {
                            val amount = noteEvent.claimedAmountInSats()
                            if (amount != null) {
                                val netDate = formatDate(createdAt, days)
                                val delta = BigDecimal(amount)
                                zaps[netDate] = (zaps[netDate] ?: BigDecimal(0)) + delta
                                if (trackHourly) hourlyZaps[epochHour] = (hourlyZaps[epochHour] ?: BigDecimal(0)) + delta
                                takenIntoAccount.add(noteEvent.id)
                            }
                        }
                    }

                    noteEvent is Bolt12ZapEvent -> {
                        if (noteEvent.recipient() == currentUser) {
                            val amount = noteEvent.amount()
                            if (amount != null) {
                                val netDate = formatDate(createdAt, days)
                                val delta = BigDecimal(amount / 1000)
                                zaps[netDate] = (zaps[netDate] ?: BigDecimal(0)) + delta
                                if (trackHourly) hourlyZaps[epochHour] = (hourlyZaps[epochHour] ?: BigDecimal(0)) + delta
                                takenIntoAccount.add(noteEvent.id)
                            }
                        }
                    }

                    noteEvent is BaseThreadedEvent &&
                        currentUser in noteEvent.mentionKeys() &&
                        noteEvent.pubKey != currentUser -> {
                        val isCitation =
                            noteEvent.findCitations().any {
                                LocalCache.getNoteIfExists(it)?.author?.pubkeyHex == currentUser
                            }

                        val netDate = formatDate(createdAt, days)
                        if (isCitation) {
                            boosts[netDate] = (boosts[netDate] ?: 0) + 1
                            if (trackHourly) hourlyBoosts[epochHour] = (hourlyBoosts[epochHour] ?: 0) + 1
                        } else {
                            replies[netDate] = (replies[netDate] ?: 0) + 1
                            if (trackHourly) hourlyReplies[epochHour] = (hourlyReplies[epochHour] ?: 0) + 1
                        }
                        takenIntoAccount.add(noteEvent.id)
                    }
                }
            }
        }
        val candidates = notificationCandidates?.snapshot()
        if (candidates != null) candidates.forEach(visit) else LocalCache.notes.forEach { _, note -> visit(note) }

        this.takenIntoAccount = takenIntoAccount
        this.hourlyReactions.emit(hourlyReactions)
        this.hourlyReplies.emit(hourlyReplies)
        this.hourlyZaps.emit(hourlyZaps)
        this.hourlyBoosts.emit(hourlyBoosts)
        this.reactions.emit(reactions)
        this.replies.emit(replies)
        this.zaps.emit(zaps)
        this.boosts.emit(boosts)

        refreshChartModel()
    }

    suspend fun addToStatsSuspend(newBlockNotes: Set<Set<Note>>) {
        val days = LocalClock.epochDayCounter()
        val hourlyCutoff = TimeUtils.now() - HOURLY_RETENTION_SECONDS
        val minRetainedHour = hourlyCutoff / TimeUtils.ONE_HOUR

        val currentUser = user.pubkeyHex

        val reactions = this.reactions.value.toMutableMap()
        val boosts = this.boosts.value.toMutableMap()
        val zaps = this.zaps.value.toMutableMap()
        val replies = this.replies.value.toMutableMap()
        val hourlyReactions =
            this.hourlyReactions.value
                .filterKeys { it >= minRetainedHour }
                .toMutableMap()
        val hourlyBoosts =
            this.hourlyBoosts.value
                .filterKeys { it >= minRetainedHour }
                .toMutableMap()
        val hourlyZaps =
            this.hourlyZaps.value
                .filterKeys { it >= minRetainedHour }
                .toMutableMap()
        val hourlyReplies =
            this.hourlyReplies.value
                .filterKeys { it >= minRetainedHour }
                .toMutableMap()
        val takenIntoAccount = this.takenIntoAccount.toMutableSet()
        var hasNewElements = false

        newBlockNotes.forEach { newNotes ->
            newNotes.forEach {
                val noteEvent = it.event
                if (noteEvent != null && noteEvent.kind in NOTIFICATION_KINDS && !takenIntoAccount.contains(noteEvent.id)) {
                    val createdAt = noteEvent.createdAt
                    val trackHourly = createdAt >= hourlyCutoff
                    val epochHour = createdAt / TimeUtils.ONE_HOUR
                    when {
                        noteEvent is ReactionEvent -> {
                            if (noteEvent.originalAuthor().contains(currentUser) && noteEvent.pubKey != currentUser) {
                                val netDate = formatDate(createdAt, days)
                                reactions[netDate] = (reactions[netDate] ?: 0) + 1
                                if (trackHourly) hourlyReactions[epochHour] = (hourlyReactions[epochHour] ?: 0) + 1
                                takenIntoAccount.add(noteEvent.id)
                                hasNewElements = true
                            }
                        }

                        noteEvent is RepostEvent -> {
                            if (noteEvent.originalAuthorKeys().contains(currentUser) && noteEvent.pubKey != currentUser) {
                                val netDate = formatDate(createdAt, days)
                                boosts[netDate] = (boosts[netDate] ?: 0) + 1
                                if (trackHourly) hourlyBoosts[epochHour] = (hourlyBoosts[epochHour] ?: 0) + 1
                                takenIntoAccount.add(noteEvent.id)
                                hasNewElements = true
                            }
                        }

                        noteEvent is GenericRepostEvent -> {
                            if (noteEvent.originalAuthorKeys().contains(currentUser) && noteEvent.pubKey != currentUser) {
                                val netDate = formatDate(createdAt, days)
                                boosts[netDate] = (boosts[netDate] ?: 0) + 1
                                if (trackHourly) hourlyBoosts[epochHour] = (hourlyBoosts[epochHour] ?: 0) + 1
                                takenIntoAccount.add(noteEvent.id)
                                hasNewElements = true
                            }
                        }

                        noteEvent is ZapReceiptEvent -> {
                            if (noteEvent.zappedAuthor().contains(currentUser)) {
                                //  && noteEvent.pubKey != currentUser User might be sending his own receipts
                                val netDate = formatDate(createdAt, days)
                                val delta = noteEvent.amount ?: BigDecimal(0)
                                zaps[netDate] = (zaps[netDate] ?: BigDecimal(0)) + delta
                                if (trackHourly) hourlyZaps[epochHour] = (hourlyZaps[epochHour] ?: BigDecimal(0)) + delta
                                takenIntoAccount.add(noteEvent.id)
                                hasNewElements = true
                            }
                        }

                        noteEvent is OnchainZapEvent -> {
                            if (noteEvent.recipient() == currentUser) {
                                val amount = noteEvent.claimedAmountInSats()
                                if (amount != null) {
                                    val netDate = formatDate(createdAt, days)
                                    val delta = BigDecimal(amount)
                                    zaps[netDate] = (zaps[netDate] ?: BigDecimal(0)) + delta
                                    if (trackHourly) hourlyZaps[epochHour] = (hourlyZaps[epochHour] ?: BigDecimal(0)) + delta
                                    takenIntoAccount.add(noteEvent.id)
                                    hasNewElements = true
                                }
                            }
                        }

                        noteEvent is Bolt12ZapEvent -> {
                            if (noteEvent.recipient() == currentUser) {
                                val amount = noteEvent.amount()
                                if (amount != null) {
                                    val netDate = formatDate(createdAt, days)
                                    val delta = BigDecimal(amount / 1000)
                                    zaps[netDate] = (zaps[netDate] ?: BigDecimal(0)) + delta
                                    if (trackHourly) hourlyZaps[epochHour] = (hourlyZaps[epochHour] ?: BigDecimal(0)) + delta
                                    takenIntoAccount.add(noteEvent.id)
                                    hasNewElements = true
                                }
                            }
                        }

                        noteEvent is BaseThreadedEvent &&
                            currentUser in noteEvent.mentionKeys() &&
                            noteEvent.pubKey != currentUser -> {
                            val isCitation =
                                noteEvent.findCitations().any {
                                    LocalCache.getNoteIfExists(it)?.author?.pubkeyHex == currentUser
                                }

                            val netDate = formatDate(createdAt, days)
                            if (isCitation) {
                                boosts[netDate] = (boosts[netDate] ?: 0) + 1
                                if (trackHourly) hourlyBoosts[epochHour] = (hourlyBoosts[epochHour] ?: 0) + 1
                            } else {
                                replies[netDate] = (replies[netDate] ?: 0) + 1
                                if (trackHourly) hourlyReplies[epochHour] = (hourlyReplies[epochHour] ?: 0) + 1
                            }
                            takenIntoAccount.add(noteEvent.id)
                            hasNewElements = true
                        }
                    }
                }
            }
        }

        if (hasNewElements) {
            this.takenIntoAccount = takenIntoAccount
            this.hourlyReactions.emit(hourlyReactions)
            this.hourlyReplies.emit(hourlyReplies)
            this.hourlyZaps.emit(hourlyZaps)
            this.hourlyBoosts.emit(hourlyBoosts)
            this.reactions.emit(reactions)
            this.replies.emit(replies)
            this.zaps.emit(zaps)
            this.boosts.emit(boosts)

            refreshChartModel()
        }
    }

    private suspend fun refreshChartModel() {
        val today = LocalClock.today()

        val dataAxisLabelIndexes = LAST_SEVEN_DAY_OFFSETS
        val dataAxisLabels = dataAxisLabelIndexes.map { today.plusDays(it).ymd() }

        this._chartData.emit(
            NotificationChart(
                days = dataAxisLabelIndexes,
                replies = dataAxisLabels.map { replies.value[it]?.toFloat() ?: 0f },
                boosts = dataAxisLabels.map { boosts.value[it]?.toFloat() ?: 0f },
                reactions = dataAxisLabels.map { reactions.value[it]?.toFloat() ?: 0f },
                zaps = dataAxisLabels.map { zaps.value[it]?.toDoubleValue()?.toFloat() ?: 0f },
            ),
        )
    }

    companion object {
        private const val HOURLY_RETENTION_SECONDS = 2 * TimeUtils.ONE_DAY
        private val LAST_SEVEN_DAY_OFFSETS = listOf(-6, -5, -4, -3, -2, -1, 0)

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

    fun destroy() {
        bundlerInsert.cancel()
        Log.d("Init") { "OnCleared: ${this::class.simpleName}" }
    }
}
