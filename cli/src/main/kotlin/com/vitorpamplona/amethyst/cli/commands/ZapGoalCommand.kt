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
import com.vitorpamplona.amethyst.commons.goals.actions.ZapGoalTemplates

/**
 * `amy goal create --amount SATS [DESCRIPTION] [--summary S] [--image URL] [--website URL]
 * [--closed-at UNIX]` — a NIP-75 zap goal built by commons' [ZapGoalTemplates] (the app's new-goal
 * screen), counted on your outbox relays.
 */
object ZapGoalCommand {
    const val USAGE = "goal create --amount SATS [DESCRIPTION] [--summary S] [--image URL] [--website URL] [--closed-at UNIX] [--relay URL]"

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int = route("goal", tail, "goal <create>", mapOf("create" to { rest -> create(dataDir, rest) }), help = USAGE)

    private suspend fun create(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val description = ActionSupport.text(args, 0).orEmpty()
        val amount = args.flag("amount")?.toLongOrNull() ?: return Output.error("bad_args", "goal create needs --amount SATS")
        val closedAtRaw = args.flag("closed-at")
        val closedAt = closedAtRaw?.toLongOrNull()
        if (closedAtRaw != null && closedAt == null) return Output.error("bad_args", "--closed-at is unix seconds")
        val summary = args.flag("summary")
        val image = args.flag("image")
        val website = args.flag("website")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val outbox = ctx.outboxRelays()
            val template =
                ZapGoalTemplates.goal(description, amount, outbox.ifEmpty { relays }, closedAt, image, summary, website)
                    ?: return@use Output.error("bad_args", "--amount must be positive")
            ActionSupport.broadcastLikeTheApp(ctx, template, relays, { mapOf("amount_sats" to amount) })
        }
    }
}
