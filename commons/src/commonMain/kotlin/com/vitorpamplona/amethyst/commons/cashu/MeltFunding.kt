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
package com.vitorpamplona.amethyst.commons.cashu

import com.vitorpamplona.amethyst.commons.notices.CashuMeltNotice

/** What [MeltWallet.planMeltFunding] found: the plan, or why there is none. */
sealed interface MeltFunding {
    /** Mint URL to the indexes, in the caller's list, of the invoices it should melt. */
    class Planned(
        val byMint: Map<String, List<Int>>,
    ) : MeltFunding

    /** The wallet is still starting: nothing is known about its balances yet. */
    data object NotReady : MeltFunding

    /** The balances cannot cover every invoice with its fee slack; [heldSats] is what the mints hold together. */
    class TooShort(
        val heldSats: Long,
    ) : MeltFunding

    /** The notice that says the wallet cannot pay [neededSats]; the balance is left out when nothing looked it up. */
    fun cannotFund(neededSats: Long): CashuMeltNotice.CannotFund = CashuMeltNotice.CannotFund(heldSats = (this as? TooShort)?.heldSats, neededSats = neededSats)
}

/** What a settled melt comes back with: the receipt, the sats, the fee. */
class MeltSettlement(
    val preimage: String?,
    val paidAmount: Long,
    val fees: Long,
)

/** The two wallet calls the cashu rail makes, so its routing can be exercised without a wallet. */
interface MeltWallet {
    fun planMeltFunding(amountsSats: List<Long>): MeltFunding

    /** Melts [invoice] at [mintUrl]: settles, or throws one of the melt exceptions. */
    suspend fun settle(
        mintUrl: String,
        invoice: String,
    ): MeltSettlement
}
