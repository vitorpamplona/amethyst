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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.orders

import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip19Bech32.bech32.Bech32
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderMessageEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderItemTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderStatus
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentMedium
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentOptionTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentProofTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.ShippingStatus

/** Two people, one order, and invoices whose preimage is known. */
object OrderTestKit {
    const val MERCHANT = "2e9130621de48a1b544a2c2b2b4a2e5b9f08afe473f773a1594ead071df2bffa"
    const val BUYER = "460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c"
    const val STRANGER = "82341f882b6eabcd2ba7f1ef90aad961cf074af15b9ef44a09f9d2a8fbfbe6a2"

    /** When the tests happen. */
    const val T0 = 1_786_953_600L
    val KEY = OrderKey(BUYER, MERCHANT, "o1")

    fun preimage(seed: Int = 1) = ByteArray(32) { (it + seed).toByte() }

    /** A valid invoice of [sats] whose secret is [preimage] of [seed]; the signature is zeros. */
    fun invoice(
        sats: Long? = 21_000,
        seed: Int = 1,
        madeAt: Long = T0,
        expirySeconds: Long = 600,
    ): String {
        val data = ArrayList<Byte>()
        for (i in 6 downTo 0) data.add(((madeAt shr (5 * i)) and 31).toByte())
        data.addAll(listOf(1, 1, 20))
        data.addAll(Bech32.eight2five(sha256(preimage(seed))))
        data.addAll(listOf(6, 0, 4))
        for (i in 3 downTo 0) data.add(((expirySeconds shr (5 * i)) and 31).toByte())
        repeat(104) { data.add(0) }
        return Bech32.encode(if (sats == null) "lnbc" else "lnbc${sats * 10}n", data, Bech32.Encoding.Bech32)
    }

    fun lightning(request: String) = PaymentOptionTag(PaymentMedium.LIGHTNING, request)

    fun proof(
        sats: Long? = 21_000,
        seed: Int = 1,
        preimage: String? = preimage(seed).toHexKey(),
    ) = PaymentProofTag(PaymentMedium.LIGHTNING, invoice(sats, seed), preimage)

    fun <T : OrderMessageEvent> rumor(
        author: String,
        template: EventTemplate<T>,
    ): T = RumorAssembler.assembleRumor(author, template)

    fun draft(
        sats: Long = 21_000,
        orderId: String = KEY.orderId,
        items: Long = 2,
    ) = OrderDraft(MERCHANT, listOf(OrderItemTag(Address(ClassifiedsEvent.KIND, MERCHANT, "mug"), items)), sats, orderId = orderId)

    fun order(
        at: Long = T0,
        sats: Long = 21_000,
        author: String = BUYER,
        orderId: String = KEY.orderId,
        items: Long = 2,
    ) = rumor(author, OrderTemplates.order(draft(sats, orderId, items), at))

    fun request(
        at: Long = T0 + 10,
        sats: Long = 21_000,
        options: List<PaymentOptionTag> = listOf(lightning(invoice(sats))),
        expiresAt: Long? = null,
        author: String = MERCHANT,
    ) = rumor(author, OrderTemplates.paymentRequest(KEY, sats, options, expiresAt, "", at))

    fun receipt(
        at: Long = T0 + 20,
        sats: Long = 21_000,
        proofs: List<PaymentProofTag> = listOf(proof(sats)),
        author: String = BUYER,
    ) = rumor(author, OrderTemplates.receipt(KEY, sats, proofs, "", at))

    fun status(
        status: OrderStatus,
        at: Long,
        author: String = MERCHANT,
    ) = rumor(author, OrderTemplates.status(KEY, author, status, "", at))

    fun shipping(
        status: ShippingStatus,
        at: Long,
        author: String = MERCHANT,
    ) = rumor(author, OrderTemplates.shipping(KEY, status, "TRACK1", "Post", null, "", at))

    fun reduce(
        vararg messages: OrderMessageEvent,
        me: String = BUYER,
    ) = OrderReducer.reduce(KEY, messages.toList(), me)
}
