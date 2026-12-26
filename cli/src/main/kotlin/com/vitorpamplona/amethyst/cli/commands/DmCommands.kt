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
import com.vitorpamplona.amethyst.cli.AwaitTimeout
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.chats.privateDM.history.visibleDmRumors
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.DmFileUpload
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.Nip17DmSender
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.Nip17SendPort
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.dmFileTemplate
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.dmMessageTemplate
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.privateDeletionRecipients
import com.vitorpamplona.amethyst.commons.model.BroadcastRelayPlanner
import com.vitorpamplona.amethyst.commons.model.chats.ChatFeedType
import com.vitorpamplona.amethyst.commons.model.nip17Dms.Nip17WrapRelaySet
import com.vitorpamplona.amethyst.commons.model.nip17Dms.Nip17WrapRelays
import com.vitorpamplona.amethyst.commons.model.nip30CustomEmojis.customEmojiTagsIn
import com.vitorpamplona.amethyst.commons.relayClient.nip17Dm.filterEphemeralWrapsToPubkey
import com.vitorpamplona.amethyst.commons.relayClient.nip17Dm.filterGiftWrapsToPubkey
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.amethyst.commons.service.upload.FileUploader
import com.vitorpamplona.amethyst.commons.service.uploads.UploadFailedException
import com.vitorpamplona.crypto.aes.AESGCM
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllWithHooks
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip04Dm.messages.EncryptedDmEvent
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip14Subject.subject
import com.vitorpamplona.quartz.nip17Dm.NIP17Factory
import com.vitorpamplona.quartz.nip17Dm.base.BaseDMGroupEvent
import com.vitorpamplona.quartz.nip17Dm.files.ChatMessageEncryptedFileHeaderEvent
import com.vitorpamplona.quartz.nip17Dm.messages.ChatMessageEvent
import com.vitorpamplona.quartz.nip17Dm.settings.DmRelayListEvent
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip30CustomEmoji.CustomEmoji
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip94FileMetadata.tags.DimensionTag
import com.vitorpamplona.quartz.utils.runCatchingCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import java.io.File

