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
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.lnurlTransport
import com.vitorpamplona.amethyst.commons.actions.ReplyActions
import com.vitorpamplona.amethyst.commons.actions.notes.NotePostBuilder
import com.vitorpamplona.amethyst.commons.actions.notes.NotePostOptions
import com.vitorpamplona.amethyst.commons.actions.notes.ReplyForm
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.privateDeletion
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzRelayDialect
import com.vitorpamplona.amethyst.commons.model.composer.EditorTemplate
import com.vitorpamplona.amethyst.commons.model.composer.quoteMessage
import com.vitorpamplona.amethyst.commons.model.nip18Reposts.RepostAction
import com.vitorpamplona.amethyst.commons.model.nip25Reactions.ReactionAction
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.GroupHostKinds
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventRef
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.InteractionsLoader
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.LocatedEvent
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.NotificationsLoader
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotRelayAccess
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.ProfileLoader
import com.vitorpamplona.amethyst.commons.rendering.RenderSupport
import com.vitorpamplona.amethyst.commons.rendering.json.JsonEventFormatter
import com.vitorpamplona.amethyst.commons.service.lnurl.HttpLnurlEndpointResolver
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.tags.people.taggedUserIds
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip17Dm.NIP17Factory
import com.vitorpamplona.quartz.nip17Dm.base.NIP17Group
import com.vitorpamplona.quartz.nip18Reposts.GenericRepostEvent
import com.vitorpamplona.quartz.nip18Reposts.RepostEvent
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip29RelayGroups.groupId
import com.vitorpamplona.quartz.nip29RelayGroups.isGroupScoped
import com.vitorpamplona.quartz.nip30CustomEmoji.CustomEmoji
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.coroutines.cancellation.CancellationException

/**
 * `amy notes reply|quote|fork|react|unreact|repost|unrepost|broadcast|interactions EVENT …`: the
 * interactions on an existing event. Each one locates the target (cache-first, `--refresh` to
 * re-drain), loads it into a [OneShotNoteCache] and then runs the app's own code end to end:
 * replies, quotes and forks are composed and sent by [NoteDelivery] (the composer's builder),
 * reactions and reposts by [ReactionAction] / [RepostAction] with the app's dedupe rules and
 * proof-of-work settings, and each event is routed by the app's planner with the same call the
 * app makes for that action.
 */
object NoteActionCommands {
    const val REPLY_USAGE = "notes reply EVENT [TEXT…|-] [--file PATH|--edit] [--as comment|reply] ${NotePostFlags.POST_USAGE} ${NoteDelivery.USAGE} [--relay URL …]"
    const val QUOTE_USAGE = "notes quote EVENT [TEXT…|-] [--file PATH] ${NotePostFlags.USAGE} ${NoteDelivery.USAGE} [--relay URL …]"
    const val FORK_USAGE = "notes fork EVENT [TEXT…|-] [--file PATH] ${NotePostFlags.POST_USAGE} ${NoteDelivery.USAGE} [--relay URL …]"

    /** The event a verb acts on, loaded with what routing and hints need. */
    private class Target(
        val ctx: Context,
        val access: OneShotRelayAccess,
        val notes: OneShotNoteCache,
        val located: LocatedEvent,
        val note: Note,
        /** The hint the app writes: the relay it saw the note on, and its author's home relay. */
        val hint: EventHintBundle<Event>,
        val extraRelays: Set<NormalizedRelayUrl>,
        val timeoutMs: Long,
    ) {
        val event get() = located.event

        /** A gift-wrapped note or message: its id must never reach a public relay. */
        val isPrivate get() = event is NIP17Group || event.sig.isEmpty()

        /** Where to look for what was done to it. A private note's are among the notes gift-wrapped to us. */
        suspend fun interactionRelays(): Set<NormalizedRelayUrl> = if (isPrivate) emptySet() else located.seenOn + NoteSupport.route(ctx, notes) { it.computeMyReactionToNote(note, event) }

        fun fields() = mapOf("target" to NoteSupport.targetFields(located))
    }

