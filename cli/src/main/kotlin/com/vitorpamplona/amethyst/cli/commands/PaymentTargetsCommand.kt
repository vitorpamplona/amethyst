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
import com.vitorpamplona.amethyst.commons.paymentTargets.PaymentTargetsEdit
import com.vitorpamplona.amethyst.commons.relays.dialableWriteRelays
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nipA3PaymentTargets.PaymentTarget
import com.vitorpamplona.quartz.nipA3PaymentTargets.PaymentTargetsEvent

/**
 * `amy payment-targets …`: a NIP-A3 payment-target list (kind 10133), edited with the Payment
 * Targets screen's own rules ([PaymentTargetsEdit]: canonical types, trimmed, no duplicates,
 * other tags kept).
 */
object PaymentTargetsCommand {
    val USAGE: String =
        """
        |Payment targets (NIP-A3):
        |  payment-targets list [USER] [--timeout SECS]   a user's kind:10133 targets (yours by default)
        |  payment-targets add TYPE AUTHORITY             add one (btc→bitcoin, cashapp→cashme) and publish
        |  payment-targets remove TYPE AUTHORITY          remove one and publish
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "payment-targets",
            tail,
            "payment-targets <list|add|remove>",
            help = USAGE,
            routes =
                mapOf(
                    "list" to { rest -> list(dataDir, rest) },
                    "add" to { rest -> edit(dataDir, rest, adding = true) },
                    "remove" to { rest -> edit(dataDir, rest, adding = false) },
                ),
        )

    private suspend fun latest(
        ctx: Context,
        user: HexKey,
        timeoutMs: Long,
    ): PaymentTargetsEvent? {
        val filter = Filter(kinds = listOf(PaymentTargetsEvent.KIND), authors = listOf(user), limit = 1)
        val own = if (user == ctx.signer.pubKey) ctx.outboxRelays() else emptySet()
        val relays = ctx.bootstrapRelays() + ctx.relaysOf(user)?.dialableWriteRelays().orEmpty() + own
        val fetched = ctx.drain(relays.associateWith { listOf(filter) }, timeoutMs).mapNotNull { it.second as? PaymentTargetsEvent }
        return (ctx.store.query<PaymentTargetsEvent>(filter) + fetched)
            .filter { it.pubKey == user }
            .maxByOrNull { it.createdAt }
    }

    private fun describe(targets: List<PaymentTarget>) = targets.map { mapOf("type" to it.type, "authority" to it.authority) }

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val timeoutMs = args.timeoutMs(8)
        val userArg = args.positionalOrNull(0)
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val user = userArg?.let { ctx.requireUserHex(it) } ?: ctx.signer.pubKey
            val event = latest(ctx, user, timeoutMs)
            Output.emit(mapOf("user" to user, "event_id" to event?.id, "targets" to describe(event?.paymentTargets().orEmpty())))
            return 0
        }
    }

    private suspend fun edit(
        dataDir: DataDir,
        rest: Array<String>,
        adding: Boolean,
    ): Int {
        val args = Args(rest)
        val type = args.positional(0, "type")
        val authority = args.positional(1, "authority")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        if (PaymentTargetsEdit.normalize(type, authority) == null) return Output.error("bad_args", "type and authority must not be blank")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val list = OwnLists.read<PaymentTargetsEvent>(ctx, PaymentTargetsEvent.KIND, timeoutMs, alsoAsk = ctx.bootstrapRelays())
            if (list.unknown) return list.refuse("list of payment targets")
            val existing = list.latest
            val current = existing?.paymentTargets().orEmpty()
            val updated =
                if (adding) {
                    PaymentTargetsEdit.add(current, type, authority) ?: return Output.error("exists", "$type:$authority is already a payment target")
                } else {
                    PaymentTargetsEdit.remove(current, type, authority) ?: return Output.error("not_found", "$type:$authority is not a payment target")
                }
            val event = PaymentTargetsEdit.sign(existing, updated, ctx.signer)
            val results = ctx.publish(event, ctx.outboxRelays())
            Output.emit(
                mapOf(
                    "event_id" to event.id,
                    "targets" to describe(updated),
                ) + RawEventSupport.ackFields(results),
            )
            return 0
        }
    }
}
