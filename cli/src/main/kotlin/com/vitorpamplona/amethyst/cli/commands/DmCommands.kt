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
import com.vitorpamplona.amethyst.cli.FlagAlias
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.actions.notes.NotePostOptions
import com.vitorpamplona.amethyst.commons.chats.privateDM.history.DmInboxReader
import com.vitorpamplona.amethyst.commons.chats.privateDM.history.OpenedDm
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.DmFileUpload
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.Nip17DmSender
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.Nip17SendPort
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.dmFileTemplate
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.dmHiddenLinkTemplate
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.dmMessageTemplate
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.privateDeletion
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.privateDeletionRecipients
import com.vitorpamplona.amethyst.commons.model.BroadcastRelayPlanner
import com.vitorpamplona.amethyst.commons.model.chats.ChatFeedType
import com.vitorpamplona.amethyst.commons.model.nip17Dms.Nip17WrapRelaySet
import com.vitorpamplona.amethyst.commons.model.nip17Dms.Nip17WrapRelays
import com.vitorpamplona.amethyst.commons.model.nip17Dms.PrivateWraps
import com.vitorpamplona.amethyst.commons.model.nip30CustomEmojis.customEmojiTagsIn
import com.vitorpamplona.amethyst.commons.relayClient.nip17Dm.filterEphemeralWrapsToPubkey
import com.vitorpamplona.amethyst.commons.relayClient.nip17Dm.filterGiftWrapsToPubkey
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.fetchAllBounded
import com.vitorpamplona.amethyst.commons.service.upload.FileUploader
import com.vitorpamplona.amethyst.commons.service.upload.MediaMetadataReader
import com.vitorpamplona.amethyst.commons.service.upload.MetadataOutcome
import com.vitorpamplona.amethyst.commons.service.uploads.UploadFailedException
import com.vitorpamplona.crypto.aes.AESGCM
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip14Subject.subject
import com.vitorpamplona.quartz.nip17Dm.NIP17Factory
import com.vitorpamplona.quartz.nip17Dm.base.BaseDMGroupEvent
import com.vitorpamplona.quartz.nip17Dm.base.ChatroomKey
import com.vitorpamplona.quartz.nip17Dm.files.ChatMessageEncryptedFileHeaderEvent
import com.vitorpamplona.quartz.nip17Dm.messages.ChatMessageEvent
import com.vitorpamplona.quartz.nip17Dm.settings.DmRelayListEvent
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip30CustomEmoji.CustomEmoji
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip92IMeta.IMetaTagBuilder
import com.vitorpamplona.quartz.nip94FileMetadata.alt
import com.vitorpamplona.quartz.nip94FileMetadata.blurhash
import com.vitorpamplona.quartz.nip94FileMetadata.dims
import com.vitorpamplona.quartz.nip94FileMetadata.hash
import com.vitorpamplona.quartz.nip94FileMetadata.mimeType
import com.vitorpamplona.quartz.nip94FileMetadata.sensitiveContent
import com.vitorpamplona.quartz.nip94FileMetadata.size
import com.vitorpamplona.quartz.nip94FileMetadata.tags.DimensionTag
import com.vitorpamplona.quartz.nip94FileMetadata.thumbhash
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.io.File

/**
 * NIP-17 direct-message verbs, on the app's own code path: the message is the DM composer's
 * ([dmMessageTemplate], after the composer's [com.vitorpamplona.amethyst.commons.model.composer.NewMessageTagger]
 * and custom-emoji pass), a file is the chat's kind 15 ([dmFileTemplate]), the send is the app's
 * [Nip17DmSender] (rumor, seals, wraps, gift-wrap proof of work), each wrap goes where the app
 * routes it ([BroadcastRelayPlanner.computeGiftWrapRelays] → [Nip17WrapRelays]), and `dm list`
 * shows what the app's chat shows ([DmInboxReader]: gift-wrapped deletions and expirations
 * honoured).
 *
 * NIP-17 says clients "shouldn't try" to send when the recipient hasn't published a kind:10050.
 * The app tries anyway (kind:10050 → NIP-65 inbox → the relays they were seen on; our own copy
 * goes to our notification relays), and so does amy; `--strict` delivers only to a kind:10050 and
 * refuses (`no_dm_relays`) otherwise.
 */
