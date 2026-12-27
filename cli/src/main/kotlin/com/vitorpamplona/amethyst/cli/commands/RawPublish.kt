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
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.PreAuth
import com.vitorpamplona.amethyst.cli.secrets.TerminalPrompt
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.deliveryRelaysOf
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.EphemeralGiftWrapEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent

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
    private val preAuth = PreAuth.requested(args)

    /** `--outbox`: also to the author's write relays and the read relays of everyone the event tags. */
    val toOutbox = args.bool("outbox")

    /** The logins of this run: they last as long as it does, however many events it sends. */
    private val logins = mutableMapOf<Set<NormalizedRelayUrl>, Map<String, Any?>>()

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
        return named + mine + NoteSupport.access(ctx).deliveryRelaysOf(event)
    }

    /** What `--dry-run` adds to the event it prints: that nothing went out, and the relays it would have gone to. */
    suspend fun preview(
        ctx: Context,
        event: Event,
        targets: Set<NormalizedRelayUrl>,
    ): Map<String, Any?> = mapOf("published" to false, "dry_run" to true, "targets" to ctx.dialable(targets).map { it.url }) + EventReferences.field(event, emptyList())

    /** What came of a [send]: [exit] when it ended the run (declined, or no relay took the event), else the result's [fields]. */
    class Sent(
        val exit: Int?,
        val fields: Map<String, Any?> = emptyMap(),
    )

    suspend fun send(
        ctx: Context,
        event: Event,
        targets: Set<NormalizedRelayUrl>,
    ): Sent {
        if (targets.isEmpty()) return Sent(Output.error("no_relays", "no outbox relays configured; pass --relay or run `amy relay add`"))
        if (confirm) {
            val question = "publish event ${event.id} (kind ${event.kind}) by ${event.pubKey} to ${ctx.dialable(targets).joinToString(", ") { it.url }}?"
            when (TerminalPrompt.confirm(question)) {
                null -> {
                    return Sent(Output.error("not_confirmed", "--confirm needs a terminal to ask on; nothing was published (--dry-run shows what would be)"))
                }

                false -> {
                    return Sent(Output.error("not_confirmed", "nothing was published"))
                }

                true -> {}
            }
        }
        val login = logins.getOrPut(targets) { PreAuth.run(ctx, preAuth, targets, timeoutSecs * 1000) }
        val ack = ctx.publish(event, targets, timeoutSecs)
        return Sent(RawEventSupport.publishGuard(ack, event.id, extra = login), login + RawEventSupport.ackFields(ack) + EventReferences.field(event, ack))
    }

    companion object {
        private const val DEFAULT_TIMEOUT_SECS = 15L
    }
}