    /** NIP-10 kind:1 reply to a kind:1, NIP-22 kind:1111 comment on anything else. */
    suspend fun reply(
        dataDir: DataDir,
        rest: Array<String>,
        /** The text, for a caller that already read it. */
        readText: String? = null,
    ): Int {
        val args = Args(rest, booleanFlags = setOf("edit"))
        val ref = args.positionalOrNull(0) ?: return Output.error("bad_args", REPLY_USAGE)
        val textArg = TextArg.words(args, 1)
        val edit = args.bool("edit")
        // The composer offers no poll on a reply.
        val flags = NotePostFlags.parse(args, allowPoll = false)
        val delivery = NoteDelivery.parse(args)
        val form =
            when (val asked = args.flag("as")) {
                null -> ReplyForm.AUTO
                "comment" -> ReplyForm.COMMENT
                "reply" -> ReplyForm.REPLY
                else -> throw BadArgs("--as takes comment (kind 1111) or reply (kind 1), not '$asked'")
            }
        if (form == ReplyForm.COMMENT && delivery.isPrivate) throw BadArgs("only a kind 1 is sent privately: --as comment doesn't go with --private")
        var text = ""
        val takeText: () -> Unit = {
            if (edit) {
                EditorCompose.check(textArg)
            } else {
                text = readText ?: flags.textOf(textArg, "reply text")
            }
        }
        return withTarget(dataDir, args, ref, takeText) { target ->
            refuseInPublic(target, delivery)
            if (form == ReplyForm.REPLY && target.event !is TextNoteEvent) throw BadArgs("--as reply answers a kind 1 only: this is a kind ${target.event.kind}, which takes a comment")

            suspend fun post(message: String): Int {
                // Every author up the chain is notified: their notes must be loaded to be known.
                target.notes.loadReplyChain(target.note, if (target.isPrivate) emptySet() else target.located.seenOn)
                return compose(target, flags, delivery, message, ReplyActions.replyOptions(target.note, message, target.notes.cache).copy(replyForm = form))
            }
            if (!edit) return@withTarget post(text)
            delivery.lookUp(target.ctx, target.notes, flags)
            EditorCompose.compose(replyPage(target.event), EditorTemplate::read, keep = delivery.dryRun) { post(it) }
        }
    }

    /** The page a reply is written on, over the text it answers. */
    private fun replyPage(parent: Event): String = EditorTemplate.page("Write your reply above this line and save. Leave it empty to post nothing.\n\nYou are answering:\n" + parent.content)

    /** NIP-18 quote: a new kind:1 embedding `nostr:nevent…` with a `q` tag. */
    suspend fun quote(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positionalOrNull(0) ?: return Output.error("bad_args", QUOTE_USAGE)
        val textArg = TextArg.words(args, 1)
        val flags = NotePostFlags.parse(args)
        val delivery = NoteDelivery.parse(args)
        var text = ""
        return withTarget(dataDir, args, ref, readText = { text = textArg.orNull().orEmpty() }, scopesToGroup = false) { target ->
            refuseInPublic(target, delivery)
            // Exactly the app's quote: the composer's pre-filled text and zap splits, posted as a note.
            val base = NotePostOptions("", zapSplits = NotePostBuilder.quoteZapSplits(target.note.author, sharer(target, delivery)))
            compose(target, flags, delivery, text, base) { quoteMessage(it, target.note) }
        }
    }

    /** The app's "Edit as fork" of someone's note: a new kind:1 with [text] that names the original as its fork. */
    suspend fun fork(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positionalOrNull(0) ?: return Output.error("bad_args", FORK_USAGE)
        val textArg = TextArg.words(args, 1)
        val flags = NotePostFlags.parse(args, allowPoll = false)
        val delivery = NoteDelivery.parse(args)
        var text = ""
        val readText: () -> Unit = {
            text = textArg.orStdin("fork text")
            if (text.isBlank()) throw BadArgs("fork text must not be blank")
        }
        return withTarget(dataDir, args, ref, readText, scopesToGroup = false) { target ->
            if (target.event !is TextNoteEvent) return@withTarget Output.error("bad_args", "only a kind 1 note can be forked, this is a kind ${target.event.kind}")
            refuseInPublic(target, delivery)
            compose(target, flags, delivery, text, NotePostBuilder.forkOptions(target.note, text, sharer(target, delivery)))
        }
    }

    /** Who shares a quote's or a fork's zaps with its author: us, but an anonymous post must not say so. */
    private suspend fun sharer(
        target: Target,
        delivery: NoteDelivery,
    ): User? = if (delivery.mode == NoteDelivery.Mode.ANONYMOUS) null else target.notes.user(target.ctx.identity.pubKeyHex)

