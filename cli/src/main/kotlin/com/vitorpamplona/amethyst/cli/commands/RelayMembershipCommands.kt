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
import com.vitorpamplona.amethyst.commons.relayManagement.nip43.RelayMembershipActions
import com.vitorpamplona.amethyst.commons.relays.nip43.RelayRoster
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer

/**
 * `amy relay-member join RELAY CLAIM` / `leave RELAY` — NIP-43 membership requests, sent by
 * commons' [RelayMembershipActions] as the app's relay members screen sends them: to that one
 * relay, nowhere else.
 */
object RelayMembershipCommands {
    val USAGE: String =
        """
        |amy relay-member — NIP-43 relay membership
        |
        |  relay-member list RELAY          its members and roles, as the relay itself signed them,
        |                                    and whether you are one
        |  relay-member join RELAY CLAIM    ask RELAY to admit you with the invite code CLAIM
        |  relay-member leave RELAY         ask RELAY to drop you
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "relay-member",
            tail,
            "relay-member <list|join|leave>",
            mapOf(
                "list" to { rest -> list(dataDir, rest) },
                "join" to { rest -> request(dataDir, rest, join = true) },
                "leave" to { rest -> request(dataDir, rest, join = false) },
            ),
            help = USAGE,
        )

    /** `relay-member list RELAY`: the app's relay members screen ([RelayRoster]). */
    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val relay = RelayUrlNormalizer.normalizeOrNull(args.positional(0, "relay")) ?: return Output.error("bad_args", "RELAY is a relay URL")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            // The list is the relay's word only when its own key signed it.
            val self = ctx.relayInfo(relay)?.self ?: return@use Output.error("no_relay_key", "${relay.url} names no NIP-11 self pubkey, so it has no member list to trust")
            val result = ctx.drainResult(mapOf(relay to RelayRoster.filters(self)), timeoutMs)
            if (!result.anyRelayServed && result.events.isEmpty()) return@use Output.error("fetch_failed", "${relay.url} did not answer (${result.doneReasons[relay] ?: "no answer"})")
            val roster = RelayRoster.of(self, result.events.map { it.second })
            Output.emit(
                mapOf(
                    "relay" to relay.url,
                    "self" to self,
                    "event_id" to roster.membership?.id,
                    "updated_at" to roster.membership?.createdAt,
                    "count" to roster.members.size,
                    "members" to roster.members.map { mapOf("pubkey" to it.pubKey, "roles" to it.roles) },
                    "roles" to
                        roster.roles.values.map {
                            mapOf("id" to it.id, "label" to it.label, "description" to it.description, "color" to it.color, "order" to it.order)
                        },
                    "member" to if (ctx.anonymous) null else roster.members.any { it.pubKey == ctx.identity.pubKeyHex },
                ),
            )
            0
        }
    }

    private suspend fun request(
        dataDir: DataDir,
        rest: Array<String>,
        join: Boolean,
    ): Int {
        val args = Args(rest)
        val relay = RelayUrlNormalizer.normalizeOrNull(args.positional(0, "relay")) ?: return Output.error("bad_args", "RELAY is a relay URL")
        args.rejectExtraPositionals(if (join) 2 else 1)
        val claim = if (join) args.positional(1, "claim").trim() else ""
        if (join && claim.isEmpty()) return Output.error("bad_args", "an empty invite code")
        args.rejectUnknown()
        args.rejectExtraPositionals(if (join) 2 else 1)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val template = if (join) RelayMembershipActions.join(claim) else RelayMembershipActions.leave()
            val event = ctx.signer.sign(template)
            RawEventSupport.publishAndEmit(ctx, event, RelayMembershipActions.targets(relay), mapOf("kind" to event.kind, "relay" to relay.url, "request" to if (join) "join" else "leave"))
        }
    }
}
