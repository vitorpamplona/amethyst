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

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import com.vitorpamplona.amethyst.commons.feeds.AdditiveFeedFilter
import com.vitorpamplona.amethyst.commons.feeds.Card
import com.vitorpamplona.amethyst.commons.feeds.CardFeedState
import com.vitorpamplona.amethyst.commons.feeds.DatedNote
import com.vitorpamplona.amethyst.commons.feeds.DatedNoteOrder
import com.vitorpamplona.amethyst.commons.feeds.FeedFilter
import com.vitorpamplona.amethyst.commons.feeds.InvalidatableContent
import com.vitorpamplona.amethyst.commons.feeds.LoadedFeedState
import com.vitorpamplona.amethyst.commons.feeds.NewestFirstFeed
import com.vitorpamplona.amethyst.commons.feeds.NewestFirstNotes
import com.vitorpamplona.amethyst.commons.feeds.NotificationFeedOrderCard
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.CombinedZap
import com.vitorpamplona.amethyst.commons.model.HiddenSetWidenings
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzChannelInvite
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache.getNoteIfExists
import com.vitorpamplona.amethyst.commons.model.chats.ConcordDirectInviteNote
import com.vitorpamplona.amethyst.commons.model.marmotGroups.MarmotGroupChatroom
import com.vitorpamplona.amethyst.commons.notifications.dal.NotificationFeedFilter
import com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.RelayCursorHolder
import com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.RelayCursors
import com.vitorpamplona.amethyst.commons.search.calendar.LocalClock
import com.vitorpamplona.amethyst.commons.service.BundledInsert
import com.vitorpamplona.amethyst.commons.service.BundledUpdate
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.equalImmutableLists
import com.vitorpamplona.amethyst.commons.util.logTime
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.quartz.buzz.notifications.MemberAddedNotificationEvent
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip04Dm.messages.EncryptedDmEvent
import com.vitorpamplona.quartz.nip17Dm.base.NIP17Group
import com.vitorpamplona.quartz.nip18Reposts.GenericRepostEvent
import com.vitorpamplona.quartz.nip18Reposts.RepostEvent
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip28PublicChat.admin.ChannelCreateEvent
import com.vitorpamplona.quartz.nip28PublicChat.admin.ChannelMetadataEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip58Badges.award.BadgeAwardEvent
import com.vitorpamplona.quartz.nip61Nutzaps.nutzap.NutzapEvent
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.flattenToSet
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.plusAssign