/**
 * NIP-17 direct-message verbs, on the app's own code path: the message is the DM composer's
 * ([dmMessageTemplate], after the composer's [com.vitorpamplona.amethyst.commons.model.composer.NewMessageTagger]
 * and custom-emoji pass), a file is the chat's kind 15 ([dmFileTemplate]), the send is the app's
 * [Nip17DmSender] (rumor, seals, wraps, gift-wrap proof of work), each wrap goes where the app
 * routes it ([BroadcastRelayPlanner.computeGiftWrapRelays] → [Nip17WrapRelays]), and `dm list`
 * shows what the app's chat shows ([visibleDmRumors]: gift-wrapped deletions and expirations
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
        |Direct messages (NIP-17):
        |  dm send RECIPIENT[,RECIPIENT…] TEXT        send a gift-wrapped DM (kind:14), as the app's
        |    [--subject S] [--cw REASON]              composer does; several recipients make a group
        |    [--expiration TS] [--pow BITS]           room; --reply-to answers a DM in your inbox in
        |    [--reply-to EVENT_ID] [--timeout SECS]   its room: recipients may be left out, any given
        |    [--strict]                               must be in that room; wraps are mined as your
        |                                             PoW settings say (gift wraps), --pow BITS
        |                                             overrides (0: not mined); nothing goes out
        |                                             while NIP-17 is off (`amy settings`);
        |                                             --strict delivers only to kind:10050 inboxes
        |  dm react EVENT_ID EMOJI                    react (kind:7) to a DM in your inbox, wrapped
        |    [--timeout SECS] [--strict]              to everyone in its room
        |  dm delete EVENT_ID [--timeout SECS]        delete one of your DMs or DM reactions: a
        |    [--strict]                               kind:5 gift-wrapped to its room
        |  dm send-file RECIPIENT[,…] --file PATH     encrypt + upload to Blossom + publish kind:15
        |    --server URL [--mime-type M]             (metadata stripped unless --keep-metadata)
        |    [--alt TEXT] [--cw REASON] [--keep-metadata]
        |  dm send-file RECIPIENT[,…] URL --key HEX   reference-mode: file already uploaded
        |    --nonce HEX [--mime-type M] [--hash H]
        |    [--original-hash H] [--size N] [--dim WxH]
        |    [--blurhash S] [--thumbhash S] [--alt TEXT] [--cw REASON]
        |  dm list [USER] [--peer USER] [--since TS]  list decrypted DMs (kind:14 text, kind:15 file,
        |          [--limit N] [--timeout SECS]        kind:7 reaction: `type` text|file|reaction,
        |          [--nip04]                           with reply_to and subject; --nip04 adds legacy
        |                                              kind:4 DMs, `type` nip04); deleted and expired
        |                                              messages are left out; positional USER is an
        |                                              alternative to --peer (the flag wins);
        |                                              default --limit 50
        |  dm await [USER] --match TEXT               wait for a matching DM (positional USER or
        |           [--peer USER] [--timeout SECS]     --peer; the flag wins; default 30s,
        |                                              exit 124 on timeout)
        """.trimMargin()

    /** Flags that never take a value, so `--strict npub1… text` keeps its positionals. */
    private val BOOLEAN_FLAGS = setOf("strict", "allow-fallback", "keep-metadata", "nip04")

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "dm",
            tail,
            "dm <send|send-file|react|delete|list|await> …",
            help = USAGE,
            routes =
                mapOf(
                    "send" to { rest -> send(dataDir, rest) },
                    "send-file" to { rest -> sendFile(dataDir, rest) },
                    "react" to { rest -> react(dataDir, rest) },
                    "delete" to { rest -> delete(dataDir, rest) },
                    "list" to { rest -> list(dataDir, rest) },
                    "await" to { rest -> await(dataDir, rest) },
                ),
        )

    /** `--strict`, plus the old `--allow-fallback`, now the default and accepted for old scripts. */
    private fun strict(args: Args): Boolean {
        args.bool("allow-fallback")
        return args.bool("strict")
    }

    private suspend fun send(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, booleanFlags = BOOLEAN_FLAGS)
        val strict = strict(args)
        val subject = args.flag("subject")
        val warning = args.flag("cw")
        val expiresAt = args.flag("expiration")?.let { it.toLongOrNull() ?: return Output.error("bad_args", "--expiration must be a unix timestamp") }
        val pow = (powFlag(args) as? PowFlag.Ok ?: return 2).bits
        val replyTo = args.flag("reply-to")
        val timeoutSecs = args.longFlag("timeout", 8)
        args.rejectUnknown()
        val usage = "dm send <recipient>[,<recipient>…] <text> [--subject S] [--cw REASON] [--expiration TS] [--pow BITS] [--reply-to EVENT_ID [--timeout SECS]] [--strict]"
        // A reply's room is the replied message's, so its recipients may be left out: `dm send --reply-to ID TEXT`.
        val recipientInput: String?
        val text: String
        when {
            args.positional.size >= 2 -> {
                recipientInput = args.positional(0, "recipient")
                text = args.positional(1, "text")
            }

            replyTo != null && args.positional.size == 1 -> {
                recipientInput = null
                text = args.positional(0, "text")
            }

            else -> {
                return Output.error("bad_args", usage)
            }
        }

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val recipients = recipientInput?.let { parseRecipients(ctx, it) ?: return Output.error("bad_args", usage) }.orEmpty()
            val reply =
                if (replyTo != null) {
                    // A reply goes to the room of the message it answers (ChatMessageEvent.reply), as in the app.
                    val target =
                        findRumor(ctx, replyTo, timeoutSecs) as? BaseDMGroupEvent
                            ?: return Output.error("not_found", "no DM $replyTo in your inbox")
                    // Never dropped silently: a recipient outside that room would be a different chat.
                    val outside = recipients - target.groupMembers()
                    if (outside.isNotEmpty()) {
                        return Output.error(
                            "bad_args",
                            "--reply-to answers in the room of $replyTo; not in it: ${outside.joinToString(",")}",
                            mapOf("room" to target.groupMembers().sorted()),
                        )
                    }
                    target
                } else {
                    null
                }
            val room = reply?.groupMembers()?.toList() ?: (recipients + ctx.signer.pubKey).distinct()
            val notes = roomCache(ctx, room)
            // The composer's tagging: `@npub`/`note1` words become `nostr:` links; the room stays its p-tags.
            val tagged = notes.tag(text)
            val template =
                dmMessageTemplate(
                    message = tagged.message,
                    room = recipients.map { notes.user(it).toPTag() },
                    reply = reply?.let { EventHintBundle(it) },
                    emojis = emojiTags(ctx, tagged.message, timeoutSecs),
                    subject = subject,
                    warning = warning,
                    expiresAt = expiresAt,
                )
            val sender = CliSender(ctx, NoteSupport.planner(ctx, notes, everywhere = false), strict, pow)
            return sender.run { Nip17DmSender(it).sendMessage(template) }
        }
    }

    /**
     * `dm react EVENT_ID EMOJI`: a NIP-25 reaction to a DM in the inbox, gift-wrapped (as a rumor) to
     * everyone in that DM's room and to ourselves, the way the app reacts inside a chat
     * ([NIP17Factory.createReactionWithinGroup]).
     */
    private suspend fun react(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, booleanFlags = BOOLEAN_FLAGS)
        val strict = strict(args)
        val timeoutSecs = args.longFlag("timeout", 8)
        args.rejectUnknown()
        if (args.positional.size < 2) return Output.error("bad_args", "dm react <event_id> <emoji> [--strict]")
        val targetId = args.positional(0, "event_id")
        val emoji = args.positional(1, "emoji")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val target =
                findRumor(ctx, targetId, timeoutSecs) as? BaseDMGroupEvent
                    ?: return Output.error("not_found", "no DM $targetId in your inbox")
            val room = target.groupMembers().filter { it != ctx.signer.pubKey }
            val notes = roomCache(ctx, target.groupMembers().toList())
            val sender = CliSender(ctx, NoteSupport.planner(ctx, notes, everywhere = false), strict, pow = 0)
            val result = NIP17Factory().createReactionWithinGroup(emoji, EventHintBundle<Event>(target), room, ctx.signer)
            return sender.publish(result, extra = mapOf("target" to targetId, "content" to emoji))
        }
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
        val args = Args(rest, booleanFlags = BOOLEAN_FLAGS)
        val strict = strict(args)
        val timeoutSecs = args.longFlag("timeout", 8)
        args.rejectUnknown()
        val targetId = args.positionalOrNull(0) ?: return Output.error("bad_args", "dm delete <event_id> [--timeout SECS] [--strict]")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val target = findRumor(ctx, targetId, timeoutSecs) ?: return Output.error("not_found", "no DM $targetId in your inbox")
            if (target !is BaseDMGroupEvent && target !is ReactionEvent) return Output.error("bad_args", "$targetId is not a DM or a DM reaction (kind ${target.kind})")
            if (target.pubKey != ctx.signer.pubKey) return Output.error("bad_args", "$targetId is not yours; only its author can delete it")
            val recipients = privateDeletionRecipients(target, ctx.signer.pubKey)
            val notes = roomCache(ctx, recipients + ctx.signer.pubKey)
            val sender = CliSender(ctx, NoteSupport.planner(ctx, notes, everywhere = false), strict, pow = 0)
            val result = NIP17Factory().createDeletionNIP17(DeletionRequestEvent.build(listOf(target)), recipients, ctx.signer)
            return sender.publish(result, extra = mapOf("target" to targetId))
        }
    }

    /** The recipients in a comma-separated [input], resolved; null when none is given. */
    private suspend fun parseRecipients(
        ctx: Context,
        input: String,
    ): List<HexKey>? =
        input
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { ctx.requireUserHex(it) }
            .distinct()
            .ifEmpty { null }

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
    private suspend fun roomCache(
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
    private class NoDmRelays(
        val recipient: HexKey,
    ) : Exception("no DM relays for $recipient")

    /**
     * amy as the port of the app's NIP-17 sender: its signer, the account's Messages switch for
     * NIP-17 and its gift-wrap PoW setting (`Account.powDifficultyFor`; `--pow` overrides it,
     * mined here, there is no background queue), and a delivery that publishes each wrap where
     * [planner] routes it and waits for the relays' OKs, reporting them per recipient.
     */
    private class CliSender(
        private val ctx: Context,
        private val planner: BroadcastRelayPlanner,
        private val strict: Boolean,
        private val pow: Int?,
    ) {
        private var delivered: Delivery? = null

        fun relaysFor(wrap: GiftWrapEvent): Nip17WrapRelaySet = planner.computeGiftWrapRelays(wrap).let { if (strict) Nip17WrapRelays.strict(it) else it }

        /** Runs [send] through the shared sender and emits what it delivered. */
        suspend fun run(
            extra: Map<String, Any?> = emptyMap(),
            send: suspend (Nip17SendPort) -> NIP17Factory.Result?,
        ): Int {
            // Only a send reads the account's settings: a reaction or deletion inside a DM is not mined.
            val account = ctx.account()
            val difficulty = account.powDifficultyFor(GiftWrapEvent.KIND, pow)
            val port =
                object : Nip17SendPort {
                    override val signer: NostrSigner = ctx.signer

                    override fun nip17Enabled() = account.chatFeedToggles.isEnabled(ChatFeedType.NIP17)

                    override fun wrapPowDifficulty() = difficulty

                    override suspend fun deliver(result: NIP17Factory.Result) {
                        delivered = deliverAll(result)
                    }
                }
            if (!port.nip17Enabled()) return Output.error("nip17_off", "NIP-17 is off in your Messages settings, so the app would not send this; turn it on with `amy settings set nip17 on`")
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

        private fun noRelays(target: HexKey): Int {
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
                    Triple(wrap, target, relaysFor(wrap))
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
                acks,
            )
        }
    }

    /** What a send delivered: its output, and every wrap's relay answers. */
    internal class Delivery(
        val fields: Map<String, Any?>,
        val acks: List<Map<NormalizedRelayUrl, PublishResult>>,
    ) {
        /**
         * Emits [fields] + [extra] and returns 0, unless no relay took any wrap: then it fails as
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
        val reqs = giftWrapReqs(inbox(ctx), ctx.signer.pubKey, null)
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
                ctx.client.fetchAllWithHooks(ctx.dialable(req), idleTimeoutMs = timeoutSecs * 1000, pendingOnAuthRequired = true) { _, event ->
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

    private suspend fun inbox(ctx: Context) =
        ctx
            .inboxRelays()
            .ifEmpty { ctx.outboxRelays() }
            .ifEmpty { ctx.bootstrapRelays() }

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

    /** Sends [reqs] side by side and returns what all of them brought. */
    private suspend fun drainAll(
        ctx: Context,
        reqs: List<Map<NormalizedRelayUrl, List<Filter>>>,
        idleTimeoutMs: Long,
    ): List<Pair<NormalizedRelayUrl, Event>> =
        coroutineScope {
            reqs.map { async { ctx.drain(it, idleTimeoutMs) } }.awaitAll().flatten()
        }

    /**
     * Two modes:
     *
     *  - **Upload mode** (`--file PATH --server URL`): generate a random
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
        val args = Args(rest, booleanFlags = BOOLEAN_FLAGS)
        val strict = strict(args)
        val pow = (powFlag(args) as? PowFlag.Ok ?: return 2).bits
        val caption = args.flag("alt")
        val warning = args.flag("cw")
        args.rejectUnknown("file", "server", FLAG_MIME_TYPE, "key", "nonce", "hash", "original-hash", "size", "dim", "blurhash", "thumbhash", "keep-metadata")
        val recipientInput = args.positionalOrNull(0) ?: return Output.error("bad_args", USAGE_SEND_FILE)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val recipients = parseRecipients(ctx, recipientInput) ?: return Output.error("bad_args", USAGE_SEND_FILE)

            val (upload, summary) =
                if (args.flag("file") != null) {
                    uploadedFile(ctx, args) ?: return 1
                } else {
                    referencedFile(args) ?: return 1
                }

            val notes = roomCache(ctx, (recipients + ctx.signer.pubKey).distinct())
            val template: EventTemplate<ChatMessageEncryptedFileHeaderEvent> =
                dmFileTemplate(recipients.map { notes.user(it).toPTag() }, upload, caption, warning)
            val sender = CliSender(ctx, NoteSupport.planner(ctx, notes, everywhere = false), strict, pow)
            return sender.run(summary) { Nip17DmSender(it).sendFile(template) }
        }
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
    ): Pair<DmFileUpload, Map<String, Any?>>? {
        val file = File(args.requireFlag("file"))
        if (!file.exists()) {
            Output.error("bad_args", "file does not exist: ${file.absolutePath}")
            return null
        }
        val server = args.requireFlag("server")
        val cipher = AESGCM()
        // The apps' upload: ServerUploader through FileUploader (one token, the served file checked).
        val uploaded =
            try {
                FileUploader({ ctx.blossom }).uploadEncrypted(file, cipher, server, ctx.signer, stripExif = !args.bool("keep-metadata"))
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
            )
        return upload to summary
    }

    /**
     * Reference mode: the file is already uploaded somewhere; the user
     * hands us the URL + cipher key/nonce + whatever metadata they want
     * stamped onto the kind:15.
     */
    private fun referencedFile(args: Args): Pair<DmFileUpload, Map<String, Any?>>? {
        val url =
            args.positionalOrNull(1) ?: run {
                Output.error("bad_args", USAGE_SEND_FILE)
                return null
            }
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
                size = args.flag("size")?.toIntOrNull(),
                dimension = dimension,
                blurhash = args.flag("blurhash"),
                thumbhash = args.flag("thumbhash"),
            )
        return upload to emptyMap()
    }

    private const val FLAG_MIME_TYPE = "mime-type"

    private const val USAGE_SEND_FILE: String =
        "dm send-file <recipient>[,<recipient>…] [--file PATH --server URL [--keep-metadata] | URL --key HEX --nonce HEX] " +
            "[--mime-type M] [--hash HEX] [--original-hash HEX] [--size N] [--dim WxH] [--blurhash S] [--thumbhash S] " +
            "[--alt TEXT] [--cw REASON] [--pow BITS] [--strict]"

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, booleanFlags = BOOLEAN_FLAGS)
        // `--peer` wins over the optional positional USER when both are given.
        val peerInput = args.flag("peer") ?: args.positionalOrNull(0)
        val sinceFlag = args.flag("since")?.toLongOrNull()
        val limit = args.intFlag("limit", 50)
        val timeoutSecs = args.longFlag("timeout", 8)
        val withNip04 = args.bool("nip04")
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val peerHex = peerInput?.let { ctx.requireUserHex(it) }

            val inbox = inbox(ctx)
            if (inbox.isEmpty()) return Output.error("no_inbox_relays", "configure relays or bootstrap defaults first")

            val advanceCursor = peerInput == null && sinceFlag == null
            val since = sinceFlag ?: ctx.state.giftWrapSince

            val reqs = giftWrapReqs(inbox, ctx.signer.pubKey, since)
            val raw = drainAll(ctx, reqs, idleTimeoutMs = timeoutSecs * 1000)
            // The wraps this machine already holds count too: a deletion that arrived on an earlier
            // run still removes the message it names.
            val stored =
                reqs
                    .flatMap { it.values.flatten() }
                    .distinct()
                    .flatMap { ctx.store.query<Event>(it) }
                    .map { null to it }

            val messages = decryptDms(ctx, raw + stored, peerHex) + if (withNip04) nip04Dms(ctx, peerHex, sinceFlag, timeoutSecs) else emptyList()
            val out =
                messages
                    .sortedBy { it.createdAt }
                    .takeLast(limit)
                    .map { it.toJson() }

            if (advanceCursor) {
                val maxSeen = messages.maxOfOrNull { it.createdAt }
                if (maxSeen != null) ctx.state.giftWrapSince = maxSeen
            }

            Output.emit(
                mapOf(
                    "peer" to peerHex,
                    "messages" to out,
                ),
            )
            return 0
        }
    }

    private suspend fun await(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        // `--peer` wins over the optional positional USER when both are given.
        val peerInput =
            args.flag("peer") ?: args.positionalOrNull(0)
                ?: return Output.error("bad_args", "dm await [USER] --match TEXT (positional USER or --peer)")
        val match = args.requireFlag("match")
        val timeoutSecs = args.longFlag("timeout", 30)
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val peerHex = ctx.requireUserHex(peerInput)

            val inbox =
                ctx
                    .inboxRelays()
                    .ifEmpty { ctx.outboxRelays() }
                    .ifEmpty { ctx.bootstrapRelays() }
            if (inbox.isEmpty()) return Output.error("no_inbox_relays", "configure relays or bootstrap defaults first")

            val deadline = System.currentTimeMillis() + timeoutSecs * 1000
            var since = ctx.state.giftWrapSince

            while (System.currentTimeMillis() < deadline) {
                val raw = drainAll(ctx, giftWrapReqs(inbox, ctx.signer.pubKey, since), idleTimeoutMs = 3_000)
                val messages = decryptDms(ctx, raw, peerHex)
                // Match against the text body for kind:14 and against the URL
                // for kind:15 — both are exposed as `searchText` so callers
                // can grep for either with one --match flag.
                val hit = messages.firstOrNull { match in it.searchText }
                if (hit != null) {
                    Output.emit(hit.toJson())
                    return 0
                }
                val maxSeen = messages.maxOfOrNull { it.createdAt }
                if (maxSeen != null && (since == null || maxSeen > since)) since = maxSeen
                delay(2_000)
            }
            throw AwaitTimeout("no DM from $peerHex matching '$match' within ${timeoutSecs}s")
        }
    }

    private sealed interface DecryptedDm {
        val id: HexKey
        val wrapId: HexKey
        val from: HexKey
        val to: List<HexKey>
        val createdAt: Long
        val relay: String
        val searchText: String

        fun toJson(): Map<String, Any?>
    }

    private data class TextDm(
        override val id: HexKey,
        override val wrapId: HexKey,
        override val from: HexKey,
        override val to: List<HexKey>,
        val content: String,
        val replyTo: List<HexKey>,
        val subject: String?,
        override val createdAt: Long,
        override val relay: String,
    ) : DecryptedDm {
        override val searchText: String get() = content

        override fun toJson(): Map<String, Any?> =
            mapOf(
                "type" to "text",
                "event_id" to id,
                "wrap_id" to wrapId,
                "author" to from,
                "to" to to,
                "content" to content,
                "reply_to" to replyTo,
                "subject" to subject,
                "created_at" to createdAt,
                "relay" to relay,
            )
    }

    /** A NIP-25 reaction that arrived inside a gift wrap (a rumor, not a public kind:7). */
    private data class ReactionDm(
        override val id: HexKey,
        override val wrapId: HexKey,
        override val from: HexKey,
        override val to: List<HexKey>,
        val content: String,
        val target: List<HexKey>,
        override val createdAt: Long,
        override val relay: String,
    ) : DecryptedDm {
        override val searchText: String get() = content

        override fun toJson(): Map<String, Any?> =
            mapOf(
                "type" to "reaction",
                "event_id" to id,
                "wrap_id" to wrapId,
                "author" to from,
                "to" to to,
                "content" to content,
                "target" to target,
                "created_at" to createdAt,
                "relay" to relay,
            )
    }

    private data class FileDm(
        override val id: HexKey,
        override val wrapId: HexKey,
        override val from: HexKey,
        override val to: List<HexKey>,
        val url: String,
        val mimeType: String?,
        val encryptionAlgo: String?,
        val decryptionKey: String?,
        val decryptionNonce: String?,
        val hash: String?,
        val originalHash: String?,
        val size: Int?,
        val dimensions: String?,
        val blurhash: String?,
        val replyTo: List<HexKey>,
        override val createdAt: Long,
        override val relay: String,
    ) : DecryptedDm {
        override val searchText: String get() = url

        override fun toJson(): Map<String, Any?> {
            val out =
                mutableMapOf<String, Any?>(
                    "type" to "file",
                    "event_id" to id,
                    "wrap_id" to wrapId,
                    "author" to from,
                    "to" to to,
                    "url" to url,
                    "created_at" to createdAt,
                    "relay" to relay,
                )
            if (mimeType != null) out["mime_type"] = mimeType
            if (encryptionAlgo != null) out["encryption_algorithm"] = encryptionAlgo
            if (decryptionKey != null) out["decryption_key"] = decryptionKey
            if (decryptionNonce != null) out["decryption_nonce"] = decryptionNonce
            if (hash != null) out["hash"] = hash
            if (originalHash != null) out["original_hash"] = originalHash
            if (size != null) out["size"] = size
            if (dimensions != null) out["dim"] = dimensions
            if (blurhash != null) out["blurhash"] = blurhash
            out["reply_to"] = replyTo
            return out
        }
    }

    /** A legacy NIP-04 DM (kind:4), decrypted. */
    private data class Nip04Dm(
        override val id: HexKey,
        override val from: HexKey,
        override val to: List<HexKey>,
        val content: String,
        val replyTo: HexKey?,
        override val createdAt: Long,
        override val relay: String,
    ) : DecryptedDm {
        override val wrapId: HexKey get() = id
        override val searchText: String get() = content

        override fun toJson(): Map<String, Any?> =
            mapOf(
                "type" to "nip04",
                "event_id" to id,
                "author" to from,
                "to" to to,
                "content" to content,
                "reply_to" to listOfNotNull(replyTo),
                "created_at" to createdAt,
                "relay" to relay,
            )
    }

    /**
     * Legacy NIP-04 DMs: those sent to us, from our NIP-65 inbox, and ours, from our outbox, read
     * the way the app's NIP-04 chat reads them (each side's own relays), with [peerHex] narrowing
     * both to one conversation.
     */
    private suspend fun nip04Dms(
        ctx: Context,
        peerHex: HexKey?,
        since: Long?,
        timeoutSecs: Long,
    ): List<DecryptedDm> {
        val me = ctx.signer.pubKey
        val toMe = Filter(kinds = listOf(EncryptedDmEvent.KIND), authors = peerHex?.let { listOf(it) }, tags = mapOf("p" to listOf(me)), since = since, limit = 500)
        val fromMe = Filter(kinds = listOf(EncryptedDmEvent.KIND), authors = listOf(me), tags = peerHex?.let { mapOf("p" to listOf(it)) }, since = since, limit = 500)
        val requests = ctx.nip65ReadRelays().associateWith { listOf(toMe) } + ctx.outboxRelays().associateWith { listOf(fromMe) }
        val relayOf = HashMap<HexKey, String>()
        ctx.drain(requests, idleTimeoutMs = timeoutSecs * 1000).forEach { (relay, event) -> relayOf.putIfAbsent(event.id, relay.url) }
        val events = (ctx.store.query<Event>(toMe) + ctx.store.query<Event>(fromMe)).filterIsInstance<EncryptedDmEvent>().distinctBy { it.id }
        return visibleDmRumors(events).filterIsInstance<EncryptedDmEvent>().mapNotNull { dm ->
            val text = runCatchingCancellable { dm.decryptContent(ctx.signer) }.getOrNull() ?: return@mapNotNull null
            Nip04Dm(dm.id, dm.pubKey, listOfNotNull(dm.recipientPubKey()), text, dm.replyTo(), dm.createdAt, relayOf[dm.id].orEmpty())
        }
    }

    /**
     * Opens every gift wrap in [raw] and keeps the DMs the app's chat would still show
     * ([visibleDmRumors]): a gift-wrapped kind:5 removes what its author deleted, and expired
     * messages are gone.
     */
    private suspend fun decryptDms(
        ctx: Context,
        raw: List<Pair<NormalizedRelayUrl?, Event>>,
        peerHex: HexKey?,
    ): List<DecryptedDm> {
        val opened = LinkedHashMap<HexKey, Pair<GiftWrapEvent, String>>()
        val rumors = mutableListOf<Event>()
        for ((relay, event) in raw) {
            if (event !is GiftWrapEvent) continue
            // Quartz's Rumor.mergeWith forces the inner event's pubkey to the
            // seal author's, so the NIP-17 §7 step-3 impersonation check is
            // already enforced upstream — no need to redo it here.
            val inner = event.unwrapAndUnsealOrNull(ctx.signer) ?: continue
            if (inner.id in opened) continue
            opened[inner.id] = event to relay?.url.orEmpty()
            rumors.add(inner)
        }
        val out = mutableListOf<DecryptedDm>()
        for (inner in visibleDmRumors(rumors)) {
            val (wrap, relay) = opened[inner.id] ?: continue
            if (inner is ReactionEvent) {
                // A reaction rumor p-tags only the reacted-to author; the wrap reached us, so we're in it.
                if (peerHex != null && peerHex != inner.pubKey && peerHex !in inner.originalAuthor()) continue
                out.add(ReactionDm(inner.id, wrap.id, inner.pubKey, inner.originalAuthor(), inner.content, inner.originalPost(), inner.createdAt, relay))
                continue
            }
            if (inner !is BaseDMGroupEvent) continue
            if (peerHex != null && peerHex !in inner.groupMembers()) continue
            out.add(toDecrypted(inner, wrap.id, relay) ?: continue)
        }
        return out
    }

    private fun toDecrypted(
        inner: BaseDMGroupEvent,
        wrapId: HexKey,
        relayUrl: String,
    ): DecryptedDm? =
        when (inner) {
            is ChatMessageEvent -> {
                TextDm(
                    id = inner.id,
                    wrapId = wrapId,
                    from = inner.pubKey,
                    to = inner.recipientsPubKey(),
                    content = inner.content,
                    replyTo = inner.replyTo(),
                    subject = inner.tags.subject(),
                    createdAt = inner.createdAt,
                    relay = relayUrl,
                )
            }

            is ChatMessageEncryptedFileHeaderEvent -> {
                FileDm(
                    id = inner.id,
                    wrapId = wrapId,
                    from = inner.pubKey,
                    to = inner.recipientsPubKey(),
                    url = inner.url(),
                    mimeType = inner.mimeType(),
                    encryptionAlgo = inner.algo(),
                    decryptionKey = inner.key()?.toHexKey(),
                    decryptionNonce = inner.nonce()?.toHexKey(),
                    hash = inner.hash(),
                    originalHash = inner.originalHash(),
                    size = inner.size(),
                    dimensions = inner.dimensions()?.let { "${it.width}x${it.height}" },
                    blurhash = inner.blurhash(),
                    replyTo = inner.replyTo(),
                    createdAt = inner.createdAt,
                    relay = relayUrl,
                )
            }

            else -> {
                null
            }
        }
}
