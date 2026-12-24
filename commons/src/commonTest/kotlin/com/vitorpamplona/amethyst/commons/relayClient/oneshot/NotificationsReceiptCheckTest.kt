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
package com.vitorpamplona.amethyst.commons.relayClient.oneshot

import com.vitorpamplona.amethyst.commons.service.zaps.ZapReceiptCheck
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.nip57Zaps.validate.LnurlEndpointInfo
import com.vitorpamplona.quartz.nip57Zaps.validate.LnurlEndpointResolver
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** `amy notifications` judges zap receipts as `LocalCache` does: against the recipient's own LNURL provider. */
class NotificationsReceiptCheckTest {
    private val bob = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000002".hexToByteArray()))
    private val alice = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000003".hexToByteArray()))
    private val provider = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000004".hexToByteArray()))
    private val forger = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000005".hexToByteArray()))

    private val invoice =
        "lnbc1m1pjt9u0qsp553q90pj5mafzv20w45eqavned9tgwhl4q99n9s5ppcw24nzw3zeqpp5002kd3ktym67du86kj665fgaev7ka8ys7j5yz5fg686lr5e2gfkshp5dkk27nnuax05az3pk2r6ytxtvwn5j4xzsq9ajprhc7crjkmgvr3qxqyjw5qcqpjrzjqtzxvfsuxe4l92pf97tt4rcgpy2xalkmlwexh899wqxf83l8nwv4xzh0gvqq89qqqqqqqqlgqqqqq0gqvs9qxpqysgqx5mz04wd7kqu5zhhel9enr036hjrp4gga0nz084p2asjl36a0zmrk6mhqa249zsgqref2rlvhffm73u7rxgr47gden6rugup4ksvpzsqvds4pz"

    private suspend fun receipt(signer: NostrSignerInternal): ZapReceiptEvent {
        val request = alice.sign<ZapRequestEvent>(1_100, ZapRequestEvent.KIND, arrayOf(arrayOf("p", bob.pubKey), arrayOf("amount", "100000000"), arrayOf("relays", "wss://relay.example.com/")), "")
        return signer.sign(1_200, ZapReceiptEvent.KIND, arrayOf(arrayOf("p", bob.pubKey), arrayOf("bolt11", invoice), arrayOf("description", request.toJson())), "")
    }

    @Test
    fun aReceiptIsJudgedAgainstTheRecipientsProviderFetchedOnce() =
        runTest {
            val access = FakeRelayAccess()
            // Bob's profile is not in the store yet: it is fetched from the index relays once.
            access.publish(relay("index"), bob.sign(MetadataEvent.createNew(name = "bob", lnAddress = "bob@wallet.example", createdAt = 1_000)))
            val asked = mutableListOf<String>()
            val resolver =
                LnurlEndpointResolver {
                    asked += it
                    LnurlEndpointInfo(provider.pubKey, allowsNostr = true)
                }
            val check = NotificationsLoader.receiptCheck(access, resolver)

            assertEquals(ZapReceiptCheck.Verdict.Valid(), check(receipt(provider)))
            assertIs<ZapReceiptCheck.Verdict.Forged>(check(receipt(forger)))
            assertEquals(1, access.requests.size, "the profile is fetched once")
            assertEquals(listOf("https://wallet.example/.well-known/lnurlp/bob"), asked.distinct())
        }

    @Test
    fun withoutAProfileNothingVouches() =
        runTest {
            val check = NotificationsLoader.receiptCheck(FakeRelayAccess(), LnurlEndpointResolver { null })
            assertIs<ZapReceiptCheck.Verdict.Unverifiable>(check(receipt(provider)))
        }
}
