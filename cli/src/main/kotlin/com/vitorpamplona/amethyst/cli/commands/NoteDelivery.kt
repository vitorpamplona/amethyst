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
import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.actions.ReplyActions
import com.vitorpamplona.amethyst.commons.actions.notes.NotePostBuilder
import com.vitorpamplona.amethyst.commons.actions.notes.NotePostOptions
import com.vitorpamplona.amethyst.commons.actions.notes.PrivateNoteTemplates
import com.vitorpamplona.amethyst.commons.actions.notes.signTemplate
import com.vitorpamplona.amethyst.commons.defaults.DefaultNIP65RelaySet
import com.vitorpamplona.amethyst.commons.drafts.actions.DraftTemplates
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.nip17Dms.PrivateWraps
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.amethyst.commons.scheduledposts.ScheduledPostTemplates
import com.vitorpamplona.amethyst.commons.service.pow.PoWPolicy
import com.vitorpamplona.amethyst.commons.util.TimeExpression.Bias
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.tags.people.taggedUserIds
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip13Pow.pow
import com.vitorpamplona.quartz.nip17Dm.settings.DmRelayListEvent
import com.vitorpamplona.quartz.nip30CustomEmoji.CustomEmoji
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip92IMeta.IMetaTag
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/**
 * How a composed note leaves, as the composer's switches do: published, gift-wrapped to a few
 * people (`--private [--to USER,…]`), signed by a throwaway key (`--anonymous`), or signed now
 * and kept to publish later (`--at WHEN`). One at a time.
 */
