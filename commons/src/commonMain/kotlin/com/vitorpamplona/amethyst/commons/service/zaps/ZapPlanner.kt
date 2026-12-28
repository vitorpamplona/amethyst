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

import com.vitorpamplona.amethyst.commons.service.lnurl.LightningInvoiceResolver
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip53LiveActivities.streaming.LiveActivitiesEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.nip57Zaps.splits.ZapSplitSetup
import com.vitorpamplona.quartz.nip57Zaps.splits.ZapSplitSetupLnAddress
import com.vitorpamplona.quartz.nip57Zaps.splits.zapSplitSetup
import com.vitorpamplona.quartz.nip57Zaps.validate.LnurlForm
import com.vitorpamplona.quartz.nip75ZapGoals.ZapGoalEvent
import com.vitorpamplona.quartz.nip89AppHandlers.definition.AppDefinitionEvent
import kotlin.math.round

/**
 * One NIP-57 zap path for every front end: who a zap pays, what each share is, which relays
 * the receipt goes to, the signed kind-9734 request, and the LNURL invoice for it.
 *
 * The app's `ZapPaymentHandler` (zap button, splits, live streams, polls), its profile
 * zaps, the Android App Functions and `amy zap` all call it over their own [ZapContext], so
 * a zap request built by amy is the one the app would build. Paying the invoice is the
 * caller's: the app runs its payment order, amy pays through the wallet named by `--with`.
 */
object ZapPlanner {
    /**
     * One recipient of a zap. [lnAddress] and [bolt12Offer] are their routes, either may be
     * null; a recipient with neither cannot be paid. [pubKey] is null for a split tag that
     * names only a Lightning address, and for an app paid at its own `lud16`.
     */
    data class Recipient(
        val pubKey: HexKey?,
        val lnAddress: String?,
        val weight: Double = 1.0,
        val relay: NormalizedRelayUrl? = null,
        val bolt12Offer: String? = null,
    )

    /** One share of a zap with its signed request, null for a NONZAP (no request is sent). */
    data class PlannedZap(
        val recipient: Recipient,
        val lnAddress: String,
        val amountMillisats: Long,
        val request: ZapRequestEvent?,
    )

    /**
     * The invoice the recipient's LNURL service returned for a [planned] share.
     * [sentRequest] is the request the service actually received: null when it does not
     * advertise `allowsNostr` and the request was dropped, so the invoice commits to no zap
     * and no receipt will be published. Never report [PlannedZap.request] as sent without it.
     */
    data class ZapInvoice(
        val planned: PlannedZap,
        val bolt11: String,
        val sentRequest: ZapRequestEvent?,
    )

    /**
     * Who a zap of [event] pays, in order: its NIP-57 `zap` split tags; else a NIP-53 live
     * activity's hosts; else a NIP-89 app's own Lightning address, falling back to its
     * author; else the author. Recipients without a Lightning address stay in the list (they
     * may take BOLT12, and the caller tells the user about the rest).
     */
    suspend fun recipients(
        event: Event,
        ctx: ZapContext,
    ): List<Recipient> {
        val splits = event.zapSplitSetup()
        // Every person the zap may pay, and the author (whose inbox takes the receipt), in one
        // fetch instead of one per split recipient.
        val people =
            when {
                splits.isNotEmpty() -> splits.mapNotNull { (it as? ZapSplitSetup)?.pubKeyHex }
                event is LiveActivitiesEvent && event.hasHost() -> event.hosts().map { it.pubKey }
                else -> emptyList()
            }
        ctx.prefetch(people + event.pubKey)
        return when {
            splits.isNotEmpty() -> {
                splits.map { setup ->
                    when (setup) {
                        is ZapSplitSetupLnAddress -> Recipient(pubKey = null, lnAddress = setup.lnAddress, weight = setup.weight)
                        is ZapSplitSetup -> person(setup.pubKeyHex, ctx, setup.weight, setup.relay)
                    }
                }
            }

            event is LiveActivitiesEvent && event.hasHost() -> {
                event.hosts().map { person(it.pubKey, ctx, relay = it.relayHint) }
            }

            event is AppDefinitionEvent -> {
                val appLud16 = event.appMetaData()?.lnAddress()
                if (appLud16 != null) listOf(Recipient(pubKey = null, lnAddress = appLud16)) else listOf(person(event.pubKey, ctx))
            }

            else -> {
                listOf(person(event.pubKey, ctx))
            }
        }
    }

    private suspend fun person(
        pubKey: HexKey,
        ctx: ZapContext,
        weight: Double = 1.0,
        relay: NormalizedRelayUrl? = null,
    ) = Recipient(pubKey, ctx.lnAddressOf(pubKey), weight, relay, ctx.bolt12OfferOf(pubKey))

    /**
     * A share of [totalMillisats] by [weight] of [totalWeight], rounded to whole sats: what
     * an invoice can carry and what the user sees on screen.
     */
    fun shareMillisats(
        totalMillisats: Long,
        weight: Double,
        totalWeight: Double,
    ): Long {
        if (totalWeight <= 0.0) return 0L
        val shareValue = totalMillisats * (weight / totalWeight)
        return round(shareValue / 1000f).toLong() * 1000
    }

