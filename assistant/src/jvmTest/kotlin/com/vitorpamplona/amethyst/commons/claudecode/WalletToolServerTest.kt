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
package com.vitorpamplona.amethyst.commons.claudecode

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WalletToolServerTest {
    @Test
    fun sourcesNameTheWallets() {
        assertEquals(listOf("lightning", "cashu", "onchain"), WalletToolServer.sourcesOf(null))
        assertEquals(listOf("lightning", "cashu", "onchain"), WalletToolServer.sourcesOf("All"))
        assertEquals(listOf("lightning"), WalletToolServer.sourcesOf("nwc"))
        assertEquals(listOf("cashu"), WalletToolServer.sourcesOf(" ecash "))
        assertEquals(listOf("onchain"), WalletToolServer.sourcesOf("on-chain"))
        assertNull(WalletToolServer.sourcesOf("paypal"))
    }

    @Test
    fun satsAreGrouped() {
        assertEquals("0", WalletToolServer.formatSats(0))
        assertEquals("999", WalletToolServer.formatSats(999))
        assertEquals("1,234,567", WalletToolServer.formatSats(1_234_567))
        assertEquals("-21,000", WalletToolServer.formatSats(-21_000))
    }

    @Test
    fun onlyTheNutzapAsksEveryTimeAndTheInvoiceAsksOnce() {
        val spec = WalletToolServer.SPEC
        assertEquals(setOf("send_nutzap", "cashu_pay_invoice", "cashu_receive_lightning", "cashu_receive_token"), spec.alwaysAsk)
        assertFalse("make_invoice" in spec.readOnly)
        assertFalse("make_invoice" in spec.alwaysAsk)
        assertTrue(spec.tools.map { it.name }.containsAll(spec.readOnly + spec.alwaysAsk + "make_invoice"))
        // No clash with the account server's tool names.
        assertTrue(spec.tools.none { tool -> AccountToolServer.TOOLS.any { it.name == tool.name } })
    }

    @Test
    fun cashuToolsAskEveryTime() {
        listOf("cashu_pay_invoice", "cashu_receive_lightning", "cashu_receive_token").forEach {
            assertTrue(it in WalletToolServer.ALWAYS_ASK, it)
            assertTrue(it !in WalletToolServer.READ_ONLY_TOOLS, it)
        }
    }

    @Test
    fun readsAnInvoice() {
        assertEquals("lnbc1abc", WalletToolServer.bolt11Of(" lightning:LNBC1ABC "))
        assertNull(WalletToolServer.bolt11Of("cashuBabc"))
        assertNull(WalletToolServer.bolt11Of(null))
        assertNull(WalletToolServer.invoiceSats("lnbc1notaninvoice"))
    }

    @Test
    fun paysFromTheMintThatCovers() {
        val balances = mapOf("https://a.mint" to 100L, "https://b.mint/" to 5_000L, "https://c.mint" to 0L)
        assertEquals("https://b.mint/", WalletToolServer.pickSpendMint(balances, 1_000, null))
        assertNull(WalletToolServer.pickSpendMint(balances, 10_000, null))
        // A named mint is used as named, with or without its slash, if it holds anything.
        assertEquals("https://a.mint", WalletToolServer.pickSpendMint(balances, 1_000, "https://A.mint/"))
        assertEquals("https://b.mint/", WalletToolServer.pickSpendMint(balances, 1, "https://b.mint"))
        assertNull(WalletToolServer.pickSpendMint(balances, 1, "https://c.mint"))
    }

    @Test
    fun receivesAtTheNamedOrOnlyMint() {
        assertEquals("https://a.mint", WalletToolServer.pickMint(listOf("https://a.mint"), null))
        assertNull(WalletToolServer.pickMint(listOf("https://a.mint", "https://b.mint"), null))
        assertEquals("https://b.mint", WalletToolServer.pickMint(listOf("https://a.mint", "https://b.mint"), "b.mint".let { "https://$it/" }))
        assertNull(WalletToolServer.pickMint(emptyList(), null))
    }
}