    private suspend fun compose(
        target: Target,
        flags: NotePostFlags,
        delivery: NoteDelivery,
        text: String,
        base: NotePostOptions,
        wrap: (String) -> String = { it },
    ): Int {
        val template = delivery.compose(target.ctx, target.notes, flags, text, base, wrap)
        return delivery.send(target.ctx, target.notes, template, flags.pow, target.extraRelays, target.fields())
    }

    private fun refuseInPublic(
        target: Target,
        delivery: NoteDelivery,
    ) {
        if (!target.isPrivate) return
        require(target.event !is NIP17Group) { "this is a direct message: answer it with `amy dm send`" }
        if (!delivery.isPrivate) throw CliFailure("private_note", "this is a private note: --private keeps the answer among its people")
    }

    /**
     * NIP-25 reaction. `--content` defaults to `+` (a like); `-` is a dislike; any emoji works, and
     * `:code:` is a custom one from the account's emoji packs. As in the app ([ReactionAction.reactTo]
     * over the note): a reaction we already sent is not sent again, and one to a private note or a
     * NIP-17 group message is gift-wrapped to its participants instead of published.
     */
    suspend fun react(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positionalOrNull(0) ?: return Output.error("bad_args", "notes react EVENT [--content +|-|EMOJI|:CODE:] [--pow BITS [--pow-timeout SECS]]")
        val content = args.flag("content") ?: args.positionalOrNull(1) ?: "+"
        if (content.isEmpty()) return Output.error("bad_args", "--content must not be empty")
        val pow = NotePostFlags.parsePow(args)
        return withTarget(dataDir, args, ref) { target ->
            val ctx = target.ctx
            val notes = target.notes
            val me = notes.user(ctx.identity.pubKeyHex)
            notes.loadInteractionsOf(me.pubkeyHex, target.note, listOf(ReactionEvent.KIND), target.interactionRelays())
            val existing = myReactions(target, content).firstOrNull()
            if (existing != null) {
                Output.emit(mapOf("already_reacted" to true, "event_id" to existing.idHex, "content" to content))
                return@withTarget 0
            }
            val reaction = packEmoji(ctx, content)
            if (target.isPrivate) return@withTarget reactPrivately(target, reaction)
            // Account.reactTo publishes through sendAutomatic: routed as the event itself.
            val signed = mining(ctx, pow, ReactionEvent.KIND) { ReactionAction.reactTo(target.hint, reaction, it) }
            publish(target, signed) { NoteSupport.route(ctx, notes) { planner -> planner.computeRelayListToBroadcast(signed) } }
        }
    }

    /** `:code:` as `:code:URL`, how the app's reaction picker names a custom emoji; anything else as it is. */
    private suspend fun packEmoji(
        ctx: Context,
        content: String,
    ): String {
        val code = CustomEmoji.findAllEmojiCodes(content).singleOrNull()?.takeIf { content == ":$it:" } ?: return content
        val media =
            ChatSupport.selectedEmojis(ctx, EMOJI_TIMEOUT_MS).firstOrNull { it.code == code }
                ?: throw IllegalArgumentException("no emoji :$code: in your emoji packs")
        return EmojiUrlTag(code, media.link).toContentEncode()
    }

    /** My reactions to [target], all of them or the ones with [content] (`:code:` for a custom emoji). */
    private fun myReactions(
        target: Target,
        content: String?,
    ): List<Note> {
        val me = target.ctx.identity.pubKeyHex
        return target.note.reactions.values
            .flatten()
            .filter { it.author?.pubkeyHex == me && (content == null || it.event?.content == content) }
            .distinctBy { it.idHex }
    }

    /** Takes back my reactions to EVENT, as tapping the lit heart does: a kind:5 for a public one, a gift-wrapped one for a private one. */
    suspend fun unreact(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positionalOrNull(0) ?: return Output.error("bad_args", "notes unreact EVENT [--content +|-|EMOJI|:CODE:]")
        val content = args.flag("content") ?: args.positionalOrNull(1)
        return withTarget(dataDir, args, ref) { target ->
            val ctx = target.ctx
            target.notes.loadInteractionsOf(ctx.identity.pubKeyHex, target.note, listOf(ReactionEvent.KIND), target.interactionRelays())
            val mine = myReactions(target, content).mapNotNull { it.event }
            if (mine.isEmpty()) return@withTarget Output.error("no_change", if (content == null) "you have not reacted to it" else "you have not reacted to it with $content")
            val fields = mapOf("unreacted" to mine.map { it.content }) + target.fields()
            val (rumors, public) = mine.partition { it.sig.isEmpty() }
            if (rumors.isEmpty()) return@withTarget DeleteCommand.deleteEvents(ctx, target.notes, public, target.extraRelays, fields)
            sendPrivately(ctx, target.notes, listOf(privateDeletion(rumors, target.event, ctx.signer)), mapOf("deleted" to rumors.map { it.id }) + fields)
        }
    }

