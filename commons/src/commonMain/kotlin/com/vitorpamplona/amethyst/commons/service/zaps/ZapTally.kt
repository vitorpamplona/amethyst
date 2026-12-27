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

import com.vitorpamplona.amethyst.commons.profile.zaps.dal.ZapSender
import com.vitorpamplona.amethyst.commons.profile.zaps.dal.totalsBySender
import com.vitorpamplona.amethyst.commons.profile.zaps.dal.zapSenderOf
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotRelayAccess
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip57Zaps.PrivateZapEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.nip61Nutzaps.nutzap.NutzapEvent
import com.vitorpamplona.quartz.nip61Nutzaps.nutzap.claimedSatsTotal
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.verify.Bolt12ZapValidation
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.verify.Bolt12ZapValidator
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.zap.Bolt12ZapEvent
import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.OnchainBackend
import com.vitorpamplona.quartz.nipBCOnchainZaps.verify.OnchainZapVerifier
import com.vitorpamplona.quartz.nipBCOnchainZaps.verify.VerifiedOnchainZap
import com.vitorpamplona.quartz.nipBCOnchainZaps.zap.OnchainZapEvent
import com.vitorpamplona.quartz.utils.BigDecimal
import com.vitorpamplona.quartz.utils.toDoubleValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** How a zap was paid. [code] is its name in scripts. */
enum class ZapRail(
    val code: String,
) {
    LIGHTNING("lightning"),
    NUTZAP("nutzap"),
    ONCHAIN("onchain"),
    BOLT12("bolt12"),
}

/** What vouches for a zap. Only [counted] ones add to a total, as `Note.recomputeZapTotal` counts them. */
enum class ZapStanding(
    val code: String,
    val counted: Boolean,
) {
    /** The LNURL provider, the chain or the payer proof confirms the amount. */
    VERIFIED("verified", counted = true),

    /** A nutzap's claimed proofs: only the recipient's mint can check them, so the app counts the claim. */
    CLAIMED("claimed", counted = true),

    /** On-chain, in the mempool: real but not settled. */
    PENDING("pending", counted = false),

    /** Nothing could vouch for it: shown, not counted. */
    UNVERIFIABLE("unverifiable", counted = false),

    /** A check that must pass failed: not a zap. */
    FORGED("forged", counted = false),
}

/** One zap, whatever its rail, with who sent it and whether it is real. */
class ZapEntry(
    val event: Event,
    val rail: ZapRail,
    /** Null when the sender hid: an anonymous zap, or a private one this account can't open. */
    val sender: HexKey?,
    val recipient: HexKey?,
    val amountMillisats: Long,
    val comment: String?,
    val standing: ZapStanding,
    /** Why it is not [ZapStanding.VERIFIED], when something says so. */
    val reason: String? = null,
    val isPrivate: Boolean = false,
    val pollOption: Int? = null,
    /** What identifies the payment: two events naming the same one are one zap. */
    val paymentId: String = event.id,
)

/**
 * Judges zaps one by one, for a front end without `LocalCache`: a kind-9735 receipt by
 * [receiptCheck] ([ZapReceiptCheck]), an on-chain one against [onchain], a BOLT12 one by its
 * payer proof. [openPrivate] decrypts a private zap's request, or returns null.
 */
