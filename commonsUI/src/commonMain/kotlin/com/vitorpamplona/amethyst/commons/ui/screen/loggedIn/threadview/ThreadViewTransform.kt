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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.threadview

import androidx.compose.runtime.Immutable
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.wot.network.TrustVerdicts
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip18Reposts.GenericRepostEvent
import com.vitorpamplona.quartz.nip18Reposts.RepostEvent
import com.vitorpamplona.quartz.nip34Git.issue.GitIssueEvent
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.utils.BigDecimal
import com.vitorpamplona.quartz.utils.compareToValue

enum class ThreadSortMode {
    DEFAULT,
    WOT,
    ZAPS,
    REPLIES,
    REPOSTS,
    REACTIONS,
}

enum class ThreadJumpTarget {
    NONE,
    OP,
    TP,
    YOU,
    SEARCH,
}

enum class ThreadViewTab {
    REPLIES,
    QUOTES,
}

enum class ThreadRole {
    NONE,
    OP,
    TP,
    OP_AND_TP,
}

enum class ThreadFabStep {
    CURRENT_REPLY_TOP,
    THREAD_TOP,
    TP,
    OP,
}

@Immutable
data class ThreadItemMeta(
    val role: ThreadRole = ThreadRole.NONE,
    val isOwn: Boolean = false,
    val isUnread: Boolean = false,
    val unrollMode: Boolean = false,
    val hiddenChildCount: Int = 0,
    val showOpBadge: Boolean = true,
    val showTpBadge: Boolean = true,
    val showYouBadge: Boolean = true,
    val highlightQuery: String = "",
) {
    val showOpPill: Boolean
        get() = showOpBadge && (role == ThreadRole.OP || role == ThreadRole.OP_AND_TP)

    val showTpPill: Boolean
        get() = showTpBadge && (role == ThreadRole.TP || role == ThreadRole.OP_AND_TP)

    val showYouPill: Boolean
        get() = showYouBadge && isOwn

    val hasVisibleBadge: Boolean
        get() = showOpPill || showTpPill || showYouPill
}

@Immutable
data class ThreadViewState(
    val tab: ThreadViewTab = ThreadViewTab.REPLIES,
    val sortMode: ThreadSortMode = ThreadSortMode.DEFAULT,
    val ascending: Boolean = false,
    val recursiveSort: Boolean = false,
    val topLevelOnly: Boolean = false,
    val followingOnly: Boolean = false,
    val unreadOnly: Boolean = false,
    val unrollOp: Boolean = false,
    val jumpMode: ThreadJumpTarget = ThreadJumpTarget.OP,
    val searchQuery: String = "",
    val currentJumpIndex: Int = 0,
    val filterExpanded: Boolean = false,
) {
    /** Drives the active-filter dot on the top-bar filter icon (default OP mini-bar doesn't light it). */
    val hasActiveFilterOrSort: Boolean
        get() =
            tab != ThreadViewTab.REPLIES ||
                sortMode != ThreadSortMode.DEFAULT ||
                ascending ||
                recursiveSort ||
                topLevelOnly ||
                followingOnly ||
                unreadOnly ||
                unrollOp ||
                searchQuery.isNotBlank()
}

data class ThreadJumpHit(
    val note: Note,
    val ancestorIdsToExpand: Set<HexKey>,
)

data class ThreadTransformResult(
    val items: List<Note>,
    val levels: Map<Note, Int>,
    val roleById: Map<HexKey, ThreadRole>,
    val unreadIds: Set<HexKey>,
    val opChainIds: Set<HexKey>,
    val jumpHits: List<ThreadJumpHit>,
    val quoteCount: Int,
    val unreadCount: Int,
    val hiddenSubtreeCounts: Map<HexKey, Int>,
    val isGitThread: Boolean,
    val rootAuthor: HexKey?,
    val tpAuthor: HexKey?,
)

private class TreeNode(
    val note: Note,
    val level: Int,
    val parent: TreeNode?,
    val children: MutableList<TreeNode> = mutableListOf(),
    var subtreeCount: Int = 0,
    var inOpChain: Boolean = false,
)

fun effectiveAuthorPubkey(
    note: Note,
    zapSenderLookup: (Note) -> HexKey? = { null },
): HexKey? =
    if (note.event is ZapReceiptEvent) {
        zapSenderLookup(note) ?: note.author?.pubkeyHex
    } else {
        note.author?.pubkeyHex
    }

