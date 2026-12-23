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
package com.vitorpamplona.amethyst.commons.service.zaps

import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.nip57Zaps.validate.LnurlEndpointInfo
import com.vitorpamplona.quartz.nip57Zaps.validate.LnurlEndpointResolver
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** A receipt counts only when the recipient's LNURL provider signed it (NIP-57 Appendix F). */
class ZapReceiptCheckTest {
    private val bob = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000002".hexToByteArray()))
    private val alice = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000003".hexToByteArray()))
    private val provider = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000004".hexToByteArray()))
    private val forger = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000005".hexToByteArray()))

    // Mainnet 100,000 sat invoice, from LnInvoiceUtilTest.
    private val invoice =
        "lnbc1m1pjt9u0qsp553q90pj5mafzv20w45eqavned9tgwhl4q99n9s5ppcw24nzw3zeqpp5002kd3ktym67du86kj665fgaev7ka8ys7j5yz5fg686lr5e2gfkshp5dkk27nnuax05az3pk2r6ytxtvwn5j4xzsq9ajprhc7crjkmgvr3qxqyjw5qcqpjrzjqtzxvfsuxe4l92pf97tt4rcgpy2xalkmlwexh899wqxf83l8nwv4xzh0gvqq89qqqqqqqqlgqqqqq0gqvs9qxpqysgqx5mz04wd7kqu5zhhel9enr036hjrp4gga0nz084p2asjl36a0zmrk6mhqa249zsgqref2rlvhffm73u7rxgr47gden6rugup4ksvpzsqvds4pz"

    private suspend fun receipt(
        signer: NostrSignerInternal,
        amountMsats: String = "100000000",
    ): ZapReceiptEvent {
        val request =
            alice.sign<ZapRequestEvent>(
                1_100,
                ZapRequestEvent.KIND,
                arrayOf(arrayOf("p", bob.pubKey), arrayOf("amount", amountMsats), arrayOf("relays", "wss://relay.example.com/")),
                "",
            )
        return signer.sign(1_200, ZapReceiptEvent.KIND, arrayOf(arrayOf("p", bob.pubKey), arrayOf("bolt11", invoice), arrayOf("description", request.toJson())), "")
    }

    private val providerInfo get() = LnurlEndpointInfo(provider.pubKey, allowsNostr = true)

    @Test
    fun theProvidersReceiptIsValid() =
        runTest {
            assertEquals(ZapReceiptCheck.Verdict.Valid(), ZapReceiptCheck.judge(receipt(provider), providerInfo, "bob@wallet.example"))
        }

    @Test
    fun aReceiptSignedBySomeoneElseIsForged() =
        runTest {
            assertIs<ZapReceiptCheck.Verdict.Forged>(ZapReceiptCheck.judge(receipt(forger), providerInfo, "bob@wallet.example"))
        }

    @Test
    fun aReceiptForAnotherAmountIsForged() =
        runTest {
            assertIs<ZapReceiptCheck.Verdict.Forged>(ZapReceiptCheck.judge(receipt(provider, amountMsats = "1000"), providerInfo, "bob@wallet.example"))
        }

    @Test
    fun withoutAnAddressOrAProviderNothingVouches() =
        runTest {
            val resolver = LnurlEndpointResolver { null }
            assertIs<ZapReceiptCheck.Verdict.Unverifiable>(ZapReceiptCheck.verify(receipt(provider), null, resolver))
            assertIs<ZapReceiptCheck.Verdict.Unverifiable>(ZapReceiptCheck.verify(receipt(provider), "bob@wallet.example", resolver))
        }

    @Test
    fun verifyAsksTheRecipientsProvider() =
        runTest {
            val asked = mutableListOf<String>()
            val resolver =
                LnurlEndpointResolver {
                    asked += it
                    providerInfo
                }
            assertEquals(ZapReceiptCheck.Verdict.Valid(), ZapReceiptCheck.verify(receipt(provider), "bob@wallet.example", resolver))
            assertIs<ZapReceiptCheck.Verdict.Forged>(ZapReceiptCheck.verify(receipt(forger), "bob@wallet.example", resolver))
            assertEquals("https://wallet.example/.well-known/lnurlp/bob", asked.first())
        }
}
