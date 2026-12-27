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
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nipB0WebBookmarks.WebBookmarkEvent

/**
 * `amy webbookmark …` — NIP-B0 web bookmarks (kind 39701) built by commons' [WebBookmarkTemplates]
 * (`Account.sendWebBookmark`). Saving a URL you already bookmarked edits that bookmark and keeps the
 * date it was first saved.
 */
object WebBookmarkCommand {
    val USAGE: String =
        """
        |Web bookmarks (NIP-B0 kind:39701):
        |  webbookmark save URL [DESCRIPTION]          save a page, or edit the bookmark you have of it
        |        [--title T] [--topic A,B]               (what you leave out is kept)
        |        [--from OLD-URL] [--relay URL]          --from: move the bookmark of OLD-URL to URL
        |  webbookmark list [USER] [--topic T]         a user's web bookmarks (default: yours)
        |        [--limit N] [--relay URL]
        |  webbookmark delete URL --yes [--relay URL]  delete the bookmark of a page
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "webbookmark",
            tail,
            "webbookmark <save|list|delete> …",
            help = USAGE,
            routes =
                mapOf(
                    "save" to { rest -> save(dataDir, rest) },
                    "list" to { rest -> list(dataDir, rest) },
                    "delete" to { rest -> delete(dataDir, rest) },
                ),
        )

    private fun webAddress(input: String): String {
        val url = input.trim()
        require(url.startsWith("http://") || url.startsWith("https://")) { "URL is an http(s) address, got '$input'" }
        return url
    }

    private suspend fun bookmarkOf(
        ctx: Context,
        args: Args,
        url: String,
    ): WebBookmarkEvent? = ActionSupport.latestAddressable(ctx, args, WebBookmarkEvent.KIND, ctx.identity.pubKeyHex, WebBookmarkEvent.urlToDTag(url)) as? WebBookmarkEvent

    private suspend fun save(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val url = webAddress(args.positional(0, "url"))
        val from = args.flag("from")?.let(::webAddress)
        val title = args.flag("title")
        val topics = args.commaListOrNull("topic")?.map { it.removePrefix("#") }
        val description = args.positionalOrNull(1)
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(2)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val editing = if (from != null) bookmarkOf(ctx, args, from) ?: return@use Output.error("not_found", "you have no bookmark of $from") else bookmarkOf(ctx, args, url)
            // Moving onto a URL that is saved already would replace that bookmark's text and tags unseen.
            val dTag = WebBookmarkEvent.urlToDTag(url)
            if (from != null && editing != null && WebBookmarkTemplates.leavesOldBehind(editing, dTag)) {
                bookmarkOf(ctx, args, url)?.let {
                    return@use Output.error("already_exists", "you already have a bookmark of $url: change it with `save` without --from, or delete it first", mapOf("address" to it.address().toValue(), "title" to it.title()))
                }
            }
            val template =
                WebBookmarkTemplates.bookmark(
                    url = url,
                    title = title ?: editing?.title(),
                    description = description ?: editing?.content.orEmpty(),
                    hashtags = topics ?: editing?.hashtags().orEmpty(),
                    editing = editing,
                )
            val fields = { event: Event -> mapOf("address" to (event as WebBookmarkEvent).address().toValue(), "url" to url, "edited" to (editing != null)) }
            if (editing == null || !WebBookmarkTemplates.leavesOldBehind(editing, WebBookmarkEvent.urlToDTag(url))) {
                return@use ActionSupport.broadcastLikeTheApp(ctx, template, relays, fields)
            }
            // A new URL is a new address, so the app saves the new bookmark and then deletes the old one.
            val saved: Event = ctx.signer.sign(template)
            val targets = ActionSupport.relaysLikeTheApp(ctx, saved) + relays
            if (targets.isEmpty()) return@use RawEventSupport.noRelays()
            RawEventSupport.publishGuard(ctx.publish(saved, targets), saved.id)?.let { return@use it }
            DeleteCommand.deleteOwn(ctx, editing, relays, mapOf("event_id" to saved.id, "kind" to saved.kind, "replaced_url" to from) + fields(saved))
        }
    }

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val topics = args.commaListOrNull("topic")?.map { it.removePrefix("#").lowercase() }
        return AuthoredEvents.list(
            dataDir,
            args,
            WebBookmarkEvent::class.java,
            listOf(WebBookmarkEvent.KIND),
            "bookmarks",
            keep = { bookmark -> topics == null || bookmark.hashtags().any { it.lowercase() in topics } },
        ) { _, it ->
            mapOf(
                "event_id" to it.id,
                "address" to it.address().toValue(),
                "url" to it.url(),
                "title" to it.title(),
                "description" to it.content,
                "topics" to it.hashtags(),
                "published_at" to it.publishedAt(),
                "created_at" to it.createdAt,
            )
        }
    }

    private suspend fun delete(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val url = webAddress(args.positional(0, "url"))
        val confirmed = args.bool("yes")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        require(confirmed) { "webbookmark delete removes the bookmark everywhere; pass --yes to confirm" }
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val bookmark = bookmarkOf(ctx, args, url) ?: return@use Output.error("not_found", "you have no bookmark of $url")
            DeleteCommand.deleteOwn(ctx, bookmark, relays, mapOf("url" to url, "title" to bookmark.title()))
        }
    }
}
