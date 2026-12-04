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

import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip47WalletConnect.Nip47WalletConnect
import com.vitorpamplona.quartz.nip47WalletConnect.events.NwcNotificationEvent
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcTransaction
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.PaymentReceivedNotification
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A NIP-47 `payment_received` notification only counts when the wallet service signed it. The
 * wallet's relay (or anyone) can publish a kind 23197 that p-tags the client key and encrypt it
 * from its own key, which the notification's author decides.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NwcNotificationSenderTest {
    private val walletService = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000009".hexToByteArray()))
    private val attacker = NostrSignerInternal(KeyPair("000000000000000000000000000000000000000000000000000000000000000a".hexToByteArray()))
    private val clientSecret = "000000000000000000000000000000000000000000000000000000000000000b"
    private val client = NostrSignerInternal(KeyPair(clientSecret.hexToByteArray()))

    private val walletUri =
        Nip47WalletConnect.Nip47URINorm(
            pubKeyHex = walletService.pubKey,
            relayUri = RelayUrlNormalizer.normalizeOrNull("wss://wallet.example.com/")!!,
            secret = clientSecret,
        )

    private fun payment(amountMsats: Long) = PaymentReceivedNotification(NwcTransaction(type = "incoming", amount = amountMsats))

    @Test
    fun onlyTheWalletServiceCanReportAPayment() =
        runTest {
            val entry = NwcWalletEntryNorm("w1", "Wallet", walletUri)
            val settings =
                mockk<AccountSettings>(relaxed = true).also {
                    every { it.nwcWallets } returns MutableStateFlow(listOf(entry))
                    every { it.defaultPaymentSourceId } returns MutableStateFlow<String?>(null)
                    every { it.defaultZapPaymentRequest() } returns walletUri
                }
            val state = NwcSignerState(NostrSignerInternal(KeyPair()), { mockk(relaxed = true) }, LocalCache, backgroundScope, settings)

            val received = mutableListOf<Long?>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                state.incomingNonZapPayments.collect { received += it.amount }
            }

            val forged = NwcNotificationEvent.createNotification(payment(5_000_000_000), client.pubKey, attacker)
            state.handleIncomingNotification(forged)

            val genuine = NwcNotificationEvent.createNotification(payment(21_000), client.pubKey, walletService)
            val tampered = NwcNotificationEvent(genuine.id, genuine.pubKey, genuine.createdAt, genuine.tags, forged.content, genuine.sig)
            state.handleIncomingNotification(tampered)

            state.handleIncomingNotification(genuine)

            assertEquals(listOf<Long?>(21_000), received)
        }
}
