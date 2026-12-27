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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.AmyNwcStore
import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.CliNwcTransport
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.invoiceResolver
import com.vitorpamplona.amethyst.cli.zapContext
import com.vitorpamplona.amethyst.commons.actions.Bolt12ZapActions
import com.vitorpamplona.amethyst.commons.model.BroadcastRelayPlanner
import com.vitorpamplona.amethyst.commons.model.NwcReply
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.NwcWalletEntryNorm
import com.vitorpamplona.amethyst.commons.notices.InvoiceNotice
import com.vitorpamplona.amethyst.commons.notices.describe
import com.vitorpamplona.amethyst.commons.polls.ZapPollRules
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventLocator
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventRef
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.amethyst.commons.service.Bolt12LightningFallback
import com.vitorpamplona.amethyst.commons.service.lnurl.LightningInvoiceResolver
import com.vitorpamplona.amethyst.commons.service.nwc.NwcNotSentException
import com.vitorpamplona.amethyst.commons.service.nwc.NwcWalletService
import com.vitorpamplona.amethyst.commons.service.zaps.Bolt12ZapSender
import com.vitorpamplona.amethyst.commons.service.zaps.OneShotZapContext
import com.vitorpamplona.amethyst.commons.service.zaps.ZapPlanner
import com.vitorpamplona.quartz.experimental.clink.pointers.ClinkPointerParser
import com.vitorpamplona.quartz.experimental.clink.pointers.NDebit
import com.vitorpamplona.quartz.experimental.zapPolls.ZapPollEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.tags.people.taggedUserIds
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcTransactionMetadata
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip57Zaps.tags.ZapRelaysTag
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.verify.Bolt12ZapValidation
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.zap.Bolt12ZapEvent

/**
 * `amy zap <user|event> <target> <sats>`: a NIP-57 zap through the app's own zap path,
 * [ZapPlanner] over amy's [OneShotZapContext]. The same recipients (split tags, live hosts, an
 * app's lud16, the author), the same shares, the same receipt relays (the sender's NIP-65
 * inbox, or a NIP-29 room's host, plus the recipients' and author's inboxes), the same `amount`
 * and `lnurl` tags; then the invoice from the recipient's LNURL service
 * (`LightningInvoiceResolver`).
 *
 * By default the invoice is printed, not paid. `--with NDEBIT` settles it through a CLINK debit
 * pointer; `--with nwc[:WALLET]` through a stored NWC wallet (`amy nwc add`). With an NWC wallet
 * that pays offers (`pay`), a recipient who publishes a BOLT12 offer (kind:10058) is zapped over
 * BOLT12 first and, when the wallet refuses the offer before paying, over BOLT11, as the app
 * does ([Bolt12LightningFallback]).
 *
 * `zap_request_id` is reported only when the LNURL service took the request (it advertises
 * `allowsNostr`); otherwise the invoice is bound to no zap and no receipt will appear.
 */
