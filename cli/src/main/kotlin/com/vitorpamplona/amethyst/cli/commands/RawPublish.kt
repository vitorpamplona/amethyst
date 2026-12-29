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
import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.Inputs
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.PreAuth
import com.vitorpamplona.amethyst.cli.RestingRelays
import com.vitorpamplona.amethyst.cli.forEachAhead
import com.vitorpamplona.amethyst.cli.forEachInput
import com.vitorpamplona.amethyst.cli.secrets.TerminalPrompt
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.DeliveryRelays
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotRelayAccess
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.EphemeralGiftWrapEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip62RequestToVanish.RequestToVanishEvent
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlin.concurrent.Volatile

/**
 * How `amy event` and `amy publish` send an event, and whether they do: the flags they share.
 *
 *   --timeout SECS   how long to wait for the relays' OKs (default 15)
 *   --dry-run        sign and resolve the relays, print both, send nothing
 *   --confirm        ask at the terminal before sending
 *   --pre-auth       log in to the relays first ([PreAuth])
 */
class RawPublish(
    args: Args,
) {
    private val timeoutSecs = args.longFlag("timeout", DEFAULT_TIMEOUT_SECS, min = 1)
    val dryRun = args.bool("dry-run")
    private val confirm = args.bool("confirm")

    /** The logins of this run: they last as long as it does, however many events it sends. */
    private val logins = PreAuth.Logins(PreAuth.requested(args))

    /** `--outbox`: also to the author's write relays and the read relays of everyone the event tags. */
    val toOutbox = args.bool("outbox")

    /** Whom `--outbox` looked up, and the relays that took no event, so that the next event waits for neither. */
    @Volatile
    private var delivery: DeliveryRelays? = null
    private val quiet = RestingRelays()

    init {
        if (dryRun && confirm) throw BadArgs("--dry-run sends nothing, so there is nothing to --confirm")
    }

    /**
     * Where [event] goes: the relays [named], or the account's outbox when none is. With `--outbox`, [named]
     * plus where NIP-65 sends it: for someone else's event that is their outbox, not this account's.
     */
    suspend fun targets(
        ctx: Context,
        event: Event,
        named: Set<NormalizedRelayUrl>,
    ): Set<NormalizedRelayUrl> {
        if (!toOutbox) return named.ifEmpty { ctx.outboxRelays() }
        if (event is GiftWrapEvent || event is EphemeralGiftWrapEvent) {
            throw BadArgs("--outbox is for events anyone may read: name the relays its recipient reads gift wraps from with --relay")
        }
        val mine = if (event.pubKey == ctx.identity.pubKeyHex && !ctx.anonymous) ctx.outboxRelays() else emptySet()
        val lookUp = delivery ?: DeliveryRelays(RelayListLookups(ctx)).also { delivery = it }
        return named + mine + lookUp.of(event)
    }

    /**
     * Runs [send] for each of [inputs], [AT_ONCE] of them at a time: sending is waiting, and a relay that
     * is slow with one event is no reason to hold back the next. The reports come in the order of the
     * inputs. With `--confirm` each question waits for the report before it. [kindOf] reads the kind an
     * input will be sent as, or null.
     */
    suspend fun forEach(
        inputs: Inputs,
        kindOf: (String) -> Int?,
        send: suspend (String) -> (suspend () -> Int),
    ): Int =
        if (confirm) {
            forEachInput(inputs) { send(it)() }
        } else {
            forEachAhead(inputs, AT_ONCE, alone = { kindOf(it)?.let(::dependsOnEarlier) == true }, work = send)
        }

    /** A relay must have the events before one of these first: a deletion and what it deletes, a group's creation and its members. */
    private fun dependsOnEarlier(kind: Int) = kind == DeletionRequestEvent.KIND || kind == RequestToVanishEvent.KIND || kind in GROUP_KINDS

    /** What `--dry-run` adds to the event it prints: that nothing went out, and the relays it would have gone to. */
    suspend fun preview(
        ctx: Context,
        event: Event,
        targets: Set<NormalizedRelayUrl>,
    ): Map<String, Any?> = mapOf("published" to false, "dry_run" to true, "targets" to ctx.dialable(targets).map { it.url }) + EventReferences.field(event, emptyList())

    /** What came of a [send]. [failure] reports why no relay has the event and returns the exit code, or null when one has it; then [fields] go in the result. */
    class Sent(
        val fields: Map<String, Any?> = emptyMap(),
        val failure: () -> Int?,
    )

    suspend fun send(
        ctx: Context,
        event: Event,
        targets: Set<NormalizedRelayUrl>,
    ): Sent {
        if (targets.isEmpty()) return Sent { Output.error("no_relays", "no outbox relays configured; pass --relay or run `amy relay add`") }
        if (confirm) {
            val question = "publish event ${event.id} (kind ${event.kind}) by ${event.pubKey} to ${ctx.dialable(targets).joinToString(", ") { it.url }}?"
            when (TerminalPrompt.confirm(question)) {
                null -> {
                    return Sent { Output.error("not_confirmed", "--confirm needs a terminal to ask on; nothing was published (--dry-run shows what would be)") }
                }

                false -> {
                    return Sent { Output.error("not_confirmed", "nothing was published") }
                }

                true -> {}
            }
        }
        // An event none of whose relays answered lately is still worth a try: there is nowhere else to send it.
        val skipped = quiet.resting(targets).takeIf { it.size < targets.size }.orEmpty()
        val asked = targets - skipped
        val login = logins.at(ctx, asked, timeoutSecs * 1000)
        val answers = ctx.publish(event, asked, timeoutSecs)
        quiet.note(asked, quiet = answers.filterValues { it.isTransportFailure }.keys)
        val ack = answers + skipped.associateWith { PublishResult(false, NOT_TRIED) }
        return Sent(login + RawEventSupport.ackFields(ack) + EventReferences.field(event, ack)) { RawEventSupport.publishGuard(ack, event.id, extra = login) }
    }

    companion object {
        private const val DEFAULT_TIMEOUT_SECS = 15L
        private const val AT_ONCE = 4
        private const val NOT_TRIED = "${PublishResult.CANNOT_CONNECT_PREFIX}not tried, as it did not answer for an earlier event"

        /** NIP-29's moderation and membership events. */
        private val GROUP_KINDS = 9000..9022

        /** The kind in the event [json], or null when it has none or is none: whoever sends it says what is wrong. */
        fun kindIn(json: String): Int? = ((CliJson.parseOrNull(json) as? JsonObject)?.get("kind") as? JsonPrimitive)?.intOrNull
    }
}

/** The relays amy looks relay lists up at, without the ones that stayed silent before in this run. */
private class RelayListLookups(
    private val ctx: Context,
    private val access: OneShotRelayAccess = NoteSupport.access(ctx),
) : OneShotRelayAccess by access {
    private val quiet = RestingRelays()

    override suspend fun fetch(
        filters: Map<NormalizedRelayUrl, List<Filter>>,
        timeoutMs: Long,
    ): List<Pair<NormalizedRelayUrl, Event>> {
        val asked = filters - quiet.resting(filters.keys)
        if (asked.isEmpty()) return emptyList()
        val result = ctx.drainResult(asked, timeoutMs)
        quiet.note(asked.keys, quiet = result.stalled + result.doneReasons.filterValues { it.startsWith("cannot:") }.keys)
        return result.events
    }
}
