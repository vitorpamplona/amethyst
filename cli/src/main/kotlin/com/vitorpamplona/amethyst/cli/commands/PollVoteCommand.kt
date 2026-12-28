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
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.lnurlTransport
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.polls.ZapPollRules
import com.vitorpamplona.amethyst.commons.polls.actions.PollVoteTemplates
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.NotificationsLoader
import com.vitorpamplona.amethyst.commons.relayClient.polls.makePollsFilter
import com.vitorpamplona.amethyst.commons.service.lnurl.HttpLnurlEndpointResolver
import com.vitorpamplona.amethyst.commons.service.zaps.ZapReceiptCheck
import com.vitorpamplona.quartz.experimental.zapPolls.ZapPollEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip88Polls.poll.PollEvent
import com.vitorpamplona.quartz.nip88Polls.response.PollResponseEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.toLongValue

/**
 * `amy poll list|vote|results` — NIP-88 polls (kind 1068) and zap polls (kind 6969).
 *
 * `vote` is commons' [PollVoteTemplates] (`Account.pollRespond`); a zap poll is voted on with
 * `amy zap event POLL SATS --poll-option N`. `results` is the count the app's card shows: a NIP-88
 * poll and its kind:1018 votes go through an [EventCache], whose `PollResponsesCache` applies the
 * NIP's rules (one vote per person, the latest in the poll's window, single choice reads the first
 * option); a zap poll and its receipts go through [ZapPollRules].
 */
