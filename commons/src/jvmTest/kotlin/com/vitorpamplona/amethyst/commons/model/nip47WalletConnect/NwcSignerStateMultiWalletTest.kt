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
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip47WalletConnect.Nip47WalletConnect
import com.vitorpamplona.quartz.nip47WalletConnect.events.NwcRequestEvent
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.PayInvoiceMethod
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * With several NWC wallets, a payment can go through any of them (the order's fallbacks), so
 * each wallet's requests and replies must be read with that wallet's own client key.
 */
class NwcSignerStateMultiWalletTest {
    private fun wallet(id: String): NwcWalletEntryNorm =
        NwcWalletEntryNorm(
            id = id,
            name = "wallet-$id",
            uri =
                Nip47WalletConnect.Nip47URINorm(
                    pubKeyHex = KeyPair().pubKey.toHexKey(),
                    relayUri = RelayUrlNormalizer.normalize("wss://nwc-$id.example.com"),
                    secret = KeyPair().privKey!!.toHexKey(),
                ),
        )

    private fun clientSigner(wallet: NwcWalletEntryNorm) = NostrSignerInternal(KeyPair(wallet.uri.secret!!.hexToByteArray()))

    @Test
    fun everyWalletsRequestsAreReadWithItsOwnKey() =
        runBlocking {
            val a = wallet("a")
            val b = wallet("b")
            val settings = AccountSettings(KeyPair())
            settings.addNwcWallet(a)
            settings.addNwcWallet(b)

            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val state =
                    NwcSignerState(
                        signer = NostrSignerInternal(KeyPair()),
                        nwcFilterAssembler = { error("no relay in this test") },
                        cache = LocalCache,
                        scope = scope,
                        settings = settings,
                    )

                for (wallet in listOf(a, b)) {
                    val request = NwcRequestEvent.createRequest(PayInvoiceMethod.create("lnbc1-${wallet.id}"), wallet.uri.pubKeyHex, clientSigner(wallet))
                    assertTrue(state.isNIP47Author(request.pubKey))
                    val decrypted = state.decryptRequest(request) as? PayInvoiceMethod
                    assertEquals("lnbc1-${wallet.id}", decrypted?.params?.invoice)
                }

                // A key no wallet holds is no author of ours, and its request is not read.
                val stranger = NwcRequestEvent.createRequest(PayInvoiceMethod.create("lnbc1-x"), a.uri.pubKeyHex, NostrSignerInternal(KeyPair()))
                assertFalse(state.isNIP47Author(stranger.pubKey))
                assertNull(state.decryptRequest(stranger))

                // The NWC-only payments use the first NWC wallet the order has on.
                assertEquals(a.uri, state.defaultWalletUri.value)
            } finally {
                scope.cancel()
            }
        }
}
