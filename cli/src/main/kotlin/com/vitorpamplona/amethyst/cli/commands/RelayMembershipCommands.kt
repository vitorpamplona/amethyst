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
import com.vitorpamplona.amethyst.commons.relays.nip43.relayRoster
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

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

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val timeoutMs = args.timeoutMs(10)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val raw = args.positional(0, "relay")
        val relay = RelayUrlNormalizer.normalizeOrNull(raw) ?: return Output.invalidRelayUrl(raw)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val info = ctx.relayInfo(relay) ?: return Output.error("no_relays", "${relay.url} served no NIP-11 document, so the key that signs its member list is unknown")
            // NIP-43 takes the list from no other author: anyone can publish a 13534 to an open relay.
            val self = info.self ?: return Output.error("not_supported", "${relay.url} names no key of its own (NIP-11 `self`), so it cannot sign a member list")
            val roster = withTimeoutOrNull(timeoutMs) { ctx.client.relayRoster(relay, self).first() } ?: return Output.error("timeout", "${relay.url} did not answer in ${timeoutMs / 1000} s")
            val me = ctx.identity.pubKeyHex
            Output.emit(
                mapOf(
                    "relay" to relay.url,
                    "self" to self,
                    "event_id" to roster.membership?.id,
                    "updated_at" to roster.membership?.createdAt,
                    "member" to roster.members.any { it.pubKey == me },
                    "members" to roster.members.map { mapOf("pubkey" to it.pubKey, "roles" to it.roles) },
                    "roles" to
                        roster.roles.values.sortedWith(compareBy({ it.order ?: Int.MAX_VALUE }, { it.id })).map {
                            mapOf("id" to it.id, "label" to it.label, "description" to it.description, "color" to it.color, "order" to it.order, "members" to roster.membersWith(it.id).size)
                        },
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
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val template = if (join) RelayMembershipActions.join(claim) else RelayMembershipActions.leave()
            val event = ctx.signer.sign(template)
            RawEventSupport.publishAndEmit(ctx, event, RelayMembershipActions.targets(relay), mapOf("kind" to event.kind, "relay" to relay.url, "request" to if (join) "join" else "leave"))
        }
    }
}
