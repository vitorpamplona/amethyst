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
import com.vitorpamplona.amethyst.commons.dvms.DvmJobReply
import com.vitorpamplona.amethyst.commons.dvms.actions.DvmTemplates
import com.vitorpamplona.amethyst.commons.model.DVM_REPLY_MAX_AGE_SECONDS
import com.vitorpamplona.amethyst.commons.model.isOpenDvm
import com.vitorpamplona.amethyst.commons.model.isWithinDvmLivenessWindow
import com.vitorpamplona.amethyst.commons.service.nwc.NwcWalletService
import com.vitorpamplona.quartz.lightning.LnInvoiceUtil
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.newSubId
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.favoriteAlgoFeedsList.FavoriteAlgoFeedsListEvent
import com.vitorpamplona.quartz.nip89AppHandlers.definition.AppDefinitionEvent
import com.vitorpamplona.quartz.nip90Dvms.DvmRequestEvent
import com.vitorpamplona.quartz.nip90Dvms.contentDiscoveryRequest.DvmContentDiscoveryRequestEvent
import com.vitorpamplona.quartz.nip90Dvms.contentDiscoveryRequest.relays
import com.vitorpamplona.quartz.nip90Dvms.contentDiscoveryResponse.DvmContentDiscoveryResponseEvent
import com.vitorpamplona.quartz.nip90Dvms.dvmHeartbeat.DvmHeartbeatEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull

/**
 * `amy dvm …` — NIP-90 content discovery, the app's algo feeds: a request built by commons'
 * [DvmTemplates], sent where the app sends it, its answer read by commons' [DvmJobReply], and the
 * favourites the account's own list state edits.
 */
object DvmCommand {
    val USAGE: String =
        """
        |amy dvm — NIP-90 content-discovery DVMs (algo feeds)
        |
        |  dvm list [--limit N] [--all] [--relay URL[,URL…]]
        |                               DVMs that answer feed requests, newest first, only those
        |                               alive (a heartbeat in 15 minutes or a reply in the last hour)
        |                               unless --all
        |  dvm request DVM [--relay URL] [--await] [--pay MAX_SATS [--wallet NAME]] [--timeout SECS]
        |                               ask DVM for a feed. --await waits for the answer; --pay also
        |                               pays its invoice, up to MAX_SATS, with a stored NWC wallet
        |  dvm result REQUEST [--dvm DVM] [--relay URL[,URL…]] [--timeout SECS]
        |                               the answer to a request: `results`, or `status` with
        |                               `amount_msats` and `bolt11` when it wants paying
        |  dvm favorite list
        |  dvm favorite add|remove APP [--relay URL[,URL…]]
        |                               your favourite algo feeds (kind 10090). APP is the DVM's
        |                               announcement: naddr1… or 31990:<pubkey>:<d>
        |
        |  DVM: npub, 64-hex, NIP-05 or alias.
        """.trimMargin()

