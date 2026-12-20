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
package com.vitorpamplona.amethyst.commons.model

import com.vitorpamplona.amethyst.commons.model.clink.ClinkDebitWalletEntryNorm
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.NwcBackupPayload
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.NwcWalletEntryNorm
import com.vitorpamplona.amethyst.commons.model.payments.EXTERNAL_WALLET_APP_ID
import com.vitorpamplona.amethyst.commons.model.payments.InAppWallets
import com.vitorpamplona.amethyst.commons.model.payments.PaymentOrder
import com.vitorpamplona.amethyst.commons.model.payments.PaymentSource
import com.vitorpamplona.quartz.experimental.clink.pointers.NDebit
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip47WalletConnect.Nip47WalletConnect
import com.vitorpamplona.quartz.nip60Cashu.wallet.CashuWalletEvent
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * How the settings answer "who pays": the payment order, and the single id older versions
 * stored, which is only read to migrate and only written, derived, for them.
 */
class DefaultPaymentSourceTest {
    private val keyPair = KeyPair()
    private val relay = RelayUrlNormalizer.normalizeOrNull("wss://relay.example.com")!!
    private val pubKey = "7e7e9c42a91bfef19fa929e5fda1b72e0ebc1a4c1141673e2794234d86addf4e"
    private val mintUrl = "https://mint.example.com"

    private fun nwc(
        id: String,
        secret: String = "ab".repeat(32),
    ) = NwcWalletEntryNorm(id, "nwc-$id", Nip47WalletConnect.Nip47URINorm(pubKey, relay, secret = secret))

    private fun debit(id: String) = ClinkDebitWalletEntryNorm(id, "debit-$id", NDebit(pubKey, listOf(relay), "pointer-$id", null))

    private suspend fun walletEvent(): CashuWalletEvent {
        val me = NostrSignerInternal(KeyPair())
        return me.sign(CashuWalletEvent.build(listOf(mintUrl), "11".repeat(32), me))
    }

    /**
     * Ecash melted over Lightning pays any invoice once a cashu wallet exists, whatever signs
     * for the account, ranked after every Lightning wallet: it pays only what they refuse.
     */
    @Test
    fun aCashuWalletPaysInvoicesLastOnceItExists() =
        runBlocking {
            val accounts =
                listOf(
                    AccountSettings(keyPair = keyPair),
                    AccountSettings(keyPair = keyPair, externalSignerPackageName = "com.greenart7c3.nostrsigner"),
                    AccountSettings(
                        keyPair = keyPair,
                        remoteSignerBunkerUri = "bunker://example",
                        remoteSignerTransportKey = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
                    ),
                )

            for (settings in accounts) {
                assertNull(settings.firstPayer())
                settings.updateCashuWallet(walletEvent())
                assertEquals(PaymentSource.Cashu, settings.firstPayer())

                val a = nwc("a")
                settings.addNwcWallet(a)
                assertEquals(listOf(a.id, PaymentSource.Cashu.ID), settings.lightningPayers().map { it.id })
            }
        }

    @Test
    fun anotherWalletAppTurnsEveryInAppPayerOff() {
        val settings = AccountSettings(keyPair = keyPair)
        settings.addNwcWallet(nwc("a"))

        assertTrue(settings.setDefaultPaymentSource(EXTERNAL_WALLET_APP_ID))

        // Every payment then hands the invoice to a wallet app, and an older version reads the same.
        assertNull(settings.firstPayer())
        assertTrue(settings.walletAppFallback())
        assertEquals(EXTERNAL_WALLET_APP_ID, settings.legacyDefaultPaymentSourceId())
    }

    @Test
    fun anUnpickableIdIsStillRefused() {
        val settings = AccountSettings(keyPair = keyPair)

        assertFalse(settings.setDefaultPaymentSource("no-such-source"))
        assertNull(settings.paymentOrder.value)
    }

