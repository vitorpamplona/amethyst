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
import com.vitorpamplona.amethyst.commons.catallax.actions.CatallaxTaskActions
import com.vitorpamplona.amethyst.commons.catallax.actions.CatallaxTemplates
import com.vitorpamplona.amethyst.commons.catallax.state.CatallaxTaskState
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.catallax.arbiter.CatallaxArbiterEvent
import com.vitorpamplona.quartz.catallax.conclusion.CatallaxTaskConclusionEvent
import com.vitorpamplona.quartz.catallax.task.CatallaxTaskEvent
import com.vitorpamplona.quartz.catallax.task.tags.CatallaxTaskStatus
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent

/**
 * `amy catallax task …`: Catallax task proposals (kind 33401) built by commons' [CatallaxTemplates],
 * and read through the app's [CatallaxTaskState] (a task's conclusion and bids decide where it stands).
 */
object CatallaxTaskCommands {
    private val STATUSES = CatallaxTaskStatus.entries.joinToString("|") { it.code }

    val USAGE: String =
        """
        |Catallax tasks (kind:33401):
        |  catallax task create --title T --amount SATS propose paid work. --arbiter names an
        |    [--description T] [--requirements T]       arbiter service (naddr1… or
        |    [--deadline UNIX|YYYY-MM-DD]               33400:<pubkey>:<d>): its author holds the
        |    [--arbiter SERVICE] [--topic T]…           escrow, and zaps on the task go to them;
        |    [--crowdfund] [--url U] [--relay URL]      --crowdfund adds a NIP-75 zap goal
        |  catallax task edit TASK [create's flags]     change your task; what you leave out is
        |    [--deadline none] [--arbiter none]         kept; "none" clears a deadline, arbiter
        |    [--url none]                               or link
        |  catallax task move TASK --status S           S: $STATUSES;
        |    [--worker USER|none] [--receipt ID]…       assign the worker, cite funding receipts.
        |                                               The patron, the arbiter (funded, worker
        |                                               none, concluded) or the worker (submitted)
        |  catallax task cancel TASK [--relay URL]      withdraw your task nobody works on yet
        |  catallax task show TASK [--relay URL]        the task, its conclusion and its bids
        |  catallax task list [--open] [--author USER]  tasks, newest first; --open drops the
        |    [--limit N] [--relay URL]                  concluded ones
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "catallax task",
            tail,
            "catallax task <create|edit|move|cancel|show|list>",
            mapOf(
                "create" to { rest -> create(dataDir, rest) },
                "edit" to { rest -> edit(dataDir, rest) },
                "move" to { rest -> move(dataDir, rest) },
                "cancel" to { rest -> cancel(dataDir, rest) },
                "show" to { rest -> show(dataDir, rest) },
                "list" to { rest -> list(dataDir, rest) },
            ),
            help = USAGE,
        )

    /** A task as typed: `naddr1…` or `33401:<pubkey>:<d>`; anything else is `bad_args`. */
    fun taskAddress(input: String): RawEventSupport.AddressRef {
        val ref = requireNotNull(ActionSupport.address(input)) { "a task is an naddr1… or 33401:<pubkey>:<d>, got '$input'" }
        require(ref.address.kind == CatallaxTaskEvent.KIND) { "$input is a kind:${ref.address.kind}, not a Catallax task (kind:${CatallaxTaskEvent.KIND})" }
        return ref
    }

    /** The latest version of the task at [ref], or null when there is none (or it is a kind:33401 of another protocol). */
    suspend fun load(
        ctx: Context,
        args: Args,
        ref: RawEventSupport.AddressRef,
    ): CatallaxTaskEvent? = ActionSupport.load(ctx, ref, args) as? CatallaxTaskEvent

    /** Where a list reads: `--relay`, else [author]'s write relays, else the query relays. */
    suspend fun readRelays(
        ctx: Context,
        args: Args,
        author: HexKey?,
    ): Set<NormalizedRelayUrl> =
        RawEventSupport.relayFlag(args).ifEmpty {
            when (author) {
                null -> RawEventSupport.queryTargets(ctx, args)
                ctx.identity.pubKeyHex -> ctx.outboxRelays()
                else -> StaticSiteManifests.relaysFor(ctx, author)
            }
        }

    /** Every `--receipt`: event ids in hex, `note1…` or `nevent1…`. */
    fun receipts(args: Args): List<HexKey> = args.listFlag("receipt").map { requireNotNull(RawEventSupport.eventIdOrNull(it)) { "--receipt expects an event id, got '$it'" } }

    private fun status(raw: String): CatallaxTaskStatus = requireNotNull(CatallaxTaskStatus.fromCode(raw.trim().lowercase())) { "--status expects $STATUSES, got '$raw'" }

    /** The flags `create` and `edit` share; null where the flag was not given. */
    private class TaskFlags(
        args: Args,
    ) {
        val title = args.flag("title")?.trim()
        val amount = args.longFlagOrNull("amount", min = 1)
        val description = args.flag("description")
        val requirements = args.flag("requirements")
        private val deadlineRaw = args.flag("deadline")
        val clearsDeadline = deadlineRaw?.trim()?.lowercase() == NONE
        val deadline = if (deadlineRaw == null || clearsDeadline) null else args.futureFlag("deadline")
        private val arbiterRaw = args.flag("arbiter")
        val clearsArbiter = arbiterRaw?.trim()?.lowercase() == NONE
        val arbiter = if (arbiterRaw == null || clearsArbiter) null else arbiterService(arbiterRaw)
        val topics = args.listFlagOrNull("topic")

        init {
            require(title == null || title.isNotEmpty()) { "--title is empty" }
        }
    }

    private fun arbiterService(input: String): RawEventSupport.AddressRef {
        val ref = requireNotNull(ActionSupport.address(input)) { "--arbiter is an arbiter service: naddr1… or 33400:<pubkey>:<d>, got '$input'" }
        require(ref.address.kind == CatallaxArbiterEvent.KIND) { "--arbiter names a kind:${ref.address.kind}, not an arbiter service (kind:${CatallaxArbiterEvent.KIND})" }
        return ref
    }

    /** The service [ref] names, loaded from the relays: its author is the task's arbiter. */
    private suspend fun arbiterOf(
        ctx: Context,
        args: Args,
        ref: RawEventSupport.AddressRef,
    ): Pair<HexKey, ATag>? {
        val service = ActionSupport.load(ctx, ref, args) as? CatallaxArbiterEvent ?: return null
        return service.pubKey to ATag(service.address(), ref.relays.firstOrNull())
    }

    private suspend fun create(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val flags = TaskFlags(args)
        val url = args.flag("url")
        val crowdfund = args.bool("crowdfund")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        val title = flags.title ?: return Output.error("bad_args", "catallax task create needs --title")
        val amount = flags.amount ?: return Output.error("bad_args", "catallax task create needs --amount SATS")
        require(!flags.clearsArbiter && !flags.clearsDeadline) { "`none` only clears an --arbiter or --deadline on edit" }
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val arbiter = flags.arbiter?.let { arbiterOf(ctx, args, it) ?: return@use Output.error("not_found", "no arbiter service at ${it.address.toValue()}") }
            val details =
                CatallaxTemplates.TaskDetails(
                    title = title,
                    description = flags.description,
                    requirements = flags.requirements,
                    amountInSats = amount,
                    deadline = flags.deadline,
                    arbiter = arbiter?.first,
                    arbiterService = arbiter?.second,
                    topics = flags.topics.orEmpty(),
                    url = url,
                )
            val patron = ctx.identity.pubKeyHex
            val dTag = CatallaxTemplates.slug(title)
            // The goal first: the task names it, and the goal names the task's address.
            val goal =
                if (crowdfund) {
                    val signed = ctx.signer.sign(CatallaxTemplates.crowdfundGoal(patron, dTag, details, ctx.outboxRelays().toList()))
                    val targets = relays.ifEmpty { ActionSupport.relaysLikeTheApp(ctx, signed) }
                    if (targets.isEmpty()) return@use RawEventSupport.noRelays()
                    RawEventSupport.publishGuard(ctx.publish(signed, targets), signed.id)?.let { return@use it }
                    signed.id
                } else {
                    null
                }
            val template = CatallaxTemplates.newTask(patron, details, dTag = dTag, crowdfundGoal = goal)
            ActionSupport.sendLikeTheApp(ctx, template, relays) { describe(it as CatallaxTaskEvent, null) + mapOf("goal_id" to goal) }
        }
    }

    /**
     * The version of the task at [ref] that counts (the copies its arbiter and worker signed under
     * the patron's `d` included), when this account is one of [roles]; else the exit code of the
     * error already emitted.
     */
    suspend fun current(
        ctx: Context,
        args: Args,
        ref: String,
        roles: Set<CatallaxTaskActions.Role> = setOf(CatallaxTaskActions.Role.PATRON),
    ): Pair<CatallaxTaskEvent?, Int> {
        val address = taskAddress(ref)
        val loaded = load(ctx, args, address) ?: return null to Output.error("not_found", "no Catallax task at $ref")
        val relays = RawEventSupport.queryTargets(ctx, args) + address.relays
        val versions = versionsOf(ctx, listOf(loaded), relays)[loaded.patronAddress()].orEmpty()
        val task = CatallaxTaskEvent.latestAuthorized(loaded.patronAddress(), versions) ?: loaded
        if (CatallaxTaskActions.roleOf(ctx.identity.pubKeyHex, task) !in roles) {
            return null to Output.error("forbidden", "only the task's ${roles.joinToString(" or ") { it.name.lowercase() }} can do that")
        }
        return task to 0
    }

    /** Every copy of [tasks] the relays and the store hold, grouped by the patron's address. */
    private suspend fun versionsOf(
        ctx: Context,
        tasks: List<CatallaxTaskEvent>,
        relays: Set<NormalizedRelayUrl>,
    ): Map<Address, List<CatallaxTaskEvent>> {
        val filters =
            tasks
                .map { it.dTag() }
                .distinct()
                .chunked(MAX_ADDRESSES)
                .map { Filter(kinds = listOf(CatallaxTaskEvent.KIND), tags = mapOf("d" to it)) }
        ctx.drain(relays.associateWith { filters })
        val copies = filters.flatMap { ctx.store.query<Event>(it) }.filterIsInstance<CatallaxTaskEvent>()
        return (tasks + copies).distinctBy { it.id }.groupBy { it.patronAddress() }
    }

    private suspend fun edit(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positional(0, "task")
        val flags = TaskFlags(args)
        val url = args.flag("url")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        taskAddress(ref)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val (task, code) = current(ctx, args, ref)
            if (task == null) return@use code
            val arbiter =
                when {
                    flags.clearsArbiter -> null
                    flags.arbiter != null -> arbiterOf(ctx, args, flags.arbiter) ?: return@use Output.error("not_found", "no arbiter service at ${flags.arbiter.address.toValue()}")
                    else -> task.arbiter()?.pubKey?.let { it to task.arbiterService() }
                }
            val details =
                CatallaxTemplates.TaskDetails(
                    title = flags.title ?: task.title() ?: task.dTag(),
                    description = flags.description ?: task.description(),
                    requirements = flags.requirements ?: task.requirements(),
                    amountInSats = flags.amount ?: task.amountInSats() ?: 0,
                    deadline = if (flags.clearsDeadline) null else flags.deadline ?: task.deadline(),
                    arbiter = arbiter?.first,
                    arbiterService = arbiter?.second,
                    topics = flags.topics ?: task.topics(),
                    url =
                        when (url) {
                            null -> task.url()
                            "none" -> null
                            else -> url
                        },
                )
            ActionSupport.sendLikeTheApp(ctx, CatallaxTemplates.editTask(task, details), relays, about = listOf(task)) { describe(it as CatallaxTaskEvent, null) }
        }
    }

    private suspend fun move(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positional(0, "task")
        val status = status(args.requireFlag("status"))
        val workerRaw = args.flag("worker")?.trim()
        val receipts = receipts(args)
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        taskAddress(ref)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val (task, code) = current(ctx, args, ref, CatallaxTaskActions.Role.entries.toSet() - CatallaxTaskActions.Role.NONE)
            if (task == null) return@use code
            val worker =
                when {
                    workerRaw == null -> task.worker()?.pubKey
                    workerRaw.lowercase() == NONE -> null
                    else -> ctx.requireUserHex(workerRaw)
                }
            val template = CatallaxTemplates.moveTask(task, status, worker, receipts)
            // The arbiter and the worker sign under their own key: refuse what readers would drop.
            val preview = ctx.signer.sign(template)
            if (!CatallaxTaskEvent.canUpdate(task, preview)) {
                return@use Output.error("forbidden", "the task's arbiter can only take the worker off, and its worker can only move the task along")
            }
            ActionSupport.sendLikeTheApp(ctx, template, relays, about = listOf(task)) { describe(it as CatallaxTaskEvent, null) }
        }
    }

    private suspend fun cancel(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positional(0, "task")
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        taskAddress(ref)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val (task, code) = current(ctx, args, ref)
            if (task == null) return@use code
            if (task.worker() != null) return@use Output.error("forbidden", "the task has a worker: conclude it instead")
            if (!CatallaxTaskActions.cancel(ctx.account(), task)) return@use Output.error("publish_failed", "could not publish the cancellation")
            Output.emit(describe(task, null) + mapOf("status" to CatallaxTaskStatus.CONCLUDED.code, "resolution" to "cancelled"))
            0
        }
    }

    /** What hangs off the tasks at [addresses]: bids (NIP-22 comments, `A` root or `a` parent), conclusions and zaps. */
    private fun around(
        addresses: List<String>,
        withBids: Boolean,
    ): List<Filter> =
        addresses.chunked(MAX_ADDRESSES).flatMap { chunk ->
            if (withBids) {
                listOf(
                    Filter(kinds = listOf(CommentEvent.KIND, CatallaxTaskConclusionEvent.KIND, ZapReceiptEvent.KIND), tags = mapOf("a" to chunk)),
                    Filter(kinds = listOf(CommentEvent.KIND), tags = mapOf("A" to chunk)),
                )
            } else {
                listOf(Filter(kinds = listOf(CatallaxTaskConclusionEvent.KIND), tags = mapOf("a" to chunk)))
            }
        }

    /** [tasks] with their [CatallaxTaskState], from what [relays] and the store hold about them. */
    private suspend fun withState(
        ctx: Context,
        tasks: List<CatallaxTaskEvent>,
        relays: Set<NormalizedRelayUrl>,
        withBids: Boolean,
    ): List<Pair<CatallaxTaskEvent, CatallaxTaskState?>> {
        if (tasks.isEmpty()) return emptyList()
        // One row per task: the patron's copy, with the arbiter's and the worker's folded in.
        val versions = versionsOf(ctx, tasks, relays)
        val homes = versions.map { (_, copies) -> copies.firstOrNull { it.isPatronsVersion() } ?: copies.maxBy { it.createdAt } }
        val filters = around(homes.map { it.patronAddress().toValue() }, withBids)
        ctx.drain(relays.associateWith { filters })
        val notes = OneShotNoteCache(NoteSupport.access(ctx))
        val homeNotes = homes.map { notes.add(it) }
        notes.addAll(filters.flatMap { ctx.store.query<Event>(it) }.distinctBy { it.id }.map { null to it })
        return homes.mapIndexed { i, home ->
            val state = homeNotes[i]?.let { CatallaxTaskState.of(it, versions[home.patronAddress()].orEmpty()) }
            (state?.task ?: home) to state
        }
    }

    private suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positional(0, "task")
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        val address = taskAddress(ref)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val task = load(ctx, args, address) ?: return@use Output.error("not_found", "no Catallax task at $ref")
            val relays = RawEventSupport.queryTargets(ctx, args) + address.relays
            val (current, state) = withState(ctx, listOf(task), relays, withBids = true).single()
            val conclusion = state?.conclusion
            Output.emit(
                describe(current, state) +
                    mapOf(
                        "funded_sats" to state?.fundedSats,
                        "funding_receipts" to state?.fundingReceiptIds.orEmpty(),
                        "uncited_funding_receipts" to state?.uncitedFundingReceiptIds.orEmpty(),
                        "payouts" to state?.payouts.orEmpty().map { mapOf("receipt_id" to it.receiptId, "to" to it.to, "sats" to it.sats) },
                        "contribution_rulings" to state?.contributionRulings.orEmpty().map { mapOf("event_id" to it.id, "resolution" to it.resolution()?.code) },
                        "conclusion" to
                            conclusion?.let {
                                mapOf(
                                    "event_id" to it.id,
                                    "pubkey" to it.pubKey,
                                    "resolution" to it.resolution()?.code,
                                    "details" to it.resolutionDetails(),
                                    "paid_sats" to it.paidInSats(),
                                    // The unmarked `e`s: the payout receipts, and on some apps the task version it settles.
                                    "referenced_event_ids" to it.referencedEventIds(),
                                    "created_at" to it.createdAt,
                                )
                            },
                        "bid_count" to state?.bids?.size,
                        "bids" to
                            state?.bids.orEmpty().map { bid ->
                                mapOf(
                                    "event_id" to bid.note.idHex,
                                    "bidder" to bid.bidder,
                                    "amount_sats" to bid.bid.amountInSats(),
                                    "amount" to bid.bid.amount.amount,
                                    "unit" to bid.bid.amount.unit,
                                    "eta" to bid.bid.eta,
                                    "message" to bid.message,
                                    "created_at" to bid.note.createdAt(),
                                )
                            },
                        "queried_relays" to relays.map { it.url },
                    ),
            )
            0
        }
    }

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val onlyOpen = args.bool("open")
        val author = args.flag("author")
        val limit = args.wholeInt("limit", 1) ?: DEFAULT_LIMIT
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val pubkey = author?.let { ctx.requireUserHex(it) }
            val relays = readRelays(ctx, args, pubkey)
            val filter = Filter(kinds = listOf(CatallaxTaskEvent.KIND), authors = pubkey?.let { listOf(it) }, limit = limit)
            ctx.drain(relays.associateWith { listOf(filter) })
            val tasks =
                ctx.store
                    .query<Event>(filter)
                    .filterIsInstance<CatallaxTaskEvent>()
                    .sortedByDescending { it.createdAt }
            val rows =
                withState(ctx, tasks, relays, withBids = false)
                    .filter { (_, state) -> !onlyOpen || state?.isOpen != false }
                    .take(limit)
            Output.emit(mapOf("count" to rows.size, "queried_relays" to relays.map { it.url }, "tasks" to rows.map { (task, state) -> describe(task, state) }))
            0
        }
    }

    /** A task's fields; with [state], `status` is where it stands (a conclusion makes it concluded) and `task_status` what its own tag says. */
    fun describe(
        task: CatallaxTaskEvent,
        state: CatallaxTaskState?,
    ): Map<String, Any?> =
        mapOf(
            "event_id" to task.id,
            // The patron's address, where the task lives whoever signed this version.
            "address" to task.patronAddress().toValue(),
            "naddr" to ActionSupport.naddr(task),
            "pubkey" to task.pubKey,
            "signed_by_patron" to task.isPatronsVersion(),
            "title" to task.title(),
            "description" to task.description(),
            "requirements" to task.requirements(),
            "amount_sats" to task.amountInSats(),
            "deadline" to task.deadline(),
            "status" to (state?.status ?: task.status())?.code,
            "task_status" to task.status()?.code,
            "open" to (state?.isOpen ?: (task.status() != CatallaxTaskStatus.CONCLUDED)),
            "patron" to task.patronKey(),
            "arbiter" to task.arbiter()?.pubKey,
            "arbiter_service" to task.arbiterServiceAddressId(),
            "worker" to task.worker()?.pubKey,
            "zaps_fund_escrow" to task.zapsFundEscrow(),
            "cited_funding_receipts" to task.fundingReceiptIds(),
            "topics" to task.topics(),
            "url" to task.url(),
            "created_at" to task.createdAt,
        )

    private const val NONE = "none"
    private const val DEFAULT_LIMIT = 50
    private const val MAX_ADDRESSES = 100
}