object DmCommands {
    val USAGE: String =
        """
        |Direct messages (NIP-17). R[,R…] is one or more people (npub, hex, NIP-05): several make a group room.
        |  dm rooms [--known|--requests] [--unread]   your conversations, one row each: members,
        |    [--limit N] [--nip04] [--timeout SECS]   subject, last message, known, pinned, unread
        |  dm list [USER] [--peer USER]               decrypted messages, oldest first: `type` is
        |    [--room R[,R…]] [--type T[,T]]           text (kind:14), file (15), reaction (7) or, with
        |    [--since WHEN] [--until WHEN]            --nip04, nip04 (4). USER or --peer: every room
        |    [--search TEXT] [--limit N] [--nip04]    that person is in; --room: that one only. Dates
        |    [--timeout SECS]                         are message times: unix seconds, or 7d ago.
        |                                             Deleted and expired messages are left out;
        |                                             the newest 50 unless --limit says otherwise;
        |                                             `stale`: no relay answered
        |  dm show EVENT_ID [--timeout SECS]          one message, its raw event and its reactions
        |  dm watch [USER] [--room R[,R…]] [--nip04]  print each message as it arrives, one JSON
        |    [--type T[,T]] [--timeout SECS]          object per line
        |  dm await [USER] [--match TEXT] [--from U]  wait for one message (default 30s, exit 124 on
        |    [--type T[,T]] [--nip04] [--new]         timeout); --new, implied without --match,
        |    [--timeout SECS]                         ignores what had already arrived
        |  dm send R[,R…] TEXT|-|--file PATH          send a gift-wrapped DM (kind:14), as the app's
        |    [--subject S] [--cw REASON]              composer does; --reply-to answers a DM in your
        |    [--expire WHEN] [--pow BITS]             inbox in its room: recipients may be left out,
        |    [--reply-to EVENT_ID] [--timeout SECS]   any given must be in that room; wraps are mined
        |    [--geohash HASH] [--zapraiser SATS]      as your PoW settings say (gift wraps), --pow
        |    [--zap-split USER[:W],…]                 BITS overrides (0: not mined); --expire takes
        |    [--emoji CODE=URL,…] [--imeta 'URL k=v'] unix seconds or 30m, 12h, 7d (--expiration is
        |    [--strict]                               the same); nothing goes out while NIP-17 is off
        |                                             (`amy settings`); --strict delivers only to
        |                                             kind:10050 inboxes
        |  dm send-file R[,R…] --file PATH            encrypt + upload to Blossom + publish kind:15
        |    [--server URL] [--mime-type M]           (metadata stripped unless --keep-metadata; the
        |    [--alt TEXT] [--cw REASON]               server is your kind:10063 list's first unless
        |    [--keep-metadata] [--unencrypted]        given). --unencrypted uploads the plain file and
        |                                             sends its link: anyone with the link can open it
        |  dm send-file R[,R…] URL --key HEX          reference-mode: file already uploaded
        |    --nonce HEX [--mime-type M] [--hash H]
        |    [--original-hash H] [--size N] [--dim WxH]
        |    [--blurhash S] [--thumbhash S] [--alt TEXT] [--cw REASON]
        |  dm get-file EVENT_ID --out PATH            download, check and decrypt a file message
        |    [--timeout SECS]
        |  dm react EVENT_ID EMOJI [--remove]         react (kind:7) to a DM in your inbox, wrapped
        |    [--timeout SECS] [--strict]              to everyone in its room; :shortcode: takes one
        |                                             of your emoji packs; --remove takes it back
        |  dm delete EVENT_ID [--timeout SECS]        delete one of your DMs or DM reactions: a
        |    [--strict]                               kind:5 gift-wrapped to its room
        |  dm rename R[,R…] SUBJECT [--message TEXT]  name a group room (a message that carries the
        |    [--strict]                               new NIP-14 subject)
        |  dm pin R[,R…] [on|off] [--timeout SECS]    pin a room on every device (default on)
        |  dm mark-read R[,R…]|--all|--known|--requests   move the read marker (this machine only)
        |    [--nip04] [--timeout SECS]
        |  dm draft save R[,R…] TEXT|-|--file PATH    save an encrypted draft (NIP-37) the app shows
        |    [the text flags of dm send]              in that room; --draft-tag TAG overwrites that one
        |    [--relay URL]
        |  dm draft list [--relay URL]                your DM drafts
        |  dm draft delete TAG [--relay URL]          delete one
        """.trimMargin()

    /** Flags that never take a value, so `--strict npub1… text` keeps its positionals. */
    internal val BOOLEAN_FLAGS =
        setOf("strict", "allow-fallback", "keep-metadata", "unencrypted", "nip04", "known", "requests", "unread", "all", "new", "remove")

