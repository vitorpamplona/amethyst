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
package com.vitorpamplona.amethyst.commons.model.payments

import com.vitorpamplona.amethyst.commons.model.clink.ClinkDebitWalletEntryNorm
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.NwcWalletEntryNorm
import com.vitorpamplona.quartz.experimental.clink.pointers.NDebit
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip47WalletConnect.Nip47WalletConnect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PaymentSourceResolverTest {
    private val relay = RelayUrlNormalizer.normalizeOrNull("wss://relay.example.com")!!
    private val pubKey = "7e7e9c42a91bfef19fa929e5fda1b72e0ebc1a4c1141673e2794234d86addf4e"

    private fun nwc(id: String) = NwcWalletEntryNorm(id, "nwc-$id", Nip47WalletConnect.Nip47URINorm(pubKey, relay, secret = "ab".repeat(32)))

    private fun debit(id: String) = ClinkDebitWalletEntryNorm(id, "debit-$id", NDebit(pubKey, listOf(relay), "pointer-$id", null))

    @Test
    fun allListsNwcBeforeDebits() {
        val sources = PaymentSourceResolver.all(listOf(nwc("a")), listOf(debit("b")), cashuWalletConfigured = false)
        assertTrue(sources[0] is PaymentSource.Nwc)
        assertTrue(sources[1] is PaymentSource.ClinkDebit)
    }

    @Test
    fun explicitDefaultSelectsAcrossEitherType() {
        val nwcWallets = listOf(nwc("a"))
        val debits = listOf(debit("b"))

        // a debit can be the unified default even when an NWC wallet exists
        val resolved = PaymentSourceResolver.resolveDefault(nwcWallets, debits, defaultId = "b")
        assertTrue(resolved is PaymentSource.ClinkDebit)
        assertEquals("b", resolved.id)
    }

    @Test
    fun fallsBackToFirstNwcWhenNoExplicitDefault() {
        val resolved = PaymentSourceResolver.resolveDefault(listOf(nwc("a")), listOf(debit("b")), defaultId = null)
        assertTrue(resolved is PaymentSource.Nwc)
        assertEquals("a", resolved.id)
    }

    @Test
    fun fallsBackToFirstDebitWhenNoNwc() {
        val resolved = PaymentSourceResolver.resolveDefault(emptyList(), listOf(debit("b"), debit("c")), defaultId = null)
        assertTrue(resolved is PaymentSource.ClinkDebit)
        assertEquals("b", resolved.id)
    }

    @Test
    fun staleDefaultIdFallsBackToFirst() {
        val resolved = PaymentSourceResolver.resolveDefault(listOf(nwc("a")), listOf(debit("b")), defaultId = "deleted")
        assertEquals("a", resolved?.id)
    }

    @Test
    fun noSourcesResolvesToNull() {
        assertNull(PaymentSourceResolver.resolveDefault(emptyList(), emptyList(), defaultId = null))
    }

    @Test
    fun debitSourceCannotShowBalance() {
        assertTrue(PaymentSource.Nwc(nwc("a")).canShowBalance)
        assertTrue(!PaymentSource.ClinkDebit(debit("b")).canShowBalance)
    }

    @Test
    fun cashuOnlyWhenWalletConfigured() {
        val with = PaymentSourceResolver.all(emptyList(), emptyList(), cashuWalletConfigured = true)
        assertEquals(listOf<PaymentSource>(PaymentSource.Cashu), with)
        val without = PaymentSourceResolver.all(emptyList(), emptyList(), cashuWalletConfigured = false)
        assertTrue(without.isEmpty())
    }

    @Test
    fun cashuIsNeverTheImplicitDefault() {
        // Alone it is no default: the zap goes to a wallet app, which confirms before paying,
        // as before the cashu rail existed. The account picks the wallet to melt from it.
        val alone = PaymentSourceResolver.resolveDefault(emptyList(), emptyList(), defaultId = null, cashuWalletConfigured = true)
        assertNull(alone)

        val withNwc = PaymentSourceResolver.resolveDefault(listOf(nwc("a")), emptyList(), defaultId = null, cashuWalletConfigured = true)
        assertTrue(withNwc is PaymentSource.Nwc)

        val withDebit = PaymentSourceResolver.resolveDefault(emptyList(), listOf(debit("b")), defaultId = null, cashuWalletConfigured = true)
        assertTrue(withDebit is PaymentSource.ClinkDebit)
    }

    @Test
    fun explicitCashuDefaultBeatsOtherSources() {
        val resolved = PaymentSourceResolver.resolveDefault(listOf(nwc("a")), listOf(debit("b")), defaultId = PaymentSource.Cashu.ID, cashuWalletConfigured = true)
        assertTrue(resolved is PaymentSource.Cashu)

        // A "cashu" default with no wallet behind it self-heals to the first source.
        val stale = PaymentSourceResolver.resolveDefault(listOf(nwc("a")), emptyList(), defaultId = PaymentSource.Cashu.ID, cashuWalletConfigured = false)
        assertEquals("a", stale?.id)
    }

    @Test
    fun cashuCanBePickedExplicitly() {
        val picked = PaymentSourceResolver.resolveDefault(emptyList(), emptyList(), defaultId = PaymentSource.Cashu.ID, cashuWalletConfigured = true)
        assertTrue(picked is PaymentSource.Cashu)

        // A stale explicit "cashu" with no wallet behind it still self-heals (to nothing here).
        val stale = PaymentSourceResolver.resolveDefault(emptyList(), emptyList(), defaultId = PaymentSource.Cashu.ID, cashuWalletConfigured = false)
        assertNull(stale)
    }

    @Test
    fun anotherWalletAppPickedAsTheDefaultIsNoSourceEvenWithWalletsConfigured() {
        // An explicit pick, not a missing one: it must not fall through to the implicit default.
        val resolved =
            PaymentSourceResolver.resolveDefault(
                listOf(nwc("a")),
                listOf(debit("b")),
                defaultId = EXTERNAL_WALLET_APP_ID,
                cashuWalletConfigured = true,
            )

        assertNull(resolved)
    }
}
