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

import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.GetBalanceSuccessResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcError
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcErrorCode
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcErrorResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.PayMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.PaySuccessResponse
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The BOLT12 zap the app's zap button and `amy zap --with nwc` both send (NIP-B1). */
class Bolt12ZapSenderTest {
    private val me = NostrSignerInternal(KeyPair())
    private val them = NostrSignerInternal(KeyPair())
    private val offer = "lno1qgsqvgnwgcg35z6ee2h3yczraddm72xrfua9uve2rlrm9deu7xyfzrc"

    @Test
    fun aPublicZapBindsAnIntentSignedByTheSender() =
        runTest {
            val prepared = Bolt12ZapSender.prepare(me, them.pubKey, null, offer, 21_000L, "gm", ZapReceiptEvent.ZapType.PUBLIC)
            val intent = assertNotNull(prepared.intent)
            assertEquals(me.pubKey, intent.pubKey)
            val pay = prepared.request as PayMethod
            assertEquals("bitcoin:?lno=$offer", pay.params?.payment)
            assertEquals(21_000L, pay.params?.amount)
            assertTrue(
                pay.params
                    ?.payer_note
                    .orEmpty()
                    .contains(intent.id),
                "the payer note names the intent",
            )
        }

    @Test
    fun anAnonymousZapUsesAThrowawayKey() =
        runTest {
            val event = them.sign<TextNoteEvent>(1_700_000_000L, TextNoteEvent.KIND, emptyArray(), "hi")
            val first = Bolt12ZapSender.prepare(me, them.pubKey, event, offer, 21_000L, "", ZapReceiptEvent.ZapType.ANONYMOUS)
            val second = Bolt12ZapSender.prepare(me, them.pubKey, event, offer, 21_000L, "", ZapReceiptEvent.ZapType.ANONYMOUS)
            assertNotEquals(me.pubKey, first.intent!!.pubKey)
            assertNotEquals(first.intent.pubKey, second.intent!!.pubKey, "a fresh key every time")
        }

    @Test
    fun aNonZapPaysTheOfferWithoutAnIntent() =
        runTest {
            val prepared = Bolt12ZapSender.prepare(me, them.pubKey, null, offer, 21_000L, "", ZapReceiptEvent.ZapType.NONZAP)
            assertNull(prepared.intent)
            assertNull((prepared.request as PayMethod).params?.payer_note)
            assertEquals(Bolt12ZapSender.Outcome.PaidNonZap, Bolt12ZapSender.complete(prepared, PaySuccessResponse()) { true })
        }

    @Test
    fun aRefusalIsNotPaidAndKeepsItsCode() =
        runTest {
            val prepared = Bolt12ZapSender.prepare(me, them.pubKey, null, offer, 21_000L, "", ZapReceiptEvent.ZapType.PUBLIC)
            val outcome = Bolt12ZapSender.complete(prepared, NwcErrorResponse(NwcMethod.PAY, NwcError(NwcErrorCode.NOT_IMPLEMENTED, "no offers"))) { true }
            val notPaid = assertIs<Bolt12ZapSender.Outcome.NotPaid>(outcome)
            assertEquals(NwcErrorCode.NOT_IMPLEMENTED, notPaid.code)
        }

    @Test
    fun aPaymentWithoutAProofPublishesNothing() =
        runTest {
            val prepared = Bolt12ZapSender.prepare(me, them.pubKey, null, offer, 21_000L, "", ZapReceiptEvent.ZapType.PUBLIC)
            assertEquals(Bolt12ZapSender.Outcome.PaidNoReceipt, Bolt12ZapSender.complete(prepared, PaySuccessResponse(PaySuccessResponse.PayResult(preimage = "00"))) { true })
        }

    @Test
    fun anUnreadableOrForeignReplyIsUnconfirmedNotPaid() =
        runTest {
            val zap = Bolt12ZapSender.prepare(me, them.pubKey, null, offer, 21_000L, "", ZapReceiptEvent.ZapType.PUBLIC)
            val nonZap = Bolt12ZapSender.prepare(me, them.pubKey, null, offer, 21_000L, "", ZapReceiptEvent.ZapType.NONZAP)
            assertEquals(Bolt12ZapSender.Outcome.Unconfirmed, Bolt12ZapSender.complete(zap, null) { true })
            assertEquals(Bolt12ZapSender.Outcome.Unconfirmed, Bolt12ZapSender.complete(nonZap, null) { true })
            assertEquals(Bolt12ZapSender.Outcome.Unconfirmed, Bolt12ZapSender.complete(zap, GetBalanceSuccessResponse(GetBalanceSuccessResponse.GetBalanceResult(1000))) { true })
        }
}