class NoteDelivery private constructor(
    val mode: Mode,
    private val recipients: List<String>,
    private val publishAt: Long?,
    /** Set: the note is saved as this NIP-37 draft, which remembers how it is to be sent. */
    private val draftTag: String?,
    /** `--dry-run`: the event is printed, and neither sent nor kept. */
    val dryRun: Boolean = false,
    /** The event's time was given by hand, so mining must not move it. */
    private val dated: Boolean = false,
) {
    enum class Mode { PUBLIC, PRIVATE, ANONYMOUS, SCHEDULED }

    val isPrivate get() = mode == Mode.PRIVATE

    /** A key of its own for an anonymous post, used for its uploads too. */
    private val anonymousSigner by lazy { NostrSignerInternal(KeyPair()) }

    fun signer(ctx: Context): NostrSigner = if (mode == Mode.ANONYMOUS) anonymousSigner else ctx.signer

    /** Looks up everyone the flags name, before an editor opens: a wrong name then costs no text. */
    suspend fun lookUp(
        ctx: Context,
        notes: OneShotNoteCache,
        flags: NotePostFlags,
    ) {
        resolve(ctx, notes, recipients)
        flags.applyTo(NotePostOptions(""), ctx, notes)
    }

    /** An upload can't be taken back, so a dry run refuses files. */
    private suspend fun upload(
        ctx: Context,
        flags: NotePostFlags,
    ): NoteAttachments.Uploaded {
        if (dryRun && !flags.attachments.isEmpty()) throw BadArgs("--dry-run doesn't go with --attach: the files would be uploaded")
        return flags.attachments.upload(ctx, signer(ctx))
    }

    /**
     * The template of [text] with its [flags] over [base] ([NotePostOptions.message] is ignored):
     * attachments uploaded first, then the text (turned into the final message by [wrap]) through
     * the composer's builder.
     */
    suspend fun compose(
        ctx: Context,
        notes: OneShotNoteCache,
        flags: NotePostFlags,
        text: String,
        base: NotePostOptions = NotePostOptions(""),
        wrap: (String) -> String = { it },
    ): EventTemplate<out Event> {
        val people = resolve(ctx, notes, recipients)
        val audience: List<User>? =
            // Naming who reads a private reply replaces the thread's people.
            (flags.audience(ctx, notes, base.audience.takeIf { people.isEmpty() }).orEmpty() + people)
                .distinct()
                .ifEmpty { null }
        val to = audience.orEmpty().mapTo(mutableSetOf()) { it.pubkeyHex } - ctx.identity.pubKeyHex
        // Before the upload: the files of a note that can't be sent would stay on the server.
        if (isPrivate) require(to.isNotEmpty()) { "a private note needs someone to read it: pass --to USER[,USER]" }
        val uploaded = upload(ctx, flags)
        val message = wrap(uploaded.appendTo(text.trim())).trim()
        notes.loadMentions(message)
        flags.pollOptions().forEach { notes.loadMentions(it) }

        val options =
            flags.applyTo(
                base.copy(message = message, audience = audience, attachments = base.attachments + uploaded.imetas, privateNote = isPrivate),
                ctx,
                notes,
            )
        val emojis = flags.emojiResolver(ctx, listOf(message) + flags.pollOptions())
        val template =
            if (options.replyingTo != null) {
                ReplyActions.replyTemplate(options, ctx.signer, notes.cache, emojis)
            } else {
                NotePostBuilder(notes.cache, emojiTags = emojis).build(options) ?: throw IllegalArgumentException("nothing to post")
            }
        if (!isPrivate) {
            refusePrivateCitations(ctx, template)
            return template
        }
        require(template.kind == TextNoteEvent.KIND) { "a kind ${template.kind} can't be sent privately: only a text note can" }
        return PrivateNoteTemplates.onlyTo(template, to)
    }

    /** Builds an event that is not a note: the text already tagged, and the files the text links. */
    fun interface Builder {
        suspend fun build(
            ctx: Context,
            notes: OneShotNoteCache,
            flags: NotePostFlags,
            tagged: OneShotNoteCache.Tagged,
            uploaded: List<IMetaTag>,
        ): EventTemplate<out Event>
    }

    /** [compose] for what isn't a note: [build] over the uploaded and tagged [text]. */
    suspend fun compose(
        ctx: Context,
        notes: OneShotNoteCache,
        flags: NotePostFlags,
        text: String,
        build: Builder,
    ): EventTemplate<out Event> {
        val uploaded = upload(ctx, flags)
        val tagged = notes.tag(uploaded.appendTo(text.trim()))
        return flags.finish(build.build(ctx, notes, flags, tagged, uploaded.imetas)).also { refusePrivateCitations(ctx, it) }
    }

    /**
     * Signs [template] and sends it this way, then reports it with [fields]. [pow] overrides the
     * account's proof-of-work settings; a `--pow-timeout` that runs out sends nothing and exits 124.
     * [after] runs once it is out (or parked), and adds to the report.
     */
    suspend fun send(
        ctx: Context,
        notes: OneShotNoteCache,
        template: EventTemplate<out Event>,
        pow: NotePostFlags.Pow?,
        extraRelays: Set<NormalizedRelayUrl>,
        fields: Map<String, Any?> = emptyMap(),
        after: suspend () -> Map<String, Any?> = { emptyMap() },
    ): Int {
        if (draftTag != null) {
            val marked =
                when (mode) {
                    Mode.PRIVATE -> DraftTemplates.marked(template, DraftTemplates.PRIVATE_NOTE_TAG)
                    Mode.ANONYMOUS -> DraftTemplates.marked(template, DraftTemplates.ANONYMOUS_POST_TAG)
                    else -> template
                }
            return DraftCommands.save(ctx, draftTag, marked, extraRelays, fields + mapOf("content" to template.content, "sends" to mode.name.lowercase()))
        }
        return when (mode) {
            Mode.PUBLIC -> publish(ctx, notes, template, pow, extraRelays, fields, after)
            Mode.ANONYMOUS -> publish(ctx, notes, NoteSupport.planner(ctx, notes, everywhere = false).anonymous(template, Context.fallbackRelays(DefaultNIP65RelaySet)), pow, extraRelays, fields + mapOf("anonymous" to true, "pubkey" to anonymousSigner.pubKey), after)
            Mode.PRIVATE -> wrap(ctx, notes, template, fields, after)
            Mode.SCHEDULED -> schedule(ctx, notes, template, pow, extraRelays, fields, after)
        }
    }

    private class Mined(
        val event: Event,
        val millis: Long?,
        val target: Int?,
    )

    private suspend fun sign(
        ctx: Context,
        template: EventTemplate<out Event>,
        pow: NotePostFlags.Pow?,
    ): Mined? {
        val base = signer(ctx)
        val miner =
            if (mode == Mode.ANONYMOUS) {
                // The account's settings say how the account posts; an anonymous post follows only --pow.
                val bits = PoWPolicy.anonymousDifficulty(template.kind, pow?.target)
                if (bits == null) base else NotePostFlags.powSigner(base, pow, template.kind, keepCreatedAt = dated)
            } else {
                val account = ctx.account()
                NotePostFlags.powSigner(base, pow, template.kind, keepCreatedAt = dated || mode == Mode.SCHEDULED) { account.powDifficultyFor(template.kind) }
            }
        if (miner === base) return Mined(base.signTemplate(template), null, pow?.target)
        val startedAt = System.nanoTime()
        return try {
            val signed = withContext(Dispatchers.Default) { miner.signTemplate(template) }
            val millis = (System.nanoTime() - startedAt) / 1_000_000
            System.err.println("mined in ${millis}ms")
            Mined(signed, millis, pow?.target ?: signed.pow())
        } catch (e: CancellationException) {
            Output.error("timeout", "pow: did not reach ${pow?.target} bits within ${pow?.timeoutSec}s; nothing was published")
            null
        }
    }

    /** What every way of sending reports about the event. */
    private fun describe(
        mined: Mined,
        fields: Map<String, Any?>,
    ): Map<String, Any?> =
        mapOf(
            "event_id" to mined.event.id,
            "kind" to mined.event.kind,
            "created_at" to mined.event.createdAt,
            "content" to mined.event.content,
            "tags" to mined.event.tags.map { it.toList() },
            "pow" to if (mined.millis != null) mined.event.pow() else null,
            "pow_target" to mined.target,
            "pow_millis" to mined.millis,
        ) + fields

    private suspend fun route(
        ctx: Context,
        notes: OneShotNoteCache,
        event: Event,
    ): Set<NormalizedRelayUrl> {
        notes.addUsers(event.taggedUserIds(), fetchMissing = true)
        val mine = notes.addMine(event) ?: throw CliFailure("runtime", "could not cache ${event.id}")
        val planned = NoteSupport.route(ctx, notes) { it.computeRelayListToBroadcast(mine) }
        // The planner knows no outbox for a throwaway key: it goes where our own posts go.
        return if (mode == Mode.ANONYMOUS && notes.cache.relayGroupHostsFor(event).isEmpty()) planned + ctx.outboxRelays() else planned
    }

    private suspend fun publish(
        ctx: Context,
        notes: OneShotNoteCache,
        template: EventTemplate<out Event>,
        pow: NotePostFlags.Pow?,
        extraRelays: Set<NormalizedRelayUrl>,
        fields: Map<String, Any?>,
        after: suspend () -> Map<String, Any?>,
    ): Int {
        val mined = sign(ctx, template, pow) ?: return 124
        return NoteOutput.send(ctx, mined.event, route(ctx, notes, mined.event) + extraRelays, dryRun, describe(mined, fields), after)
    }

    private suspend fun schedule(
        ctx: Context,
        notes: OneShotNoteCache,
        template: EventTemplate<out Event>,
        pow: NotePostFlags.Pow?,
        extraRelays: Set<NormalizedRelayUrl>,
        fields: Map<String, Any?>,
        after: suspend () -> Map<String, Any?>,
    ): Int {
        val at = checkNotNull(publishAt)
        val mined = sign(ctx, ScheduledPostTemplates.restamp(template, at), pow) ?: return 124
        val relays = route(ctx, notes, mined.event) + extraRelays
        if (relays.isEmpty()) return RawEventSupport.noRelays()
        val post = ScheduledPostTemplates.post(mined.event, relays, emptyList(), at)
        ScheduledCommands.save(ctx.dataDir, post)
        Output.emit(describe(mined, fields) + mapOf("scheduled_id" to post.id, "publish_at" to at, "relays" to post.relayUrls, "published" to false) + after())
        return 0
    }

    private suspend fun wrap(
        ctx: Context,
        notes: OneShotNoteCache,
        template: EventTemplate<out Event>,
        fields: Map<String, Any?>,
        after: suspend () -> Map<String, Any?>,
    ): Int {
        val to =
            template.tags
                .filter { it.size > 1 && it[0] == "p" }
                .map { it[1] }
                .distinct()
        addDmInboxes(ctx, notes, to + ctx.identity.pubKeyHex)
        val planner = NoteSupport.planner(ctx, notes, everywhere = false)
        val wrapped = PrivateWraps.signAndWrap(template, to, ctx.signer)
        // Everyone must be reachable before anything goes out.
        val routed = wrapped.wraps.map { it to planner.computeRelayListToBroadcast(it) }
        routed.firstOrNull { (wrap, relays) -> relays.isEmpty() && wrap.recipientPubKey() in to }?.let { (wrap, _) ->
            return Output.error("no_dm_relays", "no DM relays known for ${wrap.recipientPubKey()}; nothing was sent")
        }
        // Together, so the note waits for its slowest inbox once, not for each in turn.
        val results = coroutineScope { routed.map { (wrap, relays) -> async { wrap to ctx.publish(wrap, relays) } }.awaitAll() }
        val delivered = results.associate { (wrap, ack) -> wrap.recipientPubKey().orEmpty() to ack.values.any { it.accepted } }
        // Our own copy is no delivery. `rejected` when a relay refused it, `timeout` when none answered.
        DmCommands
            .Delivery(mapOf("event_id" to wrapped.msg.id), results.filter { (wrap, _) -> wrap.recipientPubKey() in to }.map { it.second })
            .guard()
            ?.let { return it }
        Output.emit(
            describe(Mined(wrapped.msg, null, null), fields) +
                mapOf(
                    "private" to true,
                    "recipients" to to.map { mapOf("pubkey" to it, "accepted" to (delivered[it] == true)) },
                    "wraps" to wrapped.wraps.map { it.id },
                ) + after(),
        )
        return 0
    }

    companion object {
        const val USAGE = "[--private [--to USER,…] | --anonymous | --at WHEN] [--draft [--draft-tag TAG]] [--dry-run]"

        /** [draftTag]: a verb that always saves a draft names it; the others read `--draft`. */
        fun parse(
            args: Args,
            draftTag: String? = null,
        ): NoteDelivery {
            val private = args.bool("private")
            val to = args.listFlag("to")
            val anonymous = args.bool("anonymous")
            val at = publishAt(args)
            val draft = draftTag ?: draftFlag(args)
            require(listOf(private, anonymous, at != null).count { it } <= 1) { "--private, --anonymous and --at don't go together" }
            require(to.isEmpty() || private) { "--to goes with --private" }
            // A gift wrap goes to each reader's own inbox and is mined by the Messages setting, if at all.
            require(!private || draft != null || args.listFlag("relay").isEmpty()) { "--relay doesn't go with --private: each copy goes to its reader's inbox relays" }
            require(!private || args.flag("pow") == null) { "--pow doesn't go with --private" }
            require(at == null || draft == null) { "a draft is not scheduled: pass --at to `draft publish`" }
            val dryRun = args.bool("dry-run")
            require(!dryRun || (!private && at == null && draft == null)) { "--dry-run shows what a post would publish: it doesn't go with --private, --at or --draft" }
            val dated = args.flag("created-at") != null
            require(!dated || (at == null && draft == null)) { "--created-at doesn't go with --at or --draft: the note is dated when it goes out" }
            val mode =
                when {
                    private -> Mode.PRIVATE
                    anonymous -> Mode.ANONYMOUS
                    at != null -> Mode.SCHEDULED
                    else -> Mode.PUBLIC
                }
            return NoteDelivery(mode, to, at, draft, dryRun, dated)
        }

        private fun draftFlag(args: Args): String? {
            val wanted = args.bool("draft")
            val tag = args.flag("draft-tag")?.trim()
            require(tag != "") { "--draft-tag needs a value" }
            require(wanted || tag == null) { "--draft-tag goes with --draft" }
            return if (wanted) tag ?: DraftCommands.newTag() else null
        }

        /** `--at WHEN` (a date alone is the start of that day), or null; a time already past is bad_args. */
        fun publishAt(args: Args): Long? {
            val at = args.timeFlag("at", Bias.FUTURE) ?: return null
            require(at > TimeUtils.now()) { "--at must be in the future" }
            return at
        }

        /** How a saved [draft] is to be sent. */
        fun modeOf(draft: Event): Mode =
            when {
                DraftTemplates.isPrivateNote(draft) -> Mode.PRIVATE
                DraftTemplates.isAnonymousPost(draft) -> Mode.ANONYMOUS
                else -> Mode.PUBLIC
            }

        /** [mode], or later when [at] is set. */
        fun of(
            mode: Mode,
            at: Long? = null,
            to: List<HexKey> = emptyList(),
        ): NoteDelivery {
            require(at == null || mode == Mode.PUBLIC) { "--at is for public posts" }
            return NoteDelivery(if (at != null) Mode.SCHEDULED else mode, if (mode == Mode.PRIVATE) to else emptyList(), at, null)
        }

        /**
         * [template] signed (mined first, by `--pow` or the account's settings) and sent where the
         * app sends it, for the verbs that report their own [fields] rather than the whole event.
         */
        suspend fun publishLikeTheApp(
            ctx: Context,
            notes: OneShotNoteCache,
            template: EventTemplate<out Event>,
            pow: NotePostFlags.Pow?,
            extraRelays: Set<NormalizedRelayUrl>,
            /** Its time was given by hand, so mining must not move it. */
            dated: Boolean = false,
            fields: (Event) -> Map<String, Any?>,
        ): Int {
            val delivery = NoteDelivery(Mode.PUBLIC, emptyList(), null, null, dated = dated)
            refusePrivateCitations(ctx, template)
            val mined = delivery.sign(ctx, template, pow) ?: return 124
            val targets = delivery.route(ctx, notes, mined.event) + extraRelays
            if (targets.isEmpty()) return RawEventSupport.noRelays()
            val work = if (mined.millis != null) mapOf("pow" to mined.event.pow(), "pow_target" to mined.target, "pow_millis" to mined.millis) else emptyMap()
            return RawEventSupport.publishAndEmit(ctx, mined.event, targets, mapOf("kind" to mined.event.kind) + fields(mined.event) + work)
        }

        /** [users] as typed, resolved and loaded with what routing and hints need. */
        suspend fun resolve(
            ctx: Context,
            notes: OneShotNoteCache,
            users: List<String>,
        ): List<User> {
            if (users.isEmpty()) return emptyList()
            val keys = users.map { ctx.requireUserHex(it) }.distinct()
            notes.addUsers(keys, fetchMissing = true)
            return keys.map { notes.user(it) }
        }

        /** The DM relay lists of [people] (kind 10050, else their NIP-65 list), fetched for whoever the store has neither of. */
        suspend fun addDmInboxes(
            ctx: Context,
            notes: OneShotNoteCache,
            people: Collection<HexKey>,
        ) {
            notes.addUsers(people)
            val unknown = people.filter { notes.user(it).dmInboxRelayList() == null }
            if (unknown.isEmpty()) return
            val filter = Filter(authors = unknown, kinds = listOf(DmRelayListEvent.KIND, AdvertisedRelayListEvent.KIND))
            ctx.drain(ctx.bootstrapRelays().associateWith { listOf(filter) })
            notes.addUsers(unknown)
        }

        /** The codes of [texts] that need the account's emoji packs. */
        fun emojiCodes(texts: List<String>): Set<String> = texts.flatMapTo(mutableSetOf()) { CustomEmoji.findAllEmojiCodes(it) }

        /** A note held only privately (a rumor: no signature) must never be named by a public event, as the app refuses. */
        suspend fun refusePrivateCitations(
            ctx: Context,
            template: EventTemplate<out Event>,
        ) {
            PrivateNotes.refuseCitations(ctx, template.tags, template.content)
        }
    }
}
