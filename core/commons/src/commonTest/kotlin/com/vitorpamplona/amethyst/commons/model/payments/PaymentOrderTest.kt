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
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PaymentOrderTest {
    private val relay = RelayUrlNormalizer.normalizeOrNull("wss://relay.example.com")!!
    private val pubKey = "7e7e9c42a91bfef19fa929e5fda1b72e0ebc1a4c1141673e2794234d86addf4e"

    private fun nwc(id: String) = NwcWalletEntryNorm(id, "nwc-$id", Nip47WalletConnect.Nip47URINorm(pubKey, relay, secret = "ab".repeat(32)))

    private fun debit(id: String) = ClinkDebitWalletEntryNorm(id, "debit-$id", NDebit(pubKey, listOf(relay), "pointer-$id", null))

    private val none = StoredPaymentOrder(emptyList(), emptySet())

    private fun ids(entries: List<PaymentRouteEntry>) = entries.map { it.route.id }

    private fun enabledIds(entries: List<PaymentRouteEntry>) = entries.filter { it.enabled }.map { it.route.id }

    @Test
    fun aNewOrderPutsTheNutzapFirstAndMeltingLast() {
        val entries = PaymentOrder.resolve(none, listOf(nwc("a")), listOf(debit("b")), cashuWalletConfigured = true)
        assertEquals(listOf(PaymentRoute.Nutzap.ID, "a", "b", PaymentSource.Cashu.ID), ids(entries))
        // Every route is on: ecash pays the invoices the Lightning wallets refuse.
        assertEquals(ids(entries), enabledIds(entries))
        assertTrue(PaymentOrder.prefersNutzap(entries))
        assertEquals(listOf("a", "b", PaymentSource.Cashu.ID), PaymentOrder.lightningPayers(entries).map { it.id })
    }

    @Test
    fun withoutACashuWalletThereAreNoEcashRoutes() {
        val entries = PaymentOrder.resolve(none, listOf(nwc("a")), emptyList(), cashuWalletConfigured = false)
        assertEquals(listOf("a"), ids(entries))
        assertFalse(PaymentOrder.prefersNutzap(entries))
        assertFalse(PaymentOrder.nutzapEnabled(entries))
    }

    @Test
    fun aFrontEndWithoutTheWalletHidesEcashAndKeepsItStored() {
        val stored = StoredPaymentOrder(listOf(PaymentSource.Cashu.ID, PaymentRoute.Nutzap.ID, "a"), emptySet())
        val entries = PaymentOrder.resolve(stored, listOf(nwc("a")), emptyList(), cashuWalletConfigured = true, cashuOffered = false)
        assertEquals(listOf("a"), ids(entries))

        val rewritten = PaymentOrder.toStored(PaymentOrder.move(entries, "a", -1), stored)
        assertEquals(listOf("a", PaymentSource.Cashu.ID, PaymentRoute.Nutzap.ID), rewritten.order)
    }

    @Test
    fun theStoredOrderWinsAndNewWalletsGoLastAndOn() {
        val stored = StoredPaymentOrder(listOf("b", "a", "gone"), setOf("a"))
        val entries = PaymentOrder.resolve(stored, listOf(nwc("a"), nwc("c")), listOf(debit("b")), cashuWalletConfigured = false)
        assertEquals(listOf("b", "a", "c"), ids(entries))
        assertEquals(listOf("b", "c"), enabledIds(entries))
    }

    @Test
    fun aMeltRouteTheUserNamedStaysAsTheyLeftIt() {
        val stored = StoredPaymentOrder(listOf(PaymentSource.Cashu.ID, PaymentRoute.Nutzap.ID), emptySet())
        val entries = PaymentOrder.resolve(stored, emptyList(), emptyList(), cashuWalletConfigured = true)
        assertEquals(listOf(PaymentSource.Cashu.ID, PaymentRoute.Nutzap.ID), enabledIds(entries))
        assertEquals(PaymentSource.Cashu, PaymentOrder.lightningPayers(entries).first())
        assertFalse(PaymentOrder.prefersNutzap(entries))
        assertTrue(PaymentOrder.nutzapEnabled(entries))
    }

    @Test
    fun meltingTheUserTurnedOffStaysOff() {
        val stored = StoredPaymentOrder(listOf("a", PaymentSource.Cashu.ID), setOf(PaymentSource.Cashu.ID))
        val entries = PaymentOrder.resolve(stored, listOf(nwc("a")), emptyList(), cashuWalletConfigured = true)
        assertEquals(listOf("a"), PaymentOrder.lightningPayers(entries).map { it.id })
    }

    @Test
    fun anUpgradeKeepsTheOldDefaultPayingFirst() {
        val wallets = listOf(nwc("a"), nwc("b"))
        val stored = PaymentOrder.migrate("b", wallets, emptyList(), cashuWalletConfigured = true)
        val entries = PaymentOrder.resolve(stored, wallets, emptyList(), cashuWalletConfigured = true)
        assertEquals(listOf("b", "a", PaymentSource.Cashu.ID), PaymentOrder.lightningPayers(entries).map { it.id })
        assertTrue(stored.walletAppFallback)
    }

    @Test
    fun anUpgradeKeepsOneTapZapsOnThePickedWallet() {
        val wallets = listOf(nwc("a"), nwc("b"))
        val stored = PaymentOrder.migrate("b", wallets, emptyList(), cashuWalletConfigured = true)
        val entries = PaymentOrder.resolve(stored, wallets, emptyList(), cashuWalletConfigured = true)
        assertEquals("b", entries.first().route.id)
        assertFalse(PaymentOrder.prefersNutzap(entries))
        assertTrue(PaymentOrder.nutzapEnabled(entries))
    }

    @Test
    fun anUpgradeThatPickedTheCashuWalletKeepsMelting() {
        val stored = PaymentOrder.migrate(PaymentSource.Cashu.ID, listOf(nwc("a")), emptyList(), cashuWalletConfigured = true)
        val entries = PaymentOrder.resolve(stored, listOf(nwc("a")), emptyList(), cashuWalletConfigured = true)
        assertEquals(PaymentSource.Cashu, PaymentOrder.lightningPayers(entries).first())
    }

    @Test
    fun anUpgradeThatPickedAWalletAppTurnsEveryInAppRouteOff() {
        val stored = PaymentOrder.migrate(EXTERNAL_WALLET_APP_ID, listOf(nwc("a")), listOf(debit("b")), cashuWalletConfigured = true)
        val entries = PaymentOrder.resolve(stored, listOf(nwc("a")), listOf(debit("b")), cashuWalletConfigured = true)
        assertTrue(enabledIds(entries).isEmpty())
        assertTrue(stored.walletAppFallback)
    }

    @Test
    fun anAccountThatNeverPickedGetsTheNewOrder() {
        assertEquals(none, PaymentOrder.migrate(null, listOf(nwc("a")), emptyList(), cashuWalletConfigured = true))
    }

    @Test
    fun moveClampsToTheList() {
        val entries = PaymentOrder.resolve(none, listOf(nwc("a"), nwc("b"), nwc("c")), emptyList(), cashuWalletConfigured = false)
        assertEquals(listOf("b", "a", "c"), ids(PaymentOrder.move(entries, "b", -1)))
        assertEquals(listOf("b", "c", "a"), ids(PaymentOrder.move(entries, "a", 5)))
        assertEquals(entries, PaymentOrder.move(entries, "a", -1))
        assertEquals(entries, PaymentOrder.move(entries, "missing", 1))
    }

    @Test
    fun toStoredKeepsTheWalletAppChoice() {
        val entries = PaymentOrder.resolve(none, listOf(nwc("a")), emptyList(), cashuWalletConfigured = false)
        val stored = PaymentOrder.toStored(entries.map { it.copy(enabled = false) }, none.copy(walletAppFallback = false))
        assertEquals(setOf("a"), stored.off)
        assertFalse(stored.walletAppFallback)
    }

    @Test
    fun aRecipientWhoTakesBolt11GetsTheOfferOnlyFromTheFirstPayer() {
        // "a" ranks first but has no nwc#2 `pay`; "b" has it.
        val entries = PaymentOrder.resolve(none, listOf(nwc("a"), nwc("b")), emptyList(), cashuWalletConfigured = false)
        val paysOffers: (NwcWalletEntryNorm) -> Boolean = { it.id == "b" }
        // The offer would let "b" jump ahead of "a": BOLT11 through the order instead.
        assertNull(PaymentOrder.bolt12Payer(entries, recipientTakesBolt11 = true, paysOffers))
        // The offer is the recipient's only route: the first wallet that can pays it.
        assertEquals("b", PaymentOrder.bolt12Payer(entries, recipientTakesBolt11 = false, paysOffers)?.id)
    }

    @Test
    fun theFirstPayerPaysTheOfferWhenItCan() {
        val entries = PaymentOrder.resolve(none, listOf(nwc("a"), nwc("b")), emptyList(), cashuWalletConfigured = false)
        assertEquals("a", PaymentOrder.bolt12Payer(entries, recipientTakesBolt11 = true) { true }?.id)
        assertEquals("a", PaymentOrder.bolt12Payer(entries, recipientTakesBolt11 = false) { true }?.id)
    }

    @Test
    fun aDebitRankedFirstKeepsBolt11RecipientsOnBolt11() {
        val stored = StoredPaymentOrder(listOf("d", "a"), emptySet())
        val entries = PaymentOrder.resolve(stored, listOf(nwc("a")), listOf(debit("d")), cashuWalletConfigured = false)
        assertNull(PaymentOrder.bolt12Payer(entries, recipientTakesBolt11 = true) { true })
        assertEquals("a", PaymentOrder.bolt12Payer(entries, recipientTakesBolt11 = false) { true }?.id)
    }

    @Test
    fun aWalletTurnedOffNeverPaysAnOffer() {
        val stored = StoredPaymentOrder(listOf("a", "b"), setOf("b"))
        val entries = PaymentOrder.resolve(stored, listOf(nwc("a"), nwc("b")), emptyList(), cashuWalletConfigured = false)
        assertNull(PaymentOrder.bolt12Payer(entries, recipientTakesBolt11 = false) { it.id == "b" })
    }

    @Test
    fun theCodecRoundTrips() {
        val stored = StoredPaymentOrder(listOf(PaymentRoute.Nutzap.ID, "a-b-c", PaymentSource.Cashu.ID), setOf(PaymentSource.Cashu.ID), walletAppFallback = false)
        assertEquals(stored, PaymentOrderCodec.decode(PaymentOrderCodec.encode(stored)))
        assertEquals(none, PaymentOrderCodec.decode(PaymentOrderCodec.encode(none)))
        assertNull(PaymentOrderCodec.decode("2;a;b;1"))
        assertNull(PaymentOrderCodec.decode("garbage"))
    }
}