    /** NIP-18 repost: kind:6 for a kind:1, kind:16 (generic repost) for any other kind. */
    suspend fun repost(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positionalOrNull(0) ?: return Output.error("bad_args", "notes repost EVENT [--pow BITS [--pow-timeout SECS]]")
        val pow = NotePostFlags.parsePow(args)
        // A repost of a NIP-29 group's message stays in the group: [RepostAction] copies its `h`
        // tag and the planner routes it to the group's host alone, as the app does.
        return withTarget(dataDir, args, ref) { target ->
            val ctx = target.ctx
            // The app neither offers nor sends a repost a group's host refuses (Buzz takes no kind
            // 6/16): the same rule, after reading the hosts' NIP-11, all amy knows of their dialect.
            if (target.event.isGroupScoped()) {
                target.notes.cache.relayGroupHostsFor(target.event).ifEmpty { target.note.relays.toSet() }.forEach { host ->
                    if (!BuzzRelayDialect.isBuzz(host)) BuzzRelayDialect.looksLikeBuzzRelay(host, ctx.relayInfo(host))
                }
                if (!NoteSupport.planner(ctx, target.notes, everywhere = false).canRepost(target.note)) {
                    val kind = GroupHostKinds.repostKindFor(target.event.kind)
                    return@withTarget Output.error("unsupported", "event ${target.event.id} is in NIP-29 group '${target.event.groupId()}', whose relay does not accept reposts (kind $kind); nothing was published")
                }
            }
            target.notes.loadInteractionsOf(ctx.identity.pubKeyHex, target.note, REPOST_KINDS, target.interactionRelays())
            if (target.note.hasBoostedInTheLast5Minutes(ctx.identity.pubKeyHex)) {
                Output.emit(mapOf("already_reposted" to true, "target" to target.note.idHex))
                return@withTarget 0
            }
            val signed =
                mining(ctx, pow, RepostEvent.KIND, REPOST_KINDS.toSet()) { RepostAction.repost(target.note, it) }
                    ?: throw IllegalArgumentException("event ${target.event.id} can't be reposted (a private note, or reposted in the last 5 minutes)")
            // Account.boost publishes to computeMyReactionToNote.
            publish(target, signed) { NoteSupport.route(ctx, target.notes) { planner -> planner.computeMyReactionToNote(target.note, signed) } }
        }
    }

    /** Takes back my reposts of EVENT with a kind:5. */
    suspend fun unrepost(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positionalOrNull(0) ?: return Output.error("bad_args", "notes unrepost EVENT")
        return withTarget(dataDir, args, ref) { target ->
            val me = target.ctx.identity.pubKeyHex
            target.notes.loadInteractionsOf(me, target.note, REPOST_KINDS, target.interactionRelays())
            val mine =
                target.note.boosts
                    .filter { it.author?.pubkeyHex == me }
                    .mapNotNull { it.event }
                    .distinctBy { it.id }
            if (mine.isEmpty()) return@withTarget Output.error("no_change", "you have not reposted it")
            DeleteCommand.deleteEvents(target.ctx, target.notes, mine, target.extraRelays, target.fields())
        }
    }

    /** The note menu's "Broadcast": the event as it is, sent again to where the app would publish it. */
    suspend fun broadcast(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positionalOrNull(0) ?: return Output.error("bad_args", "notes broadcast EVENT [--relay URL …]")
        return withTarget(dataDir, args, ref, signs = false) { target ->
            if (target.isPrivate) return@withTarget Output.error("private_note", "a private note is not broadcast")
            val relays = NoteSupport.route(target.ctx, target.notes) { it.computeRelayListToBroadcast(target.note) } + target.extraRelays
            if (relays.isEmpty()) return@withTarget RawEventSupport.noRelays()
            RawEventSupport.publishAndEmit(target.ctx, target.event, relays, mapOf("kind" to target.event.kind, "author" to target.event.pubKey))
        }
    }