    /** The NIP-57 `lnurl` tag value (bech32 LNURL) for [lnAddress], or null when it does not parse. */
    fun lnurlTagFor(lnAddress: String): String? = LnurlForm.toUrl(lnAddress)?.let(LnurlForm::urlToBech32)

    /**
     * Where the receipt for a zap of [event] paying [recipientPubKey] is published: the NIP-29
     * room's host relays for group content, else the sender's NIP-65 inbox; plus the
     * recipient's and the author's inboxes so both see it. A NIP-75 goal's own `relays` always
     * join: the goal is tallied there, and the NIP says its zap requests MUST list them.
     * [extraRelays] are added as is.
     */
    suspend fun eventReceiptRelays(
        event: Event,
        recipientPubKey: HexKey?,
        ctx: ZapContext,
        extraRelays: Set<NormalizedRelayUrl> = emptySet(),
    ): Set<NormalizedRelayUrl> {
        val base = ctx.relayGroupHostsFor(event).ifEmpty { ctx.ownInboxRelays() }
        val recipientInbox = recipientPubKey?.let { ctx.inboxRelaysOf(it) }.orEmpty()
        val authorInbox = ctx.inboxRelaysOf(event.pubKey)
        val goalRelays = (event as? ZapGoalEvent)?.relays()?.relays.orEmpty()
        return base + goalRelays + recipientInbox + authorInbox + extraRelays
    }

    /** Where the receipt for a profile zap of [recipientPubKey] goes: the sender's and the recipient's inboxes. */
    suspend fun profileReceiptRelays(
        recipientPubKey: HexKey,
        ctx: ZapContext,
    ): Set<NormalizedRelayUrl> = ctx.ownInboxRelays() + ctx.inboxRelaysOf(recipientPubKey)

    /**
     * The signed request zapping [event] for one share, or null for a NONZAP. [toUser] is the
     * recipient (null pays the event author), [pollOption] votes in a zap poll.
     */
    suspend fun eventZapRequest(
        ctx: ZapContext,
        event: Event,
        toUser: HexKey?,
        amountMillisats: Long,
        lnAddress: String?,
        message: String,
        zapType: ZapReceiptEvent.ZapType,
        pollOption: Int? = null,
        extraRelays: Set<NormalizedRelayUrl> = emptySet(),
    ): ZapRequestEvent? {
        if (zapType == ZapReceiptEvent.ZapType.NONZAP) return null
        return ZapRequestEvent.create(
            zappedEvent = event,
            relays = eventReceiptRelays(event, toUser, ctx, extraRelays),
            signer = ctx.signer,
            pollOption = pollOption,
            message = message,
            zapType = zapType,
            toUserPubHex = toUser,
            amountMillisats = amountMillisats,
            lnurl = lnAddress?.let(::lnurlTagFor),
        )
    }

    /** The signed request for a profile zap of [recipientPubKey], or null for a NONZAP. */
    suspend fun profileZapRequest(
        ctx: ZapContext,
        recipientPubKey: HexKey,
        amountMillisats: Long?,
        lnAddress: String?,
        message: String,
        zapType: ZapReceiptEvent.ZapType,
    ): ZapRequestEvent? {
        if (zapType == ZapReceiptEvent.ZapType.NONZAP) return null
        return ZapRequestEvent.create(
            userHex = recipientPubKey,
            relays = profileReceiptRelays(recipientPubKey, ctx),
            signer = ctx.signer,
            message = message,
            zapType = zapType,
            amountMillisats = amountMillisats,
            lnurl = lnAddress?.let(::lnurlTagFor),
        )
    }

    /**
     * One [PlannedZap] per recipient of [payable] with a Lightning address, each with its
     * share of [totalMillisats]. [totalWeight] defaults to [payable]'s own; pass a larger one
     * when other recipients are paid on another rail (BOLT12) so the split stays proportional.
     */
    suspend fun planEventZap(
        ctx: ZapContext,
        event: Event,
        payable: List<Recipient>,
        totalMillisats: Long,
        message: String,
        zapType: ZapReceiptEvent.ZapType,
        pollOption: Int? = null,
        totalWeight: Double = payable.filter { it.lnAddress != null }.sumOf { it.weight },
    ): List<PlannedZap> =
        payable.mapNotNull { recipient ->
            val lnAddress = recipient.lnAddress ?: return@mapNotNull null
            val share = shareMillisats(totalMillisats, recipient.weight, totalWeight)
            PlannedZap(
                recipient = recipient,
                lnAddress = lnAddress,
                amountMillisats = share,
                request = eventZapRequest(ctx, event, recipient.pubKey, share, lnAddress, message, zapType, pollOption),
            )
        }

    /**
     * Fetches the invoice for [planned] from its LNURL service. Throws
     * [LightningInvoiceResolver.LightningAddressError] with a typed notice when the service
     * refuses or answers with the wrong amount.
     */
    suspend fun fetchInvoice(
        resolver: LightningInvoiceResolver,
        planned: PlannedZap,
        message: String,
        onProgress: (Float) -> Unit = {},
    ): ZapInvoice {
        var sent: ZapRequestEvent? = null
        val bolt11 =
            resolver.lnAddressInvoice(
                lnAddress = planned.lnAddress,
                milliSats = planned.amountMillisats,
                message = message,
                nostrRequest = planned.request,
                onProgress = onProgress,
                onZapRequestSent = { sent = it },
            )
        return ZapInvoice(planned, bolt11, sent)
    }
}
