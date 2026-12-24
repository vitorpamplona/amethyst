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
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.amethyst.commons.wiki.actions.WikiTemplates
import com.vitorpamplona.quartz.nip54Wiki.WikiArticleEvent
import com.vitorpamplona.quartz.nip54Wiki.WikiRedirectEvent

/**
 * `amy wiki publish SLUG --title T [BODY|-] [--summary S] [--fork ARTICLE]` — a NIP-54 wiki
 * article built by commons' [WikiTemplates] (the app's wiki editor). Publishing a slug you already
 * wrote is an edit: it keeps that version's image.
 */
object WikiCommand {
    const val USAGE = "wiki publish SLUG --title T [BODY|-|--file PATH] [--summary S] [--fork ARTICLE] [--relay URL]"

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int = route("wiki", tail, "wiki <publish>", mapOf("publish" to { rest -> publish(dataDir, rest) }), help = USAGE)

    private suspend fun publish(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val slug = args.positional(0, "slug")
        val body = ActionSupport.text(args, 1) ?: return Output.error("bad_args", USAGE)
        val title = args.flag("title") ?: return Output.error("bad_args", "wiki publish needs --title")
        val summary = args.flag("summary")
        val forkArg = args.flag("fork")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val me = ctx.identity.pubKeyHex
            val mine = ActionSupport.latestAddressable(ctx, args, WikiArticleEvent.KIND, me, WikiRedirectEvent.normalizeSlug(slug)) as? WikiArticleEvent
            val fork =
                forkArg?.let {
                    ActionSupport.event(ctx, args, it) as? WikiArticleEvent ?: return@use Output.error("not_found", "no wiki article $it")
                }
            val notes = OneShotNoteCache(NoteSupport.access(ctx))
            val tagged = notes.tag(body)
            val template =
                WikiTemplates.article(title, slug, tagged.message, summary, image = (fork ?: mine)?.image(), forkOf = fork)
                    ?: return@use Output.error("bad_args", "a wiki article needs a title, a slug and a body")
            ActionSupport.broadcastLikeTheApp(ctx, template, relays, { mapOf("address" to (it as WikiArticleEvent).address().toValue(), "edited" to (mine != null)) }, notes)
        }
    }
}
