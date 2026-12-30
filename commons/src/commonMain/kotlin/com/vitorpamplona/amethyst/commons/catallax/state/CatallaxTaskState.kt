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
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.quartz.catallax.bid.CatallaxBid
import com.vitorpamplona.quartz.catallax.bid.catallaxBid
import com.vitorpamplona.quartz.catallax.conclusion.CatallaxTaskConclusionEvent
import com.vitorpamplona.quartz.catallax.task.CatallaxTaskEvent
import com.vitorpamplona.quartz.catallax.task.tags.CatallaxTaskStatus
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.utils.toLongValue

/** A worker's bid on a task: the comment's note, who bid, and the terms. */
@Immutable
data class CatallaxBidOnTask(
    val note: Note,
    val bidder: HexKey,
    val bid: CatallaxBid,
    val message: String,
)

/** A zap on the task that paid someone: the escrow (the arbiter), the worker, or a refund to the patron. */
@Immutable
data class CatallaxPayment(
    val receiptId: HexKey,
    val to: HexKey,
    val sats: Long,
)

/**
 * Where a task stands, read from everything that hangs off it, not only from its own `status`:
 * a patron who never updates the task after the arbiter concludes it still shows as concluded.
 *
 * [task] is the version that counts ([CatallaxTaskEvent.latestAuthorized]): the arbiter and the
 * worker publish theirs under the patron's `d` with their own key. [home] is the patron's note,
 * where bids, zaps and conclusions hang, since they all point at the patron's address.
 */
