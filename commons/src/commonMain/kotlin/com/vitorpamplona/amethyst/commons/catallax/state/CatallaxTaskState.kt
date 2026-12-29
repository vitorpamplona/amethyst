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
package com.vitorpamplona.amethyst.commons.catallax.state

import androidx.compose.runtime.Immutable
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.quartz.catallax.bid.CatallaxBid
import com.vitorpamplona.quartz.catallax.bid.catallaxBid
import com.vitorpamplona.quartz.catallax.conclusion.CatallaxTaskConclusionEvent
import com.vitorpamplona.quartz.catallax.task.CatallaxTaskEvent
import com.vitorpamplona.quartz.catallax.task.tags.CatallaxTaskStatus
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent

/** A worker's bid on a task: the comment's note, who bid, and the terms. */
@Immutable
data class CatallaxBidOnTask(
    val note: Note,
    val bidder: HexKey,
    val bid: CatallaxBid,
    val message: String,
)

/**
 * Where a task stands, read from everything that hangs off it, not only from its own `status`:
 * a patron who never updates the task after the arbiter concludes it still shows as concluded.
 */
@Immutable
data class CatallaxTaskState(
    val status: CatallaxTaskStatus?,
    val conclusion: CatallaxTaskConclusionEvent?,
    val bids: List<CatallaxBidOnTask>,
    /** The receipts that funded the escrow and what they add up to, in sats. */
    val fundingReceiptIds: List<HexKey>,
    val fundedSats: Long,
    /** Receipts on the task that paid the arbiter but the task does not cite yet. */
    val uncitedFundingReceiptIds: List<HexKey>,
) {
    val isOpen: Boolean
        get() = conclusion == null && status != CatallaxTaskStatus.CONCLUDED

    companion object {
        /**
         * The state of the task in [taskNote]. A conclusion counts only when the task's arbiter or
         * patron signed it: anyone can publish a 3402 naming any task.
         */
        fun of(taskNote: Note): CatallaxTaskState? {
            val task = taskNote.event as? CatallaxTaskEvent ?: return null
            val judges = setOfNotNull(task.arbiter()?.pubKey, task.patron()?.pubKey, task.pubKey)

            var conclusion: CatallaxTaskConclusionEvent? = null
            val bids = ArrayList<CatallaxBidOnTask>()
            taskNote.replies.forEach { reply ->
                when (val event = reply.event) {
                    is CatallaxTaskConclusionEvent -> {
                        val newest = conclusion
                        if (event.pubKey in judges && (newest == null || event.createdAt > newest.createdAt)) {
                            conclusion = event
                        }
                    }

                    is CommentEvent -> {
                        event.catallaxBid()?.let { bids.add(CatallaxBidOnTask(reply, event.pubKey, it, event.content)) }
                    }

                    else -> {}
                }
            }
            // One bid per bidder: the newest.
            val latestBids =
                bids
                    .groupBy { it.bidder }
                    .map { (_, list) -> list.maxBy { it.note.createdAt() ?: 0 } }
                    .sortedByDescending { it.note.createdAt() ?: 0 }

            val cited = task.fundingReceiptIds()
            val receiptAmounts = HashMap<HexKey, Long>()
            val uncited = ArrayList<HexKey>()
            val arbiter = task.arbiter()?.pubKey
            // Zaps on the task that reached the arbiter fund the escrow when the task routes them there.
            if (task.zapsFundEscrow() && arbiter != null) {
                taskNote.zaps.forEach { (_, receiptNote) ->
                    val receipt = receiptNote?.event as? ZapReceiptEvent ?: return@forEach
                    if (receipt.zappedAuthor().contains(arbiter)) {
                        receiptAmounts[receipt.id] = receipt.amountInSats()
                        if (receipt.id !in cited) uncited.add(receipt.id)
                    }
                }
            }

            val status =
                when {
                    conclusion != null -> CatallaxTaskStatus.CONCLUDED
                    else -> task.status()
                }

            return CatallaxTaskState(
                status = status,
                conclusion = conclusion,
                bids = latestBids,
                fundingReceiptIds = (cited + receiptAmounts.keys).distinct(),
                fundedSats = receiptAmounts.values.sum(),
                uncitedFundingReceiptIds = uncited,
            )
        }

        private fun ZapReceiptEvent.amountInSats(): Long = amount?.toLong() ?: 0L
    }
}
