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
import com.vitorpamplona.amethyst.commons.articles.actions.ArticleTemplates
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip23LongContent.LongFormContentEvent

/**
 * `amy article <publish|edit|draft|list|delete>`: NIP-23 long-form articles and their NIP-37
 * drafts, built by commons' [ArticleTemplates] (the app's article composer), tagged by the
 * composer's tagger and routed by its broadcast planner.
 */
object ArticleCommands {
    val USAGE: String =
        """
        |amy article — NIP-23 long-form articles (kind 30023)
        |
        |  article publish [BODY|-] --title T     publish a new article (BODY, --file PATH or stdin)
        |      [--summary S] [--image URL] [--slug D] [--topic A,B] [--published-at WHEN]
        |  article edit ARTICLE [BODY|-]          a new version of one of yours: keeps its d and
        |      [--title …] [--summary …] …        published_at; unset flags keep the old values
        |  article draft [BODY|-] --title T       save it as a private NIP-37 draft (kind 31234) on
        |      [--draft-tag TAG] …                your private outbox (kind 10013); TAG updates that
        |                                         draft, unset flags keep what it has. `draft
        |                                         list|show|publish|delete` does the rest
        |  article list [USER] [--limit N]        an author's articles (default: yours)
        |  article delete ARTICLE… --yes          delete yours
        |
        |Also on publish, edit and draft: [--cw REASON] [--expire WHEN] [--geohash HASH]
        |  [--zap-split USER[:W],…] [--zapraiser SATS] [--emoji CODE=URL,…] [--imeta 'URL k=v'|…]
        |  [--attach FILE|… [--alt TEXT|…] [--server URL] [--keep-metadata]] [--pow BITS]
        |  [--tag NAME=VALUE[;EXTRA]]… [--created-at WHEN] (--created-at: not on a draft)
        |ARTICLE is an naddr1…, 30023:<pubkey>:<d> or the d of one of yours. Read one with `notes show`.
        |--relay URL[,URL] adds targets (for draft: replaces them).
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "article",
            tail,
            "article <publish|edit|draft|list|delete>",
            mapOf(
                "publish" to { rest -> write(dataDir, rest, Mode.PUBLISH) },
                "edit" to { rest -> write(dataDir, rest, Mode.EDIT) },
                "draft" to { rest -> write(dataDir, rest, Mode.DRAFT) },
                "list" to { rest -> LongformSupport.list(dataDir, rest, "article", listOf(LongFormContentEvent.KIND)) },
                "delete" to { rest -> LongformSupport.delete(dataDir, rest, "article", LongFormContentEvent.KIND) },
            ),
            help = USAGE,
        )

    private enum class Mode { PUBLISH, EDIT, DRAFT }

    private suspend fun write(
        dataDir: DataDir,
        rest: Array<String>,
        mode: Mode,
    ): Int {
        val args = Args(rest)
        val articleArg = if (mode == Mode.EDIT) args.positional(0, "article") else null
        val text = TextArg.at(args, if (mode == Mode.EDIT) 1 else 0)
        val title = args.flag("title")
        val summary = args.flag("summary")
        val image = args.flag("image")
        val slug = args.flag("slug")
        if (mode == Mode.EDIT && slug != null) return Output.error("bad_args", "an edit keeps the article's d: --slug can't change it (publish a new article instead)")
        val topics =
            args.listFlagOrNull("topic")?.map { it.removePrefix("#") }?.filter { it.isNotEmpty() }
        val publishedAt = args.timeFlag("published-at")
        val draftTagArg = if (mode == Mode.DRAFT) args.flag("draft-tag")?.trim()?.ifBlank { null } else null
        val flags = NotePostFlags.parse(args, allowPoll = false, forNote = false)
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        if (mode == Mode.DRAFT && flags.createdAt != null) return Output.error("bad_args", "a draft is dated when it is published: --created-at has no effect on it")
        // Only an article without a text yet needs one, so only then is stdin waited for.
        val needsBody = mode == Mode.PUBLISH || (mode == Mode.DRAFT && draftTagArg == null)
        val bodyArg = if (needsBody && flags.attachments.isEmpty()) text.orStdin("article body") else text.orNull()
        if (needsBody && bodyArg.isNullOrBlank() && flags.attachments.isEmpty()) return Output.error("bad_args", "an article needs a body: BODY, --file PATH or - for stdin")

        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val me = ctx.identity.pubKeyHex
            val existing =
                if (articleArg != null) {
                    val ref =
                        RawEventSupport.resolveAddress(articleArg, LongFormContentEvent.KIND, me)
                            ?: return@use Output.error("bad_args", "ARTICLE is an naddr1…, 30023:<pubkey>:<d> or your article's d")
                    if (ref.address.pubKeyHex != me) return@use Output.error("bad_args", "only the author can edit an article")
                    ActionSupport.load(ctx, ref, args) as? LongFormContentEvent ?: return@use Output.error("not_found", "no article at ${ref.address.toValue()}")
                } else if (draftTagArg != null) {
                    val draft = DraftCommands.load(ctx, relays, draftTagArg, mustAsk = true).firstOrNull()
                    if (draft != null && draft.rumor !is LongFormContentEvent) return@use Output.error("bad_args", "the draft '$draftTagArg' is not an article (kind ${draft.rumor?.kind})")
                    draft?.rumor as? LongFormContentEvent
                } else {
                    null
                }
            if (slug != null && existing != null && existing.dTag() != slug.trim()) return@use Output.error("bad_args", "the draft already has the d '${existing.dTag()}': --slug can't change it")
            val base = existing?.let { ArticleTemplates.draftOf(it) } ?: ArticleTemplates.Draft(title = "", body = "")

            // The composer's tagger over the body: bare npub/note words become nostr: refs.
            val notes = OneShotNoteCache(NoteSupport.access(ctx))
            val uploaded = flags.attachments.upload(ctx, ctx.signer)
            val message = notes.tag(uploaded.appendTo((bodyArg ?: base.body).trim())).message
            if (message.isBlank()) return@use Output.error("bad_args", "an article needs a body: BODY, --file PATH or - for stdin")
            val extras = flags.extras(ctx, notes, message, uploaded.imetas)
            val kept = ArticleTemplates.withBody(base, message)
            val draft =
                kept
                    .copy(
                        title = title ?: base.title,
                        summary = summary ?: base.summary,
                        image = image ?: base.image,
                        slug = slug ?: base.slug,
                        topics = topics ?: base.topics,
                        publishedAt = publishedAt ?: base.publishedAt,
                        geohash = extras.geohash ?: base.geohash,
                        zapRaiserAmount = extras.zapRaiser ?: base.zapRaiserAmount,
                        zapSplits = extras.zapSplits ?: base.zapSplits,
                        contentWarning = extras.contentWarning ?: base.contentWarning,
                        expiration = extras.expiration ?: base.expiration,
                        emojis = (extras.emojis + kept.emojis).distinctBy { it.code },
                        imetas = (extras.attachments + kept.imetas).distinctBy { it.url },
                    ).let { it.copy(existingDTag = ArticleTemplates.dTagOf(it)) }
            val template = flags.finish(ArticleTemplates.article(draft) ?: return@use Output.error("bad_args", "an article needs --title"))

            if (mode == Mode.DRAFT) return@use DraftCommands.save(ctx, draftTagArg ?: DraftCommands.newTag(), template, relays)

            val address = LongformSupport.naddr(ctx, Address(LongFormContentEvent.KIND, me, ArticleTemplates.dTagOf(draft)))
            NoteDelivery.publishLikeTheApp(ctx, notes, template, flags.pow, relays, dated = flags.createdAt != null) { address + mapOf("edited" to (mode == Mode.EDIT)) }
        }
    }
}
