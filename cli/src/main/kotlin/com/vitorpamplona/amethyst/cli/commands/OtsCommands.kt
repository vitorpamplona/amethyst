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
import com.vitorpamplona.amethyst.commons.model.nip03Timestamp.OtsActions
import com.vitorpamplona.amethyst.commons.model.nip03Timestamp.TorAwareOkHttpOtsResolverBuilder
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventLocator
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventRef
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip03Timestamp.OtsEvent
import com.vitorpamplona.quartz.nip03Timestamp.OtsResolver
import com.vitorpamplona.quartz.nip03Timestamp.VerificationState
import com.vitorpamplona.quartz.nip03Timestamp.ots.OtsBlockHeightCache
import com.vitorpamplona.quartz.nip29RelayGroups.isGroupScoped
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.update

/**
 * `amy ots <stamp|list|upgrade|verify>`: NIP-03 OpenTimestamps attestations through commons'
 * [OtsActions], the app's "Timestamp it". The pending proofs live in the account's settings, where
 * the app keeps them.
 */
object OtsCommands {
    val USAGE: String =
        """
        |amy ots: OpenTimestamps attestations of nostr events (NIP-03, kind 1040)
        |
        |  ots stamp EVENT           ask the public calendars to commit EVENT's id to Bitcoin; the
        |                            proof takes hours: `ots upgrade` finishes it
        |  ots list                  your proofs still waiting for a block
        |  ots upgrade [--relay URL] publish the kind 1040 of every proof a block now holds
        |  ots verify EVENT          when EVENT existed, from its published attestations (or check one kind 1040)
        |
        |stamp and upgrade talk to the public OpenTimestamps calendars, verify to a block explorer.
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "ots",
            tail,
            "ots <stamp|list|upgrade|verify>",
            mapOf(
                "stamp" to { rest -> stamp(dataDir, rest) },
                "list" to { rest -> list(dataDir, rest) },
                "upgrade" to { rest -> upgrade(dataDir, rest) },
                "verify" to { rest -> verify(dataDir, rest) },
            ),
            help = USAGE,
        )

    private fun resolver(ctx: Context): OtsResolver = TorAwareOkHttpOtsResolverBuilder(okHttpClient = { ctx.okhttp }, isTorActive = { false }, cache = OtsBlockHeightCache()).build()

    private suspend fun stamp(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val input = args.positionalOrNull(0) ?: return Output.error("bad_args", "ots stamp EVENT")
        val refresh = args.bool("refresh")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val ref = EventRef.parse(input)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val event = PrivateNotes.locate(ctx, ref, refresh, timeoutMs)?.event?.event ?: return Output.error("not_found", "event not found: $input")
            // The id goes to public calendars and then into a public kind 1040.
            if (event.sig.isEmpty() || event.isGroupScoped()) return Output.error("private_note", "a private or group event is not timestamped: its id would become public")
            val settings = ctx.account().settings
            if (settings.pendingAttestations.value[event.id] != null) return Output.error("no_change", "${event.id} is already waiting for its proof")
            val proof =
                try {
                    OtsActions.stamp(event.id, resolver(ctx))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    return Output.error("ots_failed", "the OpenTimestamps calendars did not take it: ${e.message}")
                }
            settings.addPendingAttestation(event.id, proof)
            Output.emit(mapOf("event_id" to event.id, "status" to "pending", "pending" to settings.pendingAttestations.value.size))
            return 0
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
            ctx.prepare()
            val pending =
                ctx
                    .account()
                    .settings.pendingAttestations.value
            Output.emit(mapOf("count" to pending.size, "pending" to pending.map { (id, proof) -> mapOf("event_id" to id, "proof" to proof) }))
            return 0
        }
    }

    private suspend fun upgrade(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val extra = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val settings = ctx.account().settings
            val resolver = resolver(ctx)
            val done = mutableListOf<Map<String, Any?>>()
            val waiting = mutableListOf<Map<String, Any?>>()
            for ((id, proof) in settings.pendingAttestations.value) {
                val target = ctx.store.query<Event>(Filter(ids = listOf(id))).firstOrNull()
                val attestation =
                    try {
                        OtsActions.attest(id, proof, target?.let { ActionSupport.hinted(ctx, it) }, ctx.signer, resolver)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        waiting.add(mapOf("event_id" to id, "error" to e.message))
                        continue
                    }
                if (attestation == null) {
                    waiting.add(mapOf("event_id" to id, "error" to null))
                    continue
                }
                val notes = OneShotNoteCache(NoteSupport.access(ctx))
                target?.let { notes.add(it) }
                val mine = notes.addMine(attestation)
                val relays = extra + mine?.let { note -> NoteSupport.route(ctx, notes) { it.computeRelayListToBroadcast(note) } }.orEmpty()
                val ack = ctx.publish(attestation, relays)
                if (ack.values.none { it.accepted }) {
                    // Kept: the proof is good, the next run publishes it.
                    waiting.add(mapOf("event_id" to id, "error" to "no relay took the attestation"))
                    continue
                }
                settings.pendingAttestations.update { it - id }
                done.add(mapOf("event_id" to id, "attestation" to attestation.id) + RawEventSupport.ackFields(ack))
            }
            Output.emit(mapOf("attested" to done, "waiting" to waiting))
            return 0
        }
    }

    private suspend fun verify(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val input = args.positionalOrNull(0) ?: return Output.error("bad_args", "ots verify EVENT")
        val refresh = args.bool("refresh")
        val timeoutMs = args.timeoutMs(8)
        val chosen = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val ref = EventRef.parse(input)
        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val access = NoteSupport.access(ctx)
            val located = EventLocator.locate(access, ref, refresh, timeoutMs) ?: return Output.error("not_found", "event not found: $input")
            val event = located.event
            // A kind 1040 is checked itself; anything else by the attestations published about it.
            val attestation = event as? OtsEvent
            val targetId = if (attestation != null) attestation.digestEventId() else event.id
            val filter = Filter(kinds = listOf(OtsEvent.KIND), tags = mapOf("e" to listOf(event.id)), limit = 50)
            val relays = chosen.ifEmpty { located.seenOn + ctx.bootstrapRelays() }
            if (attestation == null) ctx.drain(relays.associateWith { listOf(filter) }, timeoutMs)
            val resolver = resolver(ctx)
            val attestations =
                (if (attestation != null) listOf(attestation) else ctx.store.query<Event>(filter).filterIsInstance<OtsEvent>()).map { ots ->
                    val state = if (ots.digestEventId() == targetId) ots.verifyState(resolver) else VerificationState.Error("attests another event")
                    mapOf(
                        "event_id" to ots.id,
                        "author" to ots.pubKey,
                        "verified_at" to (state as? VerificationState.Verified)?.verifiedTime,
                        "error" to
                            when (state) {
                                is VerificationState.Error -> state.errorMessage
                                is VerificationState.NetworkError -> state.errorMessage
                                else -> null
                            },
                    )
                }
            Output.emit(
                mapOf(
                    "event_id" to targetId,
                    // The earliest block that holds the id: the event existed by then.
                    "existed_by" to attestations.mapNotNull { it["verified_at"] as? Long }.minOrNull(),
                    "claimed_created_at" to event.createdAt.takeIf { attestation == null },
                    "attestations" to attestations,
                    "queried_relays" to relays.map { it.url },
                ),
            )
            return 0
        }
    }
}