    private const val AWAIT_SECS = 30L

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "dvm",
            tail,
            "dvm <list|request|result|favorite>",
            mapOf(
                "list" to { rest -> list(dataDir, rest) },
                "request" to { rest -> request(dataDir, rest) },
                "result" to { rest -> result(dataDir, rest) },
                "favorite" to { rest ->
                    route(
                        "dvm favorite",
                        rest,
                        "dvm favorite <list|add|remove>",
                        mapOf(
                            "list" to { tail -> favorites(dataDir, tail) },
                            "add" to { tail -> favorite(dataDir, tail, add = true) },
                            "remove" to { tail -> favorite(dataDir, tail, add = false) },
                        ),
                    )
                },
            ),
            help = USAGE,
        )

    /** What `request --pay` may spend, and from which wallet. */
    private class Payer(
        val maxSats: Long,
        val usable: AmyNwcStore.Usable.Ok,
    )

    private suspend fun request(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, valueFlags = setOf("pay"))
        val dvmArg = args.positionalOrNull(0) ?: return Output.error("bad_args", "dvm request DVM [--relay URL] [--await] [--pay MAX_SATS]")
        val relays = RawEventSupport.relayFlag(args)
        val maxSats = args.flag("pay")?.let { it.toLongOrNull()?.takeIf { sats -> sats > 0 } ?: return Output.error("bad_args", "--pay takes the most sats to spend, got '$it'") }
        val wallet = args.flag("wallet")
        val timeoutMs = args.timeoutMsOrNull()
        val await = args.bool("await") || maxSats != null
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        if (wallet != null && maxSats == null) return Output.error("bad_args", "--wallet goes with --pay")
        if (timeoutMs != null && !await) return Output.error("bad_args", "--timeout goes with --await or --pay")
        val payer =
            maxSats?.let {
                val store = AmyNwcStore(dataDir)
                val stored = store.find(wallet) ?: return Output.error("no_wallet", if (wallet == null) "no NWC wallet stored; run `amy nwc add URI`" else "no stored wallet named $wallet")
                when (val usable = store.usable(stored)) {
                    is AmyNwcStore.Usable.Ok -> Payer(it, usable)
                    is AmyNwcStore.Usable.Broken -> return Output.error("bad_wallet", usable.message)
                }
            }
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val dvm = ctx.requireUserHex(dvmArg)
            val replyTo = ctx.nip65ReadRelays().ifEmpty { ctx.outboxRelays() }
            val template = DvmTemplates.contentDiscovery(dvm, ctx.identity.pubKeyHex, replyTo)
            val targets =
                relays.ifEmpty {
                    DvmTemplates.requestRelays(ActionSupport.inboxesOf(ctx, args, listOf(dvm)).ifEmpty { null }, emptyList(), RawEventSupport.queryTargets(ctx, args))
                }
            val signed = ctx.signer.sign(template)
            val sentTo = mapOf("dvm" to dvm, "reply_relays" to replyTo.map { it.url })
            if (!await) return@use ActionSupport.sendSigned(ctx, signed, targets) { sentTo }

            if (targets.isEmpty()) return@use RawEventSupport.noRelays()
            val ack = ctx.publish(signed, targets)
            RawEventSupport.publishGuard(ack, signed.id)?.let { return@use it }
            val waitMs = timeoutMs ?: (AWAIT_SECS * 1000)
            val job = Job(dvm, signed.id, signed.kind, replyTo + targets)
            val asked = sentTo + mapOf("request_id" to signed.id) + RawEventSupport.ackFields(ack)
            val first = ctx.awaitReply(job, waitMs) { it.isSettled }
            if (payer == null || !first.needsPayment) return@use report(job, first, asked)

            val invoice = first.invoice ?: return@use Output.error("no_invoice", "the DVM wants payment but sent no invoice", fields(job, first) + asked)
            // What the invoice itself charges, not what the status event says it does.
            val sats = LnInvoiceUtil.getAmountInSats(invoice)
            if (sats.signum() <= 0) return@use Output.error("bad_invoice", "the DVM's invoice names no amount; nothing was paid", fields(job, first) + asked)
            if (sats > payer.maxSats.toBigDecimal()) return@use Output.error("over_limit", "the DVM wants ${sats.toPlainString()} sats, more than --pay ${payer.maxSats}; nothing was paid", fields(job, first) + asked)
            val payment = NwcCommands.settleFields(NwcWalletService(CliNwcTransport(ctx, waitMs)), payer.usable.entry, invoice)
            // Asking again gets a new invoice, so only a payment known to have failed may exit 1.
            if (PayOutcome.isUnknown(payment)) return@use PayOutcome.unconfirmed(payment["pay_error"].toString(), fields(job, first) + asked + payment)
            if (payment["paid"] != true) return@use Output.error("payment_failed", payment["pay_error"]?.toString(), fields(job, first) + asked + payment)
            val paid = ctx.awaitReply(job, waitMs) { it.result != null || it.failed }
            report(job, paid, asked + payment)
        }
    }

    private suspend fun result(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positionalOrNull(0) ?: return Output.error("bad_args", "dvm result REQUEST [--dvm DVM] [--relay URL[,URL…]] [--timeout SECS]")
        val dvmArg = args.flag("dvm")
        val timeoutMs = args.timeoutMs(AWAIT_SECS)
        val named = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val id = GitSupport.resolveEventId(ref) ?: return Output.error("bad_args", "REQUEST is the request's id: note, nevent or 64-hex")
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val event = GitSupport.fetchEvent(ctx, id, args)
            val request = event as? DvmRequestEvent
            if (event != null && request == null) return@use Output.error("bad_args", "that event is a kind ${event.kind}, not a DVM request")
            // A DVM may have the request while our relays dropped it: --dvm is then enough to read the answer.
            val dvm = dvmArg?.let { ctx.requireUserHex(it) } ?: request?.dvmPubKey() ?: return@use Output.error("not_found", "request not found (or it names no DVM); pass --dvm DVM")
            val asked =
                request
                    ?.tags
                    ?.relays()
                    ?.relays
                    .orEmpty()
            val job = Job(dvm, id, request?.kind ?: DvmContentDiscoveryRequestEvent.KIND, named.ifEmpty { asked + ctx.nip65ReadRelays() + ctx.outboxRelays() }.toSet())
            report(job, ctx.awaitReply(job, timeoutMs) { it.isSettled })
        }
    }

    private class Job(
        val dvm: HexKey,
        val requestId: HexKey,
        val requestKind: Int,
        val relays: Set<NormalizedRelayUrl>,
    )

    /** What a relay sent: an [event], or word that it sent all it had (or won't answer). */
    private class Incoming(
        val event: Event?,
        val servedAll: NormalizedRelayUrl?,
    )

    /** Listens for the DVM's answers until [done] says they are enough, or [timeoutMs]; what came by then. */
    private suspend fun Context.awaitReply(
        job: Job,
        timeoutMs: Long,
        done: (DvmJobReply) -> Boolean,
    ): DvmJobReply {
        val filters = DvmJobReply.filters(job.dvm, job.requestId, job.requestKind)
        val events = filters.flatMap { store.query<Event>(it) }.toMutableList()

        fun reply() = DvmJobReply.of(events, job.dvm, job.requestId, job.requestKind)
        val targets = dialable(job.relays)
        // A stored status may be old news (paid since, or answered since): only a result ends the wait.
        if (reply().result != null || targets.isEmpty()) return reply()
        val incoming = Channel<Incoming>(Channel.UNLIMITED)
        val listener =
            object : SubscriptionListener {
                override suspend fun onEvent(
                    event: Event,
                    isLive: Boolean,
                    relay: NormalizedRelayUrl,
                    forFilters: List<Filter>?,
                ) {
                    incoming.trySend(Incoming(event, null))
                }

                override fun onEose(
                    relay: NormalizedRelayUrl,
                    forFilters: List<Filter>?,
                ) {
                    incoming.trySend(Incoming(null, relay))
                }

                override fun onClosed(
                    message: String,
                    relay: NormalizedRelayUrl,
                    forFilters: List<Filter>?,
                ) {
                    incoming.trySend(Incoming(null, relay))
                }

                override fun onCannotConnect(
                    relay: NormalizedRelayUrl,
                    message: String,
                    forFilters: List<Filter>?,
                ) {
                    incoming.trySend(Incoming(null, relay))
                }
            }
        val subId = newSubId()
        client.subscribe(subId, targets.associateWith { filters }, listener)
        try {
            withTimeoutOrNull(timeoutMs) {
                val silent = targets.toMutableSet()
                for (next in incoming) {
                    next.servedAll?.let { silent.remove(it) }
                    val event = next.event
                    if (event != null) {
                        if (event.pubKey != job.dvm || !event.verify()) continue
                        verifyAndStore(event)
                        events.add(event)
                    }
                    // Until every relay sent what it holds, a status may have its result right behind it.
                    if (reply().result != null || (silent.isEmpty() && done(reply()))) break
                }
            }
        } finally {
            client.unsubscribe(subId)
        }
        return reply()
    }

    private fun fields(
        job: Job,
        reply: DvmJobReply,
    ): Map<String, Any?> =
        mapOf(
            "request_id" to job.requestId,
            "dvm" to job.dvm,
            "status" to reply.statusCode,
            "status_info" to reply.status?.status()?.extraInfo,
            "amount_msats" to reply.amountMsats,
            "bolt11" to reply.invoice,
        )

    private fun report(
        job: Job,
        reply: DvmJobReply,
        more: Map<String, Any?> = emptyMap(),
    ): Int {
        val shown = more + fields(job, reply)
        val result = reply.result
        return when {
            result != null -> {
                Output.emit(
                    shown +
                        mapOf(
                            "result_id" to result.id,
                            "results" to reply.references,
                            "count" to reply.references?.size,
                        ) + (if (reply.references == null) mapOf("content" to result.content) else emptyMap()),
                )
                0
            }

            reply.failed -> {
                Output.error("dvm_error", reply.status?.status()?.extraInfo ?: "the DVM reported an error", shown)
            }

            reply.needsPayment -> {
                Output.emit(shown + mapOf("results" to null))
                0
            }

            else -> {
                Output.error("timeout", if (reply.status == null) "the DVM did not answer in time" else "the DVM answered `${reply.statusCode}` but sent no result in time", shown)
            }
        }
    }

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val limit = args.intFlag("limit", 50)
        val all = args.bool("all")
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        if (limit < 1) return Output.error("bad_args", "--limit must be at least 1")
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val targets = QueryTargets.of(ctx, args)
            if (targets.all.isEmpty()) return@use RawEventSupport.noRelays()
            if (targets.relays.isEmpty()) return@use RelayError.noneServed(targets.refused)
            val announced =
                Filter(
                    kinds = listOf(AppDefinitionEvent.KIND),
                    tags = mapOf("k" to listOf(DvmContentDiscoveryRequestEvent.KIND.toString())),
                    since = TimeUtils.oneYearAgo(),
                    limit = 500,
                )
            val drained = ctx.drainResult(targets.relays.associateWith { listOf(announced) })
            val errors = targets.refused + RelayError.ofDrain(drained)
            if (!drained.anyRelayServed) return@use RelayError.noneServed(errors)
            val apps =
                drained.events
                    .map { it.second }
                    .filterIsInstance<AppDefinitionEvent>()
                    .groupBy { it.address() }
                    .map { (_, versions) -> versions.maxBy { it.createdAt } }
                    .filter { isOpenDvm(it) }
                    .sortedByDescending { it.createdAt }
            val signs = signsOfLife(ctx, targets.relays, apps.mapTo(HashSet()) { it.pubKey })
            val now = TimeUtils.now()
            val rows =
                apps.mapNotNull { app ->
                    val beat = signs.filterIsInstance<DvmHeartbeatEvent>().filter { it.pubKey == app.pubKey && it.dTag() == app.dTag() }.maxOfOrNull { it.createdAt }
                    val reply = signs.filter { it.kind == DvmContentDiscoveryResponseEvent.KIND && it.pubKey == app.pubKey }.maxOfOrNull { it.createdAt }
                    val alive = isWithinDvmLivenessWindow(beat, now, DvmHeartbeatEvent.MAX_AGE_SECONDS) || isWithinDvmLivenessWindow(reply, now, DVM_REPLY_MAX_AGE_SECONDS)
                    if (!alive && !all) return@mapNotNull null
                    val about = app.appMetaData()
                    AppRecommendationCommand.row(app) +
                        mapOf(
                            "alive" to alive,
                            "last_heartbeat" to beat,
                            "last_reply" to reply,
                            "amount" to about?.amount,
                            "personalized" to (about?.personalized == true),
                        )
                }
            Output.emit(
                mapOf("dvms" to rows.take(limit), "count" to minOf(rows.size, limit), "not_alive" to if (all) 0 else apps.size - rows.size) +
                    (if (errors.isEmpty()) emptyMap() else mapOf("relay_errors" to RelayError.toMap(errors))),
            )
            0
        }
    }

    /** Recent heartbeats and replies of [dvms], from the query relays and the DVMs' own outboxes. */
    private suspend fun signsOfLife(
        ctx: Context,
        relays: Set<NormalizedRelayUrl>,
        dvms: Set<HexKey>,
    ): List<Event> {
        if (dvms.isEmpty()) return emptyList()
        val now = TimeUtils.now()
        val authors = dvms.toList()
        val filters =
            listOf(
                Filter(kinds = listOf(DvmHeartbeatEvent.KIND), authors = authors, since = now - DvmHeartbeatEvent.MAX_AGE_SECONDS),
                Filter(kinds = listOf(DvmContentDiscoveryResponseEvent.KIND), authors = authors, since = now - DVM_REPLY_MAX_AGE_SECONDS, limit = 500),
            )
        return ctx.drain(relays.associateWith { filters }).map { it.second }
    }

    private suspend fun favorites(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val list = ownFavorites(ctx, args)
            val hidden = list?.privateFavoriteAlgoFeeds(ctx.signer).orEmpty()
            val rows = list?.publicFavoriteAlgoFeeds().orEmpty().map { it to false } + hidden.map { it to true }
            val apps = AppRecommendationCommand.definitions(ctx, args, rows.map { it.first.address })
            Output.emit(
                mapOf(
                    "favorites" to rows.map { (feed, private) -> mapOf("app" to feed.address.toValue(), "name" to apps[feed.address]?.appMetaData()?.anyName(), "private" to private) },
                    "count" to rows.size,
                    "event_id" to list?.id,
                ),
            )
            0
        }
    }

    private suspend fun ownFavorites(
        ctx: Context,
        args: Args,
    ) = ActionSupport.newestOwn(ctx, args, Filter(kinds = listOf(FavoriteAlgoFeedsListEvent.KIND))) as? FavoriteAlgoFeedsListEvent

    private suspend fun favorite(
        dataDir: DataDir,
        rest: Array<String>,
        add: Boolean,
    ): Int {
        val args = Args(rest)
        val ref = args.positionalOrNull(0)?.let { ActionSupport.address(it) }?.takeIf { it.address.kind == AppDefinitionEvent.KIND } ?: return Output.error("bad_args", "APP is a DVM's kind ${AppDefinitionEvent.KIND} announcement: naddr1… or 31990:<pubkey>:<d>")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return Context.open(dataDir).use { ctx ->
            if (!ctx.signer.isWriteable()) return@use Output.error("read_only", "this account can't sign (npub-only login)")
            ctx.prepare()
            val list = ownFavorites(ctx, args)
            val held: Set<Address> =
                list?.let { current ->
                    current.publicFavoriteAlgoFeeds().map { it.address }.toSet() + current.privateFavoriteAlgoFeeds(ctx.signer).orEmpty().map { it.address }
                } ?: emptySet()
            if ((ref.address in held) == add) return@use Output.error("no_change", if (add) "already a favourite" else "not one of your favourites")
            if (add) {
                val app = ActionSupport.load(ctx, ref, args) as? AppDefinitionEvent ?: return@use Output.error("not_found", "no announcement at ${ref.address.toValue()}")
                if (!app.includeKind(DvmContentDiscoveryRequestEvent.KIND)) return@use Output.error("bad_args", "that app announces no kind ${DvmContentDiscoveryRequestEvent.KIND} feeds")
            }
            val account = ctx.account()
            // The state edits what its cache holds: hand it the version the relays just gave.
            list?.let { account.cache.justConsume(it, null, true) }
            val state = account.favoriteAlgoFeedsList
            val signed = (if (add) state.follow(AddressBookmark(ref.address, ref.relays.firstOrNull())) else state.unfollow(ref.address)) ?: return@use Output.error("no_change", "not one of your favourites")
            ActionSupport.sendSigned(ctx, signed, relays) { mapOf("app" to ref.address.toValue(), "favorite" to add) }
        }
    }
}
