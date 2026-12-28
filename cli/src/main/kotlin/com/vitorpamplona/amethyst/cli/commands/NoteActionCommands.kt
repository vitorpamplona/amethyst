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
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.actions.ReplyActions
import com.vitorpamplona.amethyst.commons.actions.notes.NotePostBuilder
import com.vitorpamplona.amethyst.commons.actions.notes.NotePostOptions
import com.vitorpamplona.amethyst.commons.actions.notes.ReplyForm
import com.vitorpamplona.amethyst.commons.actions.notes.signTemplate
import com.vitorpamplona.amethyst.commons.model.BroadcastRelayPlanner
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzRelayDialect
import com.vitorpamplona.amethyst.commons.model.composer.EditorTemplate
import com.vitorpamplona.amethyst.commons.model.composer.quoteMessage
import com.vitorpamplona.amethyst.commons.model.nip18Reposts.RepostAction
import com.vitorpamplona.amethyst.commons.model.nip25Reactions.ReactionAction
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.GroupHostKinds
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventLocator
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventRef
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.tags.people.taggedUserIds
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip17Dm.NIP17Factory
import com.vitorpamplona.quartz.nip17Dm.base.NIP17Group
import com.vitorpamplona.quartz.nip18Reposts.GenericRepostEvent
import com.vitorpamplona.quartz.nip18Reposts.RepostEvent
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip29RelayGroups.groupId
import com.vitorpamplona.quartz.nip29RelayGroups.isGroupScoped
import kotlin.coroutines.cancellation.CancellationException

/**
 * `amy notes reply|quote|react|repost EVENT …` — the interactions on an existing
 * event. Each one locates the target (cache-first, `--refresh` to re-drain), loads it
 * into a [OneShotNoteCache] and then runs the app's own code end to end: replies and
 * quotes are built by the composer's [NotePostBuilder] (through [ReplyActions] for a
 * reply), reactions and reposts by [ReactionAction] / [RepostAction] with the app's
 * dedupe rules, `--pow` follows the app's PoW policy, and the event is routed by
 * [BroadcastRelayPlanner] with the same call the app makes for that action.
 */