class ZapJudge(
    private val receiptCheck: suspend (ZapReceiptEvent) -> ZapReceiptCheck.Verdict,
    private val onchain: OnchainBackend?,
    private val openPrivate: suspend (ZapRequestEvent) -> PrivateZapEvent?,
) {
    /** [event] as a zap, or null when it is none of the four kinds. */
    suspend fun judge(event: Event): ZapEntry? =
        when (event) {
            is ZapReceiptEvent -> receipt(event)
            is NutzapEvent -> nutzap(event)
            is OnchainZapEvent -> onchain(event)
            is Bolt12ZapEvent -> bolt12(event)
            else -> null
        }

    private suspend fun receipt(event: ZapReceiptEvent): ZapEntry {
        val request = event.zapRequest
        val from = zapSenderOf(event, openPrivate)
        val opened = request != null && from.sender != request.pubKey
        val (standing, reason) =
            when (val verdict = receiptCheck(event)) {
                is ZapReceiptCheck.Verdict.Valid -> ZapStanding.VERIFIED to if (verdict.lnurlMismatch) "the request names another lnurl" else null
                is ZapReceiptCheck.Verdict.Forged -> ZapStanding.FORGED to (verdict.reason.name.lowercase() + verdict.detail?.let { ": $it" }.orEmpty())
                is ZapReceiptCheck.Verdict.Unverifiable -> ZapStanding.UNVERIFIABLE to verdict.why
            }
        return ZapEntry(
            event = event,
            rail = ZapRail.LIGHTNING,
            sender = from.sender.takeIf { request != null && (opened || !request.hasAnonTag()) },
            recipient = event.zappedAuthor().firstOrNull(),
            amountMillisats = ((event.amount?.toDoubleValue() ?: 0.0) * 1000).toLong(),
            comment = from.message?.ifBlank { null },
            standing = standing,
            reason = reason,
            isPrivate = request?.isPrivateZap() == true,
            pollOption = event.zappedPollOption(),
            paymentId = event.lnInvoice() ?: event.id,
        )
    }

    private fun nutzap(event: NutzapEvent) =
        ZapEntry(
            event = event,
            rail = ZapRail.NUTZAP,
            sender = event.pubKey,
            recipient = event.recipient(),
            amountMillisats = satsToMillis(event.claimedSatsTotal()),
            comment = event.content.ifBlank { null },
            standing = ZapStanding.CLAIMED,
        )

    private suspend fun onchain(event: OnchainZapEvent): ZapEntry {
        var sats = (event.claimedAmountInSats() ?: 0L).coerceAtLeast(0L)
        val (standing, reason) =
            try {
                when (val result = onchain?.let { OnchainZapVerifier(it).verify(event) }) {
                    null -> {
                        ZapStanding.UNVERIFIABLE to "no explorer to ask"
                    }

                    is VerifiedOnchainZap.Confirmed -> {
                        sats = result.verifiedSats
                        ZapStanding.VERIFIED to null
                    }

                    is VerifiedOnchainZap.Pending -> {
                        sats = result.verifiedSats
                        ZapStanding.PENDING to "not confirmed yet"
                    }

                    is VerifiedOnchainZap.Rejected -> {
                        // A transaction the explorer doesn't know may only be too new.
                        val standing = if (result.reason == VerifiedOnchainZap.Rejected.Reason.TX_NOT_FOUND) ZapStanding.UNVERIFIABLE else ZapStanding.FORGED
                        standing to result.reason.name.lowercase()
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                ZapStanding.UNVERIFIABLE to "could not reach the explorer"
            }
        return ZapEntry(
            event = event,
            rail = ZapRail.ONCHAIN,
            sender = event.pubKey,
            recipient = event.recipient(),
            amountMillisats = satsToMillis(sats),
            comment = event.content.ifBlank { null },
            standing = standing,
            reason = reason,
            paymentId = "${event.txid() ?: event.id}:${event.recipient()}",
        )
    }

    private fun bolt12(event: Bolt12ZapEvent): ZapEntry {
        val result = Bolt12ZapValidator().validate(event)
        val valid = result as? Bolt12ZapValidation.Valid
        return ZapEntry(
            event = event,
            rail = ZapRail.BOLT12,
            sender = event.payer(),
            recipient = event.recipient(),
            amountMillisats = valid?.amountMillisats ?: event.amount() ?: 0L,
            comment = event.content.ifBlank { null },
            standing =
                when {
                    valid == null -> ZapStanding.FORGED
                    valid.proofCryptoVerified -> ZapStanding.VERIFIED
                    else -> ZapStanding.UNVERIFIABLE
                },
            reason =
                when {
                    valid == null -> (result as Bolt12ZapValidation.Invalid).reason.name.lowercase()
                    valid.proofCryptoVerified -> null
                    else -> "the offer hides its node, so the proof can't be tied to it"
                },
            paymentId = valid?.paymentHashHex ?: event.id,
        )
    }
}

/** [sats] in millisats, stopping at [Long.MAX_VALUE] as [claimedSatsTotal] does. */
private fun satsToMillis(sats: Long): Long = if (sats > Long.MAX_VALUE / 1000) Long.MAX_VALUE else sats * 1000

/** The zaps of one event or person, newest first and one per payment; [forged] ones are only numbered. */
class ZapTally(
    val zaps: List<ZapEntry>,
    val forged: Int,
) {
    val counted: List<ZapEntry> get() = zaps.filter { it.standing.counted }

    /** Stops at [Long.MAX_VALUE]: a nutzap's amount is only its sender's claim, and must not wrap the total around. */
    val totalMillisats: Long get() = counted.fold(0L) { total, zap -> if (total > Long.MAX_VALUE - zap.amountMillisats) Long.MAX_VALUE else total + zap.amountMillisats }

    /** Counted sats per sender, largest first. Those of senders who hid are not in it. */
    fun bySender(): List<ZapSender> = counted.mapNotNull { zap -> zap.sender?.let { ZapSender(it, BigDecimal(zap.amountMillisats / 1000), null) } }.totalsBySender()

    /** This tally without the zaps made after [time]: NIP-75 says a closed goal's later zaps don't count. */
    fun until(time: Long) = ZapTally(zaps.filter { it.event.createdAt <= time }, forged)

    companion object {
        /** The kinds of the four rails. */
        val KINDS = listOf(ZapReceiptEvent.KIND, NutzapEvent.KIND, OnchainZapEvent.KIND, Bolt12ZapEvent.KIND)

        /** What asks a relay for the zaps of [target]: by `e`, and by `a` when it is addressable. */
        fun filtersFor(
            target: Event,
            limit: Int?,
        ): List<Filter> =
            listOfNotNull(
                Filter(kinds = KINDS, tags = mapOf("e" to listOf(target.id)), limit = limit),
                (target as? AddressableEvent)?.let { Filter(kinds = KINDS, tags = mapOf("a" to listOf(it.addressTag())), limit = limit) },
            )

        /** What asks a relay for the zaps [user] received. */
        fun filterForUser(
            user: HexKey,
            limit: Int?,
            since: Long? = null,
            until: Long? = null,
        ) = Filter(kinds = KINDS, tags = mapOf("p" to listOf(user)), limit = limit, since = since, until = until)

        /** Asks [relays] for [filters], adds what the store holds, and judges every zap found. */
        suspend fun load(
            access: OneShotRelayAccess,
            relays: Set<NormalizedRelayUrl>,
            filters: List<Filter>,
            judge: ZapJudge,
            timeoutMs: Long,
        ): ZapTally {
            val fetched = if (relays.isEmpty()) emptyList() else access.fetch(relays.associateWith { filters }, timeoutMs).map { it.second }
            val stored = filters.flatMap { access.query(it) }
            return of(judgeAll((stored + fetched).distinctBy { it.id }, judge))
        }

        /** Judges [events] a few at a time: each may cost an explorer or an LNURL request, and anyone can add more. */
        private suspend fun judgeAll(
            events: List<Event>,
            judge: ZapJudge,
        ): List<ZapEntry> =
            coroutineScope {
                val slots = Semaphore(JUDGED_AT_ONCE)
                events.map { event -> async { slots.withPermit { judge.judge(event) } } }.awaitAll().filterNotNull()
            }

        private const val JUDGED_AT_ONCE = 8

        /** Drops the forged of [entries] and repeats of one payment, keeping the best vouched for. */
        fun of(entries: List<ZapEntry>): ZapTally {
            val real = entries.filter { it.standing != ZapStanding.FORGED }
            val unique =
                real
                    .sortedWith(compareBy<ZapEntry> { it.standing.ordinal }.thenBy { it.event.createdAt })
                    .distinctBy { it.rail to it.paymentId }
                    .sortedByDescending { it.event.createdAt }
            return ZapTally(unique, entries.size - real.size)
        }
    }
}
