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
import com.vitorpamplona.amethyst.commons.polls.actions.PollVoteTemplates
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip88Polls.poll.PollEvent

/**
 * `amy poll vote POLL OPTION[,OPTION]` — a NIP-88 vote built by commons' [PollVoteTemplates]
 * (`Account.pollRespond`): a single-choice poll takes the first option only. OPTION is an option's
 * id; `amy notes show POLL` lists them.
 */
object PollVoteCommand {
    const val USAGE = "poll vote POLL OPTION[,OPTION] [--relay URL]"

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int = route("poll", tail, "poll <vote>", mapOf("vote" to { rest -> vote(dataDir, rest) }), help = USAGE)

    private suspend fun vote(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val pollArg = args.positionalOrNull(0) ?: return Output.error("bad_args", USAGE)
        val options =
            args
                .positionalOrNull(1)
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() } ?: return Output.error("bad_args", USAGE)
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val poll = ActionSupport.event(ctx, args, pollArg) as? PollEvent ?: return@use Output.error("not_found", "no poll $pollArg")
            val template =
                PollVoteTemplates.vote(EventHintBundle(poll), options)
                    ?: return@use Output.error("bad_args", "none of those is an option: ${poll.options().joinToString { it.code }}")
            ActionSupport.broadcastLikeTheApp(ctx, template, relays + PollVoteTemplates.relays(poll, emptySet()), { mapOf("poll" to poll.id) })
        }
    }
}