@Immutable
data class CatallaxTaskState(
    val task: CatallaxTaskEvent,
    val home: Note,
    val status: CatallaxTaskStatus?,
    val conclusion: CatallaxTaskConclusionEvent?,
    val bids: List<CatallaxBidOnTask>,
    /** The receipts that funded the escrow and what they add up to, in sats. */
    val fundingReceiptIds: List<HexKey>,
    val fundedSats: Long,
    /** Receipts on the task that paid the arbiter but the task does not cite yet. */
    val uncitedFundingReceiptIds: List<HexKey>,
    /** Zaps on the task that paid the worker or refunded the patron: what a conclusion cites. */
    val payouts: List<CatallaxPayment>,
    /** A curation campaign's rulings on single contributions, newest first; none closes the campaign. */
    val contributionRulings: List<CatallaxTaskConclusionEvent>,
) {
    val isOpen: Boolean
        get() = conclusion == null && status != CatallaxTaskStatus.CONCLUDED

    companion object {
        /**
         * The state of the task in [taskNote], which may be the patron's note or a copy the arbiter
         * or the worker signed. A conclusion counts only when the task's arbiter or patron signed
         * it: anyone can publish a 3402 naming any task.
         */
        fun of(taskNote: Note): CatallaxTaskState? {
            val (home, versions) = homeAndVersions(taskNote) ?: return null
            return of(home, versions)
        }

        /**
         * Whether the task in [taskNote] is still open, as [CatallaxTaskState.isOpen] says, without
         * reading its bids and zaps: what a feed checks on every card.
         */
        fun isOpen(taskNote: Note): Boolean {
            val (home, versions) = homeAndVersions(taskNote) ?: return false
            val task = effectiveTask(home, versions) ?: return false
            if (task.status() == CatallaxTaskStatus.CONCLUDED) return false
            val judges = setOfNotNull(task.arbiter()?.pubKey, task.patronKey())
            val isCampaign = task.campaign() != null
            return home.replies.none { reply ->
                val event = reply.event
                event is CatallaxTaskConclusionEvent && event.pubKey in judges && closesTask(event, isCampaign)
            }
        }

        /** Whether [me] is the patron, the arbiter or the worker of the version of [task] (in [taskNote]) that counts. */
        fun hasRole(
            taskNote: Note,
            task: CatallaxTaskEvent,
            me: HexKey,
        ): Boolean {
            val effective = homeAndVersions(taskNote)?.let { (home, versions) -> effectiveTask(home, versions) } ?: task
            return effective.patronKey() == me || effective.arbiter()?.pubKey == me || effective.worker()?.pubKey == me
        }

        /** The version of the task that counts, given its patron's note and the copies this device holds. */
        fun effectiveTask(
            home: Note,
            versions: List<CatallaxTaskEvent>,
        ): CatallaxTaskEvent? = home.address()?.let { CatallaxTaskEvent.latestAuthorized(it, versions) } ?: home.event as? CatallaxTaskEvent ?: versions.maxByOrNull { it.createdAt }

        /** Canvasstr rules on each contribution to a curation campaign with its own 3402; only the final one, or one about no contribution, closes it. */
        private fun closesTask(
            conclusion: CatallaxTaskConclusionEvent,
            isCampaign: Boolean,
        ) = !isCampaign || conclusion.isCampaignFinal() || conclusion.contribution() == null

        private fun homeAndVersions(taskNote: Note): Pair<Note, List<CatallaxTaskEvent>>? {
            val base = taskNote.event as? CatallaxTaskEvent ?: return null
            val home = if (base.isPatronsVersion()) taskNote else LocalCache.getAddressableNoteIfExists(base.patronAddress()) ?: taskNote
            val homeTask = home.event as? CatallaxTaskEvent ?: base
            return home to versions(homeTask, base)
        }

        /**
         * The state of the task whose patron's note is [home], given its [versions] (the copies
         * the patron, the arbiter and the worker signed).
         */
        fun of(
            home: Note,
            versions: List<CatallaxTaskEvent>,
        ): CatallaxTaskState? {
            val task = effectiveTask(home, versions) ?: return null
            val patron = task.patronKey()
            val arbiter = task.arbiter()?.pubKey
            val worker = task.worker()?.pubKey
            val judges = setOfNotNull(arbiter, patron)
            val isCampaign = task.campaign() != null

            var conclusion: CatallaxTaskConclusionEvent? = null
            val rulings = ArrayList<CatallaxTaskConclusionEvent>()
            val bids = ArrayList<CatallaxBidOnTask>()
            home.replies.forEach { reply ->
                when (val event = reply.event) {
                    is CatallaxTaskConclusionEvent -> {
                        if (event.pubKey in judges) {
                            if (!closesTask(event, isCampaign)) {
                                rulings.add(event)
                            } else {
                                val newest = conclusion
                                if (newest == null || event.createdAt > newest.createdAt) conclusion = event
                            }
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
            val payouts = ArrayList<CatallaxPayment>()
            // A zap on the task that reached the arbiter funds the escrow (the draft has the patron
            // pay the arbiter; our tasks route every zap there with a split). One that reached the
            // worker, or the patron when someone else judges it, is a payout or a refund.
            home.zaps.forEach { (_, receiptNote) ->
                val receipt = receiptNote?.event as? ZapReceiptEvent ?: return@forEach
                val paid = receipt.zappedAuthor()
                val sats = receipt.amountInSats()
                when {
                    arbiter != null && arbiter in paid -> {
                        receiptAmounts[receipt.id] = sats
                        if (receipt.id !in cited) uncited.add(receipt.id)
                    }

                    worker != null && worker in paid -> {
                        payouts.add(CatallaxPayment(receipt.id, worker, sats))
                    }

                    arbiter != null && patron in paid -> {
                        payouts.add(CatallaxPayment(receipt.id, patron, sats))
                    }

                    else -> {}
                }
            }

            val status =
                when {
                    conclusion != null -> CatallaxTaskStatus.CONCLUDED
                    else -> task.status()
                }

            return CatallaxTaskState(
                task = task,
                home = home,
                status = status,
                conclusion = conclusion,
                bids = latestBids,
                fundingReceiptIds = (cited + receiptAmounts.keys).distinct(),
                fundedSats = receiptAmounts.values.sum(),
                uncitedFundingReceiptIds = uncited,
                payouts = payouts.sortedByDescending { it.sats },
                contributionRulings = rulings.sortedByDescending { it.createdAt },
            )
        }

        /**
         * The copies of the task this device holds: the patron's, and the ones its arbiter and
         * worker signed under the patron's `d`.
         */
        fun versions(vararg known: CatallaxTaskEvent): List<CatallaxTaskEvent> {
            val first = known.firstOrNull() ?: return emptyList()
            val d = first.dTag()
            val keys = LinkedHashSet<HexKey>()
            known.forEach { task ->
                keys.add(task.patronKey())
                task.arbiter()?.pubKey?.let { keys.add(it) }
                task.worker()?.pubKey?.let { keys.add(it) }
            }
            val found = LinkedHashMap<HexKey, CatallaxTaskEvent>()
            known.forEach { found[it.id] = it }
            keys.forEach { key ->
                val copy = LocalCache.getAddressableNoteIfExists(Address(CatallaxTaskEvent.KIND, key, d))?.event as? CatallaxTaskEvent
                if (copy != null && copy.patronKey() == first.patronKey()) found[copy.id] = copy
            }
            return found.values.toList()
        }

        /**
         * Whether [note] gets its own card in a feed: the patron's copy of a task does, and a copy
         * the arbiter or the worker signed does only while the patron's is not on this device.
         * Otherwise it is one more version of the patron's card.
         */
        fun isCard(note: Note): Boolean {
            val task = note.event as? CatallaxTaskEvent ?: return false
            return task.isPatronsVersion() || LocalCache.getAddressableNoteIfExists(task.patronAddress())?.event == null
        }

        /** The addresses the copies of [task] would live at, for a screen to watch. */
        fun versionAddresses(task: CatallaxTaskEvent): List<Address> =
            listOfNotNull(task.patronKey(), task.arbiter()?.pubKey, task.worker()?.pubKey)
                .distinct()
                .map { Address(CatallaxTaskEvent.KIND, it, task.dTag()) }

        private fun ZapReceiptEvent.amountInSats(): Long = amount?.toLongValue() ?: 0L
    }
}