internal fun computeThreadTransform(
    rawThread: List<Note>,
    levels: Map<Note, Int>,
    focusedNoteId: HexKey,
    mePubkey: HexKey,
    follows: Set<HexKey>,
    verdicts: TrustVerdicts?,
    lastOpenedTimestamp: Long?,
    state: ThreadViewState,
    pinSelfChain: Boolean,
    hiddenNotes: Set<Note> = emptySet(),
    isQuoteHidden: (Note) -> Boolean = { it in hiddenNotes },
    hiddenPlaceholders: Set<HexKey> = emptySet(),
    zapSenderLookup: (Note) -> HexKey? = { null },
    contentLookup: (Note) -> String? = { it.event?.content },
): ThreadTransformResult {
    val root = rawThread.firstOrNull()
    if (root == null) {
        return ThreadTransformResult(
            items = emptyList(),
            levels = emptyMap(),
            roleById = emptyMap(),
            unreadIds = emptySet(),
            opChainIds = emptySet(),
            jumpHits = emptyList(),
            quoteCount = 0,
            unreadCount = 0,
            hiddenSubtreeCounts = emptyMap(),
            isGitThread = false,
            rootAuthor = null,
            tpAuthor = null,
        )
    }

    val isGitThread =
        root.event.let {
            it is GitIssueEvent || it is GitPatchEvent || it is GitPullRequestEvent
        }
    val focusedNote = rawThread.firstOrNull { it.idHex == focusedNoteId }
    val rootAuthor = effectiveAuthorPubkey(root, zapSenderLookup)
    val tpAuthor = focusedNote?.let { effectiveAuthorPubkey(it, zapSenderLookup) }

    // Quotes are pulled from note.boosts (which EventCache.addQuoteBoosts populates with q-tag notes).
    val allQuotes = collectQuotes(rawThread, root, focusedNote, isQuoteHidden)

    val rootNode = buildTree(rawThread, levels)
    computeSubtreeCounts(rootNode)
    val opChainIds = HashSet<HexKey>()
    if (rootAuthor != null) {
        markOpChain(rootNode, rootAuthor, zapSenderLookup, opChainIds)
    }

    val unreadIds = HashSet<HexKey>()
    if (lastOpenedTimestamp != null) {
        rawThread.forEachIndexed { index, note ->
            if (index == 0) return@forEachIndexed
            val ts = note.createdAt() ?: return@forEachIndexed
            val author = effectiveAuthorPubkey(note, zapSenderLookup)
            if (ts > lastOpenedTimestamp && author != mePubkey && note.idHex !in hiddenPlaceholders) {
                unreadIds.add(note.idHex)
            }
        }
        allQuotes.forEach { note ->
            val ts = note.createdAt() ?: return@forEach
            val author = effectiveAuthorPubkey(note, zapSenderLookup)
            if (ts > lastOpenedTimestamp && author != mePubkey) {
                unreadIds.add(note.idHex)
            }
        }
    }

    val replyUnreadCount = rawThread.count { it.idHex in unreadIds }
    val roleById = HashMap<HexKey, ThreadRole>(rawThread.size + allQuotes.size)

    fun assignRole(note: Note) {
        val author = effectiveAuthorPubkey(note, zapSenderLookup) ?: return
        val isOp = author == rootAuthor
        val isTp = author == tpAuthor
        val role =
            when {
                isOp && isTp -> ThreadRole.OP_AND_TP
                isOp -> ThreadRole.OP
                isTp -> ThreadRole.TP
                else -> ThreadRole.NONE
            }
        if (role != ThreadRole.NONE) roleById[note.idHex] = role
    }
    rawThread.forEach(::assignRole)
    allQuotes.forEach(::assignRole)

    val normalizedQuery = state.searchQuery.trim().lowercase()

    fun matchesSearch(note: Note): Boolean {
        if (normalizedQuery.isEmpty()) return false
        val body = contentLookup(note) ?: note.event?.content
        if (body != null && body.lowercase().contains(normalizedQuery)) return true
        val author = note.author
        if (author != null) {
            if (author
                    .metadataOrNull()
                    ?.bestName()
                    ?.lowercase()
                    ?.contains(normalizedQuery) == true
            ) {
                return true
            }
            if (author
                    .metadataOrNull()
                    ?.nip05()
                    ?.lowercase()
                    ?.contains(normalizedQuery) == true
            ) {
                return true
            }
            if (author.pubkeyDisplayHex().lowercase().contains(normalizedQuery)) return true
        }
        return false
    }

    if (state.tab == ThreadViewTab.QUOTES) {
        val filteredQuotes =
            allQuotes.filter { note ->
                val author = effectiveAuthorPubkey(note, zapSenderLookup)
                val passFollowing = !state.followingOnly || author == mePubkey || author == rootAuthor || (author != null && author in follows)
                val passUnread = !state.unreadOnly || note.idHex in unreadIds
                passFollowing && passUnread
            }
        val sortedQuotes = sortFlatNotes(filteredQuotes, state.sortMode, state.ascending, verdicts, zapSenderLookup)
        val outLevels = sortedQuotes.associateWith { 0 }
        val hits =
            computeJumpHits(
                nodes = sortedQuotes.map { it to emptySet<HexKey>() },
                jumpMode = state.jumpMode,
                rootAuthor = rootAuthor,
                tpAuthor = tpAuthor,
                mePubkey = mePubkey,
                hiddenPlaceholders = emptySet(),
                zapSenderLookup = zapSenderLookup,
                matchesSearch = ::matchesSearch,
            )
        return ThreadTransformResult(
            items = sortedQuotes,
            levels = outLevels,
            roleById = roleById,
            unreadIds = unreadIds,
            opChainIds = opChainIds,
            jumpHits = hits,
            quoteCount = allQuotes.size,
            unreadCount = replyUnreadCount,
            hiddenSubtreeCounts = emptyMap(),
            isGitThread = isGitThread,
            rootAuthor = rootAuthor,
            tpAuthor = tpAuthor,
        )
    }

    // Apply sort on the tree (leaves ThreadFeedFilter untouched for CLI and other callers).
    val applyPinSelf = pinSelfChain && !isGitThread
    if (state.sortMode != ThreadSortMode.DEFAULT || !isGitThread) {
        sortTree(
            node = rootNode,
            sortMode = state.sortMode,
            ascending = state.ascending,
            recursive = state.recursiveSort,
            pinSelfChain = applyPinSelf,
            verdicts = verdicts,
            zapSenderLookup = zapSenderLookup,
            isRoot = true,
        )
    }

    val focusedKeep = focusedAncestors(rootNode, focusedNoteId)
    val keepNodes = HashSet<TreeNode>()
    keepNodes.add(rootNode)

    when {
        state.unrollOp -> {
            collectOpChain(rootNode, keepNodes)
        }

        else -> {
            if (state.followingOnly || state.unreadOnly) {
                markMatchingWithAncestors(rootNode, keepNodes) { node ->
                    if (node === rootNode || node.note.idHex in focusedKeep) return@markMatchingWithAncestors true
                    val author = effectiveAuthorPubkey(node.note, zapSenderLookup)
                    val passFollowing =
                        !state.followingOnly ||
                            author == mePubkey ||
                            author == rootAuthor ||
                            (author != null && author in follows)
                    val passUnread = !state.unreadOnly || node.note.idHex in unreadIds
                    passFollowing && passUnread
                }
            } else {
                collectAll(rootNode, keepNodes)
            }
        }
    }

    val hiddenSubtreeCounts = HashMap<HexKey, Int>()
    val flattened = ArrayList<TreeNode>(keepNodes.size)
    flattenTree(
        node = rootNode,
        keepNodes = keepNodes,
        topLevelOnly = state.topLevelOnly && !state.unrollOp,
        focusedKeep = focusedKeep,
        out = flattened,
        hiddenSubtreeCounts = hiddenSubtreeCounts,
    )

    val outItems = ArrayList<Note>(flattened.size)
    val outLevels = HashMap<Note, Int>(flattened.size)
    val ancestorsByNote = HashMap<HexKey, Set<HexKey>>(flattened.size)
    flattened.forEach { node ->
        outItems.add(node.note)
        outLevels[node.note] = if (state.unrollOp) 0 else node.level
        val ancestors = HashSet<HexKey>()
        var p = node.parent
        while (p != null) {
            ancestors.add(p.note.idHex)
            p = p.parent
        }
        ancestorsByNote[node.note.idHex] = ancestors
    }

    val hits =
        computeJumpHits(
            nodes = outItems.map { it to (ancestorsByNote[it.idHex] ?: emptySet()) },
            jumpMode = state.jumpMode,
            rootAuthor = rootAuthor,
            tpAuthor = tpAuthor,
            mePubkey = mePubkey,
            hiddenPlaceholders = hiddenPlaceholders,
            zapSenderLookup = zapSenderLookup,
            matchesSearch = ::matchesSearch,
        )

    return ThreadTransformResult(
        items = outItems,
        levels = outLevels,
        roleById = roleById,
        unreadIds = unreadIds,
        opChainIds = opChainIds,
        jumpHits = hits,
        quoteCount = allQuotes.size,
        unreadCount = replyUnreadCount,
        hiddenSubtreeCounts = hiddenSubtreeCounts,
        isGitThread = isGitThread,
        rootAuthor = rootAuthor,
        tpAuthor = tpAuthor,
    )
}