    /** Adding, removing and restoring wallets never writes the old id: nothing keeps it in step by hand. */
    @Test
    fun walletChangesNeverWriteTheOldDefault() {
        val settings = AccountSettings(keyPair = keyPair)
        settings.addNwcWallet(nwc("a"))
        settings.addClinkDebitWallet(debit("b"))
        settings.removeNwcWallet("a")
        settings.mergeRestoredNwcWallets(NwcBackupPayload(wallets = listOf(nwc("c").denormalize()!!), defaultId = "c"))

        assertNull(settings.defaultPaymentSourceId.value)
        assertNull(settings.paymentOrder.value)
        // With no order stored, the new account's order: NWC wallets, then CLINK debits.
        assertEquals(listOf("c", "b"), settings.lightningPayers().map { it.id })
    }

    /**
     * The previous version stored the id of an NWC wallet, a CLINK debit or the cashu wallet,
     * or nothing. Upgrading keeps that pick paying first, and an older version still reads it.
     */
    @Test
    fun upgradingKeepsTheDefaultTheAccountAlreadyHas() {
        val nwc = nwc("a5f0")
        val debit = debit("c71e")
        val settings = AccountSettings(keyPair = keyPair)
        settings.nwcWallets.value = listOf(nwc)
        settings.clinkDebitWallets.value = listOf(debit)

        settings.defaultPaymentSourceId.value = nwc.id
        assertEquals(PaymentSource.Nwc(nwc), settings.firstPayer())

        settings.defaultPaymentSourceId.value = debit.id
        assertEquals(PaymentSource.ClinkDebit(debit), settings.firstPayer())
        assertEquals(debit.id, settings.legacyDefaultPaymentSourceId())

        // Nothing picked: the first wallet pays, and an older version still reads nothing.
        settings.defaultPaymentSourceId.value = null
        assertEquals(PaymentSource.Nwc(nwc), settings.firstPayer())
        assertNull(settings.legacyDefaultPaymentSourceId())
    }

    /** A picked cashu wallet pays first once it arrives from the relays, and the next source pays until then. */
    @Test
    fun aPickedCashuWalletPaysFirstOnceItExists() =
        runBlocking {
            val nwc = nwc("a")
            val settings = AccountSettings(keyPair = keyPair)
            settings.nwcWallets.value = listOf(nwc)
            settings.defaultPaymentSourceId.value = PaymentSource.Cashu.ID

            assertEquals(PaymentSource.Nwc(nwc), settings.firstPayer())

            settings.updateCashuWallet(walletEvent())
            assertEquals(PaymentSource.Cashu, settings.firstPayer())
        }

    /**
     * Whether a wallet exists is a flow: it changes when the wallet is created, restored from
     * relays or removed, with the Wallet tab open or not.
     */
    @Test
    fun theWalletsPresenceIsAFlowThatFollowsTheWallet() =
        runBlocking {
            val settings = AccountSettings(keyPair = keyPair)
            assertFalse(settings.cashuWalletConfigured.value)
            assertNull(settings.firstPayer())

            settings.updateCashuWallet(walletEvent())
            assertTrue(settings.cashuWalletConfigured.value)
            assertEquals(PaymentSource.Cashu, settings.firstPayer())

            settings.clearCashuWallet()
            assertFalse(settings.cashuWalletConfigured.value)
            assertNull(settings.firstPayer())
        }

    /**
     * An iOS build with the wallets turned off (an individual App Store account, 3.1.5(i))
     * offers no cashu wallet and shows none of its screens, so it never pays from it.
     */
    @Test
    fun aFrontEndThatOffersNoCashuWalletPaysFromTheNextSource() =
        runBlocking {
            val nwc = nwc("a5f0")
            val settings = AccountSettings(keyPair = keyPair)
            settings.nwcWallets.value = listOf(nwc)
            settings.updateCashuWallet(walletEvent())
            settings.defaultPaymentSourceId.value = PaymentSource.Cashu.ID

            InAppWallets.offered = false
            try {
                assertEquals(listOf(PaymentSource.Nwc(nwc)), settings.lightningPayers())
                settings.nwcWallets.value = emptyList()
                assertNull(settings.firstPayer())
            } finally {
                InAppWallets.offered = true
            }

            // Offered again, the wallet pays again.
            assertEquals(PaymentSource.Cashu, settings.firstPayer())
        }