    /** Who reacted to, reposted, zapped, answered and quoted EVENT. */
    suspend fun interactions(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positionalOrNull(0) ?: return Output.error("bad_args", "notes interactions EVENT [--limit N]")
        val limit = args.intFlag("limit", 100, min = 1)
        return withTarget(dataDir, args, ref, signs = false) { target ->
            val ctx = target.ctx
            val access = target.access
            // Answers land in the author's inbox, where this looks besides the relays the event is on.
            val relays = if (target.isPrivate) emptySet() else target.interactionRelays() + ctx.bootstrapRelays() + target.extraRelays
            val check = NotificationsLoader.receiptCheck(access, HttpLnurlEndpointResolver(ctx.lnurlTransport()), target.timeoutMs)
            val found = InteractionsLoader.load(access, target.event, relays, limit, target.timeoutMs, check)

            fun zapper(event: Event) = (event as? ZapReceiptEvent)?.zapRequest?.pubKey ?: event.pubKey
            val everyone = found.reactions + found.reposts + found.nutzaps + found.replies + found.quotes
            val render = ProfileLoader.renderContext(access, everyone.map { it.pubKey } + found.zaps.map { zapper(it.first) }, fetchMissing = false, timeoutMs = target.timeoutMs)

            fun from(pubKey: String) = JsonEventFormatter.author(RenderSupport.authorRef(pubKey, render))

            fun row(
                event: Event,
                more: Map<String, Any?> = emptyMap(),
            ) = mapOf("event_id" to event.id, "from" to from(event.pubKey), "created_at" to event.createdAt) + more
            Output.emit(
                target.fields() +
                    mapOf(
                        "reactions" to found.reactions.map { row(it, mapOf("content" to it.content, "emoji_url" to it.tags.firstOrNull { tag -> tag.size > 2 && tag[0] == "emoji" }?.get(2))) },
                        "reposts" to found.reposts.map { row(it) },
                        "zaps" to
                            found.zaps.map { (zap, verified) ->
                                mapOf(
                                    "event_id" to zap.id,
                                    "from" to from(zapper(zap)),
                                    "created_at" to zap.createdAt,
                                    "amount_sats" to zap.amount()?.toLong(),
                                    "message" to zap.zapRequest?.content,
                                    "verified" to verified,
                                )
                            },
                        "nutzaps" to found.nutzaps.map { row(it, mapOf("message" to it.content, "mint" to it.mintUrl())) },
                        "replies" to found.replies.map { row(it, mapOf("kind" to it.kind, "content" to it.content)) },
                        "quotes" to found.quotes.map { row(it, mapOf("kind" to it.kind, "content" to it.content)) },
                        "queried_relays" to relays.map { it.url },
                    ),
            )
            0
        }
    }

    /** [sign] with the account's signer, mining at `--pow` or what the account's settings say for [kind]. */
    private suspend fun <T> mining(
        ctx: Context,
        pow: NotePostFlags.Pow?,
        kind: Int,
        kinds: Set<Int> = setOf(kind),
        sign: suspend (NostrSigner) -> T,
    ): T {
        val account = ctx.account()
        val signer = NotePostFlags.powSigner(ctx.signer, pow, kind, kinds) { account.powDifficultyFor(kind) }
        return try {
            sign(signer)
        } catch (e: CancellationException) {
            if (pow?.timeoutSec == null) throw e
            throw CliFailure("timeout", "pow: the proof of work was not reached within --pow-timeout; nothing was published")
        }
    }

    /** The app's gift-wrapped reaction (ReactionAction's private path), each wrap to its recipient's DM relays. */
    private suspend fun reactPrivately(
        target: Target,
        content: String,
    ): Int {
        var result: NIP17Factory.Result? = null
        ReactionAction.reactToWithGroupSupport(target.hint, content, target.ctx.signer, onPublic = {}, onPrivate = { result = it })
        val wrapped = result ?: return Output.error("runtime", "could not wrap the reaction")
        return sendPrivately(target.ctx, target.notes, listOf(wrapped), mapOf("content" to wrapped.msg.content))
    }