private fun collectQuotes(
    rawThread: List<Note>,
    root: Note,
    focusedNote: Note?,
    isQuoteHidden: (Note) -> Boolean,
): List<Note> {
    val seen = LinkedHashMap<HexKey, Note>()

    fun addFrom(target: Note) {
        target.boosts.forEach { boost ->
            val ev = boost.event ?: return@forEach
            if (ev is RepostEvent || ev is GenericRepostEvent) return@forEach
            if (isQuoteHidden(boost)) return@forEach
            if (boost.idHex !in seen) seen[boost.idHex] = boost
        }
    }
    if (focusedNote != null && focusedNote !== root) addFrom(focusedNote)
    addFrom(root)
    rawThread.forEach { note ->
        if (note !== root && note !== focusedNote) addFrom(note)
    }
    return seen.values.toList()
}

private fun buildTree(
    rawThread: List<Note>,
    levels: Map<Note, Int>,
): TreeNode {
    val root = TreeNode(rawThread[0], 0, parent = null)
    val stack = ArrayDeque<TreeNode>()
    stack.addLast(root)
    for (i in 1 until rawThread.size) {
        val note = rawThread[i]
        // Non-root notes whose async level hasn't arrived yet clamp to 1 so they never split the root.
        val level = (levels[note] ?: 1).coerceAtLeast(1)
        while (stack.size > 1 && stack.last().level >= level) {
            stack.removeLast()
        }
        val parent = stack.last()
        val node = TreeNode(note, level, parent = parent)
        parent.children.add(node)
        stack.addLast(node)
    }
    return root
}

