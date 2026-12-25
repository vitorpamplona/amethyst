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
package com.vitorpamplona.amethyst.commons.clink

import com.vitorpamplona.quartz.experimental.clink.pointers.NOffer
import com.vitorpamplona.quartz.experimental.clink.pointers.OfferPriceType
import kotlin.test.Test
import kotlin.test.assertEquals

class OfferInvoiceAmountTest {
    private fun offer(
        type: OfferPriceType,
        price: Long? = null,
    ) = NOffer(PUBKEY, emptyList(), "offer", type, price)

    @Test
    fun spontaneousOfferPaysTheTypedAmount() {
        assertEquals(OfferInvoiceAmount.Matches(1000), OfferInvoiceAmount.check(offer(OfferPriceType.SPONTANEOUS), 1000, INVOICE_1000_SATS))
    }

    @Test
    fun spontaneousOfferRefusesAnotherAmount() {
        assertEquals(OfferInvoiceAmount.WrongAmount(invoiceSats = 1000, expectedSats = 10), OfferInvoiceAmount.check(offer(OfferPriceType.SPONTANEOUS), 10, INVOICE_1000_SATS))
    }

    @Test
    fun fixedOfferPaysItsPrice() {
        assertEquals(OfferInvoiceAmount.Matches(1000), OfferInvoiceAmount.check(offer(OfferPriceType.FIXED, 1000), 1000, INVOICE_1000_SATS))
    }

    @Test
    fun fixedOfferFallsBackToItsPriceWhenNoAmountWasSent() {
        assertEquals(OfferInvoiceAmount.Matches(1000), OfferInvoiceAmount.check(offer(OfferPriceType.FIXED, 1000), null, INVOICE_1000_SATS))
        assertEquals(OfferInvoiceAmount.WrongAmount(1000, 21), OfferInvoiceAmount.check(offer(OfferPriceType.FIXED, 21), null, INVOICE_1000_SATS))
    }

    @Test
    fun fixedOfferWithoutAPriceNeedsApproval() {
        assertEquals(OfferInvoiceAmount.NeedsApproval(1000), OfferInvoiceAmount.check(offer(OfferPriceType.FIXED), null, INVOICE_1000_SATS))
    }

    @Test
    fun variableOfferNeedsApprovalUnlessItIsWhatWasTyped() {
        assertEquals(OfferInvoiceAmount.NeedsApproval(1000), OfferInvoiceAmount.check(offer(OfferPriceType.VARIABLE), 10, INVOICE_1000_SATS))
        assertEquals(OfferInvoiceAmount.NeedsApproval(1000), OfferInvoiceAmount.check(offer(OfferPriceType.VARIABLE), null, INVOICE_1000_SATS))
        assertEquals(OfferInvoiceAmount.Matches(1000), OfferInvoiceAmount.check(offer(OfferPriceType.VARIABLE), 1000, INVOICE_1000_SATS))
    }

    @Test
    fun amountlessInvoiceIsRefused() {
        assertEquals(OfferInvoiceAmount.NoAmount, OfferInvoiceAmount.check(offer(OfferPriceType.SPONTANEOUS), 1000, INVOICE_NO_AMOUNT))
        assertEquals(OfferInvoiceAmount.NoAmount, OfferInvoiceAmount.check(offer(OfferPriceType.VARIABLE), null, INVOICE_NO_AMOUNT))
    }

    @Test
    fun fractionalSatInvoiceIsRefused() {
        assertEquals(OfferInvoiceAmount.NotWholeSats, OfferInvoiceAmount.check(offer(OfferPriceType.SPONTANEOUS), 1000, INVOICE_1000_5_SATS))
    }

    @Test
    fun garbageIsRefused() {
        assertEquals(OfferInvoiceAmount.Unreadable, OfferInvoiceAmount.check(offer(OfferPriceType.SPONTANEOUS), 1000, "lnbc10u1notaninvoice"))
    }

    companion object {
        const val PUBKEY = "460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c"

        // One real invoice with its amount rewritten and its bech32 checksum recomputed (the
        // signature no longer verifies; the amount check never looks at it).
        const val INVOICE_1000_SATS = "lnbc10u1pjt9u0qsp553q90pj5mafzv20w45eqavned9tgwhl4q99n9s5ppcw24nzw3zeqpp5002kd3ktym67du86kj665fgaev7ka8ys7j5yz5fg686lr5e2gfkshp5dkk27nnuax05az3pk2r6ytxtvwn5j4xzsq9ajprhc7crjkmgvr3qxqyjw5qcqpjrzjqtzxvfsuxe4l92pf97tt4rcgpy2xalkmlwexh899wqxf83l8nwv4xzh0gvqq89qqqqqqqqlgqqqqq0gqvs9qxpqysgqx5mz04wd7kqu5zhhel9enr036hjrp4gga0nz084p2asjl36a0zmrk6mhqa249zsgqref2rlvhffm73u7rxgr47gden6rugup4ksvpzsq2w6s45"
        const val INVOICE_1000_5_SATS = "lnbc10000500p1pjt9u0qsp553q90pj5mafzv20w45eqavned9tgwhl4q99n9s5ppcw24nzw3zeqpp5002kd3ktym67du86kj665fgaev7ka8ys7j5yz5fg686lr5e2gfkshp5dkk27nnuax05az3pk2r6ytxtvwn5j4xzsq9ajprhc7crjkmgvr3qxqyjw5qcqpjrzjqtzxvfsuxe4l92pf97tt4rcgpy2xalkmlwexh899wqxf83l8nwv4xzh0gvqq89qqqqqqqqlgqqqqq0gqvs9qxpqysgqx5mz04wd7kqu5zhhel9enr036hjrp4gga0nz084p2asjl36a0zmrk6mhqa249zsgqref2rlvhffm73u7rxgr47gden6rugup4ksvpzsqnn04k5"
        const val INVOICE_NO_AMOUNT = "lnbc1pjt9u0qsp553q90pj5mafzv20w45eqavned9tgwhl4q99n9s5ppcw24nzw3zeqpp5002kd3ktym67du86kj665fgaev7ka8ys7j5yz5fg686lr5e2gfkshp5dkk27nnuax05az3pk2r6ytxtvwn5j4xzsq9ajprhc7crjkmgvr3qxqyjw5qcqpjrzjqtzxvfsuxe4l92pf97tt4rcgpy2xalkmlwexh899wqxf83l8nwv4xzh0gvqq89qqqqqqqqlgqqqqq0gqvs9qxpqysgqx5mz04wd7kqu5zhhel9enr036hjrp4gga0nz084p2asjl36a0zmrk6mhqa249zsgqref2rlvhffm73u7rxgr47gden6rugup4ksvpzsq2kfqxj"
    }
}
