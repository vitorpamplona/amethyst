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
import com.vitorpamplona.amethyst.commons.catallax.actions.CatallaxTemplates
import com.vitorpamplona.quartz.catallax.arbiter.CatallaxArbiterEvent
import com.vitorpamplona.quartz.catallax.arbiter.tags.CatallaxFeeType
import com.vitorpamplona.quartz.catallax.conclusion.tags.CatallaxResolution
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter

/**
 * `amy catallax …`, Catallax contract work (nostr-protocol/nips#1714): arbiter services (33400),
 * tasks (33401, in [CatallaxTaskCommands]), bids (NIP-22 comments) and conclusions (3402). Every
 * event comes from commons' [CatallaxTemplates], the app's builders.
 */
object CatallaxCommands {
    private val FEE_TYPES = CatallaxFeeType.entries.joinToString("|") { it.code }
    private val RESOLUTIONS = CatallaxResolution.entries.joinToString("|") { it.code }

    val ARBITER_USAGE: String =
        """
        |Catallax arbiter services (kind:33400):
        |  catallax arbiter create --name NAME          announce your arbiter service; --fee is
        |    --fee-type $FEE_TYPES --fee AMOUNT       sats when flat, 0..1 when a percentage
        |    [--about T] [--policy T] [--policy-url U]
        |    [--min SATS] [--max SATS] [--topic T]…
        |    [--url U] [--relay URL]
        |  catallax arbiter list [--author USER]        arbiter services, newest first
        |    [--limit N] [--relay URL]
        """.trimMargin()

