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
import com.vitorpamplona.amethyst.commons.service.zaps.V4VPlanner
import com.vitorpamplona.amethyst.commons.service.zaps.ZapPlanner
import com.vitorpamplona.quartz.experimental.zapPolls.ZapPollEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.tags.people.taggedUserIds
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcTransactionMetadata
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip57Zaps.tags.ZapRelaysTag
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.verify.Bolt12ZapValidation
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.zap.Bolt12ZapEvent
import com.vitorpamplona.quartz.podcasts.PodcastBoostagram
import com.vitorpamplona.quartz.podcasts.PodcastValue
import com.vitorpamplona.quartz.podcasts.PodcastValueShare
import kotlinx.coroutines.CancellationException

/**
 * `amy zap <user|event> <target> <sats>`: a NIP-57 zap through the app's own zap path,
 * [ZapPlanner] over amy's [OneShotZapContext]. The same recipients (split tags, live hosts, an
 * app's lud16, the author), the same shares, the same receipt relays (the sender's NIP-65
 * inbox, or a NIP-29 room's host, plus the recipients' and author's inboxes), the same `amount`
 * and `lnurl` tags; then the invoice from the recipient's LNURL service
 * (`LightningInvoiceResolver`).
 *
 * By default the invoice is printed, not paid. `--with` names the wallet that settles it
 * ([PaySource]): a CLINK debit pointer, a stored NWC wallet, or the Cashu wallet. With an NWC wallet
 * that pays offers (`pay`), a recipient who publishes a BOLT12 offer (kind:10058) is zapped over
 * BOLT12 first and, when the wallet refuses the offer before paying, over BOLT11, as the app
 * does ([Bolt12LightningFallback]).
 *
 * A podcast episode or show with a value-for-value block pays that block's recipients instead of
 * its author ([V4VPlanner]): Lightning addresses as zaps, nodes by an NWC wallet's keysend.
 *
 * The result of every recipient is printed, and the exit code is not 0 when one of them was not
 * paid; [PayOutcome] tells a failure from an unknown outcome, which must not be zapped again.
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
        |    [--with WALLET] [--dry-run]
        |    [--timeout SECS]
        |  zap event EVENT SATS                same for an event (hex, note1, nevent1, naddr1):
        |    [--poll-option N] [...]             splits honored, one invoice per recipient; a
        |                                        podcast's value-for-value block is its split;
        |                                        --poll-option votes in a zap poll
        |  zap list EVENT [--limit N]          who zapped an event over any rail, checked, with the
        |    [--relay R] [--explorer URL]         counted total and its zapraiser's progress
        |  zap received [USER] [--limit N]     the zaps USER (you) got, checked, with the total and
        |    [--since TS] [--until TS] [...]     who sent most
        |  zap verify EVENT                    judge one zap: receipt, nutzap, on-chain or BOLT12
        |
        |  --with WALLET pays each invoice: an ndebit1… pointer or debit[:NAME] (kind:21002),
        |  nwc[:WALLET] (BOLT12 first when the recipient has an offer and the wallet can pay one),
        |  or cashu[:MINT]. The output then also reports paid + preimage + fees per recipient, and
        |  the exit code is 1 when one was not paid (`payment_failed`) and 124 when it is not known
        |  (`payment_unconfirmed`: it may still settle, so don't zap again).
        |  --dry-run shows who would get how much, over which rail; nothing is signed or paid.
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "zap",
            tail,
            "zap <user|event|list|received|verify> …",
            help = USAGE,
            routes =
                mapOf(
                    "user" to { rest -> zapUser(dataDir, rest) },
                    "event" to { rest -> zapEvent(dataDir, rest) },
                    "list" to { rest -> ZapReadCommands.list(dataDir, rest) },
                    "received" to { rest -> ZapReadCommands.received(dataDir, rest) },
                    "verify" to { rest -> ZapReadCommands.verify(dataDir, rest) },
                ),
        )

    private class Options(
        val target: String,
        val sats: Long,
        val comment: String,
        val zapType: ZapReceiptEvent.ZapType,
        val timeoutMs: Long,
        /** How long one payment may take: at least [DEBIT_TIMEOUT_MS] unless `--timeout` says otherwise. */
        val payTimeoutMs: Long,
        /** The same for an NWC wallet, which answers only once the payment settled or failed. */
        val nwcTimeoutMs: Long,
        val payer: PaySource?,
        val pollOption: Int?,
        val dryRun: Boolean,
    )

    /** Reads the whole command line before anything is opened, signed or sent. */
    private fun parse(
        dataDir: DataDir,
        rest: Array<String>,
        targetName: String,
        allowPoll: Boolean,
    ): Options {
        val args = Args(rest)
        val target = args.positional(0, targetName)
        val satsArg = args.positional(1, "sats")
        val sats = requireNotNull(satsArg.toLongOrNull()?.takeIf { it > 0 }) { "sats must be a positive integer (got '$satsArg')" }
        val comment = args.flag("comment") ?: ""
        val flags = listOf("anon", "private", "nonzap").filter { args.bool(it) }
        require(flags.size <= 1) { "pick one of --anon, --private, --nonzap" }
        val zapType =
            when (flags.firstOrNull()) {
                "anon" -> ZapReceiptEvent.ZapType.ANONYMOUS
                "private" -> ZapReceiptEvent.ZapType.PRIVATE
                "nonzap" -> ZapReceiptEvent.ZapType.NONZAP
                else -> ZapReceiptEvent.ZapType.PUBLIC
            }
        val timeoutMs = args.timeoutMs(8)
        val payTimeoutMs = args.timeoutMsOrNull() ?: DEBIT_TIMEOUT_MS
        val pollOption =
            if (allowPoll) {
                args.flag("poll-option")?.let { requireNotNull(it.toIntOrNull()?.takeIf { n -> n >= 0 }) { "--poll-option must be a non-negative integer" } }
            } else {
                null
            }
        val with = args.flag("with")
        require("with" !in args.booleans) { "--with needs a value: ${PaySource.SYNTAX}" }
        val dryRun = args.bool("dry-run")
        args.rejectUnknown()
        args.rejectRepeated()
        args.rejectExtraPositionals(2)
        return Options(target, sats, comment, zapType, timeoutMs, payTimeoutMs, args.timeoutMsOrNull() ?: NWC_TIMEOUT_MS, with?.let { PaySource.parse(dataDir, it) }, pollOption, dryRun)
    }

    private suspend fun zapUser(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val opts = parse(dataDir, rest, "user", allowPoll = false)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val recipient = ctx.requireUserHex(opts.target)
            val zc = ctx.zapContext(opts.timeoutMs, includeOffers = opts.payer is PaySource.Nwc)
            val target = ZapPlanner.Recipient(recipient, zc.lnAddressOf(recipient), bolt12Offer = zc.bolt12OfferOf(recipient))
            val run = Run(ctx, dataDir, zc, opts, nwcSession(ctx, opts))
            val amount = opts.sats * 1000L
            val summary =
                mapOf(
                    "amount_sats" to opts.sats,
                    "zap_type" to opts.zapType.name.lowercase(),
                    "comment" to opts.comment,
                )
            val entry = (if (opts.dryRun) run.preview(target, null, amount) else run.payRecipient(target, null, amount)) ?: return Output.error("no_lightning", "recipient has no lud16 or lud06 in their profile (nor a BOLT12 offer an NWC wallet can pay)")
            if (opts.dryRun) {
                Output.emit(mapOf("dry_run" to true, "recipient" to recipient) + summary + entry)
                return 0
            }
            val failed = entry["invoice_error"] as? String
            if (failed != null) return Output.error("invoice_failed", failed)
            Output.emit(summary + entry)
            return PayOutcome.exit(listOf(entry))
        }
    }

    private suspend fun zapEvent(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val opts = parse(dataDir, rest, "event", allowPoll = true)
        // A bad reference throws, which is a bad_args.
        val ref = EventRef.parse(opts.target)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val zappedEvent =
                EventLocator.locate(NoteSupport.access(ctx), ref, refresh = false, timeoutMs = opts.timeoutMs)?.event
                    ?: return Output.error("not_found", "event ${opts.target} not found in the store or on relays")
            opts.pollOption?.let { option -> pollRefusal(ctx, zappedEvent, option, opts)?.let { return it } }

            val zc = ctx.zapContext(opts.timeoutMs, includeOffers = opts.payer is PaySource.Nwc)
            val run = Run(ctx, dataDir, zc, opts, nwcSession(ctx, opts))
            val value = V4VPlanner.payableValueOf(zappedEvent)
            val shares = if (value != null) run.valueShares(zappedEvent, value) else run.split(zappedEvent)
            if (shares.payable.isEmpty()) {
                return if (value != null) {
                    Output.error("no_lightning", "no payable recipients: every recipient of this podcast's value block is a node, which only `--with nwc` can pay")
                } else {
                    Output.error("no_lightning", "no payable recipients: neither the author nor any zap-split recipient has a usable LN address")
                }
            }

            val entries = shares.payable.mapNotNull { it() }
            val flags = (if (opts.dryRun) mapOf("dry_run" to true) else emptyMap()) + (if (value != null) mapOf("value_split" to true) else emptyMap())
            Output.emit(
                flags +
                    mapOf(
                        "zapped_event_id" to zappedEvent.id,
                        "zap_type" to opts.zapType.name.lowercase(),
                        "comment" to opts.comment,
                        "poll_option" to opts.pollOption,
                        "requested_sats" to opts.sats,
                        // Only what an invoice exists for, or was paid: a share that got none bills nothing.
                        "billed_sats" to entries.filter { it["invoice_error"] == null && !(PayOutcome.isFailed(it) && !PayOutcome.isUnknown(it)) }.sumOf { (it["amount_sats"] as? Long) ?: 0L },
                        "recipient_count" to entries.size,
                        "recipients" to entries,
                        "unpayable" to shares.unpayable,
                    ),
            )
            return if (opts.dryRun) 0 else PayOutcome.exit(entries)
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
            ZapPollRules.Refusal.AMOUNT_OUT_OF_RANGE -> Output.error("bad_args", "a vote takes ${rules.minimum ?: 1} to ${rules.maximum ?: "any number of"} sats", mapOf("min_sats" to rules.minimum, "max_sats" to rules.maximum))
            ZapPollRules.Refusal.ALREADY_VOTED -> Output.error("already_voted", "you already voted for option $option")
            null -> null
        }
    }

    /** Who one zap pays: a step per payable recipient, giving its result fields, and those left out. */
    private class Shares(
        val payable: List<suspend () -> Map<String, Any?>?>,
        val unpayable: List<Map<String, Any?>>,
    )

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
    ): NwcSession? = (opts.payer as? PaySource.Nwc)?.let { NwcSession(it.wallet, CliNwcTransport(ctx, opts.nwcTimeoutMs), Bolt12ZapPublisher(ctx, opts.timeoutMs)) }

    /** One zap being paid: what every recipient's step needs. */
    private class Run(
        val ctx: Context,
        val dataDir: DataDir,
        val zc: OneShotZapContext,
        val opts: Options,
        val nwc: NwcSession?,
    ) {
        /** The recipients [ZapPlanner] names, by their split weights. */
        suspend fun split(zappedEvent: Event): Shares {
            val recipients = ZapPlanner.recipients(zappedEvent, zc)
            val walletPaysOffers = nwc?.paysOffers() == true
            val payable = recipients.filter { it.lnAddress != null || (walletPaysOffers && it.pubKey != null && it.bolt12Offer != null) }
            // Weight is shared across both rails so a split stays proportional whichever pays it.
            val totalWeight = payable.sumOf { it.weight }
            return Shares(
                payable.map { recipient ->
                    suspend {
                        val share = ZapPlanner.shareMillisats(opts.sats * 1000L, recipient.weight, totalWeight)
                        val fields = if (opts.dryRun) preview(recipient, zappedEvent, share) else PayOutcome.share(opts.payer != null) { payRecipient(recipient, zappedEvent, share) }
                        fields?.let { mapOf("pubkey" to recipient.pubKey, "weight" to recipient.weight) + it }
                    }
                },
                (recipients - payable.toSet()).map { mapOf("pubkey" to it.pubKey, "ln_address" to it.lnAddress) },
            )
        }

        /** The recipients of a podcast's value block, by its splits. */
        suspend fun valueShares(
            zappedEvent: Event,
            value: PodcastValue,
        ): Shares {
            val total = opts.sats * 1000L
            val senderName =
                if (opts.zapType == ZapReceiptEvent.ZapType.ANONYMOUS) {
                    null
                } else {
                    (ctx.latestReplaceable(ctx.signer.pubKey, MetadataEvent.KIND) as? MetadataEvent)?.contactMetaData()?.bestName()
                }
            val boostagram = V4VPlanner.boost(zappedEvent, total, senderName, opts.comment.ifBlank { null })
            val mayKeysend = nwc != null && V4VPlanner.mayKeysend(nwc.service.capabilities(nwc.wallet.uri))
            val (payable, unpayable) = value.computeShares(total).partition { it.recipient.type == PodcastValue.TYPE_LNADDRESS || (it.recipient.type == PodcastValue.TYPE_NODE && mayKeysend) }
            return Shares(
                payable.map { share ->
                    suspend {
                        val fields =
                            if (share.recipient.type == PodcastValue.TYPE_NODE) {
                                PayOutcome.share(paying = true) { keysend(share, boostagram) }.orEmpty()
                            } else {
                                val address = share.recipient.address.orEmpty()
                                if (opts.dryRun) {
                                    mapOf("rail" to "bolt11", "ln_address" to address, "amount_sats" to share.amountMilliSats / 1000)
                                } else {
                                    PayOutcome
                                        .share(opts.payer != null) {
                                            val request = V4VPlanner.zapRequest(zc, zappedEvent, share, opts.comment, opts.zapType)
                                            payBolt11(ZapPlanner.PlannedZap(ZapPlanner.Recipient(null, address), address, share.amountMilliSats, request))
                                        }.orEmpty()
                                }
                            }
                        mapOf("name" to share.recipient.name, "weight" to share.recipient.split) + fields
                    }
                },
                unpayable.map { mapOf("name" to it.recipient.name, "node" to it.recipient.address, "reason" to if (nwc == null) "only `--with nwc` can pay a node" else "the NWC wallet can't keysend") },
            )
        }

        private suspend fun keysend(
            share: PodcastValueShare,
            boostagram: PodcastBoostagram,
        ): Map<String, Any?> {
            val base = mapOf("rail" to "keysend", "node" to share.recipient.address, "amount_sats" to share.amountMilliSats / 1000)
            if (opts.dryRun) return base
            val session = checkNotNull(nwc)
            val request = V4VPlanner.keysend(share, boostagram) ?: return base + PayOutcome.failed("the value block names no node")
            return base + PayOutcome.orUnknown { NwcCommands.payFields(session.service.keysend(session.wallet.uri, request), session.wallet.name) }
        }

        /** What [payRecipient] would do for this recipient, with nothing signed or fetched; null when they can't be paid. */
        suspend fun preview(
            recipient: ZapPlanner.Recipient,
            zappedEvent: Event?,
            amountMillisats: Long,
        ): Map<String, Any?>? {
            val sats = "amount_sats" to amountMillisats / 1000
            if (recipient.bolt12Offer != null && recipient.pubKey != null && nwc?.paysOffers() == true) {
                return mapOf("rail" to "bolt12", "offer" to recipient.bolt12Offer, sats, "pay_with" to opts.payer?.label)
            }
            val lnAddress = recipient.lnAddress ?: return null
            val relays =
                when {
                    opts.zapType == ZapReceiptEvent.ZapType.NONZAP -> emptySet()
                    zappedEvent != null -> ZapPlanner.eventReceiptRelays(zappedEvent, recipient.pubKey, zc)
                    else -> ZapPlanner.profileReceiptRelays(checkNotNull(recipient.pubKey), zc)
                }
            return mapOf("rail" to "bolt11", "ln_address" to lnAddress, sats, "receipt_relays" to relays.map { it.url }, "pay_with" to opts.payer?.label)
        }

        /**
         * Zaps one recipient [amountMillisats]: over BOLT12 first when an NWC wallet pays offers and
         * they publish one, else (or after an offer refusal that qualifies) over BOLT11. Returns the
         * recipient's result fields, or null when they cannot be paid at all.
         */
        suspend fun payRecipient(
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
                    return mapOf("bolt12_refused" to bolt12.fields) + payBolt11(planned(recipient, fallback, zappedEvent, amountMillisats))
                }
                return bolt12.fields + ("amount_sats" to amountMillisats / 1000)
            }
            val lnAddress = recipient.lnAddress ?: return null
            return payBolt11(planned(recipient, lnAddress, zappedEvent, amountMillisats))
        }

        private suspend fun planned(
            recipient: ZapPlanner.Recipient,
            lnAddress: String,
            zappedEvent: Event?,
            amountMillisats: Long,
        ): ZapPlanner.PlannedZap {
            val request =
                if (zappedEvent != null) {
                    ZapPlanner.eventZapRequest(zc, zappedEvent, recipient.pubKey, amountMillisats, lnAddress, opts.comment, opts.zapType, opts.pollOption)
                } else {
                    ZapPlanner.profileZapRequest(zc, checkNotNull(recipient.pubKey), amountMillisats, lnAddress, opts.comment, opts.zapType)
                }
            return ZapPlanner.PlannedZap(recipient, lnAddress, amountMillisats, request)
        }

        private suspend fun payBolt11(planned: ZapPlanner.PlannedZap): Map<String, Any?> {
            val request = planned.request
            val entry =
                mutableMapOf<String, Any?>(
                    "rail" to "bolt11",
                    "ln_address" to planned.lnAddress,
                    "amount_sats" to planned.amountMillisats / 1000,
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

            opts.payer?.let { payer ->
                // NWC-06 names the payee, as the app's payment order does; dropped unless advertised.
                val metadata = NwcTransactionMetadata.build(zapRequest = invoice.sentRequest, recipientIdentifier = planned.lnAddress, comment = opts.comment)
                entry.putAll(PayOutcome.orUnknown { payer.pay(ctx, dataDir, invoice.bolt11, opts.payTimeoutMs, nwc?.service, metadata) })
            }
            return entry
        }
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
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return Bolt12Result(base + PayOutcome.unknown("${e.message ?: e::class.simpleName}; it may still pay, do not zap again"), false)
            }
        val response =
            when (reply) {
                NwcReply.TimedOut -> return Bolt12Result(base + mapOf("paid" to false, "pay_unconfirmed" to true, "pay_error" to "the wallet did not answer in time; it may still pay, do not zap again"), false)
                is NwcReply.Answered -> reply.response
            }
        val outcome =
            try {
                Bolt12ZapSender.complete(prepared, response) { Bolt12ZapActions.validate(it) is Bolt12ZapValidation.Valid }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The wallet answered already: what threw is signing the zap of a payment it made.
                return Bolt12Result(base + PayOutcome.unknown("the wallet answered, but the zap could not be made (${e.message ?: e::class.simpleName}); it may have paid, do not zap again"), false)
            }
        if (outcome is Bolt12ZapSender.Outcome.Zapped) {
            val published =
                try {
                    nwc.zaps.publish(outcome.zap)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    mapOf("receipt_error" to "the zap could not be published: ${e.message ?: e::class.simpleName}")
                }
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

    /** How long a payment waits for the wallet unless `--timeout` says: the app's NIP-47 timeout. */
    private const val NWC_TIMEOUT_MS = 60_000L

    /** How long a debit may take unless `--timeout` says: long enough for a payment, not just an invoice. */
    private const val DEBIT_TIMEOUT_MS = 30_000L
}
