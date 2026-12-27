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
import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.DebitWalletStore
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.RequestOutcome
import com.vitorpamplona.amethyst.commons.clink.ClinkDebitFlow
import com.vitorpamplona.amethyst.commons.clink.ClinkTransport
import com.vitorpamplona.amethyst.commons.model.clink.ClinkDebitWalletEntry
import com.vitorpamplona.quartz.experimental.clink.client.DebitClient
import com.vitorpamplona.quartz.experimental.clink.debits.DebitEvent
import com.vitorpamplona.quartz.experimental.clink.debits.DebitFrequency
import com.vitorpamplona.quartz.experimental.clink.debits.DebitResponse
import com.vitorpamplona.quartz.experimental.clink.pointers.ClinkPointerParser
import com.vitorpamplona.quartz.experimental.clink.pointers.NDebit
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * `amy debit …` — CLINK Debits (`ndebit1…`) from the command line, for headless interop
 * testing against a real debit service (e.g. a Lightning.Pub that pre-authorized this
 * account's npub).
 *
 * - `info <ndebit>` decodes a pointer locally (no network).
 * - `add|list|remove` keep pointers by name, so `--with debit:NAME` can pay from one.
 * - `pay <ndebit|name> <bolt11> [--amount SATS]` runs the kind-21002 pay round-trip.
 * - `budget <ndebit|name> --amount SATS [--frequency day|week|month]` authorizes a budget.
 *
 * Thin assembly only: pointer decode + the request/response events live in `quartz`
 * (`ClinkPointerParser`, `DebitClient`); the round-trip is commons' [ClinkDebitFlow].
 */
object DebitCommands {
    val USAGE: String =
        """
        |CLINK Debits:
        |  debit info NDEBIT                          decode an ndebit1… pointer (local, no network)
        |  debit add NDEBIT [--name N]                keep a pointer; `--with debit:N` pays from it
        |  debit list                                 stored pointers
        |  debit remove DEBIT                         forget one
        |  debit pay NDEBIT|DEBIT BOLT11              kind:21002 round-trip: ask the wallet to pay the
        |    [--amount SATS] [--timeout SECS]          invoice; prints the preimage or a GFY error.
        |    [--dry-run]                               No answer is `payment_unconfirmed` (exit 124):
        |                                              it may still pay, so don't send it again
        |  debit budget NDEBIT|DEBIT --amount SATS    authorize a spending budget; omit --frequency
        |    [--frequency day|week|month]               for a one-time budget
        |    [--timeout SECS]
        |
        |  DEBIT is a stored pointer's name or id.
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "debit",
            tail,
            "debit <info|add|list|remove|pay|budget>",
            help = USAGE,
            routes =
                mapOf(
                    "info" to { rest -> info(rest) },
                    "add" to { rest -> add(dataDir, rest) },
                    "list" to { rest -> list(dataDir, rest) },
                    "remove" to { rest -> remove(dataDir, rest) },
                    "pay" to { rest -> pay(dataDir, rest) },
                    "budget" to { rest -> budget(dataDir, rest) },
                ),
        )

    /** Local decode of an `ndebit` pointer — no network, no account needed. */
    internal fun info(rest: Array<String>): Int {
        val args = Args(rest)
        args.rejectUnknown()
        val debit =
            ClinkPointerParser.parse(args.positional(0, "ndebit").trim()) as? NDebit
                ?: return Output.error("bad_args", "not a valid ndebit pointer")

        Output.emit(
            mapOf(
                "pubkey" to debit.pubKey,
                "relays" to debit.relays.map { it.url },
                "pointer" to debit.pointer,
                "session" to debit.isSession,
            ),
        )
        return 0
    }

    @OptIn(ExperimentalUuidApi::class)
    private fun add(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val raw = args.positional(0, "ndebit").trim()
        val name = args.flag("name")?.ifBlank { null } ?: "Debit"
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val pointer = ClinkPointerParser.parse(raw) as? NDebit ?: return Output.error("bad_args", "not a valid ndebit pointer")
        if (pointer.relays.isEmpty()) return Output.error("bad_pointer", "ndebit carries no relay to reach")
        val store = DebitWalletStore(dataDir)
        val all = store.list()
        if (all.any { it.normalize()?.pointer == pointer }) return Output.error("exists", "this debit pointer is already stored")
        if (all.any { it.name.equals(name, ignoreCase = true) }) return Output.error("exists", "a stored debit pointer is already named $name; pass another --name")
        val entry = ClinkDebitWalletEntry(Uuid.random().toString(), name, pointer.encode())
        store.add(entry)
        Output.emit(describe(entry))
        return 0
    }

    private fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        val all = DebitWalletStore(dataDir).list()
        Output.emit(mapOf("count" to all.size, "debits" to all.map(::describe)))
        return 0
    }

    private fun remove(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val which = args.positional(0, "debit")
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val store = DebitWalletStore(dataDir)
        val entry = store.find(which) ?: return Output.error("not_found", "no stored debit pointer named $which")
        store.remove(entry)
        Output.emit(mapOf("removed" to entry.id, "name" to entry.name))
        return 0
    }

    private fun describe(entry: ClinkDebitWalletEntry): Map<String, Any?> {
        val pointer = entry.normalize()?.pointer
        return mapOf(
            "id" to entry.id,
            "name" to entry.name,
            "ndebit" to entry.ndebit,
            "service" to pointer?.pubKey,
            "relays" to pointer?.relays?.map { it.url },
        )
    }

    /** The pointer [input] is, or the stored one it names. */
    private fun pointerOf(
        dataDir: DataDir,
        input: String,
    ): NDebit {
        val debit =
            ClinkPointerParser.parse(input.trim()) as? NDebit
                ?: DebitWalletStore(dataDir).find(input.trim())?.normalize()?.pointer
                ?: throw CliFailure("bad_args", "not a valid ndebit pointer, nor the name of a stored one")
        if (debit.relays.isEmpty()) throw CliFailure("bad_pointer", "ndebit carries no relay to reach")
        return debit
    }

    /** `--timeout`, refusing ms-era scripts: a value this large is almost certainly milliseconds. */
    private fun timeoutMs(args: Args): Long {
        val timeoutMs = args.timeoutMs(15)
        require(timeoutMs <= 3_600_000) { "--timeout is seconds (max 3600); ${timeoutMs / 1000} looks like milliseconds" }
        return timeoutMs
    }

    /** Ask the wallet to pay a BOLT11 invoice (kind-21002 round-trip). */
    private suspend fun pay(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val pointerArg = args.positional(0, "ndebit")
        val bolt11 = args.positional(1, "bolt11").trim()
        val amount = args.flag("amount")?.let { it.toLongOrNull()?.takeIf { sats -> sats > 0 } ?: return Output.error("bad_args", "--amount must be a positive number of sats") }
        val timeoutMs = timeoutMs(args)
        val dryRun = args.bool("dry-run")
        args.rejectUnknown()
        args.rejectExtraPositionals(2)
        val debit = pointerOf(dataDir, pointerArg)
        val invoiceSats = InvoiceInfo.of(bolt11)?.sats

        if (dryRun) {
            Output.emit(mapOf("dry_run" to true, "amount_sats" to (invoiceSats ?: amount), "service" to debit.pubKey, "relays" to debit.relays.map { it.url }))
            return 0
        }
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            return when (val outcome = settle(ctx, debit, timeoutMs) { it.payInvoice(bolt11, amount) }) {
                is Settle.Replied -> emitDebit(outcome, debit.pubKey, mapOf("amount_sats" to (invoiceSats ?: amount)))
                Settle.NotSent -> Output.error("relay_unreachable", NOT_SENT)
                Settle.Timeout -> PayOutcome.unconfirmed("no response from the debit service within ${timeoutMs / 1000}s; it may still pay, do not pay this invoice again")
                Settle.BadReply -> PayOutcome.unconfirmed("the debit service's reply could not be read; it may have paid, do not pay this invoice again")
            }
        }
    }

    /** Ask the wallet to authorize a spending budget; omit --frequency for a one-time budget. */
    private suspend fun budget(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val pointerArg = args.positional(0, "ndebit")
        val amount =
            args.flag("amount")?.toLongOrNull()?.takeIf { it > 0 }
                ?: return Output.error("bad_args", "--amount SATS is required for a budget")
        val frequency = parseFrequency(args.flag("frequency")) ?: return Output.error("bad_args", "unknown --frequency '${args.flag("frequency")}' (day|week|month)")
        val timeoutMs = timeoutMs(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val debit = pointerOf(dataDir, pointerArg)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            return when (val outcome = settle(ctx, debit, timeoutMs) { it.requestBudget(amount, frequency.value) }) {
                is Settle.Replied -> emitDebit(outcome, debit.pubKey)
                Settle.NotSent -> Output.error("relay_unreachable", NOT_SENT)
                Settle.Timeout -> Output.error("timeout", "no response from the debit service within ${timeoutMs / 1000}s")
                Settle.BadReply -> Output.error("bad_response", "service reply was not a kind-21002 debit event")
            }
        }
    }

    /** Emit a [DebitResponse] as the standard `ok`+preimage success or a structured GFY error. */
    internal fun emitDebit(
        outcome: Settle.Replied,
        servicePubKey: String,
        extra: Map<String, Any?> = emptyMap(),
    ): Int {
        val response = outcome.response
        return if (response.isOk()) {
            Output.emit(
                mapOf(
                    "result" to "ok",
                    "preimage" to response.preimage,
                    "request_id" to outcome.requestId,
                    "service" to servicePubKey,
                ) + extra,
            )
            0
        } else {
            Output.error(
                "debit_error",
                refusal(response),
                gfyExtra(response),
            )
        }
    }

    /** Why the service said no. */
    internal fun refusal(response: DebitResponse): String = response.error?.takeIf { it.isNotBlank() } ?: "service returned error code ${response.code}"

    /** The [PayOutcome] fields of one invoice paid through the debit named [label]. */
    internal fun settleFields(
        outcome: Settle,
        label: String,
    ): Map<String, Any?> =
        when (outcome) {
            Settle.NotSent -> PayOutcome.failed(NOT_SENT)
            Settle.Timeout -> PayOutcome.unknown("no response from the debit service; it may still pay, do not pay this invoice again")
            Settle.BadReply -> PayOutcome.unknown("the debit service's reply could not be read; it may have paid, do not pay this invoice again")
            is Settle.Replied -> if (outcome.response.isOk()) PayOutcome.paid(label, outcome.response.preimage, extra = mapOf("debit_request_id" to outcome.requestId)) else PayOutcome.failed(refusal(outcome.response), mapOf("debit_request_id" to outcome.requestId))
        }

    /** Structured GFY extras (code + any actionable range/retry_after/delta) for error output. */
    internal fun gfyExtra(response: DebitResponse): Map<String, Any?> =
        mapOf(
            "code" to response.code,
            "range" to response.range?.let { mapOf("min" to it.min, "max" to it.max) },
            "retry_after" to response.retry_after,
            "delta" to response.delta?.let { mapOf("max_delta_ms" to it.max_delta_ms, "actual_delta_ms" to it.actual_delta_ms) },
        )

    /** Result of a single 21002 round-trip, decoupled from how it is emitted. */
    internal sealed interface Settle {
        data class Replied(
            val requestId: String,
            val response: DebitResponse,
        ) : Settle

        /** No relay took the request: the service never saw it, so nothing can still pay. */
        data object NotSent : Settle

        data object Timeout : Settle

        data object BadReply : Settle
    }

    /**
     * Core 21002 round-trip against an already-decoded [debit] on an open [ctx], through the
     * app's [ClinkDebitFlow]: build the request, publish, await the reply, decrypt. Reused by
     * every `--with` that names a debit.
     */
    internal suspend fun settle(
        ctx: Context,
        debit: NDebit,
        timeoutMs: Long,
        buildRequest: suspend (DebitClient) -> DebitEvent,
    ): Settle {
        var sent = true
        val transport =
            ClinkTransport { request, relays, responseFilter, timeout ->
                when (val outcome = ctx.requestOutcome(request, relays, responseFilter, timeout)) {
                    is RequestOutcome.Reply -> {
                        outcome.event
                    }

                    is RequestOutcome.TimedOut -> {
                        null
                    }

                    is RequestOutcome.NotSent -> {
                        sent = false
                        null
                    }
                }
            }
        return when (val reply = ClinkDebitFlow.send(transport, ctx.signer, debit, timeoutMs, buildRequest)) {
            is ClinkDebitFlow.Reply.Replied -> Settle.Replied(reply.requestId, reply.response)
            ClinkDebitFlow.Reply.NoReply -> if (sent) Settle.Timeout else Settle.NotSent
            ClinkDebitFlow.Reply.NoRelay -> Settle.NotSent
            ClinkDebitFlow.Reply.Unreadable -> Settle.BadReply
        }
    }

    private const val NOT_SENT = "none of the debit pointer's relays took the request; nothing was paid"

    /** Parses a `--frequency` value into a one-time (null) or recurring cadence. Null = invalid. */
    internal fun parseFrequency(raw: String?): Frequency? =
        when (raw?.lowercase()) {
            null, "once", "one-time" -> Frequency(null)
            "day", "daily" -> Frequency(DebitFrequency(1, DebitFrequency.UNIT_DAY))
            "week", "weekly" -> Frequency(DebitFrequency(1, DebitFrequency.UNIT_WEEK))
            "month", "monthly" -> Frequency(DebitFrequency(1, DebitFrequency.UNIT_MONTH))
            else -> null
        }

    /** Wrapper so a valid "one-time" budget (null cadence) is distinguishable from an invalid flag. */
    internal data class Frequency(
        val value: DebitFrequency?,
    )
}
