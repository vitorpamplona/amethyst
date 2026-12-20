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

/** The one decision behind both the zap button and the Wallet tab's default marker. */
class DefaultPaymentSourceTest {
    private val keyPair = KeyPair()
    private val relay = RelayUrlNormalizer.normalizeOrNull("wss://relay.example.com")!!
    private val pubKey = "7e7e9c42a91bfef19fa929e5fda1b72e0ebc1a4c1141673e2794234d86addf4e"
    private val mintUrl = "https://mint.example.com"

    private fun nwc(id: String) = NwcWalletEntryNorm(id, "nwc-$id", Nip47WalletConnect.Nip47URINorm(pubKey, relay, secret = "ab".repeat(32)))

    private fun debit(id: String) = ClinkDebitWalletEntryNorm(id, "debit-$id", NDebit(pubKey, listOf(relay), "pointer-$id", null))

    private suspend fun walletEvent(): CashuWalletEvent {
        val me = NostrSignerInternal(KeyPair())
        return me.sign(CashuWalletEvent.build(listOf(mintUrl), "11".repeat(32), me))
    }

    /**
     * A cashu wallet is no default until the account picks it, whatever signs for the account.
     * A payment from it melts ecash with no step in between to confirm, and many of these
     * wallets were set up only to receive nutzaps: on upgrade they keep paying as they did,
     * through a wallet app that confirms before it pays.
     */
    @Test
    fun aCashuWalletIsNoDefaultUntilTheAccountPicksIt() =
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
                settings.updateCashuWallet(walletEvent())
                assertNull(settings.defaultPaymentSource())