    /** Gift wraps go to their recipients' DM relays, never "everywhere". */
    suspend fun sendPrivately(
        ctx: Context,
        notes: OneShotNoteCache,
        sent: List<NIP17Factory.Result>,
        fields: Map<String, Any?>,
    ): Int {
        val wraps = sent.flatMap { it.wraps }
        NoteDelivery.addDmInboxes(ctx, notes, wraps.mapNotNull { it.recipientPubKey() })
        val planner = NoteSupport.planner(ctx, notes, everywhere = false)
        val me = ctx.identity.pubKeyHex
        val routed = wraps.map { it to planner.computeRelayListToBroadcast(it) }
        // Our own copy tells no one: what counts is who else gets it, unless it was only ever ours.
        val people = wraps.mapNotNull { it.recipientPubKey() }.distinct().let { all -> all.filter { it != me }.ifEmpty { all } }
        if (routed.none { (wrap, relays) -> relays.isNotEmpty() && wrap.recipientPubKey() in people }) {
            return Output.error("no_dm_relays", "no DM relays known for ${people.joinToString()}; nothing was sent")
        }
        val taken = coroutineScope { routed.map { (wrap, relays) -> async { wrap.recipientPubKey() to ctx.publish(wrap, relays).values.any { it.accepted } } }.awaitAll() }
        val delivered = people.associateWith { user -> taken.any { (recipient, ok) -> ok && recipient == user } }
        if (delivered.values.none { it }) return Output.error("rejected", "no relay took it for any recipient")
        Output.emit(
            mapOf("event_id" to sent.first().msg.id, "kind" to sent.first().msg.kind) + fields +
                mapOf(
                    "private" to true,
                    "wraps" to wraps.map { it.id },
                    "recipients" to delivered.map { (user, ok) -> mapOf("pubkey" to user, "accepted" to ok) },
                    "accepted" to true,
                ),
        )
        return 0
    }

    private suspend fun publish(
        target: Target,
        signed: Event,
        route: suspend () -> Set<NormalizedRelayUrl>,
    ): Int {
        val notes = target.notes
        // People only our event adds.
        notes.addUsers(signed.taggedUserIds(), fetchMissing = true, alsoAsk = target.located.seenOn)
        notes.addMine(signed) ?: return Output.error("runtime", "could not cache ${signed.id}")
        val ack = target.ctx.publish(signed, route() + target.extraRelays)
        RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
        Output.emit(
            mapOf(
                "event_id" to signed.id,
                "kind" to signed.kind,
                "created_at" to signed.createdAt,
                "content" to signed.content,
                "tags" to signed.tags.map { it.toList() },
            ) + target.fields() + RawEventSupport.ackFields(ack),
        )
        return 0
    }

    /**
     * Locates [refInput] and runs [use] on it.
     * [scopesToGroup]: whether what the verb makes stays in the target's NIP-29 group (it copies
     * the `h` tag); a repost or quote does not. [signs] false: a verb that signs nothing runs
     * without an account.
     */
    private suspend fun withTarget(
        dataDir: DataDir,
        args: Args,
        refInput: String,
        /** Reads the text of the note, which may wait for stdin: after every argument was checked. */
        readText: () -> Unit = {},
        scopesToGroup: Boolean = true,
        signs: Boolean = true,
        use: suspend (Target) -> Int,
    ): Int {
        val extraRelays = RawEventSupport.relayFlag(args)
        val refresh = args.bool("refresh")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        val ref = EventRef.parse(refInput)
        readText()

        (if (signs) Context.open(dataDir) else Context.openOrAnonymous(dataDir)).use { ctx ->
            if (signs && !ctx.signer.isWriteable()) return Output.error("read_only", "this account can't sign (npub-only login)")
            ctx.prepare()
            val found =
                PrivateNotes.locate(ctx, ref, refresh, timeoutMs)
                    ?: return Output.error("not_found", "event not found: $refInput")
            val access = found.access
            val located = found.event

            val notes = OneShotNoteCache(access, timeoutMs)
            val note =
                notes.add(located.event, located.seenOn)
                    ?: return Output.error("not_found", "event not found: $refInput")
            if (!scopesToGroup && located.event.isGroupScoped()) {
                return Output.error("bad_args", "event ${located.event.id} is NIP-29 group content; this would publish it outside its group")
            }
            NoteSupport.requireGroupHost(notes, located.event, extraRelays)?.let { return it }

            // Everyone the app would notify must be reachable: the target's author and the people
            // it addresses, also asking where the target was seen (its author's list is likely
            // there). Before building, so the tags carry the hints the app's would.
            notes.addUsers(NoteSupport.addressedPeople(located.event), fetchMissing = true, alsoAsk = located.seenOn)

            val hint = note.toEventHint<Event>() ?: EventHintBundle(located.event, located.seenOn.firstOrNull())
            return use(Target(ctx, access, notes, located, note, hint, extraRelays, timeoutMs))
        }
    }

    private val REPOST_KINDS = listOf(RepostEvent.KIND, GenericRepostEvent.KIND)
    private const val EMOJI_TIMEOUT_MS = 8_000L
}
