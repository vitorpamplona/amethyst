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
import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.drafts.actions.DraftTemplates
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.ProfileLoader
import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.experimental.zapPolls.ZapPollEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.people.taggedUserIds
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip23LongContent.LongFormContentEvent
import com.vitorpamplona.quartz.nip37Drafts.DraftWrapEvent
import com.vitorpamplona.quartz.nip37Drafts.privateOutbox.PrivateOutboxRelayListEvent
import com.vitorpamplona.quartz.nip40Expiration.isExpired
import com.vitorpamplona.quartz.nip54Wiki.WikiArticleEvent
import com.vitorpamplona.quartz.nip84Highlights.HighlightEvent
import com.vitorpamplona.quartz.nip88Polls.poll.PollEvent
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nipA4PublicMessages.PublicMessageEvent
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException

/**
 * `amy draft <save|edit|list|show|publish|delete>`: the account's NIP-37 drafts of any kind, encrypted
 * to itself and kept on its private storage relays (kind 10013), as the app's composers save them
 * and its Drafts screen lists them. Built by commons' [DraftTemplates].
 */
object DraftCommands {
    val USAGE: String =
        """
        |amy draft: your private NIP-37 drafts (kind 31234), the app's Drafts screen
        |
        |  draft save TEXT|- [--tag TAG] [composer flags]   save a note; TAG replaces that draft.
        |                                                   Every composer flag of `notes post` works
        |  draft edit TAG [TEXT|-] [composer flags]         new text and flags for a note's draft; what it
        |                                                   answers and the flags not given stay
        |  draft list [--kind K,…] [--limit N]              every draft, newest first
        |  draft show TAG                                   one draft, decrypted
        |  draft publish TAG [--at WHEN] [--pow BITS]       publish it as it is, then remove the draft; one
        |                                                   in a NIP-29 group needs --relay HOST
        |  draft delete TAG… --yes                          remove drafts
        |  draft delete --all --yes                         remove every draft
        |
        |`notes reply|quote|fork|comment|message` take --draft [--draft-tag TAG] to save instead of send;
        |`article draft` saves an article. A draft made with --private or --anonymous publishes that way.
        |Drafts go to your private storage relays (kind 10013); --relay URL[,URL] replaces them.
        """.trimMargin()