object ZapCommand {
    val USAGE: String =
        """
        |Zaps (NIP-57, NIP-B1):
        |  zap user USER SATS                  profile zap: sign the zap request, fetch a BOLT11
        |    [--comment X]                       from USER's LN service (not paid unless --with)
        |    [--anon|--private|--nonzap]
        |    [--with NDEBIT|nwc[:WALLET]]
        |    [--timeout SECS]
        |  zap event EVENT SATS                same for an event (hex, note1, nevent1, naddr1):
        |    [--poll-option N] [...]             splits honored, one invoice per recipient;
        |                                        --poll-option votes in a zap poll
        |
        |  --with NDEBIT pays each invoice through a CLINK debit pointer (kind:21002);
        |  --with nwc[:WALLET] through a stored NWC wallet, BOLT12 first when the
        |  recipient has an offer and the wallet can pay one. The output then also
        |  reports paid + preimage per recipient.
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "zap",
            tail,
            "zap <user|event> <target> <sats> [--comment X] [--anon|--private|--nonzap] [--with NDEBIT|nwc[:WALLET]] [--timeout SECS]",
            help = USAGE,
            routes =
                mapOf(
                    "user" to { rest -> zapUser(dataDir, rest) },
                    "event" to { rest -> zapEvent(dataDir, rest) },
                ),
        )

    /** How the invoices are settled, picked by `--with`. */
    private sealed interface Payer {
        data class Debit(
            val pointer: NDebit,
        ) : Payer

        data class Nwc(
            val wallet: NwcWalletEntryNorm,
        ) : Payer
    }

    private class Options(
        val sats: Long,
        val comment: String,
        val zapType: ZapReceiptEvent.ZapType,
        val timeoutMs: Long,
        val payer: Payer?,
        val pollOption: Int?,
    )

    /** Parses the shared flags: an [Options], or the exit code of the error it already printed. */
    private fun parse(
        dataDir: DataDir,
        satsArg: String,
        args: Args,
        allowPoll: Boolean,
    ): Any {
        val sats = satsArg.toLongOrNull()?.takeIf { it > 0 } ?: return Output.error("bad_args", "sats must be a positive integer (got '$satsArg')")
        val comment = args.flag("comment") ?: ""
        val flags = listOf("anon", "private", "nonzap").filter { args.bool(it) }
        if (flags.size > 1) return Output.error("bad_args", "pick one of --anon, --private, --nonzap")
        val zapType =
            when (flags.firstOrNull()) {
                "anon" -> ZapReceiptEvent.ZapType.ANONYMOUS
                "private" -> ZapReceiptEvent.ZapType.PRIVATE
                "nonzap" -> ZapReceiptEvent.ZapType.NONZAP
                else -> ZapReceiptEvent.ZapType.PUBLIC
            }
        val timeoutMs = args.timeoutMs(8)
        val pollOption =
            if (allowPoll) {
                args.flag("poll-option")?.let { it.toIntOrNull()?.takeIf { n -> n >= 0 } ?: return Output.error("bad_args", "--poll-option must be a non-negative integer") }
            } else {
                null
            }
        val payer =
            when (val with = args.flag("with")?.trim()) {
                null -> {
                    null
                }

                "nwc" -> {
                    when (val usable = nwcPayer(dataDir, null)) {
                        null -> return Output.error("no_wallet", "no NWC wallet stored; run `amy nwc add URI`")
                        is AmyNwcStore.Usable.Broken -> return Output.error("bad_wallet", usable.message)
                        is AmyNwcStore.Usable.Ok -> Payer.Nwc(usable.entry)
                    }
                }

                else -> {
                    if (with.startsWith("nwc:")) {
                        val name = with.removePrefix("nwc:")
                        when (val usable = nwcPayer(dataDir, name)) {
                            null -> return Output.error("no_wallet", "no stored NWC wallet named $name")
                            is AmyNwcStore.Usable.Broken -> return Output.error("bad_wallet", usable.message)
                            is AmyNwcStore.Usable.Ok -> Payer.Nwc(usable.entry)
                        }
                    } else {
                        (ClinkPointerParser.parse(with) as? NDebit)?.takeIf { it.relays.isNotEmpty() }?.let { Payer.Debit(it) }
                            ?: return Output.error("bad_args", "--with must be a valid ndebit pointer with a relay, or nwc[:WALLET]")
                    }
                }
            }
        args.rejectUnknown()
        return Options(sats, comment, zapType, timeoutMs, payer, pollOption)
    }

    private fun nwcPayer(
        dataDir: DataDir,
        name: String?,
    ): AmyNwcStore.Usable? {
        val store = AmyNwcStore(dataDir)
        return store.find(name)?.let { store.usable(it) }
    }

    private suspend fun zapUser(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.size < 2) return Output.error("bad_args", "zap user <user> <sats> [--comment X] [--anon|--private|--nonzap] [--with NDEBIT|nwc[:WALLET]] [--timeout SECS]")
        val opts =
            when (val parsed = parse(dataDir, rest[1], Args(rest.drop(2).toTypedArray()), allowPoll = false)) {
                is Options -> parsed
                else -> return parsed as Int
            }

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val recipient = ctx.requireUserHex(rest[0])
            val zc = ctx.zapContext(opts.timeoutMs, includeOffers = opts.payer is Payer.Nwc)
            val target = ZapPlanner.Recipient(recipient, zc.lnAddressOf(recipient), bolt12Offer = zc.bolt12OfferOf(recipient))
            val nwc = nwcSession(ctx, opts)
            val entry = payRecipient(ctx, zc, opts, nwc, target, null, opts.sats * 1000L) ?: return Output.error("no_lightning", "recipient has no lud16 or lud06 in their profile (nor a BOLT12 offer an NWC wallet can pay)")
            val failed = entry["invoice_error"] as? String
            if (failed != null) return Output.error("invoice_failed", failed)
            Output.emit(
                mapOf(
                    "amount_sats" to opts.sats,
                    "zap_type" to opts.zapType.name.lowercase(),
                    "comment" to opts.comment,
                ) + entry,
            )
            return 0
        }
    }

    private suspend fun zapEvent(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.size < 2) return Output.error("bad_args", "zap event <event> <sats> [--comment X] [--anon|--private|--nonzap] [--poll-option N] [--with NDEBIT|nwc[:WALLET]] [--timeout SECS]")
        val ref =
            try {
                EventRef.parse(rest[0])
            } catch (e: IllegalArgumentException) {
                return Output.error("bad_args", e.message)
            }
        val opts =
            when (val parsed = parse(dataDir, rest[1], Args(rest.drop(2).toTypedArray()), allowPoll = true)) {
                is Options -> parsed
                else -> return parsed as Int
            }

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val zappedEvent =
                EventLocator.locate(NoteSupport.access(ctx), ref, refresh = false, timeoutMs = opts.timeoutMs)?.event
                    ?: return Output.error("not_found", "event ${rest[0]} not found in the store or on relays")
            opts.pollOption?.let { option -> pollRefusal(ctx, zappedEvent, option, opts)?.let { return it } }

            val zc = ctx.zapContext(opts.timeoutMs, includeOffers = opts.payer is Payer.Nwc)
            val recipients = ZapPlanner.recipients(zappedEvent, zc)
            val nwc = nwcSession(ctx, opts)
            val walletPaysOffers = nwc?.paysOffers() == true
            val payable = recipients.filter { it.lnAddress != null || (walletPaysOffers && it.pubKey != null && it.bolt12Offer != null) }
            if (payable.isEmpty()) {
                return Output.error("no_lightning", "no payable recipients: neither the author nor any zap-split recipient has a usable LN address")
            }

            // Weight is shared across both rails so a split stays proportional whichever pays it.
            val totalWeight = payable.sumOf { it.weight }
            val totalMillisats = opts.sats * 1000L
            val entries =
                payable.mapNotNull { recipient ->
                    val share = ZapPlanner.shareMillisats(totalMillisats, recipient.weight, totalWeight)
                    payRecipient(ctx, zc, opts, nwc, recipient, zappedEvent, share)?.let {
                        mapOf("pubkey" to recipient.pubKey, "weight" to recipient.weight) + it
                    }
                }

            Output.emit(
                mapOf(
                    "zapped_event_id" to zappedEvent.id,
                    "zap_type" to opts.zapType.name.lowercase(),
                    "comment" to opts.comment,
                    "poll_option" to opts.pollOption,
                    "requested_sats" to opts.sats,
                    "billed_sats" to entries.sumOf { (it["amount_sats"] as? Long) ?: 0L },
                    "recipient_count" to entries.size,
                    "recipients" to entries,
                    "unpayable" to (recipients - payable.toSet()).map { mapOf("pubkey" to it.pubKey, "ln_address" to it.lnAddress) },
                ),
            )
            return 0
        }
    }

    /** The error for a zap that would not count as a vote for [option], printed before anything is paid; null when it would. */
    private suspend fun pollRefusal(
        ctx: Context,
        poll: Event,
        option: Int,
        opts: Options,
    ): Int? {
        if (poll !is ZapPollEvent) return Output.error("bad_args", "--poll-option is for zap polls (kind ${ZapPollEvent.KIND}); vote in a NIP-88 poll with `amy poll vote`")
        val rules = ZapPollRules(poll)
        val me = ctx.identity.pubKeyHex
        // Only a fixed-price poll limits a person to one vote per option.
        val votedFor =
            if (rules.isFixedPrice()) {
                PollVoteCommand
                    .receiptsOf(ctx, Args(emptyArray()), poll)
                    .filter { it.zappedRequestAuthor() == me }
                    .mapNotNullTo(HashSet()) { it.zappedPollOption() }
            } else {
                emptySet()
            }
        return when (rules.refusal(option, opts.sats, me, votedFor)) {
            ZapPollRules.Refusal.NO_SUCH_OPTION -> Output.error("bad_args", "the poll has no option $option: ${rules.options.entries.joinToString { "${it.key} (${it.value})" }}")
            ZapPollRules.Refusal.CLOSED -> Output.error("poll_closed", "the poll is closed")
            ZapPollRules.Refusal.OWN_POLL -> Output.error("own_poll", "you can't vote in your own poll")
            ZapPollRules.Refusal.AMOUNT_OUT_OF_RANGE -> Output.error("bad_args", "a vote takes ${rules.minimum ?: 1} to ${rules.maximum ?: "any number of"} sats")
            ZapPollRules.Refusal.ALREADY_VOTED -> Output.error("already_voted", "you already voted for option $option")
            null -> null
        }
    }

    /**
     * The NWC wallet one zap pays from, with one transport for the whole command: its kind-13194
     * info is drained once, not once per split recipient.
     */
    private class NwcSession(
        val wallet: NwcWalletEntryNorm,
        val transport: CliNwcTransport,
        val zaps: Bolt12ZapPublisher,
    ) {
        val service = NwcWalletService(transport)
        private var paysOffers: Boolean? = null

        /** True when the wallet advertises nwc#2 `pay`, the rail a BOLT12 zap needs for its payer proof. */
        suspend fun paysOffers(): Boolean = paysOffers ?: (transport.info(wallet.uri)?.supportsMethod(NwcMethod.PAY) == true).also { paysOffers = it }
    }

    private fun nwcSession(
        ctx: Context,
        opts: Options,
    ): NwcSession? = (opts.payer as? Payer.Nwc)?.let { NwcSession(it.wallet, CliNwcTransport(ctx, NWC_TIMEOUT_MS), Bolt12ZapPublisher(ctx, opts.timeoutMs)) }

    /**
     * Zaps one recipient [amountMillisats]: over BOLT12 first when an NWC wallet pays offers and
     * they publish one, else (or after an offer refusal that qualifies) over BOLT11. Returns the
     * recipient's result fields, or null when they cannot be paid at all.
     */
    private suspend fun payRecipient(
        ctx: Context,
        zc: OneShotZapContext,
        opts: Options,
        nwc: NwcSession?,
        recipient: ZapPlanner.Recipient,
        zappedEvent: Event?,
        amountMillisats: Long,
    ): Map<String, Any?>? {
        val offer = recipient.bolt12Offer
        val pubKey = recipient.pubKey
        if (nwc != null && offer != null && pubKey != null && nwc.paysOffers()) {
            val bolt12 = payBolt12(ctx, nwc, pubKey, zappedEvent, offer, amountMillisats, opts)
            // Only a refusal raised before any payment attempt goes on to BOLT11; amy has one
            // payer, so a refusal about that wallet would only fail again.
            val fallback = recipient.lnAddress
            if (bolt12.retry && fallback != null) {
                return mapOf("bolt12_refused" to bolt12.fields) + payBolt11(ctx, zc, opts, nwc, recipient, fallback, zappedEvent, amountMillisats)
            }
            return bolt12.fields + ("amount_sats" to amountMillisats / 1000)
        }
        val lnAddress = recipient.lnAddress ?: return null
        return payBolt11(ctx, zc, opts, nwc, recipient, lnAddress, zappedEvent, amountMillisats)
    }

    internal class Bolt12Result(
        val fields: Map<String, Any?>,
        val retry: Boolean,
    )

    private suspend fun payBolt12(
        ctx: Context,
        nwc: NwcSession,
        recipient: HexKey,
        zappedEvent: Event?,
        offer: String,
        amountMillisats: Long,
        opts: Options,
    ): Bolt12Result {
        val prepared = Bolt12ZapSender.prepare(ctx.signer, recipient, zappedEvent, offer, amountMillisats, opts.comment, opts.zapType)
        val base = mapOf("rail" to "bolt12", "offer" to offer, "intent_id" to prepared.intent?.id, "paid_with" to nwc.wallet.name)
        val reply =
            try {
                nwc.transport.send(nwc.wallet.uri, prepared.request)
            } catch (e: NwcNotSentException) {
                // Nothing reached a relay: not paid. BOLT11 would go to the same relay, so no fallback.
                return Bolt12Result(base + mapOf("paid" to false, "pay_error" to (e.message ?: "the request reached no relay")), false)
            }
        val response =
            when (reply) {
                NwcReply.TimedOut -> return Bolt12Result(base + mapOf("paid" to false, "pay_unconfirmed" to true, "pay_error" to "the wallet did not answer in time; it may still pay, do not zap again"), false)
                is NwcReply.Answered -> reply.response
            }
        val outcome = Bolt12ZapSender.complete(prepared, response) { Bolt12ZapActions.validate(it) is Bolt12ZapValidation.Valid }
        if (outcome is Bolt12ZapSender.Outcome.Zapped) {
            val published = nwc.zaps.publish(outcome.zap)
            return Bolt12Result(base + mapOf("paid" to true, "bolt12_zap_id" to outcome.zap.id) + published, false)
        }
        return bolt12Result(outcome, base)
    }

    /** The fields of a BOLT12 [outcome] that publishes nothing (every one but [Bolt12ZapSender.Outcome.Zapped]). */
    internal fun bolt12Result(
        outcome: Bolt12ZapSender.Outcome,
        base: Map<String, Any?>,
    ): Bolt12Result =
        when (outcome) {
            is Bolt12ZapSender.Outcome.Zapped -> {
                error("a zapped outcome is published by payBolt12")
            }

            Bolt12ZapSender.Outcome.PaidNonZap -> {
                Bolt12Result(base + ("paid" to true), false)
            }

            Bolt12ZapSender.Outcome.PaidNoReceipt -> {
                Bolt12Result(base + mapOf("paid" to true, "receipt_error" to "the wallet returned no payer proof; no zap was published"), false)
            }

            Bolt12ZapSender.Outcome.InvalidReceipt -> {
                Bolt12Result(base + mapOf("paid" to true, "receipt_error" to "the payer proof does not match the intent; no zap was published"), false)
            }

            // Nothing says it paid, nor that it did not: as a timeout, never retried.
            Bolt12ZapSender.Outcome.Unconfirmed -> {
                Bolt12Result(base + mapOf("paid" to false, "pay_unconfirmed" to true, "pay_error" to "the wallet's reply could not be read; it may have paid, do not zap again"), false)
            }

            is Bolt12ZapSender.Outcome.NotPaid -> {
                Bolt12Result(
                    base + mapOf("paid" to false, "pay_error" to (outcome.detail ?: outcome.code?.name ?: "the wallet refused"), "code" to outcome.code?.name),
                    Bolt12LightningFallback.shouldRetry(outcome.code, anotherPayer = false),
                )
            }
        }

    /** Publishes one [zap] where the app would; see [Bolt12ZapPublisher]. */
    internal suspend fun publishBolt12Zap(
        ctx: Context,
        zap: Bolt12ZapEvent,
        timeoutMs: Long,
    ): Map<String, Any?> = Bolt12ZapPublisher(ctx, timeoutMs).publish(zap)

    /**
     * Publishes BOLT12 zaps where the app would ([BroadcastRelayPlanner]), reporting the relays'
     * answers as every publish does ([RawEventSupport.ackFields]). One per command: a split pays
     * many recipients, and the planner (which settles every follow's relay list) and its note
     * cache are built once for all of them.
     */
    internal class Bolt12ZapPublisher(
        private val ctx: Context,
        timeoutMs: Long,
    ) {
        private val notes = OneShotNoteCache(NoteSupport.access(ctx), timeoutMs)
        private var planner: BroadcastRelayPlanner? = null

        suspend fun publish(zap: Bolt12ZapEvent): Map<String, Any?> {
            notes.addUsers(zap.taggedUserIds(), fetchMissing = true)
            val planner = planner ?: NoteSupport.planner(ctx, notes).also { planner = it }
            notes.addMine(zap)
            return RawEventSupport.ackFields(ctx.publish(zap, planner.computeRelayListToBroadcast(zap)))
        }
    }

    private suspend fun payBolt11(
        ctx: Context,
        zc: OneShotZapContext,
        opts: Options,
        nwc: NwcSession?,
        recipient: ZapPlanner.Recipient,
        lnAddress: String,
        zappedEvent: Event?,
        amountMillisats: Long,
    ): Map<String, Any?> {
        val request =
            if (zappedEvent != null) {
                ZapPlanner.eventZapRequest(zc, zappedEvent, recipient.pubKey, amountMillisats, lnAddress, opts.comment, opts.zapType, opts.pollOption)
            } else {
                ZapPlanner.profileZapRequest(zc, checkNotNull(recipient.pubKey), amountMillisats, lnAddress, opts.comment, opts.zapType)
            }
        val planned = ZapPlanner.PlannedZap(recipient, lnAddress, amountMillisats, request)
        val entry =
            mutableMapOf<String, Any?>(
                "rail" to "bolt11",
                "ln_address" to lnAddress,
                "amount_sats" to amountMillisats / 1000,
            )
        if (request != null) {
            entry["receipt_relays"] =
                request.tags
                    .firstNotNullOfOrNull(ZapRelaysTag::parse)
                    .orEmpty()
                    .map { it.url }
        }

        val invoice =
            try {
                ZapPlanner.fetchInvoice(ctx.invoiceResolver(), planned, opts.comment)
            } catch (e: LightningInvoiceResolver.LightningAddressError) {
                entry["invoice_error"] = (e.notice as? InvoiceNotice)?.describe() ?: e.notice.toString()
                return entry
            }

        entry["invoice"] = invoice.bolt11
        // Only a request the service took is bound to the invoice; a provider without
        // allowsNostr drops it, and no receipt will name it.
        entry["zap_request_sent"] = invoice.sentRequest != null
        invoice.sentRequest?.let { entry["zap_request_id"] = it.id }

        when (val payer = opts.payer) {
            null -> {}

            is Payer.Debit -> {
                entry.putAll(settleEntry(ctx, payer.pointer, invoice.bolt11, opts.timeoutMs))
            }

            is Payer.Nwc -> {
                // NWC-06 names the payee, as the app's payment order does; dropped unless advertised.
                val metadata = NwcTransactionMetadata.build(zapRequest = invoice.sentRequest, recipientIdentifier = lnAddress, comment = opts.comment)
                entry.putAll(NwcCommands.settleFields(checkNotNull(nwc).service, payer.wallet, invoice.bolt11, metadata))
            }
        }
        return entry
    }

    /**
     * Settles [bolt11] through a CLINK debit pointer (kind-21002, reusing [DebitCommands.settle])
     * and returns the result fields (`paid` + `preimage`/`pay_error`) to merge into the zap
     * output. Per-recipient for splits.
     */
    private suspend fun settleEntry(
        ctx: Context,
        debit: NDebit,
        bolt11: String,
        timeoutMs: Long,
    ): Map<String, Any?> =
        when (val outcome = DebitCommands.settle(ctx, debit, timeoutMs) { it.payInvoice(bolt11, null) }) {
            DebitCommands.Settle.Timeout -> {
                mapOf("paid" to false, "pay_error" to "no response from the debit service")
            }

            DebitCommands.Settle.BadReply -> {
                mapOf("paid" to false, "pay_error" to "debit reply was not a kind-21002 event")
            }

            is DebitCommands.Settle.Replied -> {
                if (outcome.response.isOk()) {
                    mapOf("paid" to true, "preimage" to outcome.response.preimage, "debit_request_id" to outcome.requestId)
                } else {
                    mapOf(
                        "paid" to false,
                        "pay_error" to (outcome.response.error?.takeIf { it.isNotBlank() } ?: "code ${outcome.response.code}"),
                        "debit_request_id" to outcome.requestId,
                    )
                }
            }
        }

    /** How long a payment waits for the wallet: the app's NIP-47 timeout. */
    private const val NWC_TIMEOUT_MS = 60_000L
}
