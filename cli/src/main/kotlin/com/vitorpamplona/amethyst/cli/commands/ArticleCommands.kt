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
import com.vitorpamplona.amethyst.commons.drafts.actions.DraftTemplates
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.nip01Core.tags.people.taggedUserIds
import com.vitorpamplona.quartz.nip23LongContent.LongFormContentEvent
import com.vitorpamplona.quartz.nip37Drafts.privateOutbox.PrivateOutboxRelayListEvent
import java.io.File

/**
 * `amy article <publish|edit|draft>` — NIP-23 long-form articles and their NIP-37 drafts, built by
 * commons' [ArticleTemplates] and [DraftTemplates] (the app's article composer), tagged by the
 * composer's tagger and routed by its broadcast planner.
 */
object ArticleCommands {
    val USAGE: String =
        """
        |amy article — NIP-23 long-form articles (kind 30023)
        |
        |  article publish [BODY|-] --title T     publish a new article (BODY, --file PATH or stdin)
        |      [--summary S] [--image URL] [--slug D] [--topic A,B] [--published-at UNIX]
        |  article edit ARTICLE [BODY|-]          a new version of one of yours: keeps its d and
        |      [--title …] [--summary …] …        published_at; unset flags keep the old values
        |  article draft [BODY|-] --title T       save it as a private NIP-37 draft (kind 31234)
        |      [--draft-tag TAG] …                to the private outbox (kind 10013); TAG updates one
        |
        |ARTICLE is an naddr1…, 30023:<pubkey>:<d> or the d of one of yours. --relay URL[,URL] adds targets
        |(for draft: replaces them).
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "article",
            tail,
            "article <publish|edit|draft>",
            mapOf(
                "publish" to { rest -> write(dataDir, rest, Mode.PUBLISH) },
                "edit" to { rest -> write(dataDir, rest, Mode.EDIT) },
                "draft" to { rest -> write(dataDir, rest, Mode.DRAFT) },
            ),
            help = USAGE,
        )

    private enum class Mode { PUBLISH, EDIT, DRAFT }

    private fun body(
        args: Args,
        index: Int,
    ): String? {
        args.flag("file")?.let { return File(it).readText() }
        val arg = args.positionalOrNull(index) ?: return null
        return if (arg == "-") System.`in`.readBytes().decodeToString() else arg
    }

    private suspend fun write(
        dataDir: DataDir,
        rest: Array<String>,
        mode: Mode,
    ): Int {
        val args = Args(rest)
        val articleArg = if (mode == Mode.EDIT) args.positional(0, "article") else null
        val bodyArg = body(args, if (mode == Mode.EDIT) 1 else 0)
        val title = args.flag("title")
        val summary = args.flag("summary")
        val image = args.flag("image")
        val slug = args.flag("slug")
        val topics =
            args
                .flag("topic")
                ?.split(',')
                ?.map { it.trim().removePrefix("#") }
                ?.filter { it.isNotEmpty() }
        val publishedAtRaw = args.flag("published-at")
        val publishedAt = publishedAtRaw?.toLongOrNull()
        if (publishedAtRaw != null && publishedAt == null) return Output.error("bad_args", "--published-at is unix seconds")
        val draftTag = if (mode == Mode.DRAFT) args.flag("draft-tag")?.trim()?.ifBlank { null } ?: RandomInstance.randomChars(16) else null
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        if (mode != Mode.EDIT && bodyArg.isNullOrBlank()) return Output.error("bad_args", "an article needs a body: BODY, --file PATH or - for stdin")

        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val me = ctx.identity.pubKeyHex
            val base =
                if (articleArg != null) {
                    val ref =
                        RawEventSupport.resolveAddress(articleArg, LongFormContentEvent.KIND, me)
                            ?: return@use Output.error("bad_args", "ARTICLE is an naddr1…, 30023:<pubkey>:<d> or your article's d")
                    if (ref.address.pubKeyHex != me) return@use Output.error("bad_args", "only the author can edit an article")
                    val existing = ActionSupport.load(ctx, ref, args) as? LongFormContentEvent ?: return@use Output.error("not_found", "no article at ${ref.address.toValue()}")
                    ArticleTemplates.draftOf(existing)
                } else {
                    ArticleTemplates.Draft(title = "", body = "")
                }

            // The composer's tagger over the body: bare npub/note words become nostr: refs.
            val notes = OneShotNoteCache(NoteSupport.access(ctx))
            val tagged = notes.tag((bodyArg ?: base.body).trim())
            val draft =
                ArticleTemplates.withBody(base, tagged.message).copy(
                    title = title ?: base.title,
                    summary = summary ?: base.summary,
                    image = image ?: base.image,
                    slug = slug ?: base.slug,
                    topics = topics ?: base.topics,
                    publishedAt = publishedAt ?: base.publishedAt,
                )
            val template = ArticleTemplates.article(draft) ?: return@use Output.error("bad_args", "an article needs --title")

            if (mode == Mode.DRAFT) {
                val privateOutbox =
                    (ctx.latestReplaceable(me, PrivateOutboxRelayListEvent.KIND) as? PrivateOutboxRelayListEvent)?.relays(ctx.signer).orEmpty()
                val targets = relays.ifEmpty { DraftTemplates.relays(privateOutbox, emptyList()) }
                if (targets.isEmpty()) return@use Output.error("no_relays", "no private outbox relays (kind 10013); pass --relay")
                val wrapped = DraftTemplates.wrap(draftTag!!, template, ctx.signer)
                return@use RawEventSupport.publishAndEmit(
                    ctx,
                    wrapped.wrap,
                    targets,
                    mapOf("kind" to wrapped.wrap.kind, "draft_tag" to draftTag, "address" to wrapped.wrap.address().toValue(), "draft_kind" to wrapped.rumor.kind),
                )
            }

            val signed = ctx.signer.sign(template)
            val planner = NoteSupport.planner(ctx, notes)
            notes.addUsers(signed.taggedUserIds(), fetchMissing = true)
            val mine = notes.addMine(signed) ?: return@use Output.error("runtime", "could not cache ${signed.id}")
            val targets = planner.computeRelayListToBroadcast(mine) + relays
            if (targets.isEmpty()) return@use RawEventSupport.noRelays()
            RawEventSupport.publishAndEmit(
                ctx,
                signed,
                targets,
                mapOf("kind" to signed.kind, "address" to signed.address().toValue(), "edited" to (mode == Mode.EDIT)),
            )
        }
    }
}
