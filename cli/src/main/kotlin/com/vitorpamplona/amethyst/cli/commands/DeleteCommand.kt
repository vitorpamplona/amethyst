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
import com.vitorpamplona.amethyst.commons.actions.DeletionActions
import com.vitorpamplona.amethyst.commons.model.BroadcastRelayPlanner
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventLocator
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventRef
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.nip29RelayGroups.isGroupScoped

/**
 * `amy delete EVENT… [--relay URL,…] [--refresh] [--timeout SECS]` — NIP-09
 * deletion requests for your own events, any kind (`notes delete` is the same
 * verb). Each EVENT is located first (a kind:5 needs the target's kind, and its
 * coordinate when addressable), then [DeletionActions] builds the kind:5s and the
 * app's [BroadcastRelayPlanner.computeDeletionRelays] routes each one, as `Account.delete`
 * does: your outbox, every relay a target was seen on and everywhere it was routed when
 * published (the inboxes a reply notified); NIP-29 group content in its own kind:5 with
 * the group's `h`, to the group's host alone.
 */
object DeleteCommand {
    private const val USAGE = "delete EVENT… [--refresh] [--timeout SECS] [--relay URL]"

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        if (args.help) return Output.help("amy $USAGE")
        val refs = args.allPositionals(1, USAGE)
        val extraRelays = RawEventSupport.relayFlag(args)
        val refresh = args.bool("refresh")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        val parsed = refs.map(EventRef::parse)

        Context.open(dataDir).use { ctx ->
            if (!ctx.signer.isWriteable()) return Output.error("read_only", "this account can't sign (npub-only login)")
            ctx.prepare()
            val access = NoteSupport.access(ctx)
            val located =
                parsed.map { ref ->
                    EventLocator.locate(access, ref, refresh, timeoutMs)
                        ?: return Output.error("not_found", "event not found: ${ref.input}")
                }
            located.firstOrNull { it.event.pubKey != ctx.identity.pubKeyHex }?.let {
                return Output.error("forbidden", "event ${it.event.id} was signed by ${it.event.pubKey}, not this account; only its author can delete it")
            }

            // The app's path (Account.delete): one kind:5 per batch, each routed by the planner's
            // computeDeletionRelays over its own targets.
            val notes = OneShotNoteCache(access, timeoutMs)
            val byId = located.associateBy { it.event.id }
            located.forEach { notes.add(it.event, it.seenOn) }
            // NIP-29 group content was only ever on its host: without one known, the deletion has nowhere to go.
            located.filter { it.event.isGroupScoped() }.forEach { NoteSupport.requireGroupHost(notes, it.event, extraRelays)?.let { code -> return code } }
            // Whoever a target notified got it in their inbox: the deletion goes there too.
            notes.addUsers(located.flatMap { BroadcastRelayPlanner.addressedPeople(it.event) }, fetchMissing = true, alsoAsk = located.flatMap { it.seenOn })
            val deletions = DeletionActions.delete(located.map { it.event }, ctx.signer)
            // Deleting a kind:0 or kind:10002 reaches everywhere it went; only then are the follows' relays settled.
            val routed =
                NoteSupport.route(ctx, notes) { planner ->
                    deletions.map { deletion ->
                        val targets = deletion.deleteEventIds().mapNotNull { byId[it]?.event?.let { e -> notes.cache.getNoteIfExists(e) } }
                        // --relay adds to public deletions; group content goes to its host alone.
                        val extra = if (targets.any { it.event?.isGroupScoped() == true }) emptySet() else extraRelays
                        deletion to planner.computeDeletionRelays(targets) + extra
                    }
                }

            // Every chunk is published before deciding the outcome: an early return after chunk 1
            // would hide the deletions that did go out.
            val published = routed.map { (deletion, relays) -> deletion to ctx.publish(deletion, relays) }
            val results =
                published.map { (deletion, ack) ->
                    mapOf(
                        "event_id" to deletion.id,
                        "kind" to deletion.kind,
                        "created_at" to deletion.createdAt,
                        "targets" to deletion.deleteEventIds(),
                        "addresses" to deletion.deleteAddressIds(),
                        "accepted" to (ack.isEmpty() || ack.values.any { it.accepted }),
                    ) + RawEventSupport.ackFields(ack)
                }
            val failed = published.filter { (_, ack) -> ack.isNotEmpty() && ack.values.none { it.accepted } }
            if (failed.size == published.size) {
                val (deletion, ack) = published.first()
                return RawEventSupport.publishGuard(ack, deletion.id)!!
            }
            if (failed.isNotEmpty()) {
                return Output.error(
                    "partial",
                    "${failed.size} of ${published.size} deletion events were refused by every relay",
                    extra = mapOf("deletions" to results),
                )
            }

            Output.emit(
                mapOf(
                    "deleted" to located.map { it.event.id },
                    "count" to located.size,
                    "deletions" to results,
                ),
            )
            return 0
        }
    }
}
