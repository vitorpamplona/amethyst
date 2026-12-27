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
import com.vitorpamplona.quartz.nip38UserStatus.UserStatusEvent
import com.vitorpamplona.quartz.nip40Expiration.expiration
import com.vitorpamplona.quartz.nip40Expiration.isExpired

/**
 * `amy user-status set TEXT [--type general|music] [--url URL] [--expiration UNIX]` and
 * `amy user-status clear [--type T]` and `amy user-status show [USER]` — NIP-38 statuses through commons' [UserStatusAction] (the app's
 * status editor), sent to your outbox.
 */
object StatusCommands {
    const val USAGE = "user-status set [TEXT] [--emoji E] [--type general|music] [--url URL] [--expiration UNIX] [--relay URL] | user-status clear [--type T] [--relay URL] | user-status show [USER] [--type T] [--relay URL]"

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
        val emoji = args.flag("emoji")?.trim()?.ifBlank { null }
        val text = args.positionalOrNull(0)?.trim()?.ifBlank { null } ?: if (emoji != null) "" else return Output.error("bad_args", USAGE)
        val type = args.flag("type") ?: UserStatusEvent.GENERAL
        val url = args.flag("url")
        val expirationRaw = args.flag("expiration")
        val expiration = expirationRaw?.toLongOrNull()
        if (expirationRaw != null && expiration == null) return Output.error("bad_args", "--expiration is unix seconds")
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
            ActionSupport.sendSigned(ctx, cleared, relays) { mapOf("type" to type, "status" to "") }
        }
    }

    private suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val type = args.flag("type") ?: UserStatusEvent.GENERAL
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val user = args.positionalOrNull(0)
            if (user == null && ctx.anonymous) return@use Output.error("bad_args", "user-status show USER (there is no account to default to)")
            val pubKey = user?.let { ctx.requireUserHex(it) } ?: ctx.identity.pubKeyHex
            val status = ActionSupport.latestAddressable(ctx, args, UserStatusEvent.KIND, pubKey, type) as? UserStatusEvent
            Output.emit(mapOf("pubkey" to pubKey, "type" to type) + fields(status))
            0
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
