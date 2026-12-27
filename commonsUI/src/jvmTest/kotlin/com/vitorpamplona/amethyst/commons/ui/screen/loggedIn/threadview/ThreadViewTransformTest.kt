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

import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.UserContext
import com.vitorpamplona.amethyst.commons.wot.network.TrustNetwork
import com.vitorpamplona.amethyst.commons.wot.network.TrustVerdicts
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip18Reposts.RepostEvent
import com.vitorpamplona.quartz.nip85TrustedAssertions.users.index.TrustNetworkBuilder
import com.vitorpamplona.quartz.nip85TrustedAssertions.users.index.TrustNetworkHeader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ThreadViewTransformTest {
    private val context = UserContext { addr -> AddressableNote(addr) }

    private fun key(n: Int) = n.toString(16).padStart(64, '0')

    private val opPub = key(1)
    private val tpPub = key(2)
    private val mePub = key(3)
    private val followPub = key(4)
    private val strangerPub = key(5)

    private fun user(pub: String) = User(pub, context)

    private fun note(
        id: Int,
        authorPub: String,
        createdAt: Long,
        content: String = "note $id",
        zaps: Int = 0,
        reactions: Int = 0,
    ): Note {
        val idHex = key(1000 + id)
        val n = Note(idHex)
        n.author = user(authorPub)
        n.event =
            TextNoteEvent(
                id = idHex,
                pubKey = authorPub,
                createdAt = createdAt,
                tags = emptyArray(),
                content = content,
                sig = "",
            )
        if (zaps > 0) n.addBolt12Zap(Note(key(8000 + id)), "hash-$id", amountMillisats = zaps * 1_000L, cryptoVerified = true)
        if (reactions > 0) {
            repeat(reactions) { i ->
                n.addReaction(Note(key(9000 + id * 100 + i)))
            }
        }
        return n
    }

    @Test
    fun assignsOpTpCombinedAndOwnRoles() {
        val root = note(0, opPub, 10)
        val focused = note(1, tpPub, 20)
        val mine = note(2, mePub, 30)
        val thread = listOf(root, focused, mine)
        val levels = mapOf(root to 0, focused to 1, mine to 1)

        val split =
            computeThreadTransform(
                rawThread = thread,
                levels = levels,
                focusedNoteId = focused.idHex,
                mePubkey = mePub,
                follows = emptySet(),
                verdicts = null,
                lastOpenedTimestamp = null,
                state = ThreadViewState(),
                pinSelfChain = true,
            )
        assertEquals(ThreadRole.OP, split.roleById[root.idHex])
        assertEquals(ThreadRole.TP, split.roleById[focused.idHex])
        assertNull(split.roleById[mine.idHex])

        val combined =
            computeThreadTransform(
                rawThread = thread,
                levels = levels,
                focusedNoteId = root.idHex,
                mePubkey = mePub,
                follows = emptySet(),
                verdicts = null,
                lastOpenedTimestamp = null,
                state = ThreadViewState(),
                pinSelfChain = true,
            )
        assertEquals(ThreadRole.OP_AND_TP, combined.roleById[root.idHex])
        assertNull(combined.roleById[focused.idHex])
    }

    @Test
    fun branchingSelfThreadUnrollsOnlyContinuousOpChainAndKeepsReplyToOtherAnchored() {
        val root = note(0, opPub, 10)
        val opCont = note(1, opPub, 20)
        val other = note(2, followPub, 30)
        val opReplyToOther = note(3, opPub, 40)
        val thread = listOf(root, opCont, other, opReplyToOther)
        val levels = mapOf(root to 0, opCont to 1, other to 1, opReplyToOther to 2)

        val unrolled =
            computeThreadTransform(
                rawThread = thread,
                levels = levels,
                focusedNoteId = root.idHex,
                mePubkey = mePub,
                follows = setOf(followPub),
                verdicts = null,
                lastOpenedTimestamp = null,
                state = ThreadViewState(unrollOp = true),
                pinSelfChain = true,
            )
        assertEquals(listOf(root, opCont), unrolled.items)
        assertEquals(0, unrolled.levels[opCont])
        assertFalse(opReplyToOther.idHex in unrolled.opChainIds)
    }

    @Test
    fun sortsByZapsRespectingPinSelfChainAndRecursiveToggle() {
        val root = note(0, opPub, 10)
        val opCont = note(1, opPub, 15, zaps = 1)
        val low = note(2, followPub, 20, zaps = 5)
        val lowChildA = note(3, strangerPub, 21, zaps = 1)
        val lowChildB = note(4, strangerPub, 22, zaps = 99)
        val high = note(5, strangerPub, 30, zaps = 50)
        val thread = listOf(root, opCont, low, lowChildA, lowChildB, high)
        val levels = mapOf(root to 0, opCont to 1, low to 1, lowChildA to 2, lowChildB to 2, high to 1)

        val nonRecursive =
            computeThreadTransform(
                rawThread = thread,
                levels = levels,
                focusedNoteId = root.idHex,
                mePubkey = mePub,
                follows = setOf(followPub),
                verdicts = null,
                lastOpenedTimestamp = null,
                state = ThreadViewState(sortMode = ThreadSortMode.ZAPS, ascending = false, recursiveSort = false),
                pinSelfChain = true,
            )
        assertEquals(listOf(root, opCont, high, low, lowChildA, lowChildB), nonRecursive.items)

        val recursive =
            computeThreadTransform(
                rawThread = thread,
                levels = levels,
                focusedNoteId = root.idHex,
                mePubkey = mePub,
                follows = setOf(followPub),
                verdicts = null,
                lastOpenedTimestamp = null,
                state = ThreadViewState(sortMode = ThreadSortMode.ZAPS, ascending = false, recursiveSort = true),
                pinSelfChain = true,
            )
        assertEquals(listOf(root, opCont, high, low, lowChildB, lowChildA), recursive.items)
    }

    @Test
    fun defaultSortPinsOpChainAscendingAndUnpinsWhenDisabled() {
        val root = note(0, opPub, 10)
        val opSecond = note(1, opPub, 30)
        val opFirst = note(2, opPub, 20)
        val otherLatest = note(3, followPub, 50)
        val otherOlder = note(4, strangerPub, 15)
        val thread = listOf(root, opSecond, opFirst, otherLatest, otherOlder)
        val levels = mapOf(root to 0, opSecond to 1, opFirst to 1, otherLatest to 1, otherOlder to 1)

        val pinned =
            computeThreadTransform(
                rawThread = thread,
                levels = levels,
                focusedNoteId = root.idHex,
                mePubkey = mePub,
                follows = setOf(followPub),
                verdicts = null,
                lastOpenedTimestamp = null,
                state = ThreadViewState(sortMode = ThreadSortMode.DEFAULT),
                pinSelfChain = true,
            )
        assertEquals(listOf(root, opFirst, opSecond, otherLatest, otherOlder), pinned.items)

        val unpinned =
            computeThreadTransform(
                rawThread = thread,
                levels = levels,
                focusedNoteId = root.idHex,
                mePubkey = mePub,
                follows = setOf(followPub),
                verdicts = null,
                lastOpenedTimestamp = null,
                state = ThreadViewState(sortMode = ThreadSortMode.DEFAULT),
                pinSelfChain = false,
            )
        assertEquals(listOf(root, otherLatest, opSecond, opFirst, otherOlder), unpinned.items)
    }

    @Test
    fun topLevelOnlyKeepsFocusedNoteAndCountsHiddenDescendants() {
        val root = note(0, opPub, 10)
        val branchA = note(1, followPub, 20)
        val branchAChild = note(2, strangerPub, 25)
        val branchB = note(3, tpPub, 30)
        val branchBFocused = note(4, followPub, 35)
        val thread = listOf(root, branchA, branchAChild, branchB, branchBFocused)
        val levels = mapOf(root to 0, branchA to 1, branchAChild to 2, branchB to 1, branchBFocused to 2)

        val result =
            computeThreadTransform(
                rawThread = thread,
                levels = levels,
                focusedNoteId = branchBFocused.idHex,
                mePubkey = mePub,
                follows = setOf(followPub),
                verdicts = null,
                lastOpenedTimestamp = null,
                state = ThreadViewState(topLevelOnly = true),
                pinSelfChain = true,
            )
        assertEquals(listOf(root, branchA, branchB, branchBFocused), result.items)
        assertEquals(1, result.hiddenSubtreeCounts[branchA.idHex])
        assertNull(result.hiddenSubtreeCounts[branchB.idHex])
    }

    @Test
    fun unreadAndSearchExcludeOwnAndFirstVisitAndReportCollapsedAncestors() {
        val root = note(0, opPub, 10, content = "Root post")
        val oldReply = note(1, followPub, 20, content = "Old comment")
        val newReply = note(2, strangerPub, 200, content = "Fresh alpha needle")
        val myNewReply = note(3, mePub, 250, content = "My own fresh reply")
        val thread = listOf(root, oldReply, newReply, myNewReply)
        val levels = mapOf(root to 0, oldReply to 1, newReply to 2, myNewReply to 1)

        val firstVisit =
            computeThreadTransform(
                rawThread = thread,
                levels = levels,
                focusedNoteId = root.idHex,
                mePubkey = mePub,
                follows = setOf(followPub),
                verdicts = null,
                lastOpenedTimestamp = null,
                state = ThreadViewState(),
                pinSelfChain = true,
            )
        assertTrue(firstVisit.unreadIds.isEmpty())

        val revisit =
            computeThreadTransform(
                rawThread = thread,
                levels = levels,
                focusedNoteId = root.idHex,
                mePubkey = mePub,
                follows = setOf(followPub),
                verdicts = null,
                lastOpenedTimestamp = 100L,
                state = ThreadViewState(jumpMode = ThreadJumpTarget.SEARCH, searchQuery = "needle"),
                pinSelfChain = true,
            )
        assertEquals(setOf(newReply.idHex), revisit.unreadIds)
        assertEquals(1, revisit.jumpHits.size)
        assertEquals(newReply, revisit.jumpHits.single().note)
        assertEquals(setOf(root.idHex, oldReply.idHex), revisit.jumpHits.single().ancestorIdsToExpand)
    }

    @Test
    fun progressiveFabNeverSkipsCloserTpInsideBranch() {
        // Inside a branch headed at index 2, with focused TP at index 4, currently viewing index 6.
        assertEquals(
            ThreadFabStep.CURRENT_REPLY_TOP to 6,
            nextProgressiveTarget(firstVisibleIndex = 6, firstVisibleOffsetPx = 120, offsetThresholdPx = 24, threadTopIndex = 2, focusedIndex = 4),
        )
        assertEquals(
            ThreadFabStep.TP to 4,
            nextProgressiveTarget(firstVisibleIndex = 6, firstVisibleOffsetPx = 0, offsetThresholdPx = 24, threadTopIndex = 2, focusedIndex = 4),
        )
        assertEquals(
            ThreadFabStep.THREAD_TOP to 2,
            nextProgressiveTarget(firstVisibleIndex = 4, firstVisibleOffsetPx = 0, offsetThresholdPx = 24, threadTopIndex = 2, focusedIndex = 4),
        )
        assertEquals(
            ThreadFabStep.OP to 0,
            nextProgressiveTarget(firstVisibleIndex = 2, firstVisibleOffsetPx = 0, offsetThresholdPx = 24, threadTopIndex = null, focusedIndex = 4),
        )
        assertNull(
            nextProgressiveTarget(firstVisibleIndex = 0, firstVisibleOffsetPx = 0, offsetThresholdPx = 24, threadTopIndex = null, focusedIndex = 0),
        )
    }

    @Test
    fun quotesTabExcludesRepostsAndHiddenQuotesAndDeduplicates() {
        val root = note(0, opPub, 10)
        val focused = note(1, tpPub, 20)
        val intermediate = note(4, strangerPub, 25)
        val quote1 = note(2, followPub, 30, content = "Interesting take")
        val replyQuote = note(5, followPub, 35, content = "Quote of intermediate reply")
        val hiddenQuote = note(3, strangerPub, 40, content = "Muted take")
        val repostId = key(2005)
        val repost =
            Note(repostId).also {
                it.author = user(strangerPub)
                it.event = RepostEvent(id = repostId, pubKey = strangerPub, createdAt = 50, tags = emptyArray(), content = "", sig = "")
            }
        root.addBoost(quote1)
        root.addBoost(hiddenQuote)
        root.addBoost(repost)
        focused.addBoost(quote1)
        intermediate.addBoost(replyQuote)

        val result =
            computeThreadTransform(
                rawThread = listOf(root, focused, intermediate),
                levels = mapOf(root to 0, focused to 1, intermediate to 1),
                focusedNoteId = focused.idHex,
                mePubkey = mePub,
                follows = setOf(followPub),
                verdicts = null,
                lastOpenedTimestamp = null,
                state = ThreadViewState(tab = ThreadViewTab.QUOTES),
                pinSelfChain = true,
                isQuoteHidden = { it == hiddenQuote },
            )
        assertEquals(2, result.quoteCount)
        assertEquals(listOf(replyQuote, quote1), result.items)
        assertEquals(0, result.levels[quote1])
    }

    @Test
    fun wotSortPlacesNullRanksLastInBothDirections() {
        val root = note(0, opPub, 10)
        val unknown = note(1, strangerPub, 40)
        val lowRank = note(2, followPub, 30)
        val highRank = note(3, tpPub, 20)
        val thread = listOf(root, unknown, lowRank, highRank)
        val levels = mapOf(root to 0, unknown to 1, lowRank to 1, highRank to 1)
        val builder = TrustNetworkBuilder(opPub, initialCapacity = 4)
        builder.add(Event(key(3001), opPub, 100L, 30382, arrayOf(arrayOf("d", followPub), arrayOf("rank", "10")), "", "0".repeat(128)))
        builder.add(Event(key(3002), opPub, 100L, 30382, arrayOf(arrayOf("d", tpPub), arrayOf("rank", "90")), "", "0".repeat(128)))
        val header = TrustNetworkHeader(provider = opPub, relay = "wss://rank.example.com/", syncCursor = 100L, lastFullCheck = 100L, lastUpdate = 100L)
        val verdicts = TrustVerdicts(TrustNetwork(header, builder.build().first), emptyMap(), minScore = 1, me = mePub, follows = emptySet())

        val desc =
            computeThreadTransform(
                rawThread = thread,
                levels = levels,
                focusedNoteId = root.idHex,
                mePubkey = mePub,
                follows = emptySet(),
                verdicts = verdicts,
                lastOpenedTimestamp = null,
                state = ThreadViewState(sortMode = ThreadSortMode.WOT, ascending = false),
                pinSelfChain = false,
            )
        assertEquals(listOf(root, highRank, lowRank, unknown), desc.items)

        val asc =
            computeThreadTransform(
                rawThread = thread,
                levels = levels,
                focusedNoteId = root.idHex,
                mePubkey = mePub,
                follows = emptySet(),
                verdicts = verdicts,
                lastOpenedTimestamp = null,
                state = ThreadViewState(sortMode = ThreadSortMode.WOT, ascending = true),
                pinSelfChain = false,
            )
        assertEquals(listOf(root, lowRank, highRank, unknown), asc.items)
    }

    @Test
    fun highlightRangesHandleCasePunctuationMergingAndTokens() {
        assertEquals(emptyList(), findHighlightRanges("hello world", "   "))
        assertEquals(emptyList(), findHighlightRanges("", "hello"))
        assertEquals(listOf(0..4), findHighlightRanges("Hello, world!", "hello"))
        assertEquals(listOf(0..1), findHighlightRanges("aaa", "aa"))
        assertEquals(listOf(0..4), findHighlightRanges("Hello", "hello world", matchTokens = true))
        assertEquals(emptyList(), findHighlightRanges("a", "a big", matchTokens = true))
        assertEquals(listOf(0..4), findHighlightRanges("a big", "a big", matchTokens = true))
        assertEquals(listOf(0..10), findHighlightRanges("Hello world!", "hello world"))
        assertEquals(listOf(0..4, 8..12), findHighlightRanges("hello & hello", "hello"))
    }

    @Test
    fun threadItemMetaEvaluatesIndividualBadgeFlags() {
        val opTp = ThreadItemMeta(role = ThreadRole.OP_AND_TP, isOwn = true, showOpBadge = false, showTpBadge = true, showYouBadge = false)
        assertFalse(opTp.showOpPill)
        assertTrue(opTp.showTpPill)
        assertFalse(opTp.showYouPill)
        assertTrue(opTp.hasVisibleBadge)

        val allOff = ThreadItemMeta(role = ThreadRole.OP_AND_TP, isOwn = true, showOpBadge = false, showTpBadge = false, showYouBadge = false)
        assertFalse(allOff.hasVisibleBadge)
    }
}