object NoteActionCommands {
    /** NIP-10 kind:1 reply to a kind:1, NIP-22 kind:1111 comment on anything else. */
    suspend fun reply(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, booleanFlags = setOf("edit"))
        val usage = "notes reply EVENT [TEXT…|-] [--file PATH|--edit] [--as comment|reply] [--dry-run] ${NotePostFlags.USAGE.replace(" [--poll-option TEXT|…] [--poll-closes WHEN] [--poll-multi]", "")}"
        val ref = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
        val textArg = TextArg.words(args, 1)
        var text = ""
        // The composer offers no poll on a reply.
        val flags = NotePostFlags.parse(args, allowPoll = false)
        val edit = args.bool("edit")
        val dryRun = args.bool("dry-run")
        val form =
            when (val asked = args.flag("as")) {
                null -> ReplyForm.AUTO
                "comment" -> ReplyForm.COMMENT
                "reply" -> ReplyForm.REPLY
                else -> throw BadArgs("--as takes comment (kind 1111) or reply (kind 1), not '$asked'")
            }
        // The composer publishes with signAndComputeBroadcast: routed as the new note.
        return interact(
            dataDir,
            args,
            ref,
            readText = {
                if (edit) {
                    EditorCompose.check(textArg)
                } else {
                    text = textArg.orStdin("reply text")
                    if (text.isBlank()) throw BadArgs("reply text must not be blank")
                }
            },
            dryRun = dryRun,
            around = { ctx, notes, target, finish ->
                val parent = target.event
                if (form == ReplyForm.REPLY && parent !is TextNoteEvent) throw BadArgs("--as reply answers a kind 1 only: this is a kind ${parent?.kind}, which takes a comment")
                if (edit) {
                    // What the flags name is looked up before the editor opens, so a wrong name costs no text.
                    flags.applyTo(NotePostOptions(""), ctx, notes)
                    EditorCompose.compose(replyPage(parent), EditorTemplate::read, keep = dryRun) { written ->
                        text = written
                        finish()
                    }
                } else {
                    finish()
                }
            },
            build = { ctx, notes, target, _, seenOn ->
                notes.loadMentions(text)
                // Every author up the chain is notified: their notes must be loaded to be known.
                notes.loadReplyChain(target, seenOn)
                val options = flags.applyTo(ReplyActions.replyOptions(target, text, notes.cache), ctx, notes).copy(replyForm = form)
                ReplyActions.reply(options, flags.signer(ctx.signer, TextNoteEvent.KIND, setOf(TextNoteEvent.KIND, CommentEvent.KIND)), notes.cache, flags::emojiTags)
            },
            route = { planner, _, _, mine -> planner.computeRelayListToBroadcast(mine) },
        )
    }

    /** The page a reply is written on, over the text it answers. */
    private fun replyPage(parent: Event?): String = EditorTemplate.page("Write your reply above this line and save. Leave it empty to post nothing.\n\nYou are answering:\n" + parent?.content.orEmpty())

    /** NIP-18 quote: a new kind:1 embedding `nostr:nevent…` with a `q` tag. */
    suspend fun quote(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positionalOrNull(0) ?: return Output.error("bad_args", "notes quote EVENT [TEXT…|-] [--file PATH] [--dry-run] ${NotePostFlags.USAGE}")
        val textArg = TextArg.words(args, 1)
        var text = ""
        val flags = NotePostFlags.parse(args)
        val dryRun = args.bool("dry-run")
        return interact(
            dataDir,
            args,
            ref,
            readText = { text = textArg.orNull().orEmpty() },
            dryRun = dryRun,
            // Exactly the app's quote: the composer's pre-filled text and zap splits, posted as a note.
            build = { ctx, notes, target, _, _ ->
                val message = quoteMessage(text, target).trim()
                notes.loadMentions(message)
                flags.pollOptions().forEach { notes.loadMentions(it) }
                val me = notes.user(ctx.identity.pubKeyHex)
                val base = NotePostOptions(message, zapSplits = NotePostBuilder.quoteZapSplits(target.author, me))
                val options = flags.applyTo(base, ctx, notes)
                val template = NotePostBuilder(notes.cache, emojiTags = flags::emojiTags).build(options) ?: throw IllegalArgumentException("nothing to post")
                flags.signer(ctx.signer, template.kind).signTemplate(template)
            },
            route = { planner, _, _, mine -> planner.computeRelayListToBroadcast(mine) },
            scopesToGroup = false,
        )
    }

    /**
     * NIP-25 reaction. `--content` defaults to `+` (a like); `-` is a dislike; any emoji works.
     * As in the app ([ReactionAction.reactTo] over the note): a reaction we already sent is not
     * sent again, and one to a private note or a NIP-17 group message is gift-wrapped to its
     * participants instead of published.
     */
    suspend fun react(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positionalOrNull(0) ?: return Output.error("bad_args", "notes react EVENT [--content +|-|EMOJI] [--pow BITS [--pow-timeout SECS]]")
        val content = args.flag("content") ?: args.positionalOrNull(1) ?: "+"
        if (content.isEmpty()) return Output.error("bad_args", "--content must not be empty")
        val pow = NotePostFlags.parsePow(args)
        // Account.reactTo publishes through sendAutomatic: routed as the event itself.
        return interact(
            dataDir,
            args,
            ref,
            preflight = { ctx, notes, target, hint, seenOn ->
                val me = notes.user(ctx.identity.pubKeyHex)
                val isPrivate = hint.event is NIP17Group || hint.event.sig.isEmpty()
                // A private note's id must never be asked of a relay: its reactions are in the store or nowhere.
                val askRelays = if (isPrivate) emptySet() else seenOn + NoteSupport.route(ctx, notes) { it.computeMyReactionToNote(target, hint.event) }
                notes.loadInteractionsOf(me.pubkeyHex, target, listOf(ReactionEvent.KIND), askRelays)
                val existing = target.allReactionsOfContentByAuthor(me, content).firstOrNull()
                if (existing != null) {
                    Output.emit(mapOf("already_reacted" to true, "event_id" to existing.idHex, "content" to content))
                    0
                } else if (isPrivate) {
                    // Gift wraps go to their recipients' DM relays, never "everywhere".
                    reactPrivately(ctx, notes, NoteSupport.planner(ctx, notes, everywhere = false), hint, content)
                } else {
                    null
                }
            },
            build = { ctx, _, _, hint, _ -> ReactionAction.reactTo(hint, content, NotePostFlags.powSigner(ctx.signer, pow, ReactionEvent.KIND)) },
            route = { planner, _, signed, _ -> planner.computeRelayListToBroadcast(signed) },
        )
    }

    /** NIP-18 repost: kind:6 for a kind:1, kind:16 (generic repost) for any other kind. */
    suspend fun repost(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positionalOrNull(0) ?: return Output.error("bad_args", "notes repost EVENT [--pow BITS [--pow-timeout SECS]]")
        val pow = NotePostFlags.parsePow(args)
        // Account.boost publishes to computeMyReactionToNote.
        return interact(
            dataDir,
            args,
            ref,
            preflight = { ctx, notes, target, hint, seenOn ->
                // The app neither offers nor sends a repost a group's host refuses (Buzz takes no
                // kind 6/16): the same rule, after reading the hosts' NIP-11, which is all amy knows
                // of their dialect.
                if (hint.event.isGroupScoped()) {
                    notes.cache.relayGroupHostsFor(hint.event).ifEmpty { target.relays.toSet() }.forEach { host ->
                        if (!BuzzRelayDialect.isBuzz(host)) BuzzRelayDialect.looksLikeBuzzRelay(host, ctx.relayInfo(host))
                    }
                    if (!NoteSupport.planner(ctx, notes, everywhere = false).canRepost(target)) {
                        val kind = GroupHostKinds.repostKindFor(hint.event.kind)
                        return@interact Output.error("unsupported", "event ${hint.event.id} is in NIP-29 group '${hint.event.groupId()}', whose relay does not accept reposts (kind $kind); nothing was published")
                    }
                }
                val kinds = listOf(RepostEvent.KIND, GenericRepostEvent.KIND)
                notes.loadInteractionsOf(ctx.identity.pubKeyHex, target, kinds, seenOn + NoteSupport.route(ctx, notes) { it.computeMyReactionToNote(target, hint.event) })
                if (target.hasBoostedInTheLast5Minutes(ctx.identity.pubKeyHex)) {
                    Output.emit(mapOf("already_reposted" to true, "target" to target.idHex))
                    0
                } else {
                    null
                }
            },
            build = { ctx, _, target, _, _ ->
                val kinds = setOf(RepostEvent.KIND, GenericRepostEvent.KIND)
                RepostAction.repost(target, NotePostFlags.powSigner(ctx.signer, pow, RepostEvent.KIND, kinds))
                    ?: throw IllegalArgumentException("event ${target.idHex} can't be reposted (a private note, or reposted in the last 5 minutes)")
            },
            // A repost of a NIP-29 group's message stays in the group: [RepostAction] copies its `h`
            // tag and the planner routes it to the group's host alone, as the app does.
            route = { planner, target, signed, _ -> planner.computeMyReactionToNote(target, signed) },
        )
    }

    /** The app's gift-wrapped reaction (ReactionAction's private path), each wrap to its recipient's DM relays. */
    private suspend fun reactPrivately(
        ctx: Context,
        notes: OneShotNoteCache,
        planner: BroadcastRelayPlanner,
        hint: EventHintBundle<Event>,
        content: String,
    ): Int {
        var result: NIP17Factory.Result? = null
        ReactionAction.reactToWithGroupSupport(hint, content, ctx.signer, onPublic = {}, onPrivate = { result = it })
        val wrapped = result ?: return Output.error("runtime", "could not wrap the reaction")
        notes.addUsers(wrapped.wraps.mapNotNull { it.recipientPubKey() }, fetchMissing = true)
        val acks = wrapped.wraps.map { wrap -> ctx.publish(wrap, planner.computeRelayListToBroadcast(wrap)) }
        Output.emit(
            mapOf(
                "event_id" to wrapped.msg.id,
                "kind" to wrapped.msg.kind,
                "content" to wrapped.msg.content,
                "private" to true,
                "wraps" to wrapped.wraps.map { it.id },
                "accepted" to acks.any { ack -> ack.isEmpty() || ack.values.any { it.accepted } },
            ),
        )
        return 0
    }

    private suspend fun interact(
        dataDir: DataDir,
        args: Args,
        refInput: String,
        build: suspend (Context, OneShotNoteCache, target: Note, hint: EventHintBundle<Event>, seenOn: Set<NormalizedRelayUrl>) -> Event,
        route: (BroadcastRelayPlanner, target: Note, signed: Event, mine: Note) -> Set<NormalizedRelayUrl>,
        /** Reads the text of the note, which may wait for stdin: after every argument was checked. */
        readText: () -> Unit = {},
        /** Whether the event built stays in the target's NIP-29 group (it copies the `h` tag). A quote does not. */
        scopesToGroup: Boolean = true,
        dryRun: Boolean = false,
        /** Runs before [build]; a non-null exit code ends the verb there (it already reported). */
        preflight: (suspend (Context, OneShotNoteCache, Note, EventHintBundle<Event>, Set<NormalizedRelayUrl>) -> Int?)? = null,
        /** Runs once all there is to look up was found, and calls the last argument to build and send. */
        around: suspend (Context, OneShotNoteCache, Note, finish: suspend () -> Int) -> Int = { _, _, _, finish -> finish() },
    ): Int {
        val extraRelays = RawEventSupport.relayFlag(args)
        val refresh = args.bool("refresh")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        val ref = EventRef.parse(refInput)
        readText()

        Context.open(dataDir).use { ctx ->
            if (!ctx.signer.isWriteable()) return Output.error("read_only", "this account can't sign (npub-only login)")
            ctx.prepare()
            val access = NoteSupport.access(ctx)
            val target =
                EventLocator.locate(access, ref, refresh, timeoutMs)
                    ?: return Output.error("not_found", "event not found: $refInput")

            val notes = OneShotNoteCache(access, timeoutMs)
            val targetNote =
                notes.add(target.event, target.seenOn)
                    ?: return Output.error("not_found", "event not found: $refInput")
            if (!scopesToGroup && target.event.isGroupScoped()) {
                return Output.error("bad_args", "event ${target.event.id} is NIP-29 group content; this would publish it outside its group")
            }
            NoteSupport.requireGroupHost(notes, target.event, extraRelays)?.let { return it }

            // Everyone the app would notify must be reachable: the target's author and the people
            // it addresses, also asking where the target was seen (its author's list is likely
            // there). Before building, so the tags carry the hints the app's would.
            notes.addUsers(NoteSupport.addressedPeople(target.event), fetchMissing = true, alsoAsk = target.seenOn)

            // The same hint the app writes: the relay it saw the note on, and its author's home relay.
            val hint = targetNote.toEventHint<Event>() ?: EventHintBundle(target.event, target.seenOn.firstOrNull())
            preflight?.let { check -> check(ctx, notes, targetNote, hint, target.seenOn)?.let { return it } }
            return around(ctx, notes, targetNote) {
                val signed =
                    try {
                        build(ctx, notes, targetNote, hint, target.seenOn)
                    } catch (e: CancellationException) {
                        Output.error("timeout", "pow: the proof of work was not reached within --pow-timeout; nothing was published")
                        return@around 124
                    }
                // People only our event adds (mentions in the text were loaded while tagging).
                notes.addUsers(signed.taggedUserIds(), fetchMissing = true, alsoAsk = target.seenOn)
                val mine = notes.addMine(signed) ?: return@around Output.error("runtime", "could not cache ${signed.id}")
                NoteOutput.send(
                    ctx,
                    signed,
                    NoteSupport.route(ctx, notes) { planner -> route(planner, targetNote, signed, mine) } + extraRelays,
                    dryRun,
                    mapOf(
                        "event_id" to signed.id,
                        "kind" to signed.kind,
                        "created_at" to signed.createdAt,
                        "content" to signed.content,
                        "tags" to signed.tags.map { it.toList() },
                        "target" to NoteSupport.targetFields(target),
                    ),
                )
            }
        }
    }
}