private fun computeSubtreeCounts(node: TreeNode): Int {
    var total = 0
    node.children.forEach { child ->
        total += 1 + computeSubtreeCounts(child)
    }
    node.subtreeCount = total
    return total
}

private fun markOpChain(
    node: TreeNode,
    rootAuthor: HexKey,
    zapSenderLookup: (Note) -> HexKey?,
    out: MutableSet<HexKey>,
) {
    val isRoot = node.parent == null
    if (!isRoot) {
        val author = effectiveAuthorPubkey(node.note, zapSenderLookup)
        if (author != rootAuthor) return
        node.inOpChain = true
        out.add(node.note.idHex)
    } else {
        node.inOpChain = true
        out.add(node.note.idHex)
    }
    node.children.forEach { markOpChain(it, rootAuthor, zapSenderLookup, out) }
}

private fun sortTree(
    node: TreeNode,
    sortMode: ThreadSortMode,
    ascending: Boolean,
    recursive: Boolean,
    pinSelfChain: Boolean,
    verdicts: TrustVerdicts?,
    zapSenderLookup: (Note) -> HexKey?,
    isRoot: Boolean,
) {
    if (node.children.size > 1 && (isRoot || recursive)) {
        val pinned = if (pinSelfChain) node.children.filter { it.inOpChain } else emptyList()
        val rest = if (pinSelfChain) node.children.filterNot { it.inOpChain } else node.children.toList()
        val sortedPinned = pinned.sortedWith(compareBy<TreeNode> { it.note.createdAt() ?: Long.MAX_VALUE }.thenBy { it.note.idHex })
        // Preserve ThreadFeedFilter's relevance order (me, follows, strangers) in DEFAULT desc when pinning is on.
        val sortedRest =
            if (sortMode == ThreadSortMode.DEFAULT && !ascending && pinSelfChain) {
                rest
            } else {
                rest.sortedWith(nodeComparator(sortMode, ascending, verdicts, zapSenderLookup))
            }
        node.children.clear()
        node.children.addAll(sortedPinned)
        node.children.addAll(sortedRest)
    }
    if (recursive) {
        node.children.forEach {
            sortTree(it, sortMode, ascending, true, pinSelfChain, verdicts, zapSenderLookup, isRoot = false)
        }
    }
}

