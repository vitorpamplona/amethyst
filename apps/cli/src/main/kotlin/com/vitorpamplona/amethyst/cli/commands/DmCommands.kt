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
import com.vitorpamplona.amethyst.commons.actions.DmActions
import com.vitorpamplona.amethyst.commons.relayClient.nip17Dm.filterGiftWrapsToPubkey
import com.vitorpamplona.amethyst.commons.service.upload.UploadOrchestrator
import com.vitorpamplona.marmot.RecipientRelayFetcher
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip14Subject.subject
import com.vitorpamplona.quartz.nip17Dm.NIP17Factory
import com.vitorpamplona.quartz.nip17Dm.base.BaseDMGroupEvent
import com.vitorpamplona.quartz.nip17Dm.files.ChatMessageEncryptedFileHeaderEvent
import com.vitorpamplona.quartz.nip17Dm.messages.ChatMessageEvent
import com.vitorpamplona.quartz.nip17Dm.messages.changeSubject
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import kotlinx.coroutines.delay

/**
 * NIP-17 direct-message verbs. All verbs reuse the Quartz gift-wrap pipeline
 * (NIP-17 chat message → NIP-59 seal → NIP-59 gift wrap via NIP-44) — this
 * file is pure orchestration over `quartz/` and `core/commons/`.
 *
 * Both kind:14 (text) and kind:15 (encrypted file header) are recognised on
 * receive; `dm send-file` publishes kind:15 with the AES-GCM key + nonce
 * carried in tags per NIP-17.
 *
 * NIP-17 says clients "shouldn't try" to send when the recipient hasn't
 * published a kind:10050. By default we honour that: an empty kind:10050
 * is a hard error. `--allow-fallback` opts back into the kind:10002 read
 * marker → bootstrap chain for the cases (interop tests, brand-new
 * accounts) where strict mode is too strict.
 */