    /** `--expiration`, as `dm send` first spelled `--expire`. */
    internal val EXPIRE_ALIAS = mapOf("expiration" to FlagAlias("expire"))

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "dm",
            tail,
            "dm <rooms|list|show|watch|await|send|send-file|get-file|react|delete|rename|pin|mark-read|draft> …",
            help = USAGE,
            routes =
                mapOf(
                    "rooms" to { rest -> DmRoomCommands.rooms(dataDir, rest) },
                    "list" to { rest -> DmReadCommands.list(dataDir, rest) },
                    "show" to { rest -> DmReadCommands.show(dataDir, rest) },
                    "watch" to { rest -> DmReadCommands.watch(dataDir, rest) },
                    "await" to { rest -> DmReadCommands.await(dataDir, rest) },
                    "send" to { rest -> send(dataDir, rest) },
                    "send-file" to { rest -> sendFile(dataDir, rest) },
                    "get-file" to { rest -> DmReadCommands.getFile(dataDir, rest) },
                    "react" to { rest -> react(dataDir, rest) },
                    "delete" to { rest -> delete(dataDir, rest) },
                    "rename" to { rest -> rename(dataDir, rest) },
                    "pin" to { rest -> DmRoomCommands.pin(dataDir, rest) },
                    "mark-read" to { rest -> DmRoomCommands.markRead(dataDir, rest) },
                    "draft" to { rest -> DmDraftCommands.dispatch(dataDir, rest) },
                ),
        )

    /** `--strict`, plus the old `--allow-fallback`, now the default and accepted for old scripts. */
    private fun strict(args: Args): Boolean {
        args.bool("allow-fallback")
        return args.bool("strict")
    }

    /** The text flags `dm send` and `dm draft save` share, read before anything is loaded. */
    internal class TextFlags(
        val post: NotePostFlags,
        val pow: Int?,
        val replyTo: String?,
        val timeoutSecs: Long,
    ) {
        companion object {
            const val USAGE =
                "[--subject S] [--cw REASON] [--expire WHEN] [--geohash HASH] [--zapraiser SATS] [--zap-split USER[:W],…] " +
                    "[--emoji CODE=URL,…] [--imeta 'URL k=v'|…] [--pow BITS] [--reply-to EVENT_ID [--timeout SECS]]"

            fun parse(args: Args): TextFlags {
                val post = NotePostFlags.parse(args, allowPoll = false, delivered = false, retagged = false)
                require(args.flag("pow-timeout") == null) { "--pow-timeout doesn't apply to a DM: its wraps are mined to the end" }
                val pow = post.pow?.target
                require(pow == null || pow <= MAX_POW) { "--pow must be between 0 and $MAX_POW leading zero bits" }
                return TextFlags(post, pow, args.flag("reply-to"), args.longFlag("timeout", 8, min = 0))
            }
        }
    }

    /** A message ready to send, or to keep as a draft, and the cache that routes it. */
    internal class ComposedDm(
        val template: EventTemplate<ChatMessageEvent>,
        val notes: OneShotNoteCache,
    )

    /** A recipient that isn't in the [room] of the message being answered. */
    internal class OutsideRoom(
        message: String,
        val room: List<HexKey>,
    ) : IllegalArgumentException(message)

    /**
     * The message the DM composer would make of [text] for [recipientInput], or for the room of the
     * message `--reply-to` answers. A [CliFailure] says what is wrong with either.
     */
    internal suspend fun compose(
        ctx: Context,
        recipientInput: String?,
        text: String,
        flags: TextFlags,
    ): ComposedDm {
        val recipients = recipientInput?.let { parseRecipients(ctx, it) }.orEmpty()
        val reply =
            flags.replyTo?.let { replyTo ->
                // A reply goes to the room of the message it answers (ChatMessageEvent.reply), as in the app.
                val target = findRumor(ctx, replyTo, flags.timeoutSecs) as? BaseDMGroupEvent ?: throw CliFailure("not_found", "no DM $replyTo in your inbox")
                // Never dropped silently: a recipient outside that room would be a different chat.
                val outside = recipients - target.groupMembers()
                if (outside.isNotEmpty()) {
                    throw OutsideRoom("--reply-to answers in the room of $replyTo; not in it: ${outside.joinToString(",")}", target.groupMembers().sorted())
                }
                target
            }
        val room = reply?.groupMembers()?.toList() ?: (recipients + ctx.signer.pubKey).distinct()
        val notes = roomCache(ctx, room)
        // The composer's tagging: `@npub`/`note1` words become `nostr:` links; the room stays its p-tags.
        val tagged = notes.tag(text)
        val options = flags.post.applyTo(NotePostOptions(tagged.message), ctx, notes)
        val given = flags.post.emojiTags(tagged.message)
        val template =
            dmMessageTemplate(
                message = tagged.message,
                room = recipients.map { notes.user(it).toPTag() },
                reply = reply?.let { EventHintBundle(it) },
                emojis = (given + emojiTags(ctx, tagged.message, flags.timeoutSecs)).distinctBy { it.code },
                attachments = options.attachments,
                subject = options.subject,
                warning = options.contentWarning,
                expiresAt = options.expiration,
                geohash = options.geohash,
                zapRaiser = options.zapRaiser,
                zapSplits = options.zapSplits,
            )
        return ComposedDm(template, notes)
    }

    private suspend fun send(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        // `--expiration` came first here; `--expire` is what every other verb calls it.
        val args = Args(rest, booleanFlags = BOOLEAN_FLAGS, aliases = EXPIRE_ALIAS)
        val strict = strict(args)
        val flags = TextFlags.parse(args)
        val usage = "dm send <recipient>[,<recipient>…] <text|-|--file PATH> ${TextFlags.USAGE} [--strict]"
        val (recipientInput, textArg) = recipientAndText(args, flags) ?: return Output.error("bad_args", usage)
        args.rejectUnknown()
        val text = textArg.orNull() ?: return Output.error("bad_args", usage)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val composed =
                try {
                    compose(ctx, recipientInput, text, flags)
                } catch (e: OutsideRoom) {
                    return Output.error("bad_args", e.message, mapOf("room" to e.room))
                }
            val sender = CliSender(ctx, NoteSupport.planner(ctx, composed.notes, everywhere = false), strict, flags.pow)
            return sender.run { Nip17DmSender(it).sendMessage(composed.template) }
        }
    }

    /**
     * Whom a text goes to and the text, in that order; null when either is missing. A reply's room is
     * the replied message's, so its recipients may be left out: `dm send --reply-to ID TEXT`.
     */
    internal fun recipientAndText(
        args: Args,
        flags: TextFlags,
    ): Pair<String?, TextArg>? {
        val words = args.positionalCount + if (args.given("file")) 1 else 0
        return when {
            words >= 2 -> args.positional(0, "recipient") to TextArg.at(args, 1)
            words == 1 && flags.replyTo != null -> null to TextArg.at(args, 0)
            else -> null
        }
    }

    /** `dm rename R,R SUBJECT`: the message the app's group header sends when a room is renamed. */
    private suspend fun rename(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, booleanFlags = BOOLEAN_FLAGS)
        val strict = strict(args)
        val message = args.flag("message").orEmpty()
        val recipientInput = args.positional(0, "recipient")
        val subject = args.positional(1, "subject").trim()
        args.rejectUnknown()
        if (subject.isEmpty()) return Output.error("bad_args", "a room's name can't be empty: a message without a subject keeps the old one")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val recipients = parseRecipients(ctx, recipientInput)
            val notes = roomCache(ctx, (recipients + ctx.signer.pubKey).distinct())
            val template = dmMessageTemplate(message = notes.tag(message).message, room = recipients.map { notes.user(it).toPTag() }, subject = subject)
            val sender = CliSender(ctx, NoteSupport.planner(ctx, notes, everywhere = false), strict, pow = null)
            return sender.run(mapOf("subject" to subject)) { Nip17DmSender(it).sendMessage(template) }
        }
    }

    /**
     * `dm react EVENT_ID EMOJI`: a NIP-25 reaction to a DM in the inbox, gift-wrapped (as a rumor) to
     * everyone in that DM's room and to ourselves, the way the app reacts inside a chat
     * ([PrivateWraps.reaction]). The same reaction twice is not sent again; `--remove` retracts it,
     * as a second tap does in the app.
     */
    private suspend fun react(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, booleanFlags = BOOLEAN_FLAGS)
        val strict = strict(args)
        val remove = args.bool("remove")
        val timeoutSecs = args.longFlag("timeout", 8, min = 0)
        val (targetId, emoji) = args.firstPositionals(2, "dm react <event_id> <emoji> [--remove] [--strict]")
        args.rejectUnknown()
        if (emoji.isBlank()) return Output.error("bad_args", "the reaction can't be empty")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val target =
                findRumor(ctx, targetId, timeoutSecs) as? BaseDMGroupEvent
                    ?: return Output.error("not_found", "no DM $targetId in your inbox")
            // One sent from another device counts too: its copy to us is in the inbox.
            DmInbox.sync(ctx, DmInbox.relays(ctx), timeoutSecs * 1000)
            val existing = reactionsTo(ctx, target).lastOrNull { it.rumor.pubKey == ctx.signer.pubKey && it.rumor.content == emoji }
            val fields = mapOf("target" to targetId, "content" to emoji)
            val room = target.groupMembers().filter { it != ctx.signer.pubKey }
            val notes = roomCache(ctx, target.groupMembers().toList())
            val sender = CliSender(ctx, NoteSupport.planner(ctx, notes, everywhere = false), strict, pow = 0)
            if (remove) {
                if (existing == null) return Output.error("not_found", "you have no '$emoji' reaction to $targetId")
                val deletion = privateDeletion(listOf(existing.rumor), target, ctx.signer)
                return sender.publish(deletion, extra = fields + mapOf("removed" to existing.rumor.id))
            }
            if (existing != null) {
                Output.emit(mapOf("already_reacted" to true, "event_id" to existing.rumor.id) + fields)
                return 0
            }
            val hint = EventHintBundle<Event>(target)
            val result =
                if (CustomEmoji.findAllEmojiCodes(emoji).singleOrNull()?.let { ":$it:" == emoji } == true) {
                    val tag = emojiTags(ctx, emoji, timeoutSecs).singleOrNull() ?: return Output.error("not_found", "$emoji is not in your emoji packs")
                    PrivateWraps.reaction(tag, hint, room, ctx.signer)
                } else {
                    PrivateWraps.reaction(emoji, hint, room, ctx.signer)
                }
            return sender.publish(result, extra = fields)
        }
    }

    /** Everyone's reactions to [target] this machine holds, oldest first. */
    internal suspend fun reactionsTo(
        ctx: Context,
        target: BaseDMGroupEvent,
    ): List<OpenedDm> =
        DmInboxReader(ctx.signer).newest(DmInbox.storedWraps(ctx), since = target.createdAt) { rumor ->
            rumor is ReactionEvent && target.id in rumor.originalPost()
        }

    /**
     * `dm delete EVENT_ID`: retracts one of our own DM rumors (a message, a file, a reaction) the way
     * the app does (`Account.deletePrivately`): a kind:5 rumor gift-wrapped to everyone the target
     * was wrapped to ([privateDeletionRecipients]) and to ourselves. A public kind:5 would put the
     * private rumor's id on public relays.
     */
    private suspend fun delete(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val strict = strict(args)
        val timeoutSecs = args.longFlag("timeout", 8, min = 0)
        val (targetId) = args.firstPositionals(1, "dm delete <event_id> [--timeout SECS] [--strict]")
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val target = findRumor(ctx, targetId, timeoutSecs) ?: return Output.error("not_found", "no DM $targetId in your inbox")
            if (target !is BaseDMGroupEvent && target !is ReactionEvent) return Output.error("bad_args", "$targetId is not a DM or a DM reaction (kind ${target.kind})")
            if (target.pubKey != ctx.signer.pubKey) return Output.error("bad_args", "$targetId is not yours; only its author can delete it")
            // A reaction names only whom it reacts to, but went to the whole room: that of the DM it is about.
            val sentAround = (target as? ReactionEvent)?.originalPost()?.lastOrNull()?.let { findRumor(ctx, it, timeoutSecs) } ?: target
            val recipients = privateDeletionRecipients(sentAround, ctx.signer.pubKey)
            val notes = roomCache(ctx, recipients + ctx.signer.pubKey)
            val sender = CliSender(ctx, NoteSupport.planner(ctx, notes, everywhere = false), strict, pow = 0)
            val result = privateDeletion(listOf(target), sentAround, ctx.signer)
            return sender.publish(result, extra = mapOf("target" to targetId))
        }
    }

    /** The people in a comma-separated [input], resolved. */
    internal suspend fun parseRecipients(
        ctx: Context,
        input: String,
    ): List<HexKey> =
        input
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { ctx.requireUserHex(it) }
            .distinct()
            .ifEmpty { throw CliFailure("bad_args", "name at least one person") }

    /** The room [input] names: those people and us, or our notes to ourselves. */
    internal suspend fun parseRoom(
        ctx: Context,
        input: String,
    ): ChatroomKey {
        val me = ctx.signer.pubKey
        return ChatroomKey((parseRecipients(ctx, input) - me).ifEmpty { listOf(me) }.toImmutableSet())
    }

    /**
     * `--pow BITS`: [PowFlag.Bad] after reporting a bad value; else the override (null without the
     * flag: the account's gift-wrap PoW setting decides, as in the app; 0: not mined).
     */
    private fun powFlag(args: Args): PowFlag {
        val raw = args.flag("pow") ?: return PowFlag.Ok(null)
        val bits = raw.toIntOrNull()
        if (bits == null || bits < 0 || bits > MAX_POW) {
            Output.error("bad_args", "--pow must be between 0 and $MAX_POW leading zero bits")
            return PowFlag.Bad
        }
        return PowFlag.Ok(bits)
    }

    private sealed interface PowFlag {
        class Ok(
            val bits: Int?,
        ) : PowFlag

        object Bad : PowFlag
    }

    private const val MAX_POW = 40

    /**
     * A one-shot cache holding what routing needs about everyone in [room]: their kind:10050 and
     * kind:10002 (fetched from the bootstrap relays first for anyone the store knows nothing of,
     * as the app's relay-list loading would have), and ours.
     */
    internal suspend fun roomCache(
        ctx: Context,
        room: List<HexKey>,
    ): OneShotNoteCache {
        val notes = OneShotNoteCache(NoteSupport.access(ctx))
        // One store read for the whole room (profiles, NIP-65 and DM relay lists).
        notes.addUsers(room)
        val unknown =
            room.filter { pubKey ->
                val user = notes.cache.getUserIfExists(pubKey)
                user?.dmInboxRelayList() == null && user?.authorRelayList() == null
            }
        if (unknown.isNotEmpty()) {
            val filter = Filter(authors = unknown, kinds = listOf(DmRelayListEvent.KIND, AdvertisedRelayListEvent.KIND))
            ctx.drain(ctx.bootstrapRelays().associateWith { listOf(filter) })
            notes.addUsers(unknown)
        }
        return notes
    }

    /** The `emoji` tags of the account's packs for the `:shortcode:`s in [message], as the composer adds them. */
    private suspend fun emojiTags(
        ctx: Context,
        message: String,
        timeoutSecs: Long,
    ) = if (CustomEmoji.findAllEmojiCodes(message).isEmpty()) emptyList() else customEmojiTagsIn(message, ChatSupport.selectedEmojis(ctx, timeoutSecs * 1000))

    /** No relay for one of the wraps: nothing was published. */
    internal class NoDmRelays(
        val recipient: HexKey,
    ) : Exception("no DM relays for $recipient")

    /**
     * amy as the port of the app's NIP-17 sender: its signer, the account's Messages switch for
     * NIP-17 and its gift-wrap PoW setting (`Account.powDifficultyFor`; `--pow` overrides it,
     * mined here, there is no background queue), and a delivery that publishes each wrap where
     * [planner] routes it and waits for the relays' OKs, reporting them per recipient.
     */
    internal class CliSender(
        private val ctx: Context,
        private val planner: BroadcastRelayPlanner,
        private val strict: Boolean,
        private val pow: Int?,
    ) {
        /** What the last [port] send delivered. */
        var delivered: Delivery? = null
            private set

        fun relaysFor(recipient: HexKey): Nip17WrapRelaySet = planner.computeGiftWrapRelays(recipient).let { if (strict) Nip17WrapRelays.strict(it) else it }

        /** The error exit code when a message to [recipients] (and our own copy) can't be sent, else null: asked before a file is uploaded for it. */
        suspend fun refusal(recipients: List<HexKey>): Int? {
            if (!ctx.account().chatFeedToggles.isEnabled(ChatFeedType.NIP17)) return nip17Off()
            return (recipients + ctx.signer.pubKey).distinct().firstOrNull { relaysFor(it).relays.isEmpty() }?.let { noRelays(it) }
        }

        fun nip17Off() = Output.error("nip17_off", "NIP-17 is off in your Messages settings, so the app would not send this; turn it on with `amy settings set nip17 on`")

        /** amy as the sender's port. What it delivers is in [delivered]. */
        suspend fun port(): Nip17SendPort {
            // Only a send reads the account's settings: a reaction or deletion inside a DM is not mined.
            val account = ctx.account()
            val difficulty = account.powDifficultyFor(GiftWrapEvent.KIND, pow)
            return object : Nip17SendPort {
                override val signer: NostrSigner = ctx.signer

                override fun nip17Enabled() = account.chatFeedToggles.isEnabled(ChatFeedType.NIP17)

                override fun wrapPowDifficulty() = difficulty

                override suspend fun deliver(result: NIP17Factory.Result) {
                    delivered = deliverAll(result)
                }

                override suspend fun isAccepted(result: NIP17Factory.Result) = delivered?.acks.orEmpty().any { ack -> ack.values.any { it.accepted } }
            }
        }

        /** Runs [send] through the shared sender and emits what it delivered. */
        suspend fun run(
            extra: Map<String, Any?> = emptyMap(),
            send: suspend (Nip17SendPort) -> NIP17Factory.Result?,
        ): Int {
            val port = port()
            val difficulty = port.wrapPowDifficulty()
            if (!port.nip17Enabled()) return nip17Off()
            try {
                if (difficulty != null) System.err.println("mining $difficulty bits on each gift wrap…")
                if (send(port) == null) return Output.error("runtime", "nothing was sent")
            } catch (e: NoDmRelays) {
                return noRelays(e.recipient)
            }
            val out = delivered ?: return Output.error("runtime", "nothing was sent")
            return out.emit(extra + mapOf("pow" to difficulty))
        }

        /** Publishes an already wrapped [result] (a reaction, a deletion) the same way. */
        suspend fun publish(
            result: NIP17Factory.Result,
            extra: Map<String, Any?> = emptyMap(),
        ): Int =
            try {
                deliverAll(result).emit(extra)
            } catch (e: NoDmRelays) {
                noRelays(e.recipient)
            }

        fun noRelays(target: HexKey): Int {
            val who = if (target == ctx.signer.pubKey) "your account ($target)" else target
            val hint = if (strict) "it has no usable kind:10050 (a local relay in it is dialed only when it is in your lists too); drop --strict to also use its NIP-65 inbox or where it was seen" else "nothing about it is known (no kind:10050, kind:10002 or relay hint)"
            return Output.error("no_dm_relays", "nowhere to deliver to $who: $hint; nothing was sent")
        }

        private suspend fun deliverAll(result: NIP17Factory.Result): Delivery {
            // Resolve every wrap's relays before publishing any: a wrap sent before a later one fails
            // to resolve (the sender's own copy, say) would deliver a message the command reports as
            // not sent, and a retry would deliver it twice.
            val planned =
                result.wraps.mapNotNull { wrap ->
                    val target = wrap.recipientPubKey() ?: return@mapNotNull null
                    Triple(wrap, target, relaysFor(target))
                }
            planned.firstOrNull { it.third.relays.isEmpty() }?.let { throw NoDmRelays(it.second) }
            // Each wrap waits on its relays' OKs: published together, a room waits for its slowest relay once.
            val acks =
                coroutineScope {
                    planned.map { (wrap, _, resolution) -> async { ctx.publish(wrap, resolution.relays) } }.awaitAll()
                }
            val recipientsOut =
                planned.zip(acks) { (wrap, target, resolution), ack ->
                    mapOf(
                        "pubkey" to target,
                        "wrap_id" to wrap.id,
                        "relays_tried" to resolution.relays.map { it.url },
                        "relay_source" to resolution.source.name.lowercase(),
                    ) + RawEventSupport.ackFields(ack)
                }
            return Delivery(
                mapOf(
                    "event_id" to result.msg.id,
                    "kind" to result.msg.kind,
                    "recipients" to recipientsOut,
                ),
                // Our own copy is no delivery, unless the message is a note to ourselves.
                planned.zip(acks).let { sent -> sent.filter { (plan, _) -> plan.second != ctx.signer.pubKey }.ifEmpty { sent } }.map { it.second },
            )
        }
    }

    /** What a send delivered: its output, and the relay answers of every wrap that counts as a delivery. */
    internal class Delivery(
        val fields: Map<String, Any?>,
        val acks: List<Map<NormalizedRelayUrl, PublishResult>>,
    ) {
        /**
         * Emits [fields] + [extra] and returns 0, unless no relay took a wrap to anyone else: then it fails as
         * every publish verb does ([RawEventSupport.publishGuard]: `rejected` when a relay said
         * `OK false`, `timeout` when none answered), still reporting each recipient.
         */
        fun emit(extra: Map<String, Any?> = emptyMap()): Int {
            guard(extra)?.let { return it }
            Output.emit(fields + extra)
            return 0
        }

        /** The error exit code when no relay accepted any wrap, else null. */
        fun guard(extra: Map<String, Any?> = emptyMap()): Int? {
            if (acks.any { ack -> ack.values.any { it.accepted } }) return null
            // One answer per relay for the guard: a refusal over a transport failure, since one
            // relay that said `OK false` makes the whole send a rejection, not a timeout.
            val merged = HashMap<NormalizedRelayUrl, PublishResult>()
            acks.forEach { ack ->
                ack.forEach { (relay, result) ->
                    val seen = merged[relay]
                    if (seen == null || (seen.isTransportFailure && !result.isTransportFailure)) merged[relay] = result
                }
            }
            return RawEventSupport.publishGuard(merged, fields["event_id"] as String, extra = fields - "event_id" + extra)
        }
    }

    /**
     * The rumor [id] among the gift wraps to us: those the store holds first, then those our
     * inbox relays send, stopping at the one that holds it. Null when none of them does.
     */
    internal suspend fun findRumor(
        ctx: Context,
        id: HexKey,
        timeoutSecs: Long,
    ): Event? {
        val reqs = giftWrapReqs(DmInbox.relays(ctx), ctx.signer.pubKey, null)
        val opened = HashSet<HexKey>()
        val stored =
            reqs
                .flatMap { it.values.flatten() }
                .distinct()
                .flatMap { ctx.store.query<Event>(it) }
        for (event in stored) {
            if (event !is GiftWrapEvent || !opened.add(event.id)) continue
            val inner = event.unwrapAndUnsealOrNull(ctx.signer) ?: continue
            if (inner.id == id) return inner
        }
        return try {
            for (req in reqs) {
                ctx.client.fetchAllBounded(ctx.dialable(req), idleTimeoutMs = timeoutSecs * 1000) { _, event ->
                    val kept = ctx.verifyAndStore(event)
                    if (event is GiftWrapEvent && opened.add(event.id)) {
                        val inner = event.unwrapAndUnsealOrNull(ctx.signer)
                        if (inner?.id == id) throw RumorFound(inner)
                    }
                    kept
                }
            }
            null
        } catch (found: RumorFound) {
            found.rumor
        }
    }

    /** Ends [findRumor]'s fetch at the wrap holding the rumor, which closes the subscription. */
    private class RumorFound(
        val rumor: Event,
    ) : Exception("rumor found")

    /**
     * What to ask [inbox] for the wraps to [me]: the stored ones (1059) and the ephemeral ones (21059,
     * which carry disposable DMs), as two REQs. Never merge them: see [filterGiftWrapsToPubkey].
     */
    internal fun giftWrapReqs(
        inbox: Set<NormalizedRelayUrl>,
        me: HexKey,
        since: Long?,
    ): List<Map<NormalizedRelayUrl, List<Filter>>> =
        listOf(
            inbox.flatMap { filterGiftWrapsToPubkey(it, me, since) },
            inbox.flatMap { filterEphemeralWrapsToPubkey(it, me, since) },
        ).map { req -> req.groupBy({ it.relay }, { it.filter }) }

    /**
     * Two modes:
     *
     *  - **Upload mode** (`--file PATH [--server URL]`): generate a random
     *    AES-GCM cipher, encrypt the local file (its metadata stripped first, as the
     *    app's chat upload does, unless `--keep-metadata`), upload the ciphertext to
     *    the Blossom server, then publish a kind:15 referencing the returned URL. The
     *    hash, size, dimensions, mime type, blurhash and thumbhash from the upload are
     *    folded into the event.
     *
     *  - **Reference mode** (positional URL + `--key HEX --nonce HEX`):
     *    the file is already uploaded somewhere; just publish a kind:15
     *    pointing at it. Caller-supplied flags fill in the metadata.
     *
     * Either way the kind:15 is the chat's ([dmFileTemplate]: `alt`, content warning, every
     * recipient of the room) and goes out through the app's sender.
     */
    private suspend fun sendFile(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val strict = strict(args)
        val pow = (powFlag(args) as? PowFlag.Ok ?: return 2).bits
        val caption = args.flag("alt")
        val warning = args.flag("cw")
        val unencrypted = args.bool("unencrypted")
        val file = args.flag("file")?.let(::File)
        val recipientInput = args.positionalOrNull(0) ?: return Output.error("bad_args", USAGE_SEND_FILE)
        val url = if (file != null) null else args.positionalOrNull(1) ?: return Output.error("bad_args", USAGE_SEND_FILE)
        val serverFlag = BlossomArgs.server(args)
        args.rejectUnknown(FLAG_MIME_TYPE, "key", "nonce", "hash", "original-hash", "size", "dim", "blurhash", "thumbhash", "keep-metadata")
        if (file != null && !file.isFile) return Output.error("bad_args", "file does not exist: ${file.absolutePath}")
        if (unencrypted && file == null) return Output.error("bad_args", "--unencrypted goes with --file; send an existing link with `dm send`")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val recipients = parseRecipients(ctx, recipientInput)
            val server =
                if (file == null) {
                    ""
                } else {
                    serverFlag ?: ctx.accountBlossomServers().firstOrNull()
                        ?: return Output.error("no_server", "you have no media server list (kind 10063); pass --server URL")
                }
            val notes = roomCache(ctx, (recipients + ctx.signer.pubKey).distinct())
            val sender = CliSender(ctx, NoteSupport.planner(ctx, notes, everywhere = false), strict, pow)
            // Before the upload: a file nobody can be told about would stay on the server.
            if (file != null) sender.refusal(recipients)?.let { return it }
            if (unencrypted) return sendPlainFile(ctx, args, file!!, server, recipients, caption, warning, notes, sender)

            val (upload, summary) =
                if (file != null) {
                    uploadedFile(ctx, args, file, server) ?: return 1
                } else {
                    referencedFile(url!!, args) ?: return 1
                }

            val template: EventTemplate<ChatMessageEncryptedFileHeaderEvent> =
                dmFileTemplate(recipients.map { notes.user(it).toPTag() }, upload, caption, warning)
            return sender.run(summary) { Nip17DmSender(it).sendFile(template) }
        }
    }

    /**
     * `--unencrypted`: what the app offers when a server refuses encrypted files. The plain file is
     * uploaded and the message is its link with the file's `imeta` ([dmHiddenLinkTemplate]): the
     * message is private, the file is not.
     */
    private suspend fun sendPlainFile(
        ctx: Context,
        args: Args,
        file: File,
        server: String,
        recipients: List<HexKey>,
        caption: String?,
        warning: String?,
        notes: OneShotNoteCache,
        sender: CliSender,
    ): Int {
        val options = MediaUploads.Options(server, mirror = false, keepMetadata = args.bool("keep-metadata"), quality = null, mimeType = args.flag(FLAG_MIME_TYPE), fallback = false)
        val uploaded = MediaUploads.upload(ctx, file, options, caption ?: "Uploading ${file.name}")
        val url = uploaded.url
        val meta = uploaded.header
        val mimeType = uploaded.mimeType
        val imeta =
            IMetaTagBuilder(url)
                .apply {
                    hash(meta.hash)
                    size(meta.size)
                    mimeType(mimeType)
                    meta.dim?.let { dims(it) }
                    meta.blurHash?.let { blurhash(it.blurhash) }
                    meta.thumbHash?.let { thumbhash(it.thumbhash) }
                    caption?.let { alt(it) }
                    warning?.let { sensitiveContent(it) }
                }.build()
        val template = dmHiddenLinkTemplate(recipients.map { notes.user(it).toPTag() }, url, listOf(imeta), warning)
        return sender.run(mapOf("url" to url, "hash" to meta.hash, "size" to meta.size, "mime_type" to mimeType, "encrypted" to false, "metadata" to uploaded.metadata.code)) { Nip17DmSender(it).sendMessage(template) }
    }

    /**
     * Upload mode: read the local file, encrypt with a fresh AESGCM key,
     * push the ciphertext to a Blossom server. Returns the upload plus an `extra` map that
     * surfaces the upload's cipher material on stdout so callers can re-share or republish
     * the same blob without re-uploading.
     */
    private suspend fun uploadedFile(
        ctx: Context,
        args: Args,
        file: File,
        server: String,
    ): Pair<DmFileUpload, Map<String, Any?>>? {
        val cipher = AESGCM()
        // The apps' upload: ServerUploader through FileUploader (one token, the served file checked).
        var outcome = MetadataOutcome.KEPT
        val uploaded =
            try {
                MediaUploads.withStripped(file, args.bool("keep-metadata")) { cleaned ->
                    MediaUploads.warn(cleaned, file.name)
                    outcome = cleaned.outcome
                    val uploader = FileUploader({ ctx.blossom }, readMetadata = { MediaMetadataReader.compute(it.readBytes(), cleaned.mimeType) })
                    uploader.uploadEncrypted(cleaned.file, cipher, server, ctx.signer)
                }
            } catch (e: UploadFailedException) {
                Output.error("upload_failed", "Blossom server $server: ${e.message}")
                return null
            }
        val uploadedUrl =
            uploaded.blossom.url ?: run {
                Output.error("upload_failed", "Blossom server $server returned no URL")
                return null
            }
        val mimeType = args.flag(FLAG_MIME_TYPE) ?: uploaded.metadata.mimeType
        val dimension = uploaded.metadata.width?.let { w -> uploaded.metadata.height?.let { h -> DimensionTag(w, h) } }
        val upload =
            DmFileUpload(
                url = uploadedUrl,
                cipher = cipher,
                mimeType = mimeType,
                hash = uploaded.encryptedHash,
                originalHash = uploaded.metadata.sha256,
                size = uploaded.encryptedSize,
                dimension = dimension,
                blurhash = uploaded.metadata.blurhash,
                thumbhash = uploaded.metadata.thumbhash,
            )
        val summary =
            mapOf(
                "url" to uploadedUrl,
                "encryption_key" to cipher.keyBytes.toHexKey(),
                "encryption_nonce" to cipher.nonce.toHexKey(),
                "encrypted_hash" to uploaded.encryptedHash,
                "encrypted_size" to uploaded.encryptedSize,
                "original_hash" to uploaded.metadata.sha256,
                "mime_type" to mimeType,
                "metadata" to outcome.code,
            )
        return upload to summary
    }

    /**
     * Reference mode: the file is already uploaded somewhere; the user
     * hands us the URL + cipher key/nonce + whatever metadata they want
     * stamped onto the kind:15.
     */
    private fun referencedFile(
        url: String,
        args: Args,
    ): Pair<DmFileUpload, Map<String, Any?>>? {
        val keyHex = args.requireFlag("key")
        val nonceHex = args.requireFlag("nonce")
        val keyBytes =
            runCatching { keyHex.hexToByteArray() }.getOrElse {
                Output.error("bad_args", "--key must be hex (got ${keyHex.length} chars)")
                return null
            }
        val nonceBytes =
            runCatching { nonceHex.hexToByteArray() }.getOrElse {
                Output.error("bad_args", "--nonce must be hex (got ${nonceHex.length} chars)")
                return null
            }
        val dimension =
            args.flag("dim")?.let { raw ->
                val match =
                    Regex("^(\\d+)x(\\d+)$").matchEntire(raw)
                        ?: run {
                            Output.error("bad_args", "--dim must be WxH (got '$raw')")
                            return null
                        }
                DimensionTag(match.groupValues[1].toInt(), match.groupValues[2].toInt())
            }
        val upload =
            DmFileUpload(
                url = url,
                cipher = AESGCM(keyBytes, nonceBytes),
                mimeType = args.flag(FLAG_MIME_TYPE),
                hash = args.flag("hash"),
                originalHash = args.flag("original-hash"),
                size = args.intFlagOrNull("size", min = 0),
                dimension = dimension,
                blurhash = args.flag("blurhash"),
                thumbhash = args.flag("thumbhash"),
            )
        return upload to emptyMap()
    }

    private const val FLAG_MIME_TYPE = "mime-type"

    private const val USAGE_SEND_FILE: String =
        "dm send-file <recipient>[,<recipient>…] [--file PATH [--server URL] [--keep-metadata] [--unencrypted] | URL --key HEX --nonce HEX] " +
            "[--mime-type M] [--hash HEX] [--original-hash HEX] [--size N] [--dim WxH] [--blurhash S] [--thumbhash S] " +
            "[--alt TEXT] [--cw REASON] [--pow BITS] [--strict]"
}