                settings.defaultPaymentSourceId.value = PaymentSource.Cashu.ID
                assertEquals(PaymentSource.Cashu, settings.defaultPaymentSource())
            }
        }

    @Test
    fun anotherWalletAppCanBePickedAsTheDefaultAndIsNoSource() {
        val settings = AccountSettings(keyPair = keyPair)
        settings.defaultPaymentSourceId.value = PaymentSource.Cashu.ID

        assertTrue(settings.setDefaultPaymentSource(EXTERNAL_WALLET_APP_ID))

        // Kept as the pick, so it survives a restart, and resolved to nothing: every payment
        // then hands the invoice to a wallet app.
        assertEquals(EXTERNAL_WALLET_APP_ID, settings.defaultPaymentSourceId.value)
        assertNull(settings.defaultPaymentSource())
    }

    @Test
    fun anUnpickableIdIsStillRefused() {
        val settings = AccountSettings(keyPair = keyPair)

        assertFalse(settings.setDefaultPaymentSource("no-such-source"))
        assertNull(settings.defaultPaymentSourceId.value)
    }

    /**
     * The previous version stored the id of an NWC wallet or of a CLINK debit, or nothing. The
     * cashu wallet and "Another wallet app" are new candidates: neither may move a default the
     * account already has.
     */
    @Test
    fun upgradingKeepsTheDefaultTheAccountAlreadyHas() {
        val nwc = nwc("a5f0")
        val debit = debit("c71e")
        val settings = AccountSettings(keyPair = keyPair)
        settings.nwcWallets.value = listOf(nwc)
        settings.clinkDebitWallets.value = listOf(debit)

        settings.defaultPaymentSourceId.value = nwc.id
        assertEquals(PaymentSource.Nwc(nwc), settings.defaultPaymentSource())

        settings.defaultPaymentSourceId.value = debit.id
        assertEquals(PaymentSource.ClinkDebit(debit), settings.defaultPaymentSource())

        // Nothing picked: the first wallet still pays, and resolving it picks nothing.
        settings.defaultPaymentSourceId.value = null
        assertEquals(PaymentSource.Nwc(nwc), settings.defaultPaymentSource())
        assertNull(settings.defaultPaymentSourceId.value)
    }

    /** A pick that names the cashu wallet resolves only while a wallet exists. */
    @Test
    fun withoutACashuWalletThePickFallsToTheNextSource() =
        runBlocking {
            val settings = AccountSettings(keyPair = keyPair)
            settings.defaultPaymentSourceId.value = PaymentSource.Cashu.ID

            assertNull(settings.defaultPaymentSource())

            // Restored from the relays: the kept pick resolves.
            settings.updateCashuWallet(walletEvent())
            assertEquals(PaymentSource.Cashu, settings.defaultPaymentSource())
        }

    /**
     * Whether a wallet exists is what the default's resolution and the Wallet tab's marker
     * depend on, so it is a flow: it changes when the wallet is created, restored from relays
     * or removed, with the tab open or not. A pick kept from another device resolves once the
     * wallet arrives from the relays.
     */
    @Test
    fun theWalletsPresenceIsAFlowThatFollowsTheWallet() =
        runBlocking {
            val settings = AccountSettings(keyPair = keyPair)
            settings.defaultPaymentSourceId.value = PaymentSource.Cashu.ID
            assertFalse(settings.cashuWalletConfigured.value)
            assertNull(settings.defaultPaymentSource())

            settings.updateCashuWallet(walletEvent())
            assertTrue(settings.cashuWalletConfigured.value)
            assertEquals(PaymentSource.Cashu, settings.defaultPaymentSource())

            settings.clearCashuWallet()
            assertFalse(settings.cashuWalletConfigured.value)
            assertNull(settings.defaultPaymentSource())
        }

    /**
     * An iOS build with the wallets turned off (an individual App Store account, 3.1.5(i))
     * offers no cashu wallet and shows none of its screens: the user could neither see the
     * balance nor pick the wallet, so it pays from the next source, the one picked after it or
     * another wallet app. The pick itself is kept for the front ends that offer the wallet.
     */
    @Test
    fun aFrontEndThatOffersNoCashuWalletPaysFromTheNextSource() =
        runBlocking {
            val nwc = nwc("a5f0")
            val settings = AccountSettings(keyPair = keyPair)
            settings.nwcWallets.value = listOf(nwc)
            settings.updateCashuWallet(walletEvent())

            InAppWallets.offered = false
            try {
                settings.defaultPaymentSourceId.value = PaymentSource.Cashu.ID
                assertEquals(PaymentSource.Nwc(nwc), settings.defaultPaymentSource())

                settings.nwcWallets.value = emptyList()
                assertNull(settings.defaultPaymentSource())

                settings.defaultPaymentSourceId.value = null
                assertNull(settings.defaultPaymentSource())
            } finally {
                InAppWallets.offered = true
            }

            // Offered again, the wallet pays again, picked.
            assertNull(settings.defaultPaymentSource())
            settings.defaultPaymentSourceId.value = PaymentSource.Cashu.ID
            assertEquals(PaymentSource.Cashu, settings.defaultPaymentSource())
        }

    /** Editing the order keeps the old default id pointing at the first Lightning payer, for its readers. */
    @Test
    fun theStoredOrderPicksTheFirstPayerAndMirrorsIt() {
        val settings = AccountSettings(keyPair = keyPair)
        val a = nwc("a")
        val b = debit("b")
        settings.addNwcWallet(a)
        settings.addClinkDebitWallet(b)
        assertEquals(PaymentSource.Nwc(a), settings.defaultPaymentSource())

        settings.updatePaymentOrder(PaymentOrder.move(settings.paymentRoutes(), b.id, -1))
        assertEquals(listOf(b.id, a.id), settings.lightningPayers().map { it.id })
        assertEquals(b.id, settings.defaultPaymentSourceId.value)

        settings.updatePaymentOrder(settings.paymentRoutes().map { it.copy(enabled = false) })
        assertNull(settings.defaultPaymentSource())
        assertEquals(EXTERNAL_WALLET_APP_ID, settings.defaultPaymentSourceId.value)

        settings.changeWalletAppFallback(false)
        assertFalse(settings.walletAppFallback())

        // Picking one wallet, as a command line does, turns it on and puts it first.
        assertTrue(settings.setDefaultPaymentSource(a.id))
        assertEquals(listOf(a.id), settings.lightningPayers().map { it.id })
        assertFalse(settings.walletAppFallback())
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

    /** Wallets restored from a backup join the order like added ones, and the mirror follows. */
    @Test
    fun restoredWalletsMoveTheMirror() {
        val settings = AccountSettings(keyPair = keyPair)
        settings.addClinkDebitWallet(debit("b"))
        settings.updatePaymentOrder(settings.paymentRoutes().map { it.copy(enabled = false) })
        assertEquals(EXTERNAL_WALLET_APP_ID, settings.defaultPaymentSourceId.value)

        val restored = nwc("a")
        assertEquals(1, settings.mergeRestoredNwcWallets(NwcBackupPayload(wallets = listOf(restored.denormalize()!!))))
        assertEquals(listOf("a"), settings.lightningPayers().map { it.id })
        assertEquals("a", settings.defaultPaymentSourceId.value)
    }

    /** The wallet NWC-only payments use is the first NWC wallet the order has on, and none when all are off. */
    @Test
    fun nwcOnlyPaymentsUseTheFirstNwcWalletThatIsOn() {
        val settings = AccountSettings(keyPair = keyPair)
        val a = nwc("a")
        // Another connection: one with the same URI is refused as a duplicate.
        val c = NwcWalletEntryNorm("c", "nwc-c", Nip47WalletConnect.Nip47URINorm(pubKey, relay, secret = "cd".repeat(32)))
        settings.addClinkDebitWallet(debit("b"))
        settings.addNwcWallet(a)
        settings.addNwcWallet(c)
        assertEquals(a, settings.payingNwcWallet())

        settings.updatePaymentOrder(settings.paymentRoutes().map { if (it.route.id == a.id) it.copy(enabled = false) else it })
        assertEquals(c, settings.payingNwcWallet())

        settings.updatePaymentOrder(settings.paymentRoutes().map { it.copy(enabled = false) })
        assertNull(settings.payingNwcWallet())
    }
}