object DmCommands {
    val USAGE: String =
        """
        |Direct messages (NIP-17):
        |  dm send RECIPIENT[,RECIPIENT…] TEXT        send a gift-wrapped DM (kind:14); several
        |    [--subject S]                            recipients make a group room; --reply-to
        |    [--reply-to EVENT_ID]                    answers a DM in your inbox, in its room: the
        |    [--timeout SECS]                         recipients may be left out, and any given must
        |    [--allow-fallback]                       be in that room (else bad_args); --timeout
        |                                             bounds the inbox search (default 8s)
        |                                             (default: only deliver to recipient's kind:10050)
        |  dm react EVENT_ID EMOJI                    react (kind:7) to a DM in your inbox, wrapped
        |    [--timeout SECS] [--allow-fallback]      to everyone in its room
        |  dm send-file RECIPIENT --file PATH         encrypt + upload to Blossom + publish kind:15
        |    --server URL [--mime-type M]
        |  dm send-file RECIPIENT URL --key HEX       reference-mode: file already uploaded
        |    --nonce HEX [--mime-type M] [--hash H]
        |    [--original-hash H] [--size N]
        |    [--dim WxH] [--blurhash S]
        |  dm list [USER] [--peer USER] [--since TS]  list decrypted DMs (kind:14 text, kind:15 file,
        |          [--limit N] [--timeout SECS]        kind:7 reaction: `type` text|file|reaction,
        |                                              with reply_to and subject); positional USER is
        |                                              an alternative to --peer (the flag wins);
        |                                              default --limit 50
        |  dm await [USER] --match TEXT               wait for a matching DM (positional USER or
        |           [--peer USER] [--timeout SECS]     --peer; the flag wins; default 30s,
        |                                              exit 124 on timeout)
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "dm",
            tail,
            "dm <send|send-file|react|list|await> …",
            help = USAGE,
            routes =
                mapOf(
                    "send" to { rest -> send(dataDir, rest) },
                    "send-file" to { rest -> sendFile(dataDir, rest) },
                    "react" to { rest -> react(dataDir, rest) },
                    "list" to { rest -> list(dataDir, rest) },
                    "await" to { rest -> await(dataDir, rest) },
                ),
        )

    private suspend fun send(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val allowFallback = args.bool("allow-fallback")
        val subject = args.flag("subject")
        val replyTo = args.flag("reply-to")
        val timeoutSecs = args.longFlag("timeout", 8)
        args.rejectUnknown()
        val usage = "dm send <recipient>[,<recipient>…] <text> [--subject S] [--reply-to EVENT_ID [--timeout SECS]] [--allow-fallback]"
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
            val recipients =
                recipientInput
                    ?.split(',')
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() }
                    ?.map { ctx.requireUserHex(it) }
                    ?.distinct()
                    .orEmpty()
            if (recipientInput != null && recipients.isEmpty()) return Output.error("bad_args", usage)
            val template =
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
                    ChatMessageEvent.reply(text, EventHintBundle(target)) { subject?.let { changeSubject(it) } }
                } else {
                    ChatMessageEvent.build(text, recipients.map { PTag(it) }) { subject?.let { changeSubject(it) } }
                }
            val result = NIP17Factory().createMessageNIP17(template, ctx.signer)
            return publishWraps(ctx, result, allowFallback)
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
        val args = Args(rest)
        val allowFallback = args.bool("allow-fallback")
        val timeoutSecs = args.longFlag("timeout", 8)
        args.rejectUnknown()
        if (args.positional.size < 2) return Output.error("bad_args", "dm react <event_id> <emoji> [--allow-fallback]")
        val targetId = args.positional(0, "event_id")
        val emoji = args.positional(1, "emoji")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val target =
                findRumor(ctx, targetId, timeoutSecs) as? BaseDMGroupEvent
                    ?: return Output.error("not_found", "no DM $targetId in your inbox")
            val room = target.groupMembers().filter { it != ctx.signer.pubKey }
            val result = NIP17Factory().createReactionWithinGroup(emoji, EventHintBundle<Event>(target), room, ctx.signer)
            return publishWraps(ctx, result, allowFallback, extra = mapOf("target" to targetId, "content" to emoji))
        }
    }

    /** The rumor [id] among the gift wraps in our inbox relays, or null when none of them holds it. */
    private suspend fun findRumor(
        ctx: Context,
        id: HexKey,
        timeoutSecs: Long,
    ): Event? {
        val inbox =
            ctx
                .inboxRelays()
                .ifEmpty { ctx.outboxRelays() }
                .ifEmpty { ctx.bootstrapRelays() }
        val filters =
            inbox
                .flatMap { filterGiftWrapsToPubkey(it, ctx.signer.pubKey, null) }
                .groupBy { it.relay }
                .mapValues { (_, v) -> v.map { it.filter } }
        for ((_, event) in ctx.drain(filters, idleTimeoutMs = timeoutSecs * 1000)) {
            if (event !is GiftWrapEvent) continue
            val inner = event.unwrapAndUnsealOrNull(ctx.signer) ?: continue
            if (inner.id == id) return inner
        }
        return null
    }

    /**
     * Two modes:
     *
     *  - **Upload mode** (`--file PATH --server URL`): generate a random
     *    AES-GCM cipher, encrypt the local file, upload the ciphertext to
     *    the Blossom server, then publish a kind:15 referencing the
     *    returned URL. The auto-detected hash, size, dimensions, mime
     *    type, and blurhash from the upload are folded into the event.
     *
     *  - **Reference mode** (positional URL + `--key HEX --nonce HEX`):
     *    the file is already uploaded somewhere; just publish a kind:15
     *    pointing at it. Caller-supplied flags fill in the metadata.
     *
     * Mode selection: the `--file` flag turns on upload mode. Otherwise
     * reference mode is required.
     */
    private suspend fun sendFile(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val allowFallback = args.bool("allow-fallback")
        args.rejectUnknown("file", "server", FLAG_MIME_TYPE, "key", "nonce", "hash", "original-hash", "size", "dim", "blurhash")
        val recipientInput = args.positionalOrNull(0) ?: return Output.error("bad_args", USAGE_SEND_FILE)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val recipient = ctx.requireUserHex(recipientInput)

            val (result, summary) =
                if (args.flag("file") != null) {
                    buildUploadedFileDm(ctx, recipient, args)
                        ?: return 1
                } else {
                    buildReferencedFileDm(ctx, recipient, args)
                        ?: return 1
                }

            return publishWraps(ctx, result, allowFallback, extra = summary)
        }
    }

    /**
     * Upload mode: read the local file, encrypt with a fresh AESGCM key,
     * push the ciphertext to a Blossom server, then call into
     * [DmActions.buildFileDmReference] with the resulting URL + metadata.
     * Returns the gift-wrap result plus an `extra` map that surfaces the
     * upload's cipher material on stdout so callers can re-share or
     * republish the same blob without re-uploading.
     */
    private suspend fun buildUploadedFileDm(
        ctx: Context,
        recipient: HexKey,
        args: Args,
    ): Pair<NIP17Factory.Result, Map<String, Any?>>? {
        val file = java.io.File(args.requireFlag("file"))
        if (!file.exists()) {
            Output.error("bad_args", "file does not exist: ${file.absolutePath}")
            return null
        }
        val server = args.requireFlag("server")
        val cipher =
            com.vitorpamplona.crypto.aes
                .AESGCM()
        val orchestrator = UploadOrchestrator(ctx.blossom)
        val uploaded = orchestrator.uploadEncrypted(file, cipher, server, ctx.signer)
        val uploadedUrl =
            uploaded.blossom.url ?: run {
                Output.error("upload_failed", "Blossom server $server returned no URL")
                return null
            }
        val mimeType = args.flag(FLAG_MIME_TYPE) ?: uploaded.metadata.mimeType
        val dimension =
            uploaded.metadata.width?.let { w ->
                uploaded.metadata.height?.let { h ->
                    com.vitorpamplona.quartz.nip94FileMetadata.tags
                        .DimensionTag(w, h)
                }
            }
        val result =
            DmActions.buildFileDmReference(
                signer = ctx.signer,
                recipient = recipient,
                url = uploadedUrl,
                cipher = cipher,
                mimeType = mimeType,
                hash = uploaded.encryptedHash,
                size = uploaded.encryptedSize,
                dimension = dimension,
                blurhash = uploaded.metadata.blurhash,
                originalHash = uploaded.metadata.sha256,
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
        return result to summary
    }

    /**
     * Reference mode: the file is already uploaded somewhere; the user
     * hands us the URL + cipher key/nonce + whatever metadata they want
     * stamped onto the kind:15.
     */
    private suspend fun buildReferencedFileDm(
        ctx: Context,
        recipient: HexKey,
        args: Args,
    ): Pair<NIP17Factory.Result, Map<String, Any?>>? {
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
        val mimeType = args.flag(FLAG_MIME_TYPE)
        val hash = args.flag("hash")
        val originalHash = args.flag("original-hash")
        val size = args.flag("size")?.toIntOrNull()
        val blurhash = args.flag("blurhash")
        val dimension =
            args.flag("dim")?.let { raw ->
                val match =
                    Regex("^(\\d+)x(\\d+)$").matchEntire(raw)
                        ?: run {
                            Output.error("bad_args", "--dim must be WxH (got '$raw')")
                            return null
                        }
                com.vitorpamplona.quartz.nip94FileMetadata.tags
                    .DimensionTag(match.groupValues[1].toInt(), match.groupValues[2].toInt())
            }
        val cipher =
            com.vitorpamplona.crypto.aes
                .AESGCM(keyBytes, nonceBytes)
        val result =
            DmActions.buildFileDmReference(
                signer = ctx.signer,
                recipient = recipient,
                url = url,
                cipher = cipher,
                mimeType = mimeType,
                hash = hash,
                size = size,
                dimension = dimension,
                blurhash = blurhash,
                originalHash = originalHash,
            )
        return result to emptyMap()
    }

    private const val FLAG_MIME_TYPE = "mime-type"

    private const val USAGE_SEND_FILE: String =
        "dm send-file <recipient> [--file PATH --server URL | URL --key HEX --nonce HEX] " +
            "[--mime-type M] [--hash HEX] [--original-hash HEX] [--size N] [--dim WxH] [--blurhash S] [--allow-fallback]"

    private suspend fun publishWraps(
        ctx: Context,
        result: NIP17Factory.Result,
        allowFallback: Boolean,
        extra: Map<String, Any?> = emptyMap(),
    ): Int {
        // Resolve every wrap's relays before publishing any: a wrap sent before a later one fails
        // to resolve (the sender's own copy, say) would deliver a message the command reports as
        // not sent, and a retry would deliver it twice.
        val planned =
            result.wraps.mapNotNull { wrap ->
                val target = wrap.recipientPubKey() ?: return@mapNotNull null
                Triple(wrap, target, resolveDmRelays(ctx, target, allowFallback))
            }
        planned.firstOrNull { it.third.relays.isEmpty() }?.let { (_, target, _) ->
            val who = if (target == ctx.signer.pubKey) "your account ($target)" else target
            return Output.error(
                "no_dm_relays",
                "$who has no kind:10050; nothing was sent. Pass --allow-fallback to use NIP-65 read or bootstrap",
            )
        }
        val recipientsOut = mutableListOf<Map<String, Any?>>()
        for ((wrap, target, resolution) in planned) {
            val ack = ctx.publish(wrap, resolution.relays)
            recipientsOut.add(
                mapOf(
                    "pubkey" to target,
                    "wrap_id" to wrap.id,
                    "relays_tried" to resolution.relays.map { it.url },
                    "relay_source" to resolution.source.name.lowercase(),
                ) + RawEventSupport.ackFields(ack),
            )
        }
        val out =
            buildMap {
                put("event_id", result.msg.id)
                put("kind", result.msg.kind)
                putAll(extra)
                put("recipients", recipientsOut)
            }
        Output.emit(out)
        return 0
    }

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        // `--peer` wins over the optional positional USER when both are given.
        val peerInput = args.flag("peer") ?: args.positionalOrNull(0)
        val sinceFlag = args.flag("since")?.toLongOrNull()
        val limit = args.intFlag("limit", 50)
        val timeoutSecs = args.longFlag("timeout", 8)
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val peerHex = peerInput?.let { ctx.requireUserHex(it) }

            val inbox =
                ctx
                    .inboxRelays()
                    .ifEmpty { ctx.outboxRelays() }
                    .ifEmpty { ctx.bootstrapRelays() }
            if (inbox.isEmpty()) return Output.error("no_inbox_relays", "configure relays or bootstrap defaults first")

            val advanceCursor = peerInput == null && sinceFlag == null
            val since = sinceFlag ?: ctx.state.giftWrapSince

            val filters =
                inbox
                    .flatMap { filterGiftWrapsToPubkey(it, ctx.signer.pubKey, since) }
                    .groupBy { it.relay }
                    .mapValues { (_, v) -> v.map { it.filter } }

            val raw = ctx.drain(filters, idleTimeoutMs = timeoutSecs * 1000)

            val messages = decryptDms(ctx, raw, peerHex)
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
                val filters =
                    inbox
                        .flatMap { filterGiftWrapsToPubkey(it, ctx.signer.pubKey, since) }
                        .groupBy { it.relay }
                        .mapValues { (_, v) -> v.map { it.filter } }

                val raw = ctx.drain(filters, idleTimeoutMs = 3_000)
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

    /**
     * Cache-first relay lookup. If amy has previously seen the recipient's
     * kind:10050 / 10051 / 10002 events, use the local copy and skip the
     * network drain entirely. Otherwise drain `seedRelays` for them. Then
     * hands the resulting [RecipientRelayFetcher.Lists] off to
     * [DmActions.resolveDmRelays] which applies the strict-kind:10050 /
     * fallback policy.
     */
    private suspend fun resolveDmRelays(
        ctx: Context,
        recipient: HexKey,
        allowFallback: Boolean,
    ): DmActions.DmRelaySet {
        val seed = ctx.bootstrapRelays()
        val lists =
            ctx.cachedRelayListsOf(recipient)
                ?: RecipientRelayFetcher.fetchRelayLists(ctx.client, recipient, seed)
        return DmActions.resolveDmRelays(
            recipientLists = lists,
            bootstrap = seed,
            allowFallback = allowFallback,
        )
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

    private suspend fun decryptDms(
        ctx: Context,
        raw: List<Pair<NormalizedRelayUrl, Event>>,
        peerHex: HexKey?,
    ): List<DecryptedDm> {
        val seen = HashSet<HexKey>()
        val out = mutableListOf<DecryptedDm>()
        for ((relay, event) in raw) {
            if (event !is GiftWrapEvent) continue
            // Quartz's Rumor.mergeWith forces the inner event's pubkey to the
            // seal author's, so the NIP-17 §7 step-3 impersonation check is
            // already enforced upstream — no need to redo it here.
            val inner = event.unwrapAndUnsealOrNull(ctx.signer) ?: continue
            if (!seen.add(inner.id)) continue
            if (inner is ReactionEvent) {
                // A reaction rumor p-tags only the reacted-to author; the wrap reached us, so we're in it.
                if (peerHex != null && peerHex != inner.pubKey && peerHex !in inner.originalAuthor()) continue
                out.add(ReactionDm(inner.id, event.id, inner.pubKey, inner.originalAuthor(), inner.content, inner.originalPost(), inner.createdAt, relay.url))
                continue
            }
            if (inner !is BaseDMGroupEvent) continue
            if (peerHex != null && peerHex !in inner.groupMembers()) continue
            out.add(toDecrypted(inner, event.id, relay.url) ?: continue)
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
