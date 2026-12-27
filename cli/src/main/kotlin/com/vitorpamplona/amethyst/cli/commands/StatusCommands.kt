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
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip38UserStatus.UserStatusEvent
import com.vitorpamplona.quartz.nip40Expiration.expiration
import com.vitorpamplona.quartz.nip40Expiration.isExpired
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * `amy user-status show [USER]`, `amy user-status set [TEXT] [--emoji E] [--type general|music] [--url URL] [--expiration UNIX]` and
 * `amy user-status clear [--type T]` — NIP-38 statuses through commons' [UserStatusAction] (the app's
 * status editor), sent to your outbox.
 */
object StatusCommands {
    val USAGE: String =
        """
        |amy user-status — NIP-38 statuses (kind 30315)
        |
        |  user-status show [USER] [--type T]      someone's current statuses (yours without USER)
        |  user-status set [TEXT] [--emoji E] [--type general|music] [--url URL] [--expiration UNIX|30m|12h|7d]
        |  user-status clear [--type T]            blank it, and ask relays to delete the blank one
        |
        |--relay URL[,URL] overrides the relays.
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "user-status",
            tail,
            "user-status <show|set|clear>",
            mapOf(
                "show" to { rest -> show(dataDir, rest) },
                "set" to { rest -> set(dataDir, rest) },
                "clear" to { rest -> clear(dataDir, rest) },
                "show" to { rest -> show(dataDir, rest) },
            ),
            help = USAGE,
        )

    private suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val user = args.positionalOrNull(0)
        val type = args.flag("type")
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            if (user == null && ctx.anonymous) return@use Output.error("no_account", "user-status show USER")
            val pubKey = user?.let { ctx.requireUserHex(it) } ?: ctx.identity.pubKeyHex
            val filter = Filter(kinds = listOf(UserStatusEvent.KIND), authors = listOf(pubKey))
            val writeRelays =
                ctx
                    .relaysOf(pubKey)
                    ?.allWriteRelaysNorm()
                    .orEmpty()
                    .toSet()
            val asked = ctx.drainResult((RawEventSupport.queryTargets(ctx, args) + writeRelays).associateWith { listOf(filter) })
            // A cleared status is deleted, blank version and all, so an old one may linger in the
            // store: once a relay has answered, only what the relays still hold counts.
            val held = asked.events.mapTo(HashSet()) { (_, event) -> event.id }
            // One per type: the newest version, unless it is blank or has run out.
            val statuses =
                ctx.store
                    .query<UserStatusEvent>(filter)
                    .filter { !asked.anyRelayServed || it.id in held }
                    .groupBy { it.dTag() }
                    .map { (_, versions) -> versions.maxBy { it.createdAt } }
                    .filterNot { it.isCleared() || it.isExpired() || (type != null && it.dTag() != type) }
                    .sortedBy { it.dTag() }
            Output.emit(
                mapOf(
                    "pubkey" to pubKey,
                    "count" to statuses.size,
                    "statuses" to
                        statuses.map {
                            mapOf(
                                "type" to it.dTag(),
                                "status" to it.content,
                                "emoji" to it.statusEmoji(),
                                "url" to it.firstTaggedUrl(),
                                "user" to it.referencedProfile(),
                                "event" to it.referencedEventId(),
                                "address" to it.referencedAddressId(),
                                "expiration" to it.expiration(),
                                "created_at" to it.createdAt,
                                "event_id" to it.id,
                            )
                        },
                ),
            )
            0
        }
    }

    private suspend fun set(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val emoji = args.flag("emoji")?.trim()?.ifBlank { null }
        val text = args.positionalOrNull(0)?.trim()?.ifBlank { null } ?: if (emoji != null) "" else return Output.error("bad_args", USAGE)
        val type = args.flag("type") ?: UserStatusEvent.GENERAL
        val url = args.flag("url")
        val expiration = args.flag("expiration")?.let { NotePostFlags.parseWhen(it, "--expiration") }
        require(expiration == null || expiration > TimeUtils.now()) { "--expiration is in the past" }
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val signed = UserStatusAction.create(text, ctx.signer, type, expiration, url, emoji)
            ActionSupport.sendSigned(ctx, signed, relays) { mapOf("type" to type, "status" to text) + (if (emoji != null) mapOf("emoji" to emoji) else emptyMap()) }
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
            val targets = relays.ifEmpty { ctx.outboxRelays() }
            // As the app does: the blank version goes first, then the request to delete that version.
            RawEventSupport.publishAndEmit(ctx, cleared, targets, mapOf("type" to type, "status" to "")) {
                val deletion = UserStatusAction.deletionOf(cleared, ctx.signer)
                mapOf("deletion_id" to deletion.id, "deletion_accepted" to ctx.publish(deletion, targets).values.any { it.accepted })
            }
        }
    }

    /** What a status says; `active` is false for none, a cleared one and an expired one. */
    fun fields(status: UserStatusEvent?): Map<String, Any?> {
        val active = status != null && !status.isCleared() && !status.isExpired()
        return mapOf(
            "active" to active,
            "status" to status?.content?.takeIf { active },
            "emoji" to status?.statusEmoji()?.takeIf { active },
            "url" to status?.firstTaggedUrl()?.takeIf { active },
            "expiration" to status?.expiration()?.takeIf { active },
            "event_id" to status?.id,
            "created_at" to status?.createdAt,
        )
    }
}
