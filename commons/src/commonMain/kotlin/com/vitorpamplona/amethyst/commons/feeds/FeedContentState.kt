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
package com.vitorpamplona.amethyst.commons.feeds

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import com.vitorpamplona.amethyst.commons.model.HiddenSetWidenings
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.ICacheProvider
import com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.RelayCursorHolder
import com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.RelayCursors
import com.vitorpamplona.amethyst.commons.service.BasicBundledInsert
import com.vitorpamplona.amethyst.commons.service.BasicBundledUpdate
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.equalImmutableLists
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.flattenToSet
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.time.ComparableTimeMark
import kotlin.time.TimeSource

@Stable
class FeedContentState(
    val localFilter: IFeedFilter<Note>,
    val viewModelScope: CoroutineScope,
    val cacheProvider: ICacheProvider,
    /**
     * Builds nothing until [activate] is called or something collects [feedContent]. Until then,
     * new events, deletions and invalidations are ignored: the first build reads everything from
     * the cache anyway. For the account-wide feeds, most of which belong to screens the user never
     * opens; a screen's own feed is wanted from the start and stays eager.
     */
    lazy: Boolean = false,
    /**
     * Whether coming back to the screen rebuilds the feed. False for feeds that stay current on
     * their own: every new event reaches them, and their owner rebuilds them when something they
     * read changes (mutes, the selected list, time-based visibility). Such a feed is only built
     * on resume if it has never been built.
     */
    private val refreshOnResume: Boolean = true,
) : InvalidatableContent,
    RelayCursorHolder {
    /**
     * What the relays already sent for this feed, held here because it is only true while this
     * feed keeps the notes: a new feed object starts empty and asks from scratch.
     */
    override val relayCursors = RelayCursors()

    private val _feedContent = MutableStateFlow<FeedState>(FeedState.Loading)
    val feedContent = _feedContent.asStateFlow()

    // Only ever goes false -> true: a feed once woken stays current for the rest of the session.
    // Putting it back to sleep when nothing has collected it for a while would save the per-bundle
    // work of feeds the user opened once, but it is not safe as things are. Relay subscriptions
    // that preload a tab wake it ([activate]) and keep loading into it with no collector at all,
    // and the account subscriptions plan their cursors only from the feeds that are active: a feed
    // that slept would drop out of that plan, and its [relayCursors] would go on vouching for notes
    // it stopped keeping. Doing it needs those callers to hold and release the feed, and the
    // cursors cleared on sleep, which costs the next visit a fetch from scratch.
    @OptIn(ExperimentalAtomicApi::class)
    private val active = AtomicBoolean(!lazy)

    /** Whether this feed is being built and kept up to date; false while a lazy feed is dormant. */
    @OptIn(ExperimentalAtomicApi::class)
    fun isActive() = active.load()

    /**
     * Wakes a lazy feed: builds it from the cache and keeps it updated from now on. Call it from
     * whatever fills the feed while nothing shows it (a relay subscription that preloads a tab),
     * so the notes that subscription loads have a holder. Idempotent.
     */
    @OptIn(ExperimentalAtomicApi::class)
    fun activate() {
        if (active.compareAndSet(expectedValue = false, newValue = true)) invalidateData()
    }

    // Simple counter that changes when it needs to invalidate everything
    private val _scrollToTop = MutableStateFlow<Int>(0)
    val scrollToTop = _scrollToTop.asStateFlow()
    var scrollToTopPending = false

    private var lastFeedKey: Any? = null

    // Set by [keyChanging] until the next build: the cursors were already cleared for it.
    @Volatile
    private var clearedForNextKey = false

    /** Records the key this build used; another list or filter makes the cursors vouch for nothing. */
    private fun builtWithKey(key: Any?) {
        lastBuildStartedAt = TimeSource.Monotonic.markNow()
        val alreadyCleared = clearedForNextKey
        clearedForNextKey = false
        if (lastFeedKey != null && lastFeedKey != key && !alreadyCleared) relayCursors.clear()
        lastFeedKey = key
    }

    /**
     * The feed is about to be built for another key (the user picked another list). Clears the
     * cursors now, before the subscription that fills it plans the new list: clearing them only when
     * the rebuild runs had that subscription plan once from the old cursors and then again from
     * scratch, and could wipe the new list's first answer if it came before the rebuild.
     */
    fun keyChanging() {
        clearedForNextKey = true
        relayCursors.clear()

        // Answer the tap at once: show the loading state instead of the notes of the list the user
        // just left, which stayed up until the new list was built. The build follows when the
        // selected list resolves; the fallback covers a list that resolves to the same filter.
        if (!isActive()) return
        val current = _feedContent.value
        if ((current is FeedState.Loaded || current is FeedState.Empty) && _feedContent.compareAndSet(current, FeedState.Loading)) {
            viewModelScope.launch(Dispatchers.IO) {
                delay(KEY_CHANGE_BUILD_FALLBACK_MS)
                if (_feedContent.value === FeedState.Loading) invalidateData()
            }
        }
    }

    /**
     * When the last build started reading the cache. A build that started after an input changed
     * already reflects it, so [FeedsKeptCurrent][com.vitorpamplona.amethyst.commons.viewmodels.FeedsKeptCurrent]
     * does not walk the cache again for that change.
     */
    @Volatile
    var lastBuildStartedAt: ComparableTimeMark? = null
        private set

    override val isRefreshing: MutableState<Boolean> = mutableStateOf(false)

    val lastNoteCreatedAtWhenFullyLoaded = MutableStateFlow<Long?>(null)

    fun sendToTop() {
        if (scrollToTopPending) return

        scrollToTopPending = true
        viewModelScope.launch(Dispatchers.IO) { _scrollToTop.emit(_scrollToTop.value + 1) }
    }

    suspend fun sentToTop() {
        scrollToTopPending = false
    }

    private fun refresh() {
        viewModelScope.launch(Dispatchers.IO) { refreshSuspended() }
    }

    fun visibleNotes(): List<Note> {
        val currentState = _feedContent.value
        return if (currentState is FeedState.Loaded) {
            currentState.feed.value.list
        } else {
            emptyList()
        }
    }

    fun lastNoteCreatedAtIfFilled() = lastNoteCreatedAtWhenFullyLoaded.value

    // The writers below — the insert bundler, the full refresh, deletions and the memory-pressure
    // trim — run on different IO coroutines, and each reads the list, transforms it and writes it
    // back. Interleaved, the slower one overwrote the other: a deletion landing while an insert
    // batch merged was undone by the insert's stale copy, and the deleted note stayed until the
    // next full rebuild.
    //
    // The slow part (loadTop, the filter merge) runs with no lock held, so a deletion or a trim
    // never queues behind a rebuild. Only the commit is serialized, and it is short: it drops
    // whatever was deleted while that writer computed, which is what the stale copy brought back.
    private val commitLock = KmpLock()

    // Guarded by [commitLock]. Deletions are remembered only while a writer is computing, and
    // forgotten once none is, so the set never outlives the writes that need it.
    private var writersInFlight = 0
    private val deletedWhileWriting = mutableSetOf<Note>()

    // Guarded by [commitLock]. Likewise for inserts, while a rebuild runs: it may have read the cache
    // before they arrived, and its list replaces the one they were added to.
    private var rebuildsInFlight = 0
    private val insertedWhileRebuilding = LinkedHashSet<Note>()

    // Guarded by [commitLock]. Rebuilds are numbered as they start.
    private var rebuildsStarted = 0L
    private var lastRebuildCommitted = 0L

    // Guarded by [commitLock]. Counts [refilterShown]: a rebuild that read the mutes before one of
    // them would bring back what it dropped.
    private var refilters = 0L

    /** [notes] without the deleted ones: a deletion can reach the feed before the note it deletes. */
    private fun notDeleted(notes: Set<Note>): Set<Note> = if (notes.none(::isDeleted)) notes else notes.filterNotTo(LinkedHashSet(), ::isDeleted)

    private fun isDeleted(note: Note): Boolean = note.event?.let { cacheProvider.hasBeenDeleted(it) } == true

    private fun withoutDeletedLocked(notes: ImmutableList<Note>): ImmutableList<Note> = if (deletedWhileWriting.isEmpty()) notes else notes.filterNot { it in deletedWhileWriting }.toImmutableList()

    private fun writerDoneLocked() {
        if (--writersInFlight == 0) deletedWhileWriting.clear()
    }

    /**
     * Runs [compute], which starts from the shown list, with no lock held, then commits the list it
     * returns minus the notes deleted in the meantime. A null result commits nothing. When a rebuild
     * replaced the shown list meanwhile, it computes again from the new one.
     */
    private inline fun write(compute: () -> ImmutableList<Note>?) {
        commitLock.withLock { writersInFlight++ }
        try {
            while (true) {
                val base = commitLock.withLock { lastRebuildCommitted }
                val notes = compute() ?: break
                val done =
                    commitLock.withLock {
                        (base == lastRebuildCommitted).also { if (it) commitLocked(withoutDeletedLocked(notes)) }
                    }
                if (done) break
            }
        } finally {
            commitLock.withLock { writerDoneLocked() }
        }
    }

    private fun commitLocked(notes: ImmutableList<Note>) {
        val current = _feedContent.value
        if (current is FeedState.Loaded && equalImmutableLists(notes, current.feed.value.list)) return
        updateFeed(notes)
    }

    fun refreshSuspended() {
        isRefreshing.value = true
        try {
            rebuild()
        } finally {
            isRefreshing.value = false
        }
    }

    /**
     * Commits what the cache holds, plus what was inserted since this read it. Of two rebuilds side
     * by side, the one that started last wins, whichever ends last. What the user muted since is
     * dropped again.
     */
    private fun rebuild() {
        var refiltersSeen = 0L
        val number =
            commitLock.withLock {
                writersInFlight++
                rebuildsInFlight++
                refiltersSeen = refilters
                ++rebuildsStarted
            }
        try {
            builtWithKey(localFilter.feedKey())
            var notes = localFilter.loadTop().distinctBy { it.idHex }.toImmutableList()
            var merged = 0
            while (true) {
                var refiltered = false
                val late =
                    commitLock.withLock {
                        refiltered = refilters != refiltersSeen
                        refiltersSeen = refilters
                        if (insertedWhileRebuilding.size > merged || refiltered) {
                            insertedWhileRebuilding.toSet()
                        } else {
                            if (number > lastRebuildCommitted) {
                                lastRebuildCommitted = number
                                commitLocked(withoutDeletedLocked(notes))
                            }
                            null
                        }
                    } ?: break
                if (refiltered && localFilter is AdditiveFeedFilter) {
                    val keep = localFilter.applyFilter(notes.toSet())
                    notes = notes.filter { it in keep }.toImmutableList()
                }
                merged = late.size
                val missing = notDeleted(late) - notes.toSet()
                // Only an additive filter's inserts are recorded.
                if (localFilter is AdditiveFeedFilter && missing.isNotEmpty()) {
                    notes = localFilter.updateListWith(notes, missing).distinctBy { it.idHex }.toImmutableList()
                }
            }
        } finally {
            commitLock.withLock {
                if (--rebuildsInFlight == 0) insertedWhileRebuilding.clear()
                writerDoneLocked()
            }
        }
    }

    private fun updateFeed(notes: ImmutableList<Note>) {
        if (notes.size >= localFilter.limit()) {
            // feeds might not be sorted by created at, so full search
            val lastNoteTime = notes.minOfOrNull { it.createdAt() ?: Long.MAX_VALUE }
            if (lastNoteTime != lastNoteCreatedAtWhenFullyLoaded.value) {
                lastNoteCreatedAtWhenFullyLoaded.tryEmit(lastNoteTime)
            }
        } else {
            lastNoteCreatedAtWhenFullyLoaded.tryEmit(null)
        }

        val currentState = _feedContent.value
        if (notes.isEmpty()) {
            _feedContent.tryEmit(FeedState.Empty)
        } else if (currentState is FeedState.Loaded) {
            currentState.feed.tryEmit(LoadedFeedState(notes, localFilter.showHiddenKey()))
        } else {
            _feedContent.tryEmit(
                FeedState.Loaded(MutableStateFlow(LoadedFeedState(notes, localFilter.showHiddenKey()))),
            )
        }
    }

    /**
     * Shows [notes] while the first build runs, so a screen opened on notes the cache already
     * holds (a thread on its tapped note) draws them at once instead of a loading frame. Only
     * replaces [FeedState.Loading]: the first build, or anything that came before it, wins.
     */
    fun seed(notes: List<Note>) {
        if (notes.isEmpty()) return
        _feedContent.compareAndSet(
            FeedState.Loading,
            FeedState.Loaded(MutableStateFlow(LoadedFeedState(notes.toImmutableList(), localFilter.showHiddenKey()))),
        )
    }

    fun deleteFromFeed(deletedNotes: Set<Note>) {
        if (localFilter is NewestPerRoomFilter) {
            // A writer at work may hold the deleted message too.
            val stale = commitLock.withLock { writersInFlight > 0 || visibleNotes().any { (localFilter.messageOf(it) ?: it) in deletedNotes } }
            if (stale) invalidateData()
            return
        }
        commitLock.withLock {
            if (writersInFlight > 0) deletedWhileWriting.addAll(deletedNotes)
            val feed = _feedContent.value
            if (feed is FeedState.Loaded) {
                val current = feed.feed.value.list
                // Most deletion bundles (pruning, gift-wrap cleanup) touch nothing on screen: skip the
                // copy and the re-emit, which would recompose and re-index the whole visible list.
                if (current.any { it in deletedNotes }) {
                    updateFeed((current - deletedNotes).toImmutableList())
                }
            }
        }
    }

    /**
     * Drops the shown notes that no longer pass the filter (an author just reported or muted),
     * without walking the cache: only the shown list is checked again. Only removes; whatever the
     * change may add needs a rebuild.
     */
    fun refilterShown() {
        if (!isActive()) return
        val filter = localFilter as? AdditiveFeedFilter ?: return invalidateData()
        commitLock.withLock { refilters++ }
        write {
            val shown = (_feedContent.value as? FeedState.Loaded)?.feed?.value?.list ?: return@write null
            val keep = filter.applyFilter(shown.toSet())
            Log.d("FeedRebuild") { "${localFilter::class.simpleName} rechecked ${shown.size} shown: ${keep.size} kept" }
            if (keep.size == shown.size) null else shown.filter { it in keep }.toImmutableList()
        }
    }

    fun trimToSize(maxItems: Int) =
        commitLock.withLock {
            val current = _feedContent.value
            if (current is FeedState.Loaded) {
                val loaded = current.feed.value
                if (loaded.list.size > maxItems) {
                    current.feed.tryEmit(LoadedFeedState(loaded.list.take(maxItems).toImmutableList(), loaded.showHidden))
                }
            }
        }

    fun refreshFromOldState(newItems: Set<Note>) {
        var refreshEverything = false
        if (localFilter is AdditiveFeedFilter) {
            commitLock.withLock { if (rebuildsInFlight > 0) insertedWhileRebuilding.addAll(newItems) }
        }
        write {
            // Read inside [write], so a deletion from here on is either already in this copy or
            // remembered for the commit.
            val oldNotesState = _feedContent.value
            val arrived = notDeleted(newItems)
            if (localFilter is AdditiveFeedFilter && lastFeedKey == localFilter.feedKey()) {
                if (oldNotesState is FeedState.Loaded) {
                    val deletionEvents: List<DeletionRequestEvent> = newItems.mapNotNull { it.event as? DeletionRequestEvent }

                    val oldList =
                        if (deletionEvents.isEmpty()) {
                            oldNotesState.feed.value.list
                        } else {
                            oldNotesState.feed.value.list
                                .filter {
                                    val noteEvent = it.event
                                    if (noteEvent != null) {
                                        !cacheProvider.hasBeenDeleted(noteEvent)
                                    } else {
                                        // An event-less row is a placeholder the filter synthesized for a room
                                        // that has no message yet — a just-joined Concord channel, NIP-29 group,
                                        // Marmot group or geohash cell. It carries no event, so it cannot have
                                        // been deleted, and dropping it here deleted every such row from the
                                        // Messages list the moment ANY kind-5 landed in an unrelated batch. The
                                        // row then stayed gone until the next full rebuild, which is why a quiet
                                        // community looked like it had never loaded at all.
                                        true
                                    }
                                }.toImmutableList()
                        }

                    if (localFilter is NewestPerRoomFilter && oldList.size < oldNotesState.feed.value.list.size) {
                        // The room is still there: a rebuild finds the message before the deleted one.
                        refreshEverything = true
                        null
                    } else {
                        val updated = localFilter.updateListWith(oldList, arrived)
                        // The same list back means nothing changed: it is already distinct.
                        if (updated === oldList) oldList else updated.distinctBy { it.idHex }.toImmutableList()
                    }
                } else if (oldNotesState is FeedState.Empty) {
                    localFilter
                        .updateListWith(emptyList(), arrived)
                        .distinctBy { it.idHex }
                        .toImmutableList()
                        .ifEmpty { null }
                } else {
                    refreshEverything = true
                    null
                }
            } else {
                refreshEverything = true
                null
            }
        }
        if (refreshEverything) refreshSuspended()
    }

    private val bundler = BasicBundledUpdate(250, Dispatchers.IO, viewModelScope)
    private val bundlerInsert = BasicBundledInsert<Set<Note>>(250, Dispatchers.IO, viewModelScope)

    override fun invalidateData(ignoreIfDoing: Boolean) {
        if (!isActive()) return
        viewModelScope.launch(Dispatchers.IO) {
            bundler.invalidate(ignoreIfDoing) {
                // adds the time to perform the refresh into this delay
                // holding off new updates in case of heavy refresh routines.
                refreshSuspended()
            }
        }
    }

    override fun onResume() {
        if (refreshOnResume) return invalidateData(true)
        val current = _feedContent.value
        if (current !is FeedState.Loaded && current !is FeedState.Empty) invalidateData(true)
    }

    fun checkKeysInvalidateDataAndSendToTop() {
        if (!isActive()) return
        if (lastFeedKey != localFilter.feedKey()) {
            bundler.invalidate(false) {
                // adds the time to perform the refresh into this delay
                // holding off new updates in case of heavy refresh routines.
                refreshSuspended()
                sendToTop()
            }
        }
    }

    // Inserts compute from the shown list and commit it whole, so two at once would drop one
    // another's notes: the batched path and the fast path below take turns.
    private val insertMutex = Mutex()

    fun invalidateInsertData(newItems: Set<Note>) {
        if (!isActive()) return
        if (newItems.any { cacheProvider.isRecentlyOwn(it) }) {
            // The user's own post or boost: show it now, not after the batch window.
            viewModelScope.launch(Dispatchers.IO) {
                insertMutex.withLock { refreshFromOldState(newItems) }
            }
            return
        }
        bundlerInsert.invalidateList(newItems) {
            insertMutex.withLock { refreshFromOldState(it.flattenToSet()) }
        }
    }

    fun updateFeedWith(newNotes: Set<Note>) {
        if (!isActive()) return
        if (
            localFilter is AdditiveFeedFilter &&
            (_feedContent.value is FeedState.Loaded || _feedContent.value is FeedState.Empty)
        ) {
            invalidateInsertData(newNotes)
        } else if (!localFilter.mayAffect(newNotes)) {
            // Nothing in this bundle touches the feed (a thread screen and a bundle of other posts).
            return
        } else if (newNotes.any { cacheProvider.isRecentlyOwn(it) }) {
            // The user's own reply on a thread: rebuild now instead of after the batch window.
            // A full rebuild recomputes from the cache, so one running beside the batched one
            // commits a complete list either way.
            if (!isActive()) return
            viewModelScope.launch(Dispatchers.IO) { refreshSuspended() }
        } else {
            // Refresh Everything
            invalidateData()
        }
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

/** How long a feed whose list was switched waits for its build before starting one itself. */
private const val KEY_CHANGE_BUILD_FALLBACK_MS = 2_000L
