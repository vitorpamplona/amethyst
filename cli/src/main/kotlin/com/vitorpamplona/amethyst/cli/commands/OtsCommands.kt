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
import com.vitorpamplona.amethyst.commons.model.nip03Timestamp.OtsState
import com.vitorpamplona.amethyst.commons.model.nip03Timestamp.TorAwareOkHttpOtsResolverBuilder
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventLocator
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventRef
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip03Timestamp.OtsEvent
import com.vitorpamplona.quartz.nip03Timestamp.OtsResolver
import com.vitorpamplona.quartz.nip03Timestamp.VerificationState
import com.vitorpamplona.quartz.nip03Timestamp.ots.OtsBlockHeightCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope

/**
 * `amy ots …` — NIP-03 OpenTimestamps proofs, by the app's own state ([OtsState]): a stamp goes to
 * the calendars and waits in the account's settings until Bitcoin has it, then `upgrade` publishes
 * the finished proof as a kind 1040.
 */
object OtsCommands {
    val USAGE: String =
        """
        |amy ots — NIP-03 OpenTimestamps: prove an event existed by a Bitcoin block
        |
        |  ots stamp EVENT             send EVENT's id to the public calendars; the proof is ready
        |                               once Bitcoin has it (hours). EVENT: note|nevent|naddr|64-hex
        |  ots list                    stamps still waiting
        |  ots upgrade [--relay URL[,URL…]]
        |                               publish a kind 1040 for each stamp Bitcoin confirmed
        |  ots verify EVENT [--relay URL[,URL…]]
        |                               check the proofs of EVENT (or one kind 1040) against Bitcoin
        |
        |  The calendars and a Bitcoin explorer (mempool.space) are asked over https.
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "ots",
            tail,
            "ots <stamp|list|upgrade|verify>",
            help = USAGE,
            routes =
                mapOf(
                    "stamp" to { rest -> stamp(dataDir, rest) },
                    "list" to { rest -> list(dataDir, rest) },
                    "upgrade" to { rest -> upgrade(dataDir, rest) },
                    "verify" to { rest -> verify(dataDir, rest) },
                ),
        )

    private fun resolver(ctx: Context): OtsResolver = TorAwareOkHttpOtsResolverBuilder({ ctx.okhttp }, { false }, OtsBlockHeightCache()).build()

    /**
     * [body] over the account's stamps with a resolver that really asks: the account amy loads
     * has none, so that no other verb goes near a calendar.
     */
    private suspend fun <T> withState(
        ctx: Context,
        body: suspend (OtsState) -> T,
    ): T {
        val account = ctx.account()
        return coroutineScope { body(OtsState(ctx.signer, account.cache, { resolver(ctx) }, this, account.settings)) }
    }

    private suspend fun stamp(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = EventRef.parse(args.positional(0, "event"))
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val access = NoteSupport.access(ctx)
            val found = EventLocator.locate(access, ref, refresh = false, timeoutMs) ?: return Output.error("not_found", "event not found: ${ref.input}")
            val note = OneShotNoteCache(access, timeoutMs).add(found.event, found.seenOn) ?: return Output.error("not_found", "event was deleted: ${ref.input}")
            return withState(ctx) { state ->
                if (state.hasPendingAttestations(note)) {
                    Output.emit(mapOf("event_id" to found.event.id, "stamped" to false, "pending" to true))
                    return@withState 0
                }
                try {
                    state.timestamp(note)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    return@withState Output.error("http_error", "no calendar took the stamp: ${e.message ?: e::class.simpleName}")
                }
                // The app never stamps a draft or anything known only in private: the id would leak.
                if (!state.hasPendingAttestations(note)) return@withState Output.error("bad_args", "that event is private or a draft; its id is not sent to public calendars")
                Output.emit(mapOf("event_id" to found.event.id, "stamped" to true, "pending" to true))
                0
            }
        }
    }

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        Context.open(dataDir).use { ctx ->
            val pending =
                ctx
                    .account()
                    .settings.pendingAttestations.value.keys
                    .sorted()
            Output.emit(mapOf("count" to pending.size, "pending" to pending))
            return 0
        }
    }

    private suspend fun upgrade(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        Context.open(dataDir).use { ctx ->
            if (!ctx.signer.isWriteable()) return Output.error("read_only", "this account can't sign (npub-only login)")
            ctx.prepare()
            val settings = ctx.account().settings
            val before = settings.pendingAttestations.value
            val targets = RawEventSupport.publishTargets(ctx, args)
            if (before.isNotEmpty() && targets.isEmpty()) return RawEventSupport.noRelays()
            val proofs =
                try {
                    withState(ctx) { it.updateAttestations() }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    return Output.error("http_error", "could not ask the calendars: ${e.message ?: e::class.simpleName}")
                }
            val rows =
                proofs.map { proof ->
                    val ack = ctx.publish(proof, targets)
                    // A proof nobody took is asked for again next time instead of being lost.
                    val target = proof.digestEventId()
                    if (ack.none { it.value.accepted } && target != null) before[target]?.let { settings.addPendingAttestation(target, it) }
                    mapOf("event_id" to proof.id, "target" to target) + RawEventSupport.ackFields(ack)
                }
            Output.emit(mapOf("upgraded" to rows, "pending" to settings.pendingAttestations.value.size))
            return if (rows.isNotEmpty() && rows.all { (it["published_to"] as List<*>).isEmpty() }) 1 else 0
        }
    }

    private suspend fun verify(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = EventRef.parse(args.positional(0, "event"))
        val timeoutMs = args.timeoutMs(8)
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val found = EventLocator.locate(NoteSupport.access(ctx), ref, refresh = false, timeoutMs)
            val proofs =
                if (found?.event is OtsEvent) {
                    listOf(found.event as OtsEvent)
                } else {
                    val id = found?.event?.id ?: ref.filter.ids?.singleOrNull() ?: return Output.error("not_found", "event not found: ${ref.input}")
                    val filter = Filter(kinds = listOf(OtsEvent.KIND), tags = mapOf("e" to listOf(id)))
                    val relays = QueryTargets.of(ctx, args) { ctx.outboxRelays() + ctx.bootstrapRelays() + found?.seenOn.orEmpty() }.relays
                    (ctx.drain(relays.associateWith { listOf(filter) }, timeoutMs).map { it.second } + ctx.store.query(filter))
                        .filterIsInstance<OtsEvent>()
                        .filter { it.digestEventId() == id }
                        .distinctBy { it.id }
                }
            if (proofs.isEmpty()) return Output.error("not_found", "no OpenTimestamps proof (kind ${OtsEvent.KIND}) for ${ref.input}")
            val resolver = resolver(ctx)
            val rows =
                proofs.map { proof ->
                    val base = mapOf("event_id" to proof.id, "author" to proof.pubKey, "target" to proof.digestEventId())
                    when (val state = proof.verifyState(resolver)) {
                        is VerificationState.Verified -> base + mapOf("status" to "verified", "timestamp" to state.verifiedTime)
                        is VerificationState.NetworkError -> base + mapOf("status" to "network_error", "reason" to state.errorMessage)
                        is VerificationState.Error -> base + mapOf("status" to "invalid", "reason" to state.errorMessage)
                        else -> base + mapOf("status" to "unknown")
                    }
                }
            // The earliest block any proof reaches is the claim that matters.
            Output.emit(mapOf("verified" to rows.any { it["status"] == "verified" }, "timestamp" to rows.mapNotNull { it["timestamp"] as? Long }.minOrNull(), "proofs" to rows))
            return 0
        }
    }
}