    val USAGE: String =
        """
        |Catallax contract work (nostr-protocol/nips#1714):
        |$ARBITER_USAGE
        |${CatallaxTaskCommands.USAGE}
        |Bids and conclusions:
        |  catallax bid TASK --amount SATS MESSAGE…     bid on a task: a NIP-22 comment with what
        |    [--eta UNIX|YYYY-MM-DD]                    you ask and when you deliver
        |  catallax conclude TASK --resolution R        the arbiter's (or patron's) ruling, kind:3402;
        |    [--details T] [--receipt ID]…              R: $RESOLUTIONS
        |TASK is an naddr1… or 33401:<pubkey>:<d>. A write goes where the app sends it, or only
        |to --relay when given.
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "catallax",
            tail,
            "catallax <arbiter|task|bid|conclude> …",
            mapOf(
                "arbiter" to { rest ->
                    route(
                        "catallax arbiter",
                        rest,
                        "catallax arbiter <create|list>",
                        mapOf(
                            "create" to { r -> createArbiter(dataDir, r) },
                            "list" to { r -> listArbiters(dataDir, r) },
                        ),
                        help = ARBITER_USAGE,
                    )
                },
                "task" to { rest -> CatallaxTaskCommands.dispatch(dataDir, rest) },
                "bid" to { rest -> bid(dataDir, rest) },
                "conclude" to { rest -> conclude(dataDir, rest) },
            ),
            help = USAGE,
        )

    fun feeType(raw: String): CatallaxFeeType = requireNotNull(CatallaxFeeType.fromCode(raw.trim().lowercase())) { "--fee-type expects $FEE_TYPES, got '$raw'" }

    fun resolution(raw: String): CatallaxResolution = requireNotNull(CatallaxResolution.fromCode(raw.trim().lowercase())) { "--resolution expects $RESOLUTIONS, got '$raw'" }

    /** `--fee`: whole sats for a flat fee, a fraction in 0..1 for a percentage, as the draft writes them. */
    fun fee(
        type: CatallaxFeeType,
        raw: String,
    ): String {
        val value = raw.trim()
        when (type) {
            CatallaxFeeType.FLAT -> require(value.toLongOrNull()?.takeIf { it >= 0 } != null) { "a flat --fee is whole sats, got '$raw'" }
            CatallaxFeeType.PERCENTAGE -> require(value.toDoubleOrNull()?.takeIf { it in 0.0..1.0 } != null) { "a percentage --fee is a fraction from 0 to 1 (0.05 for 5%), got '$raw'" }
        }
        return value
    }

    private suspend fun createArbiter(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val name = requireNotNull(args.requireFlag("name").trim().ifEmpty { null }) { "--name is empty" }
        val type = feeType(args.requireFlag("fee-type"))
        val fee = fee(type, args.requireFlag("fee"))
        val min = args.longFlagOrNull("min", min = 0)
        val max = args.longFlagOrNull("max", min = 0)
        require(min == null || max == null || min <= max) { "--min is above --max" }
        val details =
            CatallaxTemplates.ArbiterDetails(
                name = name,
                about = args.flag("about"),
                policyText = args.flag("policy"),
                policyUrl = args.flag("policy-url"),
                feeType = type,
                feeAmount = fee,
                minAmountInSats = min,
                maxAmountInSats = max,
                topics = args.listFlag("topic"),
                url = args.flag("url"),
            )
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val template = CatallaxTemplates.arbiterService(ctx.identity.pubKeyHex, details)
            ActionSupport.sendLikeTheApp(ctx, template, relays) { describeArbiter(it as CatallaxArbiterEvent) }
        }
    }

    private suspend fun listArbiters(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val author = args.flag("author")
        val limit = args.wholeInt("limit", 1) ?: 50
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val pubkey = author?.let { ctx.requireUserHex(it) }
            val filter = Filter(kinds = listOf(CatallaxArbiterEvent.KIND), authors = pubkey?.let { listOf(it) }, limit = limit)
            val relays = CatallaxTaskCommands.readRelays(ctx, args, pubkey)
            ctx.drain(relays.associateWith { listOf(filter) })
            val services =
                ctx.store
                    .query<Event>(filter)
                    .filterIsInstance<CatallaxArbiterEvent>()
                    .sortedByDescending { it.createdAt }
                    .take(limit)
            Output.emit(mapOf("count" to services.size, "queried_relays" to relays.map { it.url }, "arbiters" to services.map(::describeArbiter)))
            0
        }
    }

    private suspend fun bid(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "catallax bid TASK --amount SATS [--eta TIME] MESSAGE…"
        val words = args.allPositionals(2, usage)
        val ref = words[0]
        val message = words.drop(1).joinToString(" ").trim()
        require(message.isNotEmpty()) { usage }
        val amount = args.longFlagOrNull("amount", min = 1) ?: return Output.error("bad_args", "catallax bid needs --amount SATS")
        val eta = args.futureFlag("eta")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        val address = CatallaxTaskCommands.taskAddress(ref)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val task = CatallaxTaskCommands.load(ctx, args, address) ?: return@use Output.error("not_found", "no Catallax task at $ref")
            val hint = address.relays.firstOrNull() ?: ActionSupport.hinted(ctx, task).relay
            val template = CatallaxTemplates.bid(task, hint, message, amount, eta)
            ActionSupport.sendLikeTheApp(ctx, template, relays, about = listOf(task)) {
                mapOf("task" to task.address().toValue(), "amount_sats" to amount, "eta" to eta)
            }
        }
    }

    private suspend fun conclude(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positional(0, "task")
        val resolution = resolution(args.requireFlag("resolution"))
        val details = args.flag("details")
        val receipts = CatallaxTaskCommands.receipts(args)
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        val address = CatallaxTaskCommands.taskAddress(ref)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val task = CatallaxTaskCommands.load(ctx, args, address) ?: return@use Output.error("not_found", "no Catallax task at $ref")
            val me = ctx.identity.pubKeyHex
            // CatallaxTaskState counts a conclusion only from the task's arbiter or patron.
            val judges = setOfNotNull(task.arbiter()?.pubKey, task.patron()?.pubKey, task.pubKey)
            if (me !in judges) return@use Output.error("forbidden", "only the task's arbiter or patron can conclude it")
            val template = CatallaxTemplates.conclusion(task, task.arbiter()?.pubKey ?: me, resolution, details, receipts)
            ActionSupport.sendLikeTheApp(ctx, template, relays, about = listOf(task)) {
                mapOf("task" to task.address().toValue(), "resolution" to resolution.code, "payout_receipts" to receipts)
            }
        }
    }

    fun describeArbiter(service: CatallaxArbiterEvent): Map<String, Any?> =
        mapOf(
            "event_id" to service.id,
            "address" to service.address().toValue(),
            "naddr" to ActionSupport.naddr(service),
            "pubkey" to service.pubKey,
            "arbiter" to service.arbiter()?.pubKey,
            "name" to service.name(),
            "about" to service.about(),
            "policy_text" to service.policyText(),
            "policy_url" to service.policyUrl(),
            "fee_type" to service.feeType()?.code,
            "fee_amount" to service.feeAmount(),
            "min_sats" to service.minAmountInSats(),
            "max_sats" to service.maxAmountInSats(),
            "topics" to service.topics(),
            "url" to service.url(),
            "created_at" to service.createdAt,
        )
}
