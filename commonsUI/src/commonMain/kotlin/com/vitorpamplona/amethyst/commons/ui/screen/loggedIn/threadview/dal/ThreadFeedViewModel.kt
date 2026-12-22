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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.threadview.dal

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.CreationExtras
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.threadview.ThreadJumpHit
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.threadview.ThreadJumpTarget
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.threadview.ThreadSortMode
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.threadview.ThreadTransformResult
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.threadview.ThreadViewState
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.threadview.ThreadViewTab
import com.vitorpamplona.amethyst.commons.viewmodels.thread.LevelFeedViewModel
import com.vitorpamplona.amethyst.commons.viewmodels.thread.ThreadFeedFilter
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.reflect.KClass

data class ThreadScrollCommand(
    val targetNoteId: HexKey?,
    val targetIndex: Int?,
    val offsetPx: Int = 0,
    val expandAncestors: Set<HexKey> = emptySet(),
    val seq: Long = 0L,
)

class ThreadFeedViewModel(
    account: Account,
    noteId: String,
) : LevelFeedViewModel(ThreadFeedFilter(account, noteId, LocalCache), LocalCache) {
    private val _viewState = MutableStateFlow(ThreadViewState())
    val viewState: StateFlow<ThreadViewState> = _viewState.asStateFlow()

    private val _transform = MutableStateFlow<ThreadTransformResult?>(null)
    val transform: StateFlow<ThreadTransformResult?> = _transform.asStateFlow()

    private val _visibleItems = MutableStateFlow<List<Note>>(emptyList())
    val visibleItems: StateFlow<List<Note>> = _visibleItems.asStateFlow()

    private val _scrollCommand = MutableStateFlow<ThreadScrollCommand?>(null)
    val scrollCommand: StateFlow<ThreadScrollCommand?> = _scrollCommand.asStateFlow()

    private val lastOpenedByRoot = mutableMapOf<String, Long?>()
    private val snapshottedRoots = mutableSetOf<String>()
    private val _lastOpenedTimestamp = MutableStateFlow<Long?>(null)
    val lastOpenedTimestamp: StateFlow<Long?> = _lastOpenedTimestamp.asStateFlow()

    private val _unreadSnapshotReady = MutableStateFlow(false)
    val unreadSnapshotReady: StateFlow<Boolean> = _unreadSnapshotReady.asStateFlow()

    private val _focusSearchSeq = MutableStateFlow(0L)
    val focusSearchSeq: StateFlow<Long> = _focusSearchSeq.asStateFlow()

    private var commandSeq = 0L
    private var previousJumpModeBeforeSearch: ThreadJumpTarget = ThreadJumpTarget.OP
    private var currentJumpNoteId: HexKey? = null

    init {
        // The tapped note is in the cache: open on it while the rest of the thread is assembled.
        LocalCache.getNoteIfExists(noteId)?.takeIf { it.event != null }?.let { feedState.seed(listOf(it)) }
    }

    fun hasSnapshottedRoot(key: String): Boolean = key in snapshottedRoots

    fun recordUnreadSnapshot(
        key: String,
        previousTimestamp: Long?,
    ) {
        snapshottedRoots.add(key)
        lastOpenedByRoot[key] = previousTimestamp
        _lastOpenedTimestamp.value = previousTimestamp
        _unreadSnapshotReady.value = true
    }

    fun restoreUnreadSnapshot(key: String) {
        if (key in snapshottedRoots) {
            _lastOpenedTimestamp.value = lastOpenedByRoot[key]
            _unreadSnapshotReady.value = true
        }
    }

    fun publishVisibleItems(items: List<Note>) {
        if (_visibleItems.value !== items) {
            _visibleItems.value = items
        }
    }

    fun publishTransform(result: ThreadTransformResult) {
        _transform.value = result
        val hits = result.jumpHits
        if (hits.isEmpty()) {
            currentJumpNoteId = null
            _viewState.update { if (it.currentJumpIndex != 0) it.copy(currentJumpIndex = 0) else it }
            return
        }
        val pinnedId = currentJumpNoteId
        val resolvedIndex =
            if (pinnedId != null) {
                hits.indexOfFirst { it.note.idHex == pinnedId }
            } else {
                -1
            }
        if (resolvedIndex >= 0) {
            _viewState.update { if (it.currentJumpIndex != resolvedIndex) it.copy(currentJumpIndex = resolvedIndex) else it }
        } else {
            val clamped = _viewState.value.currentJumpIndex.coerceIn(0, hits.lastIndex)
            currentJumpNoteId = hits[clamped].note.idHex
            _viewState.update { if (it.currentJumpIndex != clamped) it.copy(currentJumpIndex = clamped) else it }
        }
    }

    fun setFilterExpanded(expanded: Boolean) {
        _viewState.update { if (it.filterExpanded == expanded) it else it.copy(filterExpanded = expanded) }
    }

    fun toggleFilterPanel() {
        _viewState.update { it.copy(filterExpanded = !it.filterExpanded) }
    }

    fun openSearch() {
        userHasScrolled.value = true
        _viewState.update { it.copy(filterExpanded = true) }
        _focusSearchSeq.value++
    }

    fun setTab(tab: ThreadViewTab) {
        userHasScrolled.value = true
        currentJumpNoteId = null
        _viewState.update { it.copy(tab = tab, currentJumpIndex = 0) }
    }

    fun setSortMode(mode: ThreadSortMode) {
        userHasScrolled.value = true
        currentJumpNoteId = null
        _viewState.update { it.copy(sortMode = mode, currentJumpIndex = 0) }
    }

    fun setAscending(ascending: Boolean) {
        userHasScrolled.value = true
        currentJumpNoteId = null
        _viewState.update { it.copy(ascending = ascending, currentJumpIndex = 0) }
    }

    fun toggleRecursiveSort() {
        userHasScrolled.value = true
        currentJumpNoteId = null
        _viewState.update { it.copy(recursiveSort = !it.recursiveSort, currentJumpIndex = 0) }
    }

    fun toggleTopLevelOnly() {
        userHasScrolled.value = true
        currentJumpNoteId = null
        _viewState.update { it.copy(topLevelOnly = !it.topLevelOnly, unrollOp = false, currentJumpIndex = 0) }
    }

    fun toggleFollowingOnly() {
        userHasScrolled.value = true
        currentJumpNoteId = null
        _viewState.update { it.copy(followingOnly = !it.followingOnly, currentJumpIndex = 0) }
    }

    fun toggleUnreadOnly() {
        userHasScrolled.value = true
        currentJumpNoteId = null
        _viewState.update { it.copy(unreadOnly = !it.unreadOnly, currentJumpIndex = 0) }
    }

    fun toggleUnrollOp() {
        userHasScrolled.value = true
        currentJumpNoteId = null
        _viewState.update { it.copy(unrollOp = !it.unrollOp, topLevelOnly = false, currentJumpIndex = 0) }
    }

    fun setJumpMode(target: ThreadJumpTarget) {
        userHasScrolled.value = true
        currentJumpNoteId = null
        _viewState.update { state ->
            val clearSearch = target != ThreadJumpTarget.SEARCH
            if (target != ThreadJumpTarget.SEARCH) previousJumpModeBeforeSearch = target
            state.copy(
                jumpMode = target,
                searchQuery = if (clearSearch) "" else state.searchQuery,
                currentJumpIndex = 0,
            )
        }
    }

    fun dismissJumpBar() {
        currentJumpNoteId = null
        _viewState.update { state ->
            state.copy(
                jumpMode = ThreadJumpTarget.NONE,
                searchQuery = "",
                currentJumpIndex = 0,
            )
        }
    }

    fun setSearchQuery(query: String) {
        userHasScrolled.value = true
        currentJumpNoteId = null
        _viewState.update { state ->
            when {
                query.isNotBlank() -> {
                    if (state.jumpMode != ThreadJumpTarget.SEARCH) {
                        previousJumpModeBeforeSearch = state.jumpMode
                    }
                    state.copy(
                        searchQuery = query,
                        jumpMode = ThreadJumpTarget.SEARCH,
                        currentJumpIndex = 0,
                    )
                }

                state.jumpMode == ThreadJumpTarget.SEARCH -> {
                    state.copy(
                        searchQuery = "",
                        jumpMode = previousJumpModeBeforeSearch,
                        currentJumpIndex = 0,
                    )
                }

                else -> {
                    state.copy(searchQuery = "", currentJumpIndex = 0)
                }
            }
        }
    }

    fun resetFilters() {
        userHasScrolled.value = true
        currentJumpNoteId = null
        _viewState.update {
            ThreadViewState(
                jumpMode = if (it.jumpMode == ThreadJumpTarget.SEARCH) ThreadJumpTarget.OP else it.jumpMode,
                filterExpanded = it.filterExpanded,
            )
        }
    }

    fun stepJump(delta: Int) {
        val hits = _transform.value?.jumpHits ?: return
        if (hits.isEmpty()) return
        userHasScrolled.value = true
        val current = _viewState.value.currentJumpIndex.coerceIn(0, hits.lastIndex)
        val next = (current + delta + hits.size) % hits.size
        currentJumpNoteId = hits[next].note.idHex
        _viewState.update { it.copy(currentJumpIndex = next) }
        scrollToHit(hits[next])
    }

    private fun scrollToHit(hit: ThreadJumpHit) {
        _scrollCommand.value =
            ThreadScrollCommand(
                targetNoteId = hit.note.idHex,
                targetIndex = null,
                offsetPx = 0,
                expandAncestors = hit.ancestorIdsToExpand,
                seq = ++commandSeq,
            )
    }

    fun scrollToIndex(
        index: Int,
        offsetPx: Int = 0,
        targetNoteId: HexKey? = null,
    ) {
        userHasScrolled.value = true
        _scrollCommand.value =
            ThreadScrollCommand(
                targetNoteId = targetNoteId,
                targetIndex = index,
                offsetPx = offsetPx,
                seq = ++commandSeq,
            )
    }

    fun expandBranchFromTopLevel(noteId: HexKey) {
        userHasScrolled.value = true
        _viewState.update { it.copy(topLevelOnly = false) }
        _scrollCommand.value =
            ThreadScrollCommand(
                targetNoteId = noteId,
                targetIndex = null,
                offsetPx = 0,
                seq = ++commandSeq,
            )
    }

    fun clearScrollCommand(seq: Long) {
        if (_scrollCommand.value?.seq == seq) {
            _scrollCommand.value = null
        }
    }

    class Factory(
        val account: Account,
        val noteId: String,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(
            modelClass: KClass<T>,
            extras: CreationExtras,
        ): T = ThreadFeedViewModel(account, noteId) as T
    }
}
