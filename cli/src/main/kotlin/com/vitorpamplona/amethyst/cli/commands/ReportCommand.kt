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
import com.vitorpamplona.amethyst.commons.moderation.actions.ReportTemplates
import com.vitorpamplona.quartz.nip56Reports.ReportType

/**
 * `amy report EVENT|USER TYPE [REASON]` and `amy label EVENT HASHTAG` — a NIP-56 report or a NIP-32
 * hashtag label, built by commons' [ReportTemplates] (the app's report dialog and label action).
 * A report goes to your outbox, as the app sends it; a label where the app broadcasts it.
 */
object ReportCommand {
    val USAGE = "report EVENT|USER ${ReportType.entries.filter { it != ReportType.EXPLICIT }.joinToString("|") { it.code }} [REASON] [--relay URL]"
    const val LABEL_USAGE = "label EVENT HASHTAG [--relay URL]"

    suspend fun report(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        if (args.help) return Output.help("amy $USAGE")
        val target = args.positionalOrNull(0) ?: return Output.error("bad_args", USAGE)
        val type = args.positionalOrNull(1)?.let { ReportTemplates.parseType(it) } ?: return Output.error("bad_args", USAGE)
        val reason = args.positionalOrNull(2).orEmpty()
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val isUser = target.startsWith("npub1") || target.startsWith("nprofile1") || target.contains('@')
            val template =
                if (isUser) {
                    ReportTemplates.reportUser(ctx.requireUserHex(target), type, reason)
                } else {
                    val event = ActionSupport.event(ctx, args, target) ?: return@use Output.error("not_found", "no event $target (name a user as npub, nprofile or NIP-05)")
                    ReportTemplates.report(event, type, reason)
                }
            ActionSupport.sendToOutbox(ctx, template, relays) { mapOf("type" to type.code) }
        }
    }

    suspend fun label(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        if (args.help) return Output.help("amy $LABEL_USAGE")
        val target = args.positionalOrNull(0) ?: return Output.error("bad_args", LABEL_USAGE)
        val hashtag = args.positionalOrNull(1) ?: return Output.error("bad_args", LABEL_USAGE)
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val event = ActionSupport.event(ctx, args, target) ?: return@use Output.error("not_found", "no event $target (name a user as npub, nprofile or NIP-05)")
            val template = ReportTemplates.hashtagLabel(ActionSupport.hinted(ctx, event), hashtag) ?: return@use Output.error("bad_args", "an empty hashtag")
            ActionSupport.broadcastLikeTheApp(ctx, template, relays, { mapOf("labeled" to event.id) })
        }
    }
}