private fun nodeComparator(
    sortMode: ThreadSortMode,
    ascending: Boolean,
    verdicts: TrustVerdicts?,
    zapSenderLookup: (Note) -> HexKey?,
): Comparator<TreeNode> {
    val noteCmp = noteMetricComparator<TreeNode>(sortMode, ascending, verdicts, zapSenderLookup) { it.note }
    return if (sortMode == ThreadSortMode.REPLIES) {
        Comparator { a, b ->
            val countA = maxOf(a.subtreeCount, a.note.replies.size)
            val countB = maxOf(b.subtreeCount, b.note.replies.size)
            val cmp = if (ascending) countA.compareTo(countB) else countB.compareTo(countA)
            if (cmp != 0) cmp else tieBreak(a.note, b.note)
        }
    } else {
        noteCmp
    }
}

private fun sortFlatNotes(
    notes: List<Note>,
    sortMode: ThreadSortMode,
    ascending: Boolean,
    verdicts: TrustVerdicts?,
    zapSenderLookup: (Note) -> HexKey?,
): List<Note> = notes.sortedWith(noteMetricComparator(sortMode, ascending, verdicts, zapSenderLookup) { it })

private fun <T> noteMetricComparator(
    sortMode: ThreadSortMode,
    ascending: Boolean,
    verdicts: TrustVerdicts?,
    zapSenderLookup: (Note) -> HexKey?,
    noteOf: (T) -> Note,
): Comparator<T> =
    Comparator { a, b ->
        val na = noteOf(a)
        val nb = noteOf(b)
        val cmp =
            when (sortMode) {
                ThreadSortMode.DEFAULT -> {
                    val ta = na.createdAt() ?: 0L
                    val tb = nb.createdAt() ?: 0L
                    if (ascending) ta.compareTo(tb) else tb.compareTo(ta)
                }

                ThreadSortMode.WOT -> {
                    val ra = effectiveAuthorPubkey(na, zapSenderLookup)?.let { verdicts?.rankOf(it) }
                    val rb = effectiveAuthorPubkey(nb, zapSenderLookup)?.let { verdicts?.rankOf(it) }
                    // Null (unknown/no network) ranks always sort last in both directions.
                    when {
                        ra == null && rb == null -> 0
                        ra == null -> 1
                        rb == null -> -1
                        ascending -> ra.compareTo(rb)
                        else -> rb.compareTo(ra)
                    }
                }

                ThreadSortMode.ZAPS -> {
                    val za: BigDecimal = na.zapsAmount
                    val zb: BigDecimal = nb.zapsAmount
                    if (ascending) za.compareToValue(zb) else zb.compareToValue(za)
                }

                ThreadSortMode.REPLIES -> {
                    val ra = na.replies.size
                    val rb = nb.replies.size
                    if (ascending) ra.compareTo(rb) else rb.compareTo(ra)
                }

                ThreadSortMode.REPOSTS -> {
                    val ra = na.boosts.size
                    val rb = nb.boosts.size
                    if (ascending) ra.compareTo(rb) else rb.compareTo(ra)
                }

                ThreadSortMode.REACTIONS -> {
                    val ra = na.countReactions()
                    val rb = nb.countReactions()
                    if (ascending) ra.compareTo(rb) else rb.compareTo(ra)
                }
            }
        if (cmp != 0) cmp else tieBreak(na, nb)
    }

private fun tieBreak(
    a: Note,
    b: Note,
): Int {
    val ta = a.createdAt() ?: 0L
    val tb = b.createdAt() ?: 0L
    val timeCmp = tb.compareTo(ta)
    return if (timeCmp != 0) timeCmp else a.idHex.compareTo(b.idHex)
}

