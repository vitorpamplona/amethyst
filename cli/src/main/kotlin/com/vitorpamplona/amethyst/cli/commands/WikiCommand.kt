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
import com.vitorpamplona.amethyst.commons.wiki.WikiTopics
import com.vitorpamplona.amethyst.commons.wiki.actions.WikiTemplates
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip54Wiki.WikiArticleEvent
import com.vitorpamplona.quartz.nip54Wiki.WikiRedirectEvent

/**
 * `amy wiki <publish|edit|topic|list|redirect|merge-request|delete>`: NIP-54 wiki articles built
 * by commons' [WikiTemplates] (the app's wiki editor). Publishing a slug you already wrote is an
 * edit: what no flag sets (summary, image) stays as it was.
 */
object WikiCommand {
    val USAGE: String =
        """
        |amy wiki: NIP-54 wiki articles (kind 30818)
        |
        |  wiki publish SLUG --title T [BODY|-|--file PATH]   publish your article on a topic
        |       [--summary S] [--image URL] [--fork ARTICLE]
        |  wiki edit SLUG [BODY|-|--file PATH] [--title T]    a new version of yours; what no flag sets stays
        |       [--summary S] [--image URL]
        |  wiki topic SLUG [--limit N]                        everyone's articles on a topic, and the redirects
        |  wiki list [USER] [--limit N]                       an author's articles (default: yours)
        |  wiki redirect SLUG ARTICLE                         your SLUG points to ARTICLE (kind 30819)
        |  wiki merge-request SOURCE --into ARTICLE           ask ARTICLE's author to merge SOURCE, your
        |       [--message TEXT]                              version of it (kind 818)
        |  wiki delete SLUG… --yes                            delete yours
        |
        |ARTICLE is an naddr1… or 30818:<pubkey>:<d>. Read one with `notes show`. --relay URL[,URL] adds targets.
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "wiki",
            tail,
            "wiki <publish|edit|topic|list|redirect|merge-request|delete>",
            mapOf(
                "publish" to { rest -> write(dataDir, rest, edit = false) },
                "edit" to { rest -> write(dataDir, rest, edit = true) },
                "topic" to { rest -> topic(dataDir, rest) },
                "list" to { rest -> LongformSupport.list(dataDir, rest, "article", listOf(WikiArticleEvent.KIND)) },
                "redirect" to { rest -> redirect(dataDir, rest) },
                "merge-request" to { rest -> mergeRequest(dataDir, rest) },
                "delete" to { rest -> LongformSupport.delete(dataDir, rest, "wiki", WikiArticleEvent.KIND, WikiRedirectEvent::normalizeSlug) },
            ),
            help = USAGE,
        )

    private suspend fun write(
        dataDir: DataDir,
        rest: Array<String>,
        edit: Boolean,
    ): Int {
        val args = Args(rest)
        val slug = args.positional(0, "slug")
        val body = ActionSupport.text(args, 1)
        val title = args.flag("title")
        val summary = args.flag("summary")
        val image = args.flag("image")
        val forkArg = if (edit) null else args.flag("fork")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(2)
        if (!edit && body == null) return Output.error("bad_args", "wiki publish SLUG --title T [BODY|-|--file PATH]")
        if (!edit && title == null) return Output.error("bad_args", "wiki publish needs --title")
        if (edit && listOfNotNull(body, title, summary, image).isEmpty()) return Output.error("bad_args", "nothing to change: pass a body, --title, --summary or --image")
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val me = ctx.identity.pubKeyHex
            val mine = ActionSupport.latestAddressable(ctx, args, WikiArticleEvent.KIND, me, WikiRedirectEvent.normalizeSlug(slug)) as? WikiArticleEvent
            if (edit && mine == null) return@use Output.error("not_found", "you have no article on '$slug'")
            val fork =
                forkArg?.let {
                    ActionSupport.event(ctx, args, it) as? WikiArticleEvent ?: return@use Output.error("not_found", "no wiki article $it")
                }
            val notes = OneShotNoteCache(NoteSupport.access(ctx))
            val message = if (body != null) notes.tag(body).message else mine!!.content
            val template =
                WikiTemplates.article(
                    title = title ?: mine?.title().orEmpty(),
                    slug = slug,
                    body = message,
                    // What the flags leave out stays as it is; an empty value removes it.
                    summary = summary ?: mine?.summary(),
                    image = if (image != null) image.ifBlank { null } else (fork ?: mine)?.image(),
                    emojis = LongformSupport.packEmojis(ctx, message),
                    forkOf = fork,
                    previous = mine,
                ) ?: return@use Output.error("bad_args", "a wiki article needs a title, a slug and a body")
            val address = Address(WikiArticleEvent.KIND, me, WikiRedirectEvent.normalizeSlug(slug))
            val extra = LongformSupport.naddr(ctx, address)
            ActionSupport.broadcastLikeTheApp(ctx, template, relays, { extra + mapOf("edited" to (mine != null)) }, notes)
        }
    }

    /** Every author's article on SLUG, the ones you follow first, and the redirects away from it. */
    private suspend fun topic(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val slug = WikiRedirectEvent.normalizeSlug(args.positional(0, "slug"))
        if (slug.isEmpty()) return Output.error("bad_args", "wiki topic SLUG")
        val limit = args.intFlag("limit", 50)
        require(limit > 0) { "--limit must be > 0" }
        val timeoutMs = args.timeoutMs(8)
        val chosen = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val filter = Filter(kinds = WikiTopics.KINDS, tags = mapOf("d" to listOf(slug)), limit = limit)
            val relays = chosen.ifEmpty { ctx.outboxRelays() + ctx.bootstrapRelays() }
            val follows = if (ctx.anonymous) emptySet() else ctx.contactsOf(ctx.identity.pubKeyHex)?.verifiedFollowKeySet().orEmpty()
            val found = NoteSupport.read(ctx, filter, relays, timeoutMs).sortedWith(compareByDescending<Event> { it.pubKey in follows }.thenByDescending { it.createdAt })
            val articles = found.filterIsInstance<WikiArticleEvent>()
            Output.emit(
                mapOf(
                    "topic" to slug,
                    "count" to articles.size,
                    "articles" to LongformSupport.rows(ctx, articles, timeoutMs),
                    "redirects" to found.filterIsInstance<WikiRedirectEvent>().map { mapOf("event_id" to it.id, "author" to it.pubKey, "created_at" to it.createdAt, "to" to it.target()?.toValue()) },
                    "queried_relays" to relays.map { it.url },
                ),
            )
            0
        }
    }

    private suspend fun redirect(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val slug = args.positional(0, "slug")
        val targetArg = args.positional(1, "article")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(2)
        if (WikiRedirectEvent.normalizeSlug(slug).isEmpty()) return Output.error("bad_args", "wiki redirect SLUG ARTICLE")
        val target = ActionSupport.address(targetArg)?.takeIf { it.address.kind == WikiArticleEvent.KIND } ?: return Output.error("bad_args", "ARTICLE is an naddr1… or 30818:<pubkey>:<d>")
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val template = WikiTemplates.redirect(slug, target.address, target.relays.firstOrNull()) ?: return@use Output.error("bad_args", "wiki redirect SLUG ARTICLE")
            ActionSupport.broadcastLikeTheApp(ctx, template, relays, { mapOf("from" to WikiRedirectEvent.normalizeSlug(slug), "to" to target.address.toValue()) })
        }
    }

    private suspend fun mergeRequest(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val sourceArg = args.positional(0, "source")
        val intoArg = args.flag("into") ?: return Output.error("bad_args", "wiki merge-request SOURCE --into ARTICLE [--message TEXT]")
        val message = args.flag("message").orEmpty()
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val into = ActionSupport.address(intoArg)?.takeIf { it.address.kind == WikiArticleEvent.KIND } ?: return Output.error("bad_args", "--into is an naddr1… or 30818:<pubkey>:<d>")
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val me = ctx.identity.pubKeyHex
            if (into.address.pubKeyHex == me) return@use Output.error("bad_args", "that article is yours: `wiki edit` it")
            val sourceRef = RawEventSupport.resolveAddress(if (':' in sourceArg || sourceArg.startsWith("naddr1")) sourceArg else WikiRedirectEvent.normalizeSlug(sourceArg), WikiArticleEvent.KIND, me)
            val source = sourceRef?.let { ActionSupport.load(ctx, it, args) } as? WikiArticleEvent ?: return@use Output.error("not_found", "no wiki article $sourceArg")
            val target = ActionSupport.load(ctx, into, args) as? WikiArticleEvent ?: return@use Output.error("not_found", "no wiki article $intoArg")
            val template = WikiTemplates.mergeRequest(source, target, message, ActionSupport.hinted(ctx, target).relay)
            ActionSupport.broadcastLikeTheApp(ctx, template, relays, { mapOf("into" to target.address().toValue(), "source" to source.id, "base" to target.id) })
        }
    }
}