object PollVoteCommand {
    val USAGE: String =
        """
        |amy poll — polls (kind 1068) and zap polls (kind 6969); post one with `notes post --poll-option …`
        |
        |  poll list [SCOPE] [--open|--closed] [--limit N] [--timeout SECS]   newest first
        |  poll vote POLL OPTION[,OPTION] [--relay URL]     OPTION is an option's code, its text, or
        |                                                   its place from 1; a zap poll is voted on
        |                                                   with `zap event POLL SATS --poll-option N`
        |  poll results POLL [--relay URL]                  the app's tally: votes per option, voters,
        |                                                   late/backdated votes; sats for a zap poll
        |
        |SCOPE is one of --mine, --following (the default), --global, --author USER, --hashtag T or
        |--geohash G. POLL is an nevent1…, note1… or hex id.
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "poll",
            tail,
            "poll <list|vote|results>",
            mapOf(
                "list" to { rest -> list(dataDir, rest) },
                "vote" to { rest -> vote(dataDir, rest) },
                "results" to { rest -> results(dataDir, rest) },
            ),
            help = USAGE,
        )

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val scope = ListScope.parse(args)
        val open = args.bool("open")
        val closed = args.bool("closed")
        require(!open || !closed) { "pass --open or --closed, not both" }
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val found = scope.load(ctx, { makePollsFilter(it, null) })
            val rows =
                found
                    .events { note ->
                        val event = note.event
                        (event is PollEvent || event is ZapPollEvent) && (!open || !isClosed(event)) && (!closed || isClosed(event))
                    }.mapNotNull { it.event }
                    .sortedWith(compareByDescending<Event> { it.createdAt }.thenBy { it.id })
                    .take(scope.limit)
            Output.emit(found.fields() + mapOf("count" to rows.size, "polls" to rows.map { row(it) }))
            0
        }
    }

    private fun isClosed(poll: Event): Boolean =
        when (poll) {
            is PollEvent -> poll.hasEnded()
            is ZapPollEvent -> ZapPollRules(poll).isClosed()
            else -> false
        }

    private fun row(poll: Event): Map<String, Any?> {
        val common =
            mapOf(
                "poll" to poll.id,
                "nevent" to EventHintBundle(poll).toNEvent(),
                "kind" to poll.kind,
                "author" to poll.pubKey,
                "question" to poll.content,
                "created_at" to poll.createdAt,
                "closed" to isClosed(poll),
            )
        return common +
            when (poll) {
                is PollEvent -> {
                    mapOf(
                        "type" to poll.pollType().code,
                        "ends_at" to poll.endsAt(),
                        "options" to poll.options().map { mapOf("code" to it.code, "label" to it.label) },
                    )
                }

                is ZapPollEvent -> {
                    val rules = ZapPollRules(poll)
                    mapOf(
                        "type" to ZAP,
                        "ends_at" to rules.closesAt,
                        "min_sats" to rules.minimum,
                        "max_sats" to rules.maximum,
                        "options" to rules.options.map { (index, text) -> mapOf("code" to index.toString(), "label" to text) },
                    )
                }

                else -> {
                    emptyMap()
                }
            }
    }

    private suspend fun results(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val pollArg = args.positional(0, "poll")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            when (val poll = ActionSupport.event(ctx, args, pollArg)) {
                is PollEvent -> choiceResults(ctx, args, poll, relays)
                is ZapPollEvent -> zapResults(ctx, args, poll, relays)
                else -> Output.error("not_found", "no poll $pollArg")
            }
        }
    }

    private suspend fun choiceResults(
        ctx: Context,
        args: Args,
        poll: PollEvent,
        relays: Set<NormalizedRelayUrl>,
    ): Int {
        // Where votes go: the poll's relays ([PollVoteTemplates.relays]) and its author's inbox,
        // which every vote tags; plus our outbox and the query relays.
        val filter = Filter(kinds = listOf(PollResponseEvent.KIND), tags = mapOf("e" to listOf(poll.id)))
        val readFrom = relays + PollVoteTemplates.relays(poll, ctx.outboxRelays()) + ActionSupport.inboxesOf(ctx, args, listOf(poll.pubKey))
        val responses = ActionSupport.collect<PollResponseEvent>(ctx, args, filter, readFrom)

        val cache = EventCache()
        cache.justConsume(poll, null, true)
        responses.forEach { cache.justConsume(it, null, true) }
        val tally =
            cache
                .getOrCreateNote(poll.id)
                .pollState()
                .responses.value

        val voters = tally.totalVoters()
        val options =
            poll.options().map { option ->
                val who = tally.tally[option.code].orEmpty()
                mapOf(
                    "code" to option.code,
                    "label" to option.label,
                    "votes" to who.size,
                    "percent" to if (voters == 0) 0.0 else who.size * 100.0 / voters,
                    "voters" to who.map { it.pubkeyNpub() }.sorted(),
                )
            }
        val counted = tally.votes.filterKeys { it in tally.countedVoters }
        Output.emit(
            mapOf(
                "poll" to poll.id,
                "question" to poll.content,
                "type" to poll.pollType().code,
                "ends_at" to poll.endsAt(),
                "closed" to poll.hasEnded(),
                "voters" to voters,
                "total_selections" to tally.totalSelections(),
                "winning" to tally.winning(),
                "my_vote" to if (ctx.anonymous) null else counted.entries.firstOrNull { it.key.pubkeyHex == ctx.identity.pubKeyHex }?.let { codesOf(tally.tally.filterValues { who -> it.key in who }.keys, poll) },
                "options" to options,
                "votes" to
                    counted.entries.sortedByDescending { it.value.createdAt }.map { (user, vote) ->
                        mapOf(
                            "pubkey" to user.pubkeyHex,
                            "options" to codesOf(tally.tally.filterValues { user in it }.keys, poll),
                            "created_at" to vote.createdAt,
                            "event_id" to vote.id,
                        )
                    },
                "late_votes" to tally.lateVotes,
                "backdated_votes" to tally.backdatedVotes,
                "ignored_votes" to tally.ignoredVotes,
            ),
        )
        return 0
    }

    /** [codes] in the poll's own order. */
    private fun codesOf(
        codes: Set<String>,
        poll: PollEvent,
    ): List<String> = poll.options().map { it.code }.filter { it in codes }

    private suspend fun zapResults(
        ctx: Context,
        args: Args,
        poll: ZapPollEvent,
        relays: Set<NormalizedRelayUrl>,
    ): Int {
        val timeoutMs = 8_000L
        val receipts = receiptsOf(ctx, args, poll, relays)
        // A receipt is anyone's to write: the ones the recipient's Lightning provider did not sign are no votes.
        val check = NotificationsLoader.receiptCheck(NoteSupport.access(ctx), HttpLnurlEndpointResolver(ctx.lnurlTransport()), timeoutMs)
        val verdicts = receipts.associateWith { check(it) }
        val counted = receipts.filter { verdicts[it] !is ZapReceiptCheck.Verdict.Forged }

        val rules = ZapPollRules(poll)
        val tally = rules.tally(counted)
        val votes = tally.flatMap { option -> option.votes.map { option.option to it } }
        val most = tally.maxOfOrNull { it.sats.toLongValue() } ?: 0L
        Output.emit(
            mapOf(
                "poll" to poll.id,
                "question" to poll.content,
                "type" to ZAP,
                "ends_at" to rules.closesAt,
                "closed" to rules.isClosed(),
                "min_sats" to rules.minimum,
                "max_sats" to rules.maximum,
                "consensus_threshold" to rules.consensusThreshold,
                "voters" to votes.mapNotNullTo(HashSet()) { it.second.zappedRequestAuthor() }.size,
                "total_sats" to rules.totalSats(counted).toLongValue(),
                "winning" to
                    tally
                        .filter { most > 0 && it.sats.toLongValue() == most }
                        .singleOrNull()
                        ?.option
                        ?.toString(),
                "my_vote" to
                    if (ctx.anonymous) {
                        null
                    } else {
                        votes
                            .filter { it.second.zappedRequestAuthor() == ctx.identity.pubKeyHex }
                            .map { it.first.toString() }
                            .distinct()
                            .ifEmpty { null }
                    },
                "options" to
                    tally.map { option ->
                        mapOf(
                            "code" to option.option.toString(),
                            "label" to option.text,
                            "votes" to option.votes.size,
                            "sats" to option.sats.toLongValue(),
                            "percent" to option.share * 100,
                            "consensus" to option.consensus,
                            "voters" to
                                option.votes
                                    .mapNotNull { it.zappedRequestAuthor() }
                                    .distinct()
                                    .map(::npub)
                                    .sorted(),
                        )
                    },
                "votes" to
                    votes.sortedByDescending { it.second.createdAt }.map { (option, receipt) ->
                        mapOf(
                            "pubkey" to receipt.zappedRequestAuthor(),
                            "options" to listOf(option.toString()),
                            "sats" to receipt.amount?.toLongValue(),
                            "created_at" to receipt.createdAt,
                            "event_id" to receipt.id,
                            "verified" to (verdicts[receipt] is ZapReceiptCheck.Verdict.Valid),
                        )
                    },
                "forged_receipts" to receipts.size - counted.size,
                "unverified_receipts" to counted.count { verdicts[it] is ZapReceiptCheck.Verdict.Unverifiable },
            ),
        )
        return 0
    }

    private fun npub(pubKey: HexKey) = pubKey.hexToByteArray().toNpub()

    /** The zap receipts of [poll] the relays hold: its author's inbox, our outbox and the query relays. */
    suspend fun receiptsOf(
        ctx: Context,
        args: Args,
        poll: ZapPollEvent,
        relays: Set<NormalizedRelayUrl> = emptySet(),
    ): List<ZapReceiptEvent> {
        val filter = Filter(kinds = listOf(ZapReceiptEvent.KIND), tags = mapOf("e" to listOf(poll.id)))
        return ActionSupport
            .collect<ZapReceiptEvent>(ctx, args, filter, relays + ctx.outboxRelays() + ActionSupport.inboxesOf(ctx, args, listOf(poll.pubKey)))
            .distinctBy { it.id }
    }

    private suspend fun vote(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val pollArg = args.positional(0, "poll")
        val typed =
            args
                .positional(1, "option")
                .split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        require(typed.isNotEmpty()) { "poll vote POLL OPTION[,OPTION]" }
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(2)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val poll =
                when (val event = ActionSupport.event(ctx, args, pollArg)) {
                    is PollEvent -> event
                    is ZapPollEvent -> return@use Output.error("bad_args", "a zap poll is voted on with a zap: amy zap event $pollArg SATS --poll-option N")
                    else -> return@use Output.error("not_found", "no poll $pollArg")
                }
            // An option's text may hold a comma of its own.
            val whole = PollVoteTemplates.optionCode(poll, args.positional(1, "option"))
            val codes = if (whole != null) listOf(whole) else typed.map { PollVoteTemplates.optionCode(poll, it) ?: return@use Output.error("bad_args", "$it is not an option: ${options(poll)}") }.distinct()
            when (PollVoteTemplates.refusal(poll, codes, ctx.identity.pubKeyHex)) {
                PollVoteTemplates.Refusal.NO_SUCH_OPTION -> return@use Output.error("bad_args", "not an option: ${options(poll)}")
                PollVoteTemplates.Refusal.ONE_CHOICE_ONLY -> return@use Output.error("bad_args", "a single-choice poll takes one option")
                PollVoteTemplates.Refusal.CLOSED -> return@use Output.error("poll_closed", "the poll closed ${poll.endsAt()?.let { "${TimeUtils.now() - it}s ago" }.orEmpty()}")
                PollVoteTemplates.Refusal.OWN_POLL -> return@use Output.error("own_poll", "you can't vote in your own poll")
                null -> Unit
            }
            val template = PollVoteTemplates.vote(ActionSupport.hinted(ctx, poll), codes) ?: return@use Output.error("bad_args", "not an option: ${options(poll)}")
            val labels = poll.options().filter { it.code in codes }.map { it.label }
            ActionSupport.broadcastLikeTheApp(ctx, template, relays + PollVoteTemplates.relays(poll, emptySet()), { mapOf("poll" to poll.id, "options" to codes, "labels" to labels) })
        }
    }

    private fun options(poll: PollEvent) = poll.options().joinToString { "${it.code} (${it.label})" }

    private const val ZAP = "zap"
}
