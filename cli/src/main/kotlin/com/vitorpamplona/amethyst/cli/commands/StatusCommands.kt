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
import com.vitorpamplona.amethyst.commons.model.nip38UserStatuses.UserStatusAction
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventLocator
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip38UserStatus.UserStatusEvent
import com.vitorpamplona.quartz.nip40Expiration.expiration
import com.vitorpamplona.quartz.nip40Expiration.isExpired

/**
 * `amy user-status set TEXT [--type general|music] [--url URL] [--expiration WHEN]`,
 * `amy user-status clear [--type T]` and `amy user-status show [USER]`: NIP-38 statuses through commons' [UserStatusAction] (the app's
 * status editor), sent to your outbox.
 */
object StatusCommands {
    const val USAGE = "user-status set TEXT [--type general|music] [--url URL] [--expiration UNIX|30m|12h] | user-status clear [--type T] | user-status show [USER] [--type T] [--relay URL]"

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "user-status",
            tail,
            "user-status <set|clear|show>",
            mapOf(
                "set" to { rest -> set(dataDir, rest) },
                "clear" to { rest -> clear(dataDir, rest) },
                "show" to { rest -> show(dataDir, rest) },
            ),
            help = USAGE,
        )

    private suspend fun set(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val text = args.positionalOrNull(0)?.trim()?.ifBlank { null } ?: return Output.error("bad_args", USAGE)
        val type = args.flag("type") ?: UserStatusEvent.GENERAL
        val url = args.flag("url")
        val expiration = args.flag("expiration")?.let { NotePostFlags.parseWhen(it, "--expiration") }
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val signed = UserStatusAction.create(text, ctx.signer, type, expiration, url)
            ActionSupport.sendSigned(ctx, signed, relays) { mapOf("type" to type, "status" to text) }
        }
    }

    private suspend fun clear(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val type = args.flag("type") ?: UserStatusEvent.GENERAL
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val current =
                ActionSupport.latestAddressable(ctx, args, UserStatusEvent.KIND, ctx.identity.pubKeyHex, type) as? UserStatusEvent
                    ?: return@use Output.error("no_change", "no $type status to clear")
            if (current.isCleared()) return@use Output.error("no_change", "the $type status is already clear")
            val cleared = UserStatusAction.clear(current, ctx.signer)
            val sent = ActionSupport.sendSigned(ctx, cleared, relays) { mapOf("type" to type, "status" to "") }
            // As the app does: the blank version, then the request to delete it, so relays that honor it drop the slot.
            if (sent == 0) {
                val deletion = UserStatusAction.deletionOf(cleared, ctx.signer)
                val ack = ctx.publish(deletion, relays.ifEmpty { ctx.outboxRelays() })
                if (ack.values.none { it.accepted }) System.err.println("[user-status] cleared, but no relay took the deletion of the blank status")
            }
            sent
        }
    }

    /** The statuses USER (or you) shows now. */
    private suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val userArg = args.positionalOrNull(0)
        val type = args.flag("type")
        val timeoutMs = args.timeoutMs(8)
        val chosen = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            if (userArg == null && ctx.anonymous) return@use Output.error("bad_args", "user-status show USER")
            val user = if (userArg == null) ctx.identity.pubKeyHex else ctx.requireUserHex(userArg)
            val filter = Filter(kinds = listOf(UserStatusEvent.KIND), authors = listOf(user), tags = type?.let { mapOf("d" to listOf(it)) })
            val relays = chosen.ifEmpty { EventLocator.authorOutboxRelays(NoteSupport.access(ctx), user, timeoutMs) + ctx.outboxRelays() + ctx.bootstrapRelays() }
            val answer = ctx.drainResult(relays.associateWith { listOf(filter) }, timeoutMs)
            // A cleared status leaves the relays: once one answered, only what they still serve is shown.
            val served = if (answer.anyRelayServed) answer.events.mapTo(mutableSetOf()) { it.second.id } else null
            val statuses =
                ctx.store
                    .query<Event>(filter)
                    .filterIsInstance<UserStatusEvent>()
                    .filter { !it.isCleared() && !it.isExpired() && (served == null || it.id in served) }
                    .sortedByDescending { it.createdAt }
            Output.emit(
                mapOf(
                    "pubkey" to user,
                    "count" to statuses.size,
                    "statuses" to
                        statuses.map {
                            mapOf(
                                "type" to it.dTag(),
                                "status" to it.content,
                                "emoji" to it.statusEmoji(),
                                "url" to it.firstTaggedUrl(),
                                "expiration" to it.expiration(),
                                "event_id" to it.id,
                                "created_at" to it.createdAt,
                            )
                        },
                    "queried_relays" to relays.map { it.url },
                ),
            )
            0
        }
    }
}
