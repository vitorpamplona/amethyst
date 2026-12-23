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

/**
 * `amy user-status set TEXT [--type general|music] [--url URL] [--expiration UNIX]` and
 * `amy user-status clear [--type T]` — NIP-38 statuses through commons' [UserStatusAction] (the app's
 * status editor), sent to your outbox.
 */
object StatusCommands {
    const val USAGE = "user-status set TEXT [--type general|music] [--url URL] [--expiration UNIX] | user-status clear [--type T] [--relay URL]"

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "user-status",
            tail,
            "user-status <set|clear>",
            mapOf(
                "set" to { rest -> set(dataDir, rest) },
                "clear" to { rest -> clear(dataDir, rest) },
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
        val expirationRaw = args.flag("expiration")
        val expiration = expirationRaw?.toLongOrNull()
        if (expirationRaw != null && expiration == null) return Output.error("bad_args", "--expiration is unix seconds")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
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
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val current =
                ActionSupport.latestAddressable(ctx, args, UserStatusEvent.KIND, ctx.identity.pubKeyHex, type) as? UserStatusEvent
                    ?: return@use Output.error("no_change", "no $type status to clear")
            if (current.content.isBlank()) return@use Output.error("no_change", "the $type status is already clear")
            val cleared = UserStatusAction.clear(current, ctx.signer)
            ActionSupport.sendSigned(ctx, cleared, relays) { mapOf("type" to type, "status" to "") }
        }
    }
}
