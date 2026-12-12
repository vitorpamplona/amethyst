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
package com.vitorpamplona.amethyst.commons.model.nip47WalletConnect

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LastWalletBalancesTest {
    @Test
    fun aPaymentComesOffTheLastReportedBalance() {
        val balances = LastWalletBalances()
        balances.reported("w1", 1_000)

        balances.spent("w1", 300)

        assertEquals(700, balances.get("w1"))
    }

    @Test
    fun aPaymentNeverTakesTheBalanceBelowZero() {
        val balances = LastWalletBalances()
        balances.reported("w1", 100)

        balances.spent("w1", 300)

        assertEquals(0, balances.get("w1"))
    }

    @Test
    fun aWalletThatNeverReportedHasNoBalanceToGuess() {
        val balances = LastWalletBalances()

        balances.spent("w1", 300)

        assertNull(balances.get("w1"))
    }

    @Test
    fun theWalletsOwnAnswerReplacesTheEstimate() {
        val balances = LastWalletBalances()
        balances.reported("w1", 1_000)
        balances.spent("w1", 300)

        // Fees made it 690, not 700.
        balances.reported("w1", 690)

        assertEquals(690, balances.get("w1"))
    }
}
