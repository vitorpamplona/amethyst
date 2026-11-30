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
package com.vitorpamplona.amethyst.commons.cashu.ops

import com.vitorpamplona.amethyst.commons.cashu.CashuWalletReader
import com.vitorpamplona.amethyst.commons.notices.CashuMeltNotice
import com.vitorpamplona.amethyst.commons.notices.CashuMeltOutcome
import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MeltQuoteBolt11ResponseDto
import com.vitorpamplona.quartz.nip60Cashu.token.CashuProof
import com.vitorpamplona.quartz.nip60Cashu.token.CashuTokenEvent
import com.vitorpamplona.quartz.nip60Cashu.token.TokenContent
import com.vitorpamplona.quartz.utils.secp256k1.Secp256k1
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A melt the mint did not decline is not a melt that did not pay. A mint reports a melt
 * PENDING while its Lightning backend routes, and a connection can drop after the mint took
 * the request; in both the invoice may still settle. Reporting either as
 * [MeltNotPaidException] — the promise that another rail can pay the invoice safely — would
 * let a caller pay it twice.
 */
class MeltUnconfirmedTest {
    private val mintUrl = "https://mint.example.com"
    private val keysetId = "01182e5f5e35aecd"

    private val me = NostrSignerInternal(KeyPair())
    private val published = mutableListOf<Event>()

    private fun walletOps(mint: FakeMint) = CashuWalletOps(signer = me, publish = { published += it }, mintTransport = mint.Transport())

    private fun quote() = MeltQuoteBolt11ResponseDto(quote = "q1", amount = 21, feeReserve = 2, state = "UNPAID")

    private suspend fun tokenEntry(amount: Long): TokenEntry {
        val proof =
            CashuProof(
                id = keysetId,
                amount = amount,
                secret = RandomInstance.bytes(32).toHexKey(),
                c = Secp256k1.pubKeyCompress(Secp256k1.pubkeyCreate(RandomInstance.bytes(32))).toHexKey(),
            )
        val content = TokenContent(mint = mintUrl, proofs = listOf(proof))
        return TokenEntry(me.sign(CashuTokenEvent.build(content, me)), content)
    }

    private suspend fun unspentSats(source: TokenEntry): Long {
        val events = listOf(source.event) + published.filterIsInstance<CashuTokenEvent>()
        val contents = CashuWalletReader(me).decryptTokens(events)
        return CashuWalletReader.computeUnspent(events, contents).sumOf { it.content.totalAmount() }
    }

    private suspend fun meltFailure(
        mint: FakeMint,
        source: TokenEntry,
    ): Throwable = runCatching { walletOps(mint).meltToLightning(mintUrl, quote(), listOf(source)) }.exceptionOrNull()!!

    @Test
    fun `a melt the mint reports pending is unconfirmed, not unpaid`() {
        runBlocking {
            // 23 = 21 + 2: no pre-swap, the source goes straight to the melt.
            val source = tokenEntry(23)
            val error = meltFailure(FakeMint(keysetId, meltStall = FakeMint.MeltStall.PENDING), source)

            assertTrue(error.toString(), error is MeltUnconfirmedException)
            assertTrue(error.toCashuMeltOutcome() is CashuMeltOutcome.Unconfirmed)
            // Nothing is rolled over or deleted: the source stays the wallet's until the mint decides.
            assertTrue(published.isEmpty())
            assertEquals(23L, unspentSats(source))
        }
    }

    @Test
    fun `a melt whose connection dropped is unconfirmed, not unpaid`() {
        runBlocking {
            val source = tokenEntry(23)
            val error = meltFailure(FakeMint(keysetId, meltStall = FakeMint.MeltStall.DROPPED), source)

            assertTrue(error.toString(), error is MeltUnconfirmedException)
            assertTrue(error.cashuMeltNotice is CashuMeltNotice.Unconfirmed)
            assertTrue(published.isEmpty())
        }
    }

    @Test
    fun `a pending melt after the pre-swap keeps the keep side and does not re-publish the send side`() {
        runBlocking {
            val source = tokenEntry(64)
            val error = meltFailure(FakeMint(keysetId, meltStall = FakeMint.MeltStall.PENDING), source)

            assertTrue(error.toString(), error is MeltUnconfirmedException)
            // The keep side (41) is published; the 23 sats the mint holds as PENDING are not,
            // and the notice says "Recover from seed" brings them back if the melt fails.
            val tokens = published.filterIsInstance<CashuTokenEvent>().map { it.tokenContent(me)!!.totalAmount() }
            assertEquals(listOf(41L), tokens)
            assertEquals(23L, (error as MeltUnconfirmedException).failure.unrecordedSats)
        }
    }

    /** 20005 "quote is pending" and 20006 "invoice already paid" are 400s that say the payment is under way or done. */
    @Test
    fun `a 4xx that says the payment is under way is unconfirmed`() {
        runBlocking {
            for (code in listOf(11002, 11004, 20005, 20006)) {
                published.clear()
                val error = meltFailure(FakeMint(keysetId, refuseMelt = true, meltRefusalCode = code), tokenEntry(23))

                assertTrue("$code: $error", error is MeltUnconfirmedException)
            }
        }
    }

    @Test
    fun `a melt the mint declines is still not paid`() {
        runBlocking {
            val source = tokenEntry(23)
            val error = meltFailure(FakeMint(keysetId, refuseMelt = true), source)

            assertTrue(error.toString(), error is MeltNotPaidException)
            assertTrue((error as MeltNotPaidException).failure is CashuMeltNotice.Refused)
            assertTrue(error.toCashuMeltOutcome() is CashuMeltOutcome.NotPaid)
        }
    }
}
