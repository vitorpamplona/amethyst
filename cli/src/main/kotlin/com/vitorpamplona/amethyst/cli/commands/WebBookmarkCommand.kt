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
import com.vitorpamplona.amethyst.commons.webBookmarks.actions.WebBookmarkTemplates
import com.vitorpamplona.quartz.nipB0WebBookmarks.WebBookmarkEvent

/**
 * `amy webbookmark save URL [--title T] [--topic A,B] [DESCRIPTION]` — a NIP-B0 web bookmark
 * built by commons' [WebBookmarkTemplates] (`Account.sendWebBookmark`). Saving a URL you already
 * bookmarked edits that bookmark and keeps the date it was first saved.
 */
object WebBookmarkCommand {
    const val USAGE = "webbookmark save URL [--title T] [--topic A,B] [DESCRIPTION] [--relay URL]"

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int = route("webbookmark", tail, "webbookmark <save>", mapOf("save" to { rest -> save(dataDir, rest) }), help = USAGE)

    private suspend fun save(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val url = args.positional(0, "url").trim()
        if (!url.startsWith("http://") && !url.startsWith("https://")) return Output.error("bad_args", "URL is an http(s) address")
        val title = args.flag("title")
        val topics =
            args
                .flag("topic")
                ?.split(',')
                ?.map { it.trim().removePrefix("#") }
                ?.filter { it.isNotEmpty() }
        val description = args.positionalOrNull(1)
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val dTag = WebBookmarkEvent.urlToDTag(url)
            val editing = ActionSupport.latestAddressable(ctx, args, WebBookmarkEvent.KIND, ctx.identity.pubKeyHex, dTag) as? WebBookmarkEvent
            val template =
                WebBookmarkTemplates.bookmark(
                    url = url,
                    title = title ?: editing?.title(),
                    description = description ?: editing?.content.orEmpty(),
                    hashtags = topics ?: editing?.hashtags().orEmpty(),
                    editing = editing,
                )
            ActionSupport.broadcastLikeTheApp(ctx, template, relays, { mapOf("address" to (it as WebBookmarkEvent).address().toValue(), "edited" to (editing != null)) })
        }
    }
}