private fun focusedAncestors(
    root: TreeNode,
    focusedNoteId: HexKey,
): Set<HexKey> {
    val result = HashSet<HexKey>()

    fun dfs(node: TreeNode): Boolean {
        val foundHere = node.note.idHex == focusedNoteId
        var foundBelow = false
        node.children.forEach { if (dfs(it)) foundBelow = true }
        if (foundHere || foundBelow) {
            result.add(node.note.idHex)
            return true
        }
        return false
    }
    dfs(root)
    return result
}

private fun collectOpChain(
    node: TreeNode,
    out: MutableSet<TreeNode>,
) {
    if (!node.inOpChain) return
    out.add(node)
    node.children.forEach { collectOpChain(it, out) }
}

private fun collectAll(
    node: TreeNode,
    out: MutableSet<TreeNode>,
) {
    out.add(node)
    node.children.forEach { collectAll(it, out) }
}

private fun markMatchingWithAncestors(
    node: TreeNode,
    out: MutableSet<TreeNode>,
    predicate: (TreeNode) -> Boolean,
): Boolean {
    var keep = predicate(node)
    node.children.forEach { child ->
        if (markMatchingWithAncestors(child, out, predicate)) keep = true
    }
    if (keep) out.add(node)
    return keep
}

private fun flattenTree(
    node: TreeNode,
    keepNodes: Set<TreeNode>,
    topLevelOnly: Boolean,
    focusedKeep: Set<HexKey>,
    out: MutableList<TreeNode>,
    hiddenSubtreeCounts: MutableMap<HexKey, Int>,
) {
    if (node !in keepNodes) return
    out.add(node)
    val hideChildren = topLevelOnly && node.level >= 1 && node.note.idHex !in focusedKeep
    if (hideChildren) {
        val hiddenCount = countKeptDescendants(node, keepNodes)
        if (hiddenCount > 0) {
            hiddenSubtreeCounts[node.note.idHex] = hiddenCount
        }
        return
    }
    node.children.forEach { child ->
        flattenTree(child, keepNodes, topLevelOnly, focusedKeep, out, hiddenSubtreeCounts)
    }
}

private fun countKeptDescendants(
    node: TreeNode,
    keepNodes: Set<TreeNode>,
): Int {
    var count = 0
    node.children.forEach { child ->
        if (child in keepNodes) {
            count += 1 + countKeptDescendants(child, keepNodes)
        }
    }
    return count
}

private fun computeJumpHits(
    nodes: List<Pair<Note, Set<HexKey>>>,
    jumpMode: ThreadJumpTarget,
    rootAuthor: HexKey?,
    tpAuthor: HexKey?,
    mePubkey: HexKey,
    hiddenPlaceholders: Set<HexKey>,
    zapSenderLookup: (Note) -> HexKey?,
    matchesSearch: (Note) -> Boolean,
): List<ThreadJumpHit> {
    if (jumpMode == ThreadJumpTarget.NONE) return emptyList()
    return nodes.mapNotNull { (note, ancestors) ->
        if (note.idHex in hiddenPlaceholders) return@mapNotNull null
        val match =
            when (jumpMode) {
                ThreadJumpTarget.NONE -> false
                ThreadJumpTarget.OP -> rootAuthor != null && effectiveAuthorPubkey(note, zapSenderLookup) == rootAuthor
                ThreadJumpTarget.TP -> tpAuthor != null && effectiveAuthorPubkey(note, zapSenderLookup) == tpAuthor
                ThreadJumpTarget.YOU -> effectiveAuthorPubkey(note, zapSenderLookup) == mePubkey
                ThreadJumpTarget.SEARCH -> matchesSearch(note)
            }
        if (match) ThreadJumpHit(note, ancestors) else null
    }
}

/**
 * Computes the next upward progressive target for a single FAB tap so users never have to guess
 * whether TP or OP is higher: Current Reply Top -> Branch Top (level 1) -> TP -> OP.
 */
