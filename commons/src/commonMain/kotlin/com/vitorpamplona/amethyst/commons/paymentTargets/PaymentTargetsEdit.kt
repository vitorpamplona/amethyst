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
package com.vitorpamplona.amethyst.commons.paymentTargets

import com.vitorpamplona.amethyst.commons.model.payments.PaymentTargetTypes
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nipA3PaymentTargets.PaymentTarget
import com.vitorpamplona.quartz.nipA3PaymentTargets.PaymentTargetsEvent

/**
 * Editing a NIP-A3 payment-target list (kind 10133): the Payment Targets screen
 * ([PaymentTargetsViewModel]) and `amy payment-targets` add, remove and save the same way.
 */
object PaymentTargetsEdit {
    /** [type] and [authority] as stored: the NIP-A3 spelling of known aliases (btc -> bitcoin, cashapp -> cashme), trimmed. Null when either is blank. */
    fun normalize(
        type: String,
        authority: String,
    ): PaymentTarget? {
        val canonicalType = PaymentTargetTypes.canonical(type)
        val trimmedAuthority = authority.trim()
        if (canonicalType.isEmpty() || trimmedAuthority.isEmpty()) return null
        return PaymentTarget(canonicalType, trimmedAuthority)
    }

    /** [targets] with [type]:[authority] added, or null when it is blank or already listed. */
    fun add(
        targets: List<PaymentTarget>,
        type: String,
        authority: String,
    ): List<PaymentTarget>? {
        val target = normalize(type, authority) ?: return null
        if (targets.any { it.type == target.type && it.authority == target.authority }) return null
        return targets + target
    }

    /** [targets] without [type]:[authority] (matched as [normalize] stores it), or null when it is not listed. */
    fun remove(
        targets: List<PaymentTarget>,
        type: String,
        authority: String,
    ): List<PaymentTarget>? {
        val target = normalize(type, authority) ?: return null
        return if (target in targets) targets - target else null
    }

    /**
     * The signed list holding [targets]. An earlier list keeps its other tags and content;
     * an empty or missing one is replaced.
     */
    suspend fun sign(
        existing: PaymentTargetsEvent?,
        targets: List<PaymentTarget>,
        signer: NostrSigner,
    ): PaymentTargetsEvent =
        if (existing != null && existing.tags.isNotEmpty()) {
            PaymentTargetsEvent.updatePaymentTargets(existing, targets, signer)
        } else {
            PaymentTargetsEvent.create(targets, signer)
        }
}
