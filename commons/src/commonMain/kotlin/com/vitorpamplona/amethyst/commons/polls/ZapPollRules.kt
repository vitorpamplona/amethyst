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
package com.vitorpamplona.amethyst.commons.polls

import com.vitorpamplona.quartz.experimental.zapPolls.ZapPollEvent
import com.vitorpamplona.quartz.experimental.zapPolls.tags.ConsensusThresholdTag
import com.vitorpamplona.quartz.nip01Core.core.firstTagValue
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.utils.BigDecimal
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.plus
import com.vitorpamplona.quartz.utils.toDoubleValue
import kotlin.math.roundToLong

private val ZERO = BigDecimal(0)

/**
 * The rules of a zap poll (NIP-69, kind 6969): which zaps vote, and how. The app's poll card, its
 * zap menu, `amy poll results` and `amy zap event --poll-option` all read them here.
 */
class ZapPollRules(
    val poll: ZapPollEvent,
) {
    val minimum: Long? = poll.minAmount()
    val maximum: Long? = poll.maxAmount()
    val closesAt: Long? = poll.closedAt()

    /** A share, 0.0 to 1.0. The tag's own writer puts `50.0`, which its reader, after whole numbers only, drops. */
    val consensusThreshold: Double? =
        poll.consensusThreshold()
            ?: poll.tags
                .firstTagValue(ConsensusThresholdTag.TAG_NAME)
                ?.toDoubleOrNull()
                ?.div(100)

    /** Index to text, as the poll numbers them. */
    val options: Map<Int, String> = poll.pollOptions()

    /** One price for a vote, so each person votes once per option. */
    fun isFixedPrice(): Boolean = minimum != null && minimum == maximum

    fun isClosed(now: Long = TimeUtils.now()): Boolean = closesAt?.let { isZapPollClosed(it, poll.createdAt, now) } == true

    /** Whether a zap of [sats] is a vote. */
    fun isValidAmount(sats: Double): Boolean =
        when {
            sats <= 0 -> false
            minimum != null && sats < minimum -> false
            maximum != null && sats > maximum -> false
            else -> true
        }

    private fun isVote(receipt: ZapReceiptEvent): Boolean = receipt.amount?.let { isValidAmount(it.toDoubleValue()) } == true

    /** The sats [receipts] put on [option], counting only the zaps that vote. */
    fun satsOn(
        option: Int,
        receipts: Collection<ZapReceiptEvent>,
    ): BigDecimal = receipts.fold(ZERO) { sum, receipt -> if (receipt.zappedPollOption() == option && isVote(receipt)) sum + (receipt.amount ?: ZERO) else sum }

    /** The sats on every option. A zap that names an option the poll doesn't have still counts here, as it always has. */
    fun totalSats(receipts: Collection<ZapReceiptEvent>): BigDecimal = receipts.fold(ZERO) { sum, receipt -> if (receipt.zappedPollOption() != null && isVote(receipt)) sum + (receipt.amount ?: ZERO) else sum }

    /** [sats] as a share (0.0 to 1.0) of [total], rounded to two decimals. */
    fun share(
        sats: BigDecimal,
        total: BigDecimal,
    ): Double {
        val all = total.toDoubleValue()
        return if (all > 0) (sats.toDoubleValue() / all * 100).roundToLong() / 100.0 else 0.0
    }

    fun reachesConsensus(share: Double): Boolean = consensusThreshold?.let { share >= it } == true

    /** One option's count: [votes] are the zaps that vote for it. */
    class OptionTally(
        val option: Int,
        val text: String,
        val votes: List<ZapReceiptEvent>,
        val sats: BigDecimal,
        val share: Double,
        val consensus: Boolean,
    )

    fun tally(receipts: Collection<ZapReceiptEvent>): List<OptionTally> {
        val total = totalSats(receipts)
        return options.map { (index, text) ->
            val sats = satsOn(index, receipts)
            val share = share(sats, total)
            OptionTally(index, text, receipts.filter { it.zappedPollOption() == index && isVote(it) }, sats, share, reachesConsensus(share))
        }
    }

    /** Why a zap of [sats] on [option] by [voter] would not count, or null when it would. */
    enum class Refusal { NO_SUCH_OPTION, CLOSED, OWN_POLL, AMOUNT_OUT_OF_RANGE, ALREADY_VOTED }

    fun refusal(
        option: Int,
        sats: Long,
        voter: String,
        votedFor: Set<Int> = emptySet(),
        now: Long = TimeUtils.now(),
    ): Refusal? =
        when {
            option !in options -> Refusal.NO_SUCH_OPTION
            isClosed(now) -> Refusal.CLOSED
            voter == poll.pubKey -> Refusal.OWN_POLL
            !isValidAmount(sats.toDouble()) -> Refusal.AMOUNT_OUT_OF_RANGE
            isFixedPrice() && option in votedFor -> Refusal.ALREADY_VOTED
            else -> null
        }
}