    /** The id an older version reads follows the order as it is saved: the first Lightning payer, or a wallet app. */
    @Test
    fun theLegacyIdIsDerivedFromTheOrder() {
        val settings = AccountSettings(keyPair = keyPair)
        val a = nwc("a")
        val b = debit("b")
        settings.addNwcWallet(a)
        settings.addClinkDebitWallet(b)
        assertEquals(PaymentSource.Nwc(a), settings.firstPayer())

        settings.updatePaymentOrder(PaymentOrder.move(settings.paymentRoutes(), b.id, -1))
        assertEquals(listOf(b.id, a.id), settings.lightningPayers().map { it.id })
        assertEquals(b.id, settings.legacyDefaultPaymentSourceId())

        settings.updatePaymentOrder(settings.paymentRoutes().map { it.copy(enabled = false) })
        assertNull(settings.firstPayer())
        assertEquals(EXTERNAL_WALLET_APP_ID, settings.legacyDefaultPaymentSourceId())

        settings.changeWalletAppFallback(false)
        assertFalse(settings.walletAppFallback())

        // Picking one wallet, as a command line does, turns it on and puts it first.
        assertTrue(settings.setDefaultPaymentSource(a.id))
        assertEquals(listOf(a.id), settings.lightningPayers().map { it.id })
        assertFalse(settings.walletAppFallback())
        // Nothing ever wrote the old id.
        assertNull(settings.defaultPaymentSourceId.value)
    }

    /** A wallet added after the order was edited goes last, and pays when the others refuse. */
    @Test
    fun aWalletAddedLaterJoinsTheEndOfTheOrder() {
        val settings = AccountSettings(keyPair = keyPair)
        settings.addNwcWallet(nwc("a"))
        settings.updatePaymentOrder(settings.paymentRoutes())
        settings.addClinkDebitWallet(debit("b"))
        assertEquals(listOf("a", "b"), settings.lightningPayers().map { it.id })
    }

    /** Wallets restored from a backup join the end of the order, the backup's default first among them. */
    @Test
    fun restoredWalletsJoinTheOrderWithTheBackupsDefaultFirst() {
        val settings = AccountSettings(keyPair = keyPair)
        settings.addClinkDebitWallet(debit("b"))
        settings.updatePaymentOrder(settings.paymentRoutes().map { it.copy(enabled = false) })
        assertEquals(EXTERNAL_WALLET_APP_ID, settings.legacyDefaultPaymentSourceId())

        val x = nwc("x")
        val y = nwc("y", secret = "cd".repeat(32))
        val payload = NwcBackupPayload(wallets = listOf(x.denormalize()!!, y.denormalize()!!), defaultId = "y")
        assertEquals(2, settings.mergeRestoredNwcWallets(payload))
        assertEquals(listOf("y", "x"), settings.lightningPayers().map { it.id })
        assertEquals("y", settings.legacyDefaultPaymentSourceId())
    }

    /** The wallet NWC-only payments use is the first NWC wallet the order has on, and none when all are off. */
    @Test
    fun nwcOnlyPaymentsUseTheFirstNwcWalletThatIsOn() {
        val settings = AccountSettings(keyPair = keyPair)
        val a = nwc("a")
        // Another connection: one with the same URI is refused as a duplicate.
        val c = nwc("c", secret = "cd".repeat(32))
        settings.addClinkDebitWallet(debit("b"))
        settings.addNwcWallet(a)
        settings.addNwcWallet(c)
        assertEquals(a, settings.payingNwcWallet())
        assertEquals(a, settings.editableNwcWallet())

        settings.updatePaymentOrder(settings.paymentRoutes().map { if (it.route.id == a.id) it.copy(enabled = false) else it })
        assertEquals(c, settings.payingNwcWallet())

        settings.updatePaymentOrder(settings.paymentRoutes().map { it.copy(enabled = false) })
        assertNull(settings.payingNwcWallet())
        // The zap settings still edit a connection when every NWC wallet is off.
        assertEquals(a, settings.editableNwcWallet())
    }
}