    /** What `draft publish` sends. A direct message is not among them: its draft names people a public event would expose. */
    private val PUBLISHABLE =
        setOf(
            TextNoteEvent.KIND,
            CommentEvent.KIND,
            PollEvent.KIND,
            ZapPollEvent.KIND,
            LongFormContentEvent.KIND,
            ClassifiedsEvent.KIND,
            PublicMessageEvent.KIND,
            WikiArticleEvent.KIND,
            HighlightEvent.KIND,
        )

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "draft",
            tail,
            "draft <save|edit|list|show|publish|delete>",
            mapOf(
                "save" to { rest -> save(dataDir, rest) },
                "edit" to { rest -> edit(dataDir, rest) },
                "list" to { rest -> list(dataDir, rest) },
                "show" to { rest -> show(dataDir, rest) },
                "publish" to { rest -> publish(dataDir, rest) },
                "delete" to { rest -> delete(dataDir, rest) },
            ),
            help = USAGE,
        )

    /** A saved draft, decrypted. */
    class Saved(
        val wrap: DraftWrapEvent,
        val seenOn: Set<NormalizedRelayUrl>,
        /** Null when it can't be read. */
        val rumor: Event?,
    ) {
        val tag get() = wrap.dTag()
        val mode get() = if (rumor == null) null else NoteDelivery.modeOf(rumor)
    }

    fun newTag(): String = RandomInstance.randomChars(16)

    /** The account's private storage relays (kind 10013), fetched when the store holds no list. */
    private suspend fun privateRelays(ctx: Context): Set<NormalizedRelayUrl> {
        val me = ctx.identity.pubKeyHex

        suspend fun stored() = (ctx.latestReplaceable(me, PrivateOutboxRelayListEvent.KIND) as? PrivateOutboxRelayListEvent)?.relays(ctx.signer)
        val list =
            stored() ?: run {
                val filter = Filter(kinds = listOf(PrivateOutboxRelayListEvent.KIND), authors = listOf(me), limit = 1)
                ctx.drain((ctx.outboxRelays() + ctx.bootstrapRelays()).associateWith { listOf(filter) })
                stored()
            }
        return DraftTemplates.relays(list.orEmpty(), emptyList())
    }

    /** Saves [template] as the draft [tag] and reports it. [replacing] is the version it takes the place of, on every relay that has it. */
    suspend fun save(
        ctx: Context,
        tag: String,
        template: EventTemplate<out Event>,
        relays: Set<NormalizedRelayUrl>,
        fields: Map<String, Any?> = emptyMap(),
        replacing: Saved? = null,
    ): Int {
        val targets = relays.ifEmpty { privateRelays(ctx) } + replacing?.seenOn.orEmpty()
        if (targets.isEmpty()) return Output.error("no_relays", "no private storage relays (kind 10013); pass --relay")
        val wrapped = DraftTemplates.wrap(tag, template, ctx.signer, after = replacing?.wrap?.createdAt)
        return RawEventSupport.publishAndEmit(
            ctx,
            wrapped.wrap,
            targets,
            mapOf("kind" to wrapped.wrap.kind, "draft_tag" to tag, "address" to wrapped.wrap.address().toValue(), "draft_kind" to wrapped.rumor.kind) + fields,
        )
    }

    /**
     * The account's drafts, or the one named [tag], from its private storage relays and its outbox
     * (or [relays]) plus the store. With [mustAsk], fails when no relay answered and the store has
     * none: "could not check" is not "there is none" to an edit.
     */
    suspend fun load(
        ctx: Context,
        relays: Set<NormalizedRelayUrl>,
        tag: String? = null,
        limit: Int? = null,
        mustAsk: Boolean = false,
    ): List<Saved> {
        val targets = relays.ifEmpty { privateRelays(ctx) + ctx.outboxRelays() }
        val filter =
            Filter(
                kinds = listOf(DraftWrapEvent.KIND),
                authors = listOf(ctx.identity.pubKeyHex),
                tags = tag?.let { mapOf("d" to listOf(it)) },
                limit = limit,
            )
        val result = if (targets.isEmpty()) null else ctx.drainResult(targets.associateWith { listOf(filter) })
        val served = result?.events.orEmpty().groupBy({ it.second.id }, { it.first })
        val wraps =
            ctx.store
                .query<Event>(filter)
                .filterIsInstance<DraftWrapEvent>()
                .filter { !it.isDeleted() && !it.isExpired() }
                .sortedByDescending { it.createdAt }
        if (wraps.isEmpty() && mustAsk && result?.anyRelayServed != true) {
            throw CliFailure("no_relays", "no relay answered when asked for the draft; nothing was changed")
        }
        return wraps.map { Saved(it, served[it.id].orEmpty().toSet(), decrypt(ctx, it)) }
    }

    private suspend fun decrypt(
        ctx: Context,
        wrap: DraftWrapEvent,
    ): Event? =
        try {
            wrap.decryptInnerEvent(ctx.signer)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("DraftCommands", "could not read draft ${wrap.dTag()}", e)
            null
        }

    private suspend fun one(
        ctx: Context,
        relays: Set<NormalizedRelayUrl>,
        tag: String,
    ): Saved = load(ctx, relays, tag).firstOrNull() ?: throw CliFailure("not_found", "no draft '$tag' (see `amy draft list`)")

    private suspend fun save(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val tag = args.flag("tag")?.trim()
        require("tag" !in args.booleans && tag != "") { "--tag needs a value" }
        val flags = NotePostFlags.parse(args)
        val delivery = NoteDelivery.parse(args, draftTag = tag ?: newTag())
        val text = ActionSupport.text(args, 0) ?: "".takeIf { !flags.attachments.isEmpty() } ?: return Output.error("bad_args", "draft save TEXT|- [--tag TAG]")
        if (text.isBlank() && flags.attachments.isEmpty()) return Output.error("bad_args", "draft text must not be blank")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val notes = OneShotNoteCache(NoteSupport.access(ctx))
            return delivery.send(ctx, notes, delivery.compose(ctx, notes, flags, text), flags.pow, relays)
        }
    }

    private suspend fun edit(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "draft edit TAG [TEXT|-] [composer flags]"
        val tag = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
        val flags = NotePostFlags.parse(args)
        if (flags.pow != null) return Output.error("bad_args", "a draft is not mined: pass --pow to `draft publish`")
        val typed = ActionSupport.text(args, 1)
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(2)
        if (typed != null && typed.isBlank() && flags.attachments.isEmpty()) return Output.error("bad_args", "draft text must not be blank")
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val draft = load(ctx, relays, tag, mustAsk = true).firstOrNull() ?: return Output.error("not_found", "no draft '$tag' (see `amy draft list`)")
            val rumor = draft.rumor ?: return Output.error("unreadable", "the draft '$tag' can't be decrypted")
            if (rumor.kind !in EDITABLE) {
                val how = if (rumor.kind == LongFormContentEvent.KIND) "`article draft --draft-tag $tag` edits it" else "only a note's draft is edited here"
                return Output.error("bad_args", "the draft '$tag' is of kind ${rumor.kind}: $how")
            }
            if (flags.pollOptions().isNotEmpty() && (rumor.kind !in POLLS + TextNoteEvent.KIND || rumor.tags.any { it.size > 1 && it[0] == "e" })) {
                return Output.error("bad_args", "only a note that answers nothing can be made a poll")
            }
            val delivery = NoteDelivery.of(NoteDelivery.modeOf(rumor), to = rumor.taggedUserIds())
            val notes = OneShotNoteCache(NoteSupport.access(ctx))
            // The same text through the same composer tells which of the draft's tags came from it.
            val before = if (rumor.content.isBlank()) emptyArray() else delivery.compose(ctx, notes, NotePostFlags.parse(Args(emptyArray())), rumor.content).tags
            val after = delivery.compose(ctx, notes, flags, typed ?: rumor.content)
            val tags = DraftTemplates.retagged(rumor, before, after.tags, after.content)
            val kind = if (after.kind in POLLS) after.kind else rumor.kind
            return save(ctx, tag, EventTemplate<Event>(TimeUtils.now(), kind, tags, after.content), relays, mapOf("content" to after.content, "sends" to delivery.mode.name.lowercase()), replacing = draft)
        }
    }

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val kinds = args.flag("kind")?.split(',')?.map { it.trim().toIntOrNull() ?: throw IllegalArgumentException("--kind expects a number, got '$it'") }
        val limit = args.intFlag("limit", 100)
        require(limit > 0) { "--limit must be > 0" }
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            // The kind is inside the encryption for a relay, so --kind narrows what came back.
            val drafts = load(ctx, relays, limit = limit).filter { kinds == null || it.rumor?.kind in kinds }
            Output.emit(
                mapOf(
                    "count" to drafts.size,
                    "drafts" to
                        drafts.map { draft ->
                            describe(draft) +
                                mapOf(
                                    "title" to (draft.rumor as? LongFormContentEvent)?.title(),
                                    "content" to draft.rumor?.content?.let { if (it.length > PREVIEW) it.take(PREVIEW) + "…" else it },
                                )
                        },
                ),
            )
            return 0
        }
    }

    private fun describe(draft: Saved): Map<String, Any?> =
        mapOf(
            "draft_tag" to draft.tag,
            "address" to draft.wrap.address().toValue(),
            "event_id" to draft.wrap.id,
            "updated_at" to draft.wrap.createdAt,
            "draft_kind" to draft.rumor?.kind,
            "readable" to (draft.rumor != null),
            "sends" to draft.mode?.name?.lowercase(),
        )

    private suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val tag = args.positionalOrNull(0) ?: return Output.error("bad_args", "draft show TAG")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val draft = one(ctx, relays, tag)
            val rumor = draft.rumor ?: return Output.error("unreadable", "the draft '$tag' can't be decrypted")
            val render = ProfileLoader.renderContext(NoteSupport.access(ctx), ProfileLoader.peopleIn(listOf(rumor)), fetchMissing = false, timeoutMs = 8_000)
            Output.emit(
                describe(draft) +
                    mapOf(
                        "content" to rumor.content,
                        "tags" to rumor.tags.map { it.toList() },
                        "note" to NoteSupport.render(rumor, render),
                    ),
            )
            return 0
        }
    }

    private suspend fun publish(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val tag = args.positionalOrNull(0) ?: return Output.error("bad_args", "draft publish TAG [--at WHEN] [--pow BITS]")
        val at = NoteDelivery.publishAt(args)
        val pow = NotePostFlags.parsePow(args)
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val draft = one(ctx, emptySet(), tag)
            val rumor = draft.rumor ?: return Output.error("unreadable", "the draft '$tag' can't be decrypted")
            if (rumor.kind !in PUBLISHABLE) return Output.error("bad_args", "a draft of kind ${rumor.kind} is sent by its own verb, not published")
            val delivery = NoteDelivery.of(NoteDelivery.modeOf(rumor), at)
            val notes = OneShotNoteCache(NoteSupport.access(ctx))
            // What it answers and quotes, so it is routed as when it was written.
            val linked =
                rumor.tags
                    .filter { it.size > 1 && it[0] in LINKS && it[1].length == 64 }
                    .map { it[1] }
                    .distinct()
            if (linked.isNotEmpty()) ctx.store.query<Event>(Filter(ids = linked)).forEach { notes.add(it) }
            // Without its host the planner would send a group's answer to our public outbox.
            if (!delivery.isPrivate) NoteSupport.requireGroupHost(notes, rumor, relays)?.let { return it }
            val template = EventTemplate<Event>(TimeUtils.now(), rumor.kind, DraftTemplates.withoutMarkers(rumor.tags), rumor.content)
            if (!delivery.isPrivate) NoteDelivery.refusePrivateCitations(ctx, template)
            return delivery.send(ctx, notes, template, pow, relays, mapOf("draft_tag" to tag)) { mapOf("draft_deleted" to remove(ctx, draft, emptySet())) }
        }
    }

    /** Takes [draft] off every relay it may be on; false when none of them took it. */
    private suspend fun remove(
        ctx: Context,
        draft: Saved,
        relays: Set<NormalizedRelayUrl>,
    ): Boolean {
        val targets = privateRelays(ctx) + draft.seenOn + relays
        val deleted = DraftTemplates.delete(draft.tag, ctx.signer, after = draft.wrap.createdAt)
        val emptied = ctx.publish(deleted.emptied, targets)
        val request = ctx.publish(deleted.request, targets)
        return (emptied.values + request.values).any { it.accepted }
    }

    private suspend fun delete(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val tags = args.positional.distinct()
        val all = args.bool("all")
        if (all && tags.isNotEmpty()) return Output.error("bad_args", "name the drafts or pass --all, not both")
        if (tags.isEmpty() && !all) return Output.error("bad_args", "draft delete TAG… --yes")
        val yes = args.bool("yes")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        if (!yes) return Output.error("bad_args", "this removes ${if (all) "every draft" else "${tags.size} draft${if (tags.size > 1) "s" else ""}"} for good; pass --yes")
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val drafts = if (all) load(ctx, relays, mustAsk = true) else tags.map { one(ctx, relays, it) }
            if (drafts.isEmpty()) return Output.error("no_change", "there are no drafts")
            val (gone, kept) = drafts.partition { remove(ctx, it, relays) }
            if (gone.isEmpty()) return Output.error("rejected", "no relay took the deletion of ${kept.joinToString { it.tag }}")
            Output.emit(mapOf("deleted" to gone.map { it.tag }, "count" to gone.size, "failed" to kept.map { it.tag }))
            return 0
        }
    }

    /** Drafts of plain text, which [edit] can write again. */
    private val EDITABLE = setOf(TextNoteEvent.KIND, CommentEvent.KIND, PollEvent.KIND, ZapPollEvent.KIND, PublicMessageEvent.KIND)
    private val POLLS = setOf(PollEvent.KIND, ZapPollEvent.KIND)
    private const val PREVIEW = 280
    private val LINKS = setOf("e", "E", "q")
}