@Stable
class CardFeedContentState(
    val localFilter: FeedFilter<Note>,
    val viewModelScope: CoroutineScope,
    /** Builds nothing until [activate] or a collector of [feedContent]; see [FeedContentState]. */
    lazy: Boolean = false,
) : InvalidatableContent,
    RelayCursorHolder {
    /**
     * What the relays already sent for this feed, held here because it is only true while this
     * feed keeps the notes: a new feed object starts empty and asks from scratch.
     */
    override val relayCursors = RelayCursors()

    private val _feedContent = MutableStateFlow<CardFeedState>(CardFeedState.Loading)
    val feedContent = _feedContent.asStateFlow()

    @OptIn(ExperimentalAtomicApi::class)
    private val active = AtomicBoolean(!lazy)

    /** Whether this feed is being built and kept up to date; false while a lazy feed is dormant. */
    @OptIn(ExperimentalAtomicApi::class)
    fun isActive() = active.load()

    /** Wakes a lazy feed: builds it from the cache and keeps it updated from now on. Idempotent. */
    @OptIn(ExperimentalAtomicApi::class)
    fun activate() {
        if (active.compareAndSet(expectedValue = false, newValue = true)) invalidateData()
    }

    // Simple counter that changes when it needs to invalidate everything
    private val _scrollToTop = MutableStateFlow(0)
    val scrollToTop = _scrollToTop.asStateFlow()
    var scrolltoTopPending = false

    private var lastFeedKey: Any? = null

    /** Records the key this build used; another list or filter makes the cursors vouch for nothing. */
    private fun builtWithKey(key: Any?) {
        if (lastFeedKey != null && lastFeedKey != key) relayCursors.clear()
        lastFeedKey = key
    }

    override val isRefreshing: MutableState<Boolean> = mutableStateOf(false)

    val lastNoteCreatedAtWhenFullyLoaded = MutableStateFlow<Long?>(null)

    private var lastAccount: Account? = null
    private var lastNotes: Set<Note>? = null

    // The oldest local day the last full build turned into cards, when a full list stopped it there;
    // null when it reached the oldest note. Older notes are not in [lastNotes] but are not new either:
    // [trimToSize] shortens the list, and adding them under it would leave a hole in between.
    private var builtDownTo: Long? = null

    // [clear] says "rebuild from scratch", but a refresh already computing from the old answers
    // (verdicts, mutes) would otherwise write its notes back after the clear, and the next refresh
    // would only add to them. Each clear starts a generation; [lastNotes] counts as the base for
    // an additive refresh only when it was built in the current one.
    @OptIn(ExperimentalAtomicApi::class)
    private val generation = AtomicLong(0L)
    private var builtGeneration = -1L

    fun sendToTop() {
        if (scrolltoTopPending) return

        scrolltoTopPending = true
        viewModelScope.launch(Dispatchers.IO) { _scrollToTop.emit(_scrollToTop.value + 1) }
    }

    fun sentToTop() {
        scrolltoTopPending = false
    }

    fun visibleNotes(): List<Card> {
        val currentState = _feedContent.value
        return if (currentState is CardFeedState.Loaded) {
            currentState.feed.value.list
        } else {
            emptyList()
        }
    }

    fun lastNoteCreatedAtIfFilled() = lastNoteCreatedAtWhenFullyLoaded.value

    fun refresh() {
        if (!isActive()) return
        viewModelScope.launch(Dispatchers.IO) { refreshSuspended() }
    }

    // Refreshes can arrive from several IO coroutines at once; they must not interleave.
    private val refreshLock = KmpLock()

    private fun refreshSuspended() = refreshLock.withLock { refreshLocked() }

    @OptIn(ExperimentalAtomicApi::class)
    private fun refreshLocked() {
        try {
            isRefreshing.value = true

            // Read before the filter runs: a clear after this point marks the result stale.
            val gen = generation.load()
            val key = localFilter.feedKey()
            val notes = newestFirst()
            // The notes of another list are no base to add to, and once this build's key is recorded
            // [checkKeysInvalidateDataAndSendToTop] has nothing left to notice.
            val sameFeed = lastFeedKey == key
            builtWithKey(key)

            val thisAccount = (localFilter as? NotificationFeedFilter)?.account
            val lastNotesCopy = if (sameFeed && thisAccount == lastAccount && builtGeneration == gen) lastNotes else null

            val oldNotesState = _feedContent.value
            if (lastNotesCopy != null && oldNotesState is CardFeedState.Loaded) {
                val current = notesSince(builtDownTo, notes)
                val uncredited = HashSet<Note>()
                val newCards = convertToCard(current.minus(lastNotesCopy), uncredited = uncredited)
                if (newCards.isNotEmpty()) {
                    lastNotes = current.filterNotTo(HashSet(current.size)) { it in uncredited }
                    builtGeneration = gen
                    lastAccount = (localFilter as? NotificationFeedFilter)?.account

                    val updatedCards =
                        (oldNotesState.feed.value.list + newCards)
                            .distinctBy { it.id() }
                            .sortedWith(NotificationFeedOrderCard)
                            .take(localFilter.limit())
                            .toImmutableList()

                    if (!equalImmutableLists(oldNotesState.feed.value.list, updatedCards)) {
                        updateFeed(updatedCards)
                    }
                }
            } else {
                val built = build(notes)
                lastNotes = built.notes
                builtDownTo = built.downTo
                builtGeneration = gen
                lastAccount = (localFilter as? NotificationFeedFilter)?.account

                updateFeed(built.cards)
            }
        } finally {
            isRefreshing.value = false
        }
    }

    /** The feed's notes to build from: checked as they are reached when the filter can, else all of them. */
    private fun newestFirst(): NewestFirstNotes = (localFilter as? NewestFirstFeed)?.newestFirst() ?: newestFirstOf(localFilter.feed())

    private fun newestFirstOf(notes: Collection<Note>): NewestFirstNotes {
        val invites = pendingInvites
        val (standing, others) = notes.partition { isStanding(it, invites) }
        val dated = others.map { DatedNote(it, it.createdAt() ?: 0L) }.sortedWith(DatedNoteOrder)
        return NewestFirstNotes(standing, dated.asSequence())
    }

    /** What a full build read of the feed, and the cards it made. */
    private class Built(
        val cards: ImmutableList<Card>,
        /** The notes it read, less the receipts not credited yet: see [convertToCard]. */
        val notes: Set<Note>,
        /** See [builtDownTo]. */
        val downTo: Long?,
    )

    internal fun buildAllCards(notes: Collection<Note>): ImmutableList<Card> = build(newestFirstOf(notes)).cards

    /**
     * The full build: the first [FeedFilter.limit] cards [source] makes, in feed order.
     *
     * Every card is made from one local day's notes and is dated inside that day, so the cards of
     * a newer day all sort ahead of an older day's. Days are converted newest first, and once they
     * made a limit's worth of cards no older day can reach the list, and no older note is read: a
     * feed of months of reactions builds the last few days instead of all of them. The standing
     * questions (pending invites), which sort first whatever their date, are always converted.
     */
    private fun build(source: NewestFirstNotes): Built {
        val limit = localFilter.limit()
        val invites = pendingInvites
        val dayCounter = LocalClock.epochDayCounter()

        val read = LinkedHashSet<Note>(source.standing)
        val uncredited = HashSet<Note>()
        val cards = ArrayList<Card>(convertToCard(source.standing, invites))
        var datedCards = 0
        var day: Long? = null
        var stoppedAt: Long? = null
        val ofDay = ArrayList<Note>()

        fun convertDay() {
            val dayCards = convertToCard(ofDay, invites, uncredited)
            datedCards += dayCards.size
            cards.addAll(dayCards)
            ofDay.clear()
        }

        for (dated in source.dated) {
            val noteDay = dayCounter.epochDay(dated.createdAt)
            if (noteDay != day) {
                convertDay()
                if (datedCards >= limit) {
                    stoppedAt = day
                    break
                }
                day = noteDay
            }
            if (read.add(dated.note)) ofDay.add(dated.note)
        }
        convertDay()
        read.removeAll(uncredited)

        return Built(cards.sortedWith(NotificationFeedOrderCard).take(limit).toImmutableList(), read, stoppedAt)
    }

    /**
     * Whether a note is from before [builtDownTo], where the last full build stopped reading. Such a
     * note can't be told from a new one by [lastNotes], and has no place on a list that ends above it.
     */
    private fun olderThanBuilt(): (Note) -> Boolean {
        val oldestDay = builtDownTo ?: return { false }
        val dayCounter = LocalClock.epochDayCounter()
        val invites = pendingInvites
        return { !isStanding(it, invites) && dayCounter.epochDay(it.createdAt() ?: 0L) < oldestDay }
    }

    /** A question waiting on an answer: it sorts first whatever its date. */
    private fun isStanding(
        note: Note,
        invites: Map<HexKey, BuzzChannelInvite>,
    ) = note is ConcordDirectInviteNote || (note.event is MemberAddedNotificationEvent && invites[note.idHex] != null)

    /** The notes of [source] no older than the local day [oldestDay]; all of them when null. */
    private fun notesSince(
        oldestDay: Long?,
        source: NewestFirstNotes,
    ): Set<Note> {
        val dayCounter = LocalClock.epochDayCounter()
        val notes = LinkedHashSet<Note>(source.standing)
        for (dated in source.dated) {
            if (oldestDay != null && dayCounter.epochDay(dated.createdAt) < oldestDay) break
            notes.add(dated.note)
        }
        return notes
    }

    /**
     * The cards [notes] make, in no particular order: every caller sorts what it keeps.
     *
     * A zap receipt makes none until its post has the zap, which waits for the recipient's LNURL
     * provider. Those go to [uncredited], and callers keep them out of [lastNotes], which says a
     * note is done: in there, a receipt credited later would never show.
     */
    internal fun convertToCard(
        notes: Collection<Note>,
        invites: Map<HexKey, BuzzChannelInvite> = pendingInvites,
        uncredited: MutableSet<Note>? = null,
    ): List<Card> {
        val reactionsPerEvent = mutableMapOf<Note, MutableList<Note>>()
        notes
            .filter { it.event is ReactionEvent }
            .forEach { note ->
                val reactedPost =
                    note.replyTo?.lastOrNull {
                        it.event !is ChannelMetadataEvent && it.event !is ChannelCreateEvent
                    }
                if (reactedPost != null) {
                    reactionsPerEvent.getOrPut(reactedPost) { mutableListOf() }.add(note)
                }
            }

        // val reactionCards = reactionsPerEvent.map { LikeSetCard(it.key, it.value) }
        val zapsPerUser = mutableMapOf<User, MutableList<CombinedZap>>()
        val zapsPerEvent = mutableMapOf<Note, MutableList<CombinedZap>>()
        // Per zapped post, its zap receipts mapped back to their requests, built once: finding the
        // request by scanning the post's zaps for each receipt was quadratic on a much-zapped post.
        val requestsByReceipt = HashMap<Note, Map<Note, Note>>()
        notes
            .filter { it.event is ZapReceiptEvent }
            .forEach { zapEvent ->
                val zappedPost = zapEvent.replyTo?.lastOrNull()
                if (zappedPost != null) {
                    val zapRequest =
                        requestsByReceipt
                            .getOrPut(zappedPost) {
                                val byReceipt = HashMap<Note, Note>()
                                zappedPost.zaps.forEach { (request, receipt) ->
                                    if (receipt != null && receipt !in byReceipt) byReceipt[receipt] = request
                                }
                                byReceipt
                            }[zapEvent]
                    if (zapRequest != null) {
                        // var newZapRequestEvent = LocalCache.checkPrivateZap(zapRequest.event as Event)
                        // zapRequest.event = newZapRequestEvent
                        zapsPerEvent
                            .getOrPut(zappedPost) { mutableListOf() }
                            .add(CombinedZap(zapRequest, zapEvent))
                    } else {
                        uncredited?.add(zapEvent)
                    }
                } else {
                    val event = (zapEvent.event as ZapReceiptEvent)
                    val author =
                        event.zappedAuthor().firstNotNullOfOrNull {
                            LocalCache.getUserIfExists(it) // don't create user if it doesn't exist
                        }
                    if (author != null) {
                        val existingZapRequest = event.zapRequest?.id?.let { getNoteIfExists(it) }
                        if (existingZapRequest == null || existingZapRequest.event == null) {
                            // tries to add it
                            event.zapRequest?.let {
                                LocalCache.checkDeletionAndConsume(it, null, false)
                            }
                        }

                        val zapRequest = event.zapRequest
                        if (zapRequest != null) {
                            val zapRequestNote = getNoteIfExists(zapRequest.id)
                            if (zapRequestNote != null) {
                                zapsPerUser
                                    .getOrPut(author) { mutableListOf() }
                                    .add(CombinedZap(zapRequestNote, zapEvent))
                            }
                        }
                    }
                }
            }

        val boostsPerEvent = mutableMapOf<Note, MutableList<Note>>()
        notes
            .filter { it.event is RepostEvent || it.event is GenericRepostEvent }
            .forEach { note ->
                val boostedPost =
                    note.replyTo?.lastOrNull {
                        it.event !is ChannelMetadataEvent && it.event !is ChannelCreateEvent
                    }
                if (boostedPost != null) {
                    boostsPerEvent.getOrPut(boostedPost) { mutableListOf() }.add(note)
                }
            }

        // NIP-61 nutzaps — parallel to the lightning-zap grouping above.
        // For nutzaps targeting a specific note, accumulate into
        // [nutzapsPerEvent] so the MultiSetCard can show a cashu rail
        // alongside the lightning rail. For nutzaps with no e-tagged
        // target (just the recipient's p-tag), accumulate into
        // [nutzapsPerUser] so they surface as a NutzapUserSetCard,
        // mirroring how user-targeted lightning zaps become a
        // ZapUserSetCard.
        val nutzapsPerUser = mutableMapOf<User, MutableList<Note>>()
        val nutzapsPerEvent = mutableMapOf<Note, MutableList<Note>>()
        notes
            .filter { it.event is NutzapEvent }
            .forEach { nutzapNote ->
                val zappedPost = nutzapNote.replyTo?.lastOrNull()
                if (zappedPost != null) {
                    nutzapsPerEvent
                        .getOrPut(zappedPost) { mutableListOf() }
                        .add(nutzapNote)
                } else {
                    val sender = nutzapNote.author
                    if (sender != null) {
                        nutzapsPerUser
                            .getOrPut(sender) { mutableListOf() }
                            .add(nutzapNote)
                    }
                }
            }

        // Notifications are bucketed per calendar day. Computing the day key as a
        // raw epoch-day Long (instead of formatting a "yyyy-MM-dd" String per event)
        // gives identical buckets and chronological ordering while avoiding a
        // DateTimeFormatter + ZonedDateTime + String allocation for every single
        // reaction/zap/repost — a meaningful GC saving on full feed conversions.
        val dayCounter = LocalClock.epochDayCounter()

        fun epochDay(createdAt: Long?): Long = dayCounter.epochDay(createdAt ?: 0L)

        val allBaseNotes = zapsPerEvent.keys + boostsPerEvent.keys + reactionsPerEvent.keys + nutzapsPerEvent.keys
        val multiCards =
            allBaseNotes.flatMap { baseNote ->
                val boostsInCard = boostsPerEvent[baseNote] ?: emptyList()
                val reactionsInCard = reactionsPerEvent[baseNote] ?: emptyList()
                val zapsInCard = zapsPerEvent[baseNote] ?: emptyList()
                val nutzapsInCard = nutzapsPerEvent[baseNote] ?: emptyList()

                val singleList =
                    (boostsInCard + zapsInCard.map { it.response } + reactionsInCard + nutzapsInCard).groupBy {
                        epochDay(it.createdAt())
                    }

                val days = singleList.keys.sortedBy { it }

                // Which card each note goes to: its day, then its place among that day's notes,
                // newest first, 30 to a card. Each kind's list is then walked once, in its own
                // order, into the cards: filtering every list for each card was quadratic in a
                // post's reactions.
                val cardOf = HashMap<Note, Int>()
                var cardCount = 0
                days.forEach { day ->
                    val dayNotes = singleList.getValue(day)
                    val firstCard = cardCount
                    dayNotes
                        .sortedWith(compareByDescending<Note> { it.createdAt() }.thenBy { it.idHex })
                        .forEachIndexed { index, note -> cardOf[note] = firstCard + index / 30 }
                    cardCount += (dayNotes.size + 29) / 30
                }

                val boosts = Array(cardCount) { ArrayList<Note>() }
                val reactions = Array(cardCount) { ArrayList<Note>() }
                val zaps = Array(cardCount) { ArrayList<CombinedZap>() }
                val nutzaps = Array(cardCount) { ArrayList<Note>() }
                boostsInCard.forEach { boosts[cardOf.getValue(it)].add(it) }
                reactionsInCard.forEach { reactions[cardOf.getValue(it)].add(it) }
                zapsInCard.forEach { zaps[cardOf.getValue(it.response)].add(it) }
                nutzapsInCard.forEach { nutzaps[cardOf.getValue(it)].add(it) }

                List(cardCount) { card ->
                    MultiSetCard(
                        baseNote,
                        boosts[card].toImmutableList(),
                        reactions[card].toImmutableList(),
                        zaps[card].toImmutableList(),
                        nutzaps[card].toImmutableList(),
                    )
                }
            }

        val userZaps =
            zapsPerUser
                .map { user ->
                    val byDay =
                        user.value.groupBy {
                            epochDay(it.createdAt())
                        }

                    byDay.values.map { zaps ->
                        ZapUserSetCard(
                            user.key,
                            zaps
                                .sortedWith(compareByDescending<CombinedZap> { it.createdAt() }.thenBy { it.idHex() })
                                .toImmutableList(),
                        )
                    }
                }.flatten()

        // Per-sender nutzap aggregate cards — mirror userZaps but render
        // with a cashu icon so the user sees the rail at a glance. Cards
        // are bucketed by yyyy-MM-dd so a sender's daily run rolls up.
        val userNutzaps =
            nutzapsPerUser
                .map { user ->
                    val byDay =
                        user.value.groupBy {
                            epochDay(it.createdAt())
                        }

                    byDay.values.map { nutzaps ->
                        NutzapUserSetCard(
                            user.key,
                            nutzaps
                                .sortedWith(compareByDescending<Note> { it.createdAt() }.thenBy { it.idHex })
                                .toImmutableList(),
                        )
                    }
                }.flatten()

        val textNoteCards =
            notes
                .filter {
                    it.event !is ReactionEvent &&
                        it.event !is RepostEvent &&
                        it.event !is GenericRepostEvent &&
                        it.event !is ZapReceiptEvent &&
                        // Nutzaps are already grouped into nutzapsPerEvent (MultiSetCard)
                        // or nutzapsPerUser (NutzapUserSetCard) above, exactly like lightning
                        // zaps. Without this exclusion a nutzap would ALSO fall through to a
                        // standalone NoteCard and render a second time as a big RenderNutzap
                        // card — a duplicate of the grouped one.
                        it.event !is NutzapEvent
                }.map {
                    val pendingInvite = if (it.event is MemberAddedNotificationEvent) invites[it.idHex] else null
                    if (it is ConcordDirectInviteNote) {
                        ConcordDirectInviteNotificationCard(it)
                    } else if (pendingInvite != null) {
                        ChannelInviteCard(it, pendingInvite)
                    } else if (it.event is EncryptedDmEvent || it.event is NIP17Group || it.isInMarmotGroup()) {
                        MessageSetCard(it)
                    } else if (it.event is BadgeAwardEvent) {
                        BadgeCard(it)
                    } else {
                        NoteCard(it)
                    }
                }

        return multiCards + textNoteCards + userZaps + userNutzaps
    }

    /**
     * The unanswered channel invites, keyed by their kind-44100.
     *
     * A StateFlow read, so each access is a volatile load of an already-built map — cheap enough to
     * touch per note. `acceptableEvent` has already narrowed the feed to pending ones, so this only has
     * to attach the resolved invite to its row; a 44100 that is no longer pending falls through to an
     * ordinary card, which the filter should have excluded anyway.
     */
    private val pendingInvites: Map<HexKey, BuzzChannelInvite>
        get() =
            (localFilter as? NotificationFeedFilter)
                ?.account
                ?.channelInvites
                ?.pendingByEventId
                ?.value ?: emptyMap()

    private fun updateFeed(notes: ImmutableList<Card>) {
        if (notes.size >= localFilter.limit()) {
            val lastNoteTime =
                notes.minOfOrNull {
                    val createdAt = it.createdAt()
                    if (createdAt > 0L) {
                        createdAt
                    } else {
                        Long.MAX_VALUE
                    }
                }
            if (lastNoteTime != lastNoteCreatedAtWhenFullyLoaded.value) {
                lastNoteCreatedAtWhenFullyLoaded.tryEmit(notes.lastOrNull()?.createdAt())
            }
        }

        val currentState = _feedContent.value
        if (notes.isEmpty()) {
            _feedContent.tryEmit(CardFeedState.Empty)
        } else if (currentState is CardFeedState.Loaded) {
            currentState.feed.tryEmit(LoadedFeedState(notes, localFilter.showHiddenKey()))
        } else {
            _feedContent.tryEmit(
                CardFeedState.Loaded(MutableStateFlow(LoadedFeedState(notes, localFilter.showHiddenKey()))),
            )
        }
    }

    /**
     * Drops cards built from [deletedNotes] — e.g. a reaction its author took back, which used to
     * linger on the notification card after it vanished from the message. A card can bundle many
     * notes (all reactions to one post), so this rebuilds from the filter rather than editing cards.
     */
    fun deleteFromFeed(deletedNotes: Set<Note>) {
        val shown = lastNotes ?: return
        if (deletedNotes.none { it in shown }) return
        clear()
        invalidateData()
    }

    fun trimToSize(maxItems: Int) {
        val current = _feedContent.value
        if (current is CardFeedState.Loaded) {
            val loaded = current.feed.value
            if (loaded.list.size > maxItems) {
                current.feed.tryEmit(LoadedFeedState(loaded.list.take(maxItems).toImmutableList(), loaded.showHidden))
                // lastNotes is intentionally kept intact. Clearing it would cause the next
                // additive update to fall through to refreshSuspended(), reloading up to
                // limit() notes from LocalCache and undoing the trim immediately. With
                // lastNotes intact, the fast additive path stays active: only genuinely
                // new notifications are appended, so the card list stays near maxItems.
                // The trimmed notes stay reachable through lastNotes, bounded by limit(), until
                // the next full refreshSuspended() replaces it.
            }
        }
    }

    // Under the refresh lock: it writes the same feed and notes a full refresh does.
    private fun refreshFromOldState(newItems: Set<Note>) = refreshLock.withLock { refreshFromOldStateLocked(newItems) }

    @OptIn(ExperimentalAtomicApi::class)
    private fun refreshFromOldStateLocked(newItems: Set<Note>) {
        val oldNotesState = _feedContent.value

        val thisAccount = (localFilter as? NotificationFeedFilter)?.account
        val lastNotesCopy = if (thisAccount == lastAccount && builtGeneration == generation.load()) lastNotes else null

        // Empty counts as built, like Loaded: a filter that currently shows nothing (a new account, a
        // quiet list, a strict Curated) used to fall to the full rebuild below on every event bundle,
        // walking the whole cache about once a second to find nothing again.
        if (
            lastNotesCopy != null &&
            localFilter is AdditiveFeedFilter &&
            (oldNotesState is CardFeedState.Loaded || oldNotesState is CardFeedState.Empty) &&
            lastFeedKey == localFilter.feedKey()
        ) {
            // Its deletion may have come first: they travel in separate bundles.
            val filteredNewList = localFilter.applyFilter(newItems).filterNotTo(LinkedHashSet()) { note -> note.event?.let { LocalCache.hasBeenDeleted(it) } == true }

            if (filteredNewList.isEmpty()) return

            val actuallyNew = filteredNewList.minus(lastNotesCopy).filterNotTo(LinkedHashSet(), olderThanBuilt())

            if (actuallyNew.isEmpty()) return

            val uncredited = HashSet<Note>()
            val newCards = convertToCard(actuallyNew, uncredited = uncredited)

            if (newCards.isNotEmpty()) {
                lastNotes = lastNotesCopy + (actuallyNew - uncredited)
                lastAccount = (localFilter as? NotificationFeedFilter)?.account

                val oldCards: ImmutableList<Card> = (oldNotesState as? CardFeedState.Loaded)?.feed?.value?.list ?: persistentListOf()
                val updatedCards =
                    (oldCards + newCards)
                        .distinctBy { it.id() }
                        .sortedWith(NotificationFeedOrderCard)
                        .take(localFilter.limit())
                        .toImmutableList()

                if (!equalImmutableLists(oldCards, updatedCards)) {
                    updateFeed(updatedCards)
                }
            }
        } else {
            // Refresh Everything
            refreshLocked()
        }
    }

    private val bundler = BundledUpdate(1000, Dispatchers.IO)
    private val bundlerInsert = BundledInsert<Set<Note>>(1000, Dispatchers.IO)

    override fun invalidateData(ignoreIfDoing: Boolean) {
        if (!isActive()) return
        bundler.invalidate(ignoreIfDoing) {
            // adds the time to perform the refresh into this delay
            // holding off new updates in case of heavy refresh routines.
            logTime("${this::class.simpleName} Card update") { refreshSuspended() }
        }
    }

    // Whether a rebuild the user asked for is still waiting to start.
    @OptIn(ExperimentalAtomicApi::class)
    private val userRebuildQueued = AtomicBoolean(false)

    /**
     * The user asked for it (Notifications tapped again, the panel's refresh button): rebuilds at
     * once, merging the cards that came in separately, and goes to the top.
     *
     * It does not go through [bundler]. For 1 s after any rebuild, such as the one a newly hidden
     * account causes, the bundler would hold the press back or drop it. Presses made before the
     * rebuild starts share it; one made while it runs gets its own, as it may have missed notes.
     */
    @OptIn(ExperimentalAtomicApi::class)
    fun rebuildAndSendToTop() {
        if (!isActive()) return
        if (!userRebuildQueued.compareAndSet(expectedValue = false, newValue = true)) return
        viewModelScope.launch(Dispatchers.IO) {
            logTime("${this@CardFeedContentState::class.simpleName} Card update: asked by the user") {
                refreshLock.withLock {
                    userRebuildQueued.store(false)
                    clear()
                    refreshLocked()
                }
                sendToTop()
            }
        }
    }

    fun checkKeysInvalidateDataAndSendToTop() {
        if (!isActive()) return
        if (lastFeedKey != localFilter.feedKey()) {
            clear()
            bundler.invalidate(false) {
                // adds the time to perform the refresh into this delay
                // holding off new updates in case of heavy refresh routines.
                logTime("${this::class.simpleName} Card update: checkKeysInvalidateDataAndSendToTop") {
                    refreshSuspended()
                    sendToTop()
                }
            }
        }
    }

    fun invalidateInsertData(newItems: Set<Note>) {
        if (!isActive()) return
        bundlerInsert.invalidateList(newItems) {
            val newObjects = it.flattenToSet()
            logTime("${this::class.simpleName} Card additive receiving ${newObjects.size} items into ${it.size} items") {
                if (newObjects.isNotEmpty()) {
                    refreshFromOldState(newObjects)
                }
            }
        }
    }

    fun updateFeedWith(newNotes: Set<Note>) {
        if (!isActive()) return
        val current = _feedContent.value
        if (localFilter is AdditiveFeedFilter && (current is CardFeedState.Loaded || current is CardFeedState.Empty)) {
            invalidateInsertData(newNotes)
        } else {
            // Refresh Everything
            invalidateData()
        }
    }

    @OptIn(ExperimentalAtomicApi::class)
    fun clear() {
        generation += 1L
        lastAccount = null
        lastNotes = null
    }

    fun destroy() {
        Log.d("Init") { "OnCleared: ${this::class.simpleName}" }
        clear()
        bundlerInsert.cancel()
        bundler.cancel()
    }

    // Last in the class: the coroutine may build the feed before the constructor returns, and the
    // bundlers above must exist by then.
    init {
        if (lazy) {
            // Whatever shows the feed collects it: that is the moment to build it.
            viewModelScope.launch(Dispatchers.IO) {
                _feedContent.subscriptionCount.first { it > 0 }
                activate()
            }
        }
        // A feed rejects what an account hides, and nothing holds a rejected note: when an account
        // shows it again, it may be gone while these cursors still vouch for it.
        viewModelScope.launch(Dispatchers.IO) { HiddenSetWidenings.flow.collect { relayCursors.clear() } }
    }
}

private fun Note.isInMarmotGroup(): Boolean = roomGatherers().any { it is MarmotGroupChatroom }
