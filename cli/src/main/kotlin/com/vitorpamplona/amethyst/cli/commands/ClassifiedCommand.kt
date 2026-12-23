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
import com.vitorpamplona.amethyst.commons.nip99Classifieds.actions.ClassifiedTemplates
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.ProductImageMeta
import com.vitorpamplona.quartz.nip99Classifieds.tags.ConditionTag

/**
 * `amy classified publish --title T --price SATS [DESCRIPTION] [--location L] [--condition C]
 * [--category C] [--image URL,URL]` — a NIP-99 listing built by commons' [ClassifiedTemplates]
 * (the app's new-listing screen).
 */
object ClassifiedCommand {
    val USAGE =
        "classified publish --title T --price SATS [DESCRIPTION|-] [--location L] [--condition ${ConditionTag.CONDITION.entries.joinToString("|") { it.code }}] [--category C] [--image URL,URL] [--relay URL]"

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int = route("classified", tail, "classified <publish>", mapOf("publish" to { rest -> publish(dataDir, rest) }), help = USAGE)

    private suspend fun publish(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val title = args.flag("title")?.trim()?.ifBlank { null } ?: return Output.error("bad_args", USAGE)
        val price = args.flag("price")?.trim()?.takeIf { it.toDoubleOrNull() != null } ?: return Output.error("bad_args", "--price is a number of sats")
        val description = ActionSupport.text(args, 0).orEmpty()
        val conditionArg = args.flag("condition")
        val condition = conditionArg?.let { c -> ConditionTag.CONDITION.entries.firstOrNull { it.code == c.lowercase() } ?: return Output.error("bad_args", USAGE) }
        val location = args.flag("location")
        val category = args.flag("category")
        val images =
            args
                .flag("image")
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                .orEmpty()
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val notes = OneShotNoteCache(NoteSupport.access(ctx))
            val tagged = notes.tag(description)
            val template =
                ClassifiedTemplates.listing(
                    ClassifiedTemplates.Listing(
                        title = title,
                        priceSats = price,
                        description = tagged.message,
                        location = location,
                        condition = condition,
                        category = category,
                        pictures = images.map { ProductImageMeta(url = it) },
                    ),
                )
            ActionSupport.broadcastLikeTheApp(ctx, template, relays, { mapOf("address" to (it as ClassifiedsEvent).address().toValue()) }, notes)
        }
    }
}
