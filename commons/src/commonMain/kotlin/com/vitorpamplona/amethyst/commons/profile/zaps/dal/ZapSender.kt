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
package com.vitorpamplona.amethyst.commons.profile.zaps.dal

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip57Zaps.PrivateZapEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.zap.Bolt12ZapEvent
import com.vitorpamplona.quartz.nipBCOnchainZaps.zap.OnchainZapEvent
import com.vitorpamplona.quartz.utils.BigDecimal
import com.vitorpamplona.quartz.utils.compareToValue
import com.vitorpamplona.quartz.utils.plus

/**
 * Who paid a zap, how many sats, and the payer's message, as the profile's zap tab counts it
 * ([UserProfileZapsViewModel]).
 */
class ZapSender(
    val sender: HexKey,
    val amount: BigDecimal,
    val message: String?,
)

/**
 * The sender of [zapEvent]: with no zap request, the receipt's own author (the LNURL server);
 * otherwise the request's author, except that a private zap names its real sender only inside
 * the encrypted request, opened when [canDecrypt] (the zaps are the logged-in user's).
 */
suspend fun zapSenderOf(
    zapEvent: ZapReceiptEvent,
    account: Account,
    canDecrypt: Boolean,
): ZapSender = zapSenderOf(zapEvent) { if (canDecrypt) account.privateZapsDecryptionCache.decryptPrivateZap(it) else null }

/** [zapSenderOf] for a caller without an [Account]: [open] decrypts a private zap's request, or returns null. */
suspend fun zapSenderOf(
    zapEvent: ZapReceiptEvent,
    open: suspend (ZapRequestEvent) -> PrivateZapEvent?,
): ZapSender {
    val amount = zapEvent.amount ?: BigDecimal(0)
    val zapRequest = zapEvent.zapRequest ?: return ZapSender(zapEvent.pubKey, amount, null)
    if (zapRequest.isPrivateZap()) {
        val opened = open(zapRequest)
        if (opened != null) return ZapSender(opened.pubKey, amount, opened.content)
    }
    return ZapSender(zapRequest.pubKey, amount, zapRequest.content)
}

/** An on-chain zap (NIP-BC): its author, for the amount it claims. */
fun zapSenderOf(event: OnchainZapEvent) = ZapSender(event.pubKey, BigDecimal(event.claimedAmountInSats() ?: 0L), event.content)

/** A BOLT12 zap (NIP-B1): the payer is the `P` tag, an anonymous one falls back to the event's key; [Bolt12ZapEvent.amount] is in millisats. */
fun zapSenderOf(event: Bolt12ZapEvent) = ZapSender(event.payer() ?: event.pubKey, BigDecimal((event.amount() ?: 0L) / 1000), event.content)

/** Any of the three zap kinds the profile counts; null for another event. */
suspend fun zapSenderOf(
    event: Event,
    account: Account,
    canDecrypt: Boolean,
): ZapSender? =
    when (event) {
        is ZapReceiptEvent -> zapSenderOf(event, account, canDecrypt)
        is OnchainZapEvent -> zapSenderOf(event)
        is Bolt12ZapEvent -> zapSenderOf(event)
        else -> null
    }

/** [this] summed by sender, the largest first; equal amounts by pubkey, so the order is stable. */
fun Iterable<ZapSender>.totalsBySender(): List<ZapSender> {
    val totals = LinkedHashMap<HexKey, BigDecimal>()
    forEach { totals[it.sender] = (totals[it.sender] ?: BigDecimal(0)) + it.amount }
    return totals
        .map { (sender, amount) -> ZapSender(sender, amount, null) }
        .sortedWith(Comparator<ZapSender> { a, b -> b.amount.compareToValue(a.amount) }.thenBy { it.sender })
}
