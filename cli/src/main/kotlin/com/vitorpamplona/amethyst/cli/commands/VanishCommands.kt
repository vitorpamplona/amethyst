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
import com.vitorpamplona.amethyst.commons.model.nip62Vanish.VanishActions
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip19Bech32.decodeEventIdAsHexOrNull
import com.vitorpamplona.quartz.nip62RequestToVanish.RequestToVanishEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** `amy vanish request|list|check` — NIP-62 requests to vanish, as the app's Danger zone makes and tests them. */
object VanishCommands {
    val USAGE: String =
        """
        |amy vanish — ask relays to delete everything you published (NIP-62, kind 62)
        |
        |  vanish request --relay URL[,URL…]      from those relays, or from every relay.
        |                 | --everywhere           Without --yes: a dry run (exit 2) that shows the
        |    [--reason TEXT] [--before UNIX]       request and where it would go. It can't be undone:
        |    --yes                                 relays that honour it also refuse the old events later.
        |                                          --before: only what is older than that date
        |  vanish list [--timeout SECS]            the requests you made
        |  vanish check [EVENT] [--relay URL…] [--timeout SECS]  does a relay still serve what it was asked to delete?
        |                                          (default: your newest request, on the relays it names)
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "vanish",
            tail,
            "vanish <request|list|check>",
            mapOf(
                "request" to { rest -> request(dataDir, rest) },
                "list" to { rest -> list(dataDir, rest) },
                "check" to { rest -> check(dataDir, rest) },
            ),
            help = USAGE,
        )

    private suspend fun request(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val named = RawEventSupport.relayFlag(args)
        val everywhere = args.bool("everywhere")
        val reason = args.flag("reason").orEmpty()
        val now = TimeUtils.now()
        val before = args.longFlag("before", now)
        val confirmed = args.bool("yes")
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        if (everywhere == named.isNotEmpty()) return Output.error("bad_args", "vanish request needs either --relay URL[,URL…] or --everywhere")
        // A later date would also delete what is published until then.
        if (before > now) return Output.error("bad_args", "--before is in the future")

        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val targets = if (everywhere) everywhereRelays(ctx) else named + ctx.outboxRelays()
            if (targets.isEmpty()) return@use RawEventSupport.noRelays()
            val plan =
                mapOf(
                    "kind" to RequestToVanishEvent.KIND,
                    "all_relays" to everywhere,
                    "relays" to named.map { it.url },
                    "reason" to reason,
                    "before" to before,
                )
            if (!confirmed) {
                Output.emit(
                    mapOf("dry_run" to true, "npub" to ctx.identity.npub) + plan +
                        mapOf(
                            "would_publish_to" to targets.map { it.url },
                            "detail" to "pass --yes to ask these relays to delete everything ${ctx.identity.npub} published before this date; it cannot be undone",
                        ),
                )
                return@use 2
            }
            val signed = VanishActions.sign(ctx.signer, named.toList().takeIf { !everywhere }, reason, before)
            RawEventSupport.publishAndEmit(ctx, signed, targets, plan)
        }
    }

    /** Every relay the account and its follows are on, the index relays, and any other this store knows of us. */
    private suspend fun everywhereRelays(ctx: Context): Set<NormalizedRelayUrl> {
        val notes = OneShotNoteCache(NoteSupport.access(ctx))
        return NoteSupport.planner(ctx, notes).computeEverywhereRelays() + ctx.anyRelays()
    }

    private suspend fun ownRequests(
        ctx: Context,
        extra: Set<NormalizedRelayUrl>,
        timeoutMs: Long,
    ): List<RequestToVanishEvent> {
        val filter = Filter(kinds = listOf(RequestToVanishEvent.KIND), authors = listOf(ctx.identity.pubKeyHex))
        ctx.drain((ctx.outboxRelays() + extra).associateWith { listOf(filter) }, timeoutMs)
        return ctx.store.query<RequestToVanishEvent>(filter).sortedByDescending { it.createdAt }
    }

    private fun fields(event: RequestToVanishEvent) =
        mapOf(
            "event_id" to event.id,
            "before" to event.createdAt,
            "all_relays" to event.vanishFromAllRelays(),
            "relays" to event.vanishFromRelays().map { it.url },
            "reason" to event.reason(),
        )

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val timeoutMs = args.timeoutMs(8)
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            Output.emit(mapOf("requests" to ownRequests(ctx, relays, timeoutMs).map { fields(it) }))
            0
        }
    }

    private suspend fun check(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val timeoutMs = args.timeoutMs(8)
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val id =
            args.positionalOrNull(0)?.let {
                decodeEventIdAsHexOrNull(it) ?: return Output.error("bad_args", "not an event reference: $it")
            }
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val requests = ownRequests(ctx, relays, timeoutMs)
            val request =
                (if (id == null) requests.firstOrNull() else requests.firstOrNull { it.id == id })
                    ?: return@use Output.error("not_found", if (id == null) "you have made no request to vanish" else "no request to vanish of yours with id $id")
            // An all-relays request names none; the ones we use are where it matters.
            val asked = relays.ifEmpty { request.vanishFromRelays().toSet() }.ifEmpty { ctx.anyRelays() }
            val results =
                coroutineScope {
                    asked
                        .map { relay ->
                            async {
                                val status = VanishActions.compliance(ctx.client, ctx.identity.pubKeyHex, request.createdAt, relay, timeoutMs)
                                mapOf("relay" to relay.url, "status" to status.name.lowercase())
                            }
                        }.awaitAll()
                }
            Output.emit(fields(request) + mapOf("results" to results))
            0
        }
    }
}