internal fun nextProgressiveTarget(
    firstVisibleIndex: Int,
    firstVisibleOffsetPx: Int,
    offsetThresholdPx: Int,
    threadTopIndex: Int?,
    focusedIndex: Int?,
): Pair<ThreadFabStep, Int>? {
    if (firstVisibleIndex <= 0 && firstVisibleOffsetPx <= 0) return null
    if (firstVisibleIndex > 0 && firstVisibleOffsetPx > offsetThresholdPx) {
        return ThreadFabStep.CURRENT_REPLY_TOP to firstVisibleIndex
    }
    val validThreadTop = threadTopIndex?.takeIf { it in 1 until firstVisibleIndex }
    val validFocused = focusedIndex?.takeIf { it in 1 until firstVisibleIndex }
    return when {
        validThreadTop != null && validFocused != null -> {
            if (validFocused >= validThreadTop) {
                ThreadFabStep.TP to validFocused
            } else {
                ThreadFabStep.THREAD_TOP to validThreadTop
            }
        }

        validFocused != null -> {
            ThreadFabStep.TP to validFocused
        }

        validThreadTop != null -> {
            ThreadFabStep.THREAD_TOP to validThreadTop
        }

        else -> {
            ThreadFabStep.OP to 0
        }
    }
}

/** Finds the nearest level-1 reply heading the branch that contains [currentIndex]. */
internal fun findThreadTopIndex(
    items: List<Note>,
    levels: Map<Note, Int>,
    currentIndex: Int,
): Int? {
    if (currentIndex <= 0 || currentIndex >= items.size) return null
    val currentLevel = levels[items[currentIndex]] ?: return null
    if (currentLevel <= 1) return null
    for (i in currentIndex - 1 downTo 1) {
        if ((levels[items[i]] ?: 1) == 1) return i
    }
    return null
}

/** Smooth fractional progress in 0..1 for the thread FAB ring, closing cleanly at bottom. */
internal fun computeThreadProgress(
    firstVisibleIndex: Int,
    firstVisibleOffsetPx: Int,
    firstVisibleItemSizePx: Int,
    visibleCount: Int,
    totalCount: Int,
    canScrollBackward: Boolean,
    canScrollForward: Boolean,
): Float {
    if (!canScrollBackward || totalCount <= 1) return 0f
    if (!canScrollForward) return 1f
    val fraction = if (firstVisibleItemSizePx > 0) (firstVisibleOffsetPx.toFloat() / firstVisibleItemSizePx).coerceIn(0f, 1f) else 0f
    val denominator = (totalCount - visibleCount.coerceAtLeast(1)).coerceAtLeast(1)
    return ((firstVisibleIndex + fraction) / denominator).coerceIn(0f, 1f)
}

/**
 * Case-insensitive match ranges in [text] for [query], merged so overlapping hits never double-tint.
 * When [matchTokens] is true (per-word rich text segments), multi-word queries also match individual
 * tokens of length >= 2 so phrase words highlight without painting single-letter noise.
 */
internal fun findHighlightRanges(
    text: String,
    query: String,
    matchTokens: Boolean = false,
): List<IntRange> {
    val trimmed = query.trim()
    if (text.isEmpty() || trimmed.isEmpty()) return emptyList()

    val matches = ArrayList<IntRange>()

    fun collectMatches(needle: String) {
        if (needle.isEmpty()) return
        var pos = 0
        while (pos < text.length) {
            val idx = text.indexOf(needle, startIndex = pos, ignoreCase = true)
            if (idx < 0) break
            val endExclusive = (idx + needle.length).coerceAtMost(text.length)
            if (endExclusive > idx) {
                matches.add(idx until endExclusive)
            }
            pos = idx + needle.length.coerceAtLeast(1)
        }
    }

    collectMatches(trimmed)
    if (matchTokens && trimmed.any { it.isWhitespace() }) {
        trimmed
            .split(Regex("\\s+"))
            .asSequence()
            .filter { it.length >= 2 }
            .distinctBy { it.lowercase() }
            .forEach(::collectMatches)
    }

    if (matches.size <= 1) return matches
    matches.sortBy { it.first }
    val merged = ArrayList<IntRange>(matches.size)
    var current = matches[0]
    for (i in 1 until matches.size) {
        val next = matches[i]
        if (next.first <= current.last + 1) {
            current = current.first..maxOf(current.last, next.last)
        } else {
            merged.add(current)
            current = next
        }
    }
    merged.add(current)
    return merged
}
