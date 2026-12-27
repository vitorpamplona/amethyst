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
import com.vitorpamplona.amethyst.commons.edits.actions.EditTemplates

/**
 * `amy edit EVENT TEXT [--summary WHY]` — a NIP-41 edit built by commons' [EditTemplates] (the
 * app's edit screen): yours replaces the text, anyone else's is a proposal that notifies the author.
 */
object EditCommand {
    const val USAGE = "edit EVENT [TEXT|-] [--file PATH] [--summary WHY] [--relay URL]"

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        if (args.help) return Output.help("amy $USAGE")
        val target = args.positionalOrNull(0) ?: return Output.error("bad_args", USAGE)
        val textArg = TextArg.at(args, 1)
        val summary = args.flag("summary")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        val text = textArg.orStdin("new text")
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val original = ActionSupport.event(ctx, args, target) ?: return@use Output.error("not_found", "no event $target")
            val notify = EditTemplates.notifyFor(original, ctx.identity.pubKeyHex)
            val template = EditTemplates.edit(original, text, notify, summary) ?: return@use Output.error("bad_args", "an empty edit")
            ActionSupport.broadcastLikeTheApp(ctx, template, relays, { mapOf("edited" to original.id, "proposal" to (notify != null)) })
        }
    }
}
