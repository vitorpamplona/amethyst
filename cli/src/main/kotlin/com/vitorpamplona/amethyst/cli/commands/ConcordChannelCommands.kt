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
import com.vitorpamplona.amethyst.cli.stores.ConcordStore
import com.vitorpamplona.amethyst.cli.stores.StoredCommunity
import com.vitorpamplona.amethyst.commons.actions.ChannelPlane
import com.vitorpamplona.amethyst.commons.actions.ConcordActions
import com.vitorpamplona.amethyst.commons.actions.ConcordMedia
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.amethyst.commons.service.upload.BlossomAuth
import com.vitorpamplona.amethyst.commons.service.upload.upload
import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityState
import com.vitorpamplona.quartz.concord.cord02Community.ConcordDissolution
import com.vitorpamplona.quartz.concord.cord03Channels.ChannelChat
import com.vitorpamplona.quartz.concord.cord03Channels.ConcordCategories
import com.vitorpamplona.quartz.concord.cord03Channels.ConcordChatFold
import com.vitorpamplona.quartz.concord.cord03Channels.ConcordChatRules
import com.vitorpamplona.quartz.concord.cord03Channels.ConcordDisappearing
import com.vitorpamplona.quartz.concord.cord03Channels.ConcordForum
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip14Subject.SubjectTag
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import java.io.File

/** `amy concord channels|send|read` — the per-channel chat verbs. */
object ConcordChannelCommands {
    private val HEX64 = Regex("[0-9a-fA-F]{64}")

    suspend fun channels(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val handle = args.positional(0, "community")
        args.rejectUnknown()
        val sc = ConcordStore(dataDir.concordFile).find(handle) ?: return ConcordCommands.notFound(handle)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val state = foldState(ctx, sc)
            ConcordCommands.kickedGuard(ctx, dataDir, sc, state.authority)?.let { return it }
            Output.emit(
                mapOf(
                    "name" to state.metadata?.name,
                    "description" to state.metadata?.description,
                    "relays" to state.metadata?.relays,
                    // CORD-02 §9: once dissolved the community is sealed read-only (history only, no new posts).
                    "dissolved" to state.dissolved,
                    "icon" to state.metadata?.icon?.let { mapOf("url" to it.url, "key" to it.key, "nonce" to it.nonce, "hash" to it.hash) },
                    "banner" to state.metadata?.banner?.let { mapOf("url" to it.url, "key" to it.key, "nonce" to it.nonce, "hash" to it.hash) },
                    // Sidebar order (CORD-03 §2, §4): uncategorized first, then each Category holding a
                    // Channel; within a group position, Armada's legacy order, name, id.
                    "channels" to
                        state.sidebar().flatMap { group ->
                            group.channels.map {
                                mapOf(
                                    "id" to it.channelIdHex,
                                    "name" to it.definition.name,
                                    "private" to it.definition.private,
                                    // False for a Private Channel whose key this account does not hold (CORD-03 §1).
                                    "readable" to ConcordActions.canAccessChannel(ConcordCommands.entryFor(sc), state, it.channelIdHex),
                                    "category" to group.category?.categoryIdHex,
                                    "category_name" to group.category?.name,
                                )
                            }
                        },
                    "categories" to
                        state.categories.values
                            .sortedWith(ConcordCategories.comparator)
                            .map { mapOf("id" to it.categoryIdHex, "name" to it.name, "position" to it.position) },
                ),
            )
            return 0
        }
    }

    suspend fun send(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val handle = args.positional(0, "community")
        val channelRef = args.positional(1, "channel")
        // --file PATH --server URL: an encrypted attachment (CORD-03 §3), sealed with a fresh
        // AES-256-GCM key, its ciphertext uploaded to the Blossom server; TEXT is the caption.
        val filePath = args.flag("file")
        val server = BlossomArgs.server(args)
        val mime = args.flag("mime")
        val text = if (filePath != null) args.positionalOrNull(2) ?: "" else args.positional(2, "text")
        if (filePath != null && server == null) return Output.error("bad_args", "--file needs --server URL (a Blossom server)").let { 2 }
        // --unchecked: publish even where readers will drop the post (a Locked channel this account
        // can't write), for interop negatives.
        val unchecked = args.bool("unchecked")
        // --title T: a forum post's title, a kind-9 `subject` (CORD-03 §3). Over 256 UTF-8 bytes
        // readers would drop it, so the send is refused rather than going out untitled (as the app).
        val title = args.flag("title")?.trim()?.takeIf { it.isNotEmpty() }
        args.rejectUnknown()
        if (title != null && !ConcordForum.isValidTitle(title)) {
            return Output.error("bad_args", "a post title is at most ${ConcordForum.SUBJECT_MAX_BYTES} UTF-8 bytes (CORD-03 §3)").let { 2 }
        }
        val titleTags = title?.let { arrayOf(SubjectTag.assemble(it)) } ?: emptyArray()
        val sc = ConcordStore(dataDir.concordFile).find(handle) ?: return ConcordCommands.notFound(handle)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            // CORD-02 §9: a dissolved community is sealed read-only — held keys still open history, but
            // nothing new is honored, so refuse to post before we ever build/publish a wrap.
            val state = foldState(ctx, sc)
            ConcordCommands.kickedGuard(ctx, dataDir, sc, state.authority)?.let { return it }
            if (state.dissolved) {
                return Output.error("dissolved", "community '$handle' has been dissolved and is read-only (CORD-02 §9)")
            }
            // CORD-04 §4: every reader drops a banned author's messages, so a post would vanish unseen.
            if (state.authority.isBanned(ctx.signer.pubKey)) {
                return Output.error("banned", "this account is banned from '$handle' (CORD-04 §4); its messages are hidden from everyone")
            }
            // CORD-04 §8: a running Timeout takes posting away; readers would collapse the post.
            if (!unchecked) {
                val timeout = ConcordCommands.moderationOf(ConcordCommands.guestbookOpenedOf(ctx, sc), state.authority).timeouts[ctx.signer.pubKey.lowercase()]
                if (timeout?.isRunning(TimeUtils.now()) == true) {
                    return Output.error("timed_out", "this account is timed out in '$handle' until ${timeout.untilSecs} (CORD-04 §8)")
                }
            }
            val channelId = resolve(ctx, sc, channelRef) ?: return Output.error("not_found", "no channel '$channelRef'")
            // CORD-03 §1: a restricted Channel takes posts only from its writers (and, at the read
            // address, its managers); anything else every reader drops, so refuse it as the app does.
            if (!unchecked && ConcordActions.writersOnly(state, channelId, ctx.signer.pubKey)) {
                return Output.error("not_writer", "channel '$channelRef' is Locked: only its writers may post (CORD-03 §1)")
            }
            // The channel's own plane (CORD-03 §1): root-derived when Public, its held key when
            // Private — and a refusal, never the root plane, for a Private Channel we hold no key for.
            val plane =
                ConcordActions.currentChannelPlane(ConcordCommands.entryFor(sc), state, channelId)
                    ?: return Output.error("no_channel_key", "channel '$channelRef' is not folded, or is private and this account holds no key for it (CORD-03 §1)")
            val channel = plane.key
            // The composer's tagger, as the app's send runs it: a cited npub becomes a `nostr:`
            // reference and a `p` tag, which is how every Concord client finds a mention.
            val tagged = OneShotNoteCache(NoteSupport.access(ctx)).tag(text)
            val mentions = ConcordActions.mentionTags(tagged.mentions.map { it.pubKey }, ctx.signer.pubKey)
            // CORD-08 §2: the folded timer rides inside the signed rumor, and on the wrap for relays.
            val attachment =
                if (filePath != null) {
                    val file = File(filePath)
                    if (!file.isFile) return Output.error("bad_args", "no file at $filePath").let { 2 }
                    val sealed = ConcordMedia.seal(file.readBytes())
                    val url =
                        try {
                            val auth = BlossomAuth.createUploadAuth(sealed.ciphertextSha256, sealed.ciphertext.size.toLong(), "Encrypted attachment", ctx.signer)
                            val result = ctx.blossom.upload(sealed.ciphertext, "application/octet-stream", server!!, auth)
                            if (result.sha256 != null && result.sha256 != sealed.ciphertextSha256) {
                                return Output.error("hash_mismatch", "blossom returned ${result.sha256}, expected ${sealed.ciphertextSha256}")
                            }
                            result.url ?: (server.trimEnd('/') + "/" + sealed.ciphertextSha256)
                        } catch (e: Exception) {
                            return Output.error("upload_failed", "${e.message}")
                        }
                    sealed to url
                } else {
                    null
                }
            val wrap =
                if (attachment != null) {
                    val (sealed, url) = attachment
                    val imeta = sealed.imeta(url, mime ?: guessMime(filePath!!))
                    ConcordActions.buildChannelImageMessage(ctx.signer, channel, channelId, plane.epoch, tagged.message, listOf(imeta), TimeUtils.now(), mentions + titleTags, timerSecs = state.metadata?.messageExpirationSecs())
                } else {
                    ConcordActions.buildChannelMessage(ctx.signer, channel, channelId, plane.epoch, tagged.message, TimeUtils.now(), mentions + titleTags, timerSecs = state.metadata?.messageExpirationSecs())
                }
            val relays = ConcordCommands.relaysFor(ctx, sc)
            // A relay that gates writes behind NIP-42 wants the wrap's author (the stream key) authenticated.
            ctx.registerConcordStreamKeys(relays, listOf(channel.secretKey))
            val ack = ctx.publish(wrap, relays)
            RawEventSupport.publishGuard(ack, wrap.id)?.let { return it }
            // The rumor's id is what readers, edits, deletes and hides name; the wrap's is only the relay's.
            val rumor = ConcordActions.openChannelRumorAnyExpiry(wrap, channel, channelId, plane.epoch)
            // CORD-08 §2: a timer's expiration rides inside the signed rumor and on the wrap, for relays.
            val expiry =
                mapOf(
                    "expiration" to rumor?.let { ConcordDisappearing.expirationOf(it) },
                    "wrap_expiration" to ConcordDisappearing.expirationOf(wrap),
                )
            val media = attachment?.let { (sealed, url) -> mapOf("url" to url, "ox" to sealed.plaintextSha256, "x" to sealed.ciphertextSha256, "size" to sealed.size) }
            Output.emit(mapOf("event_id" to wrap.id, "rumor_id" to rumor?.id, "channel" to channelId, "attachment" to media) + expiry + RawEventSupport.ackFields(ack))
            return 0
        }
    }

    suspend fun read(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, booleanFlags = setOf("history"))
        val handle = args.positional(0, "community")
        val channelRef = args.positional(1, "channel")
        val limit = args.intFlag("limit", 50, min = 0)
        // --history: also page back across every earlier plane this account can read — held prior
        // roots, older channel keys and the planes the Channel's `history` publishes (CORD-03 §2).
        val withHistory = args.bool("history")
        val sc = ConcordStore(dataDir.concordFile).find(handle) ?: return ConcordCommands.notFound(handle)

        // Diagnostic overrides (concord-epoch-walking-backfill): read a PRIOR epoch's Chat Plane by
        // supplying that epoch's community_root. A Refounding (CORD-06 §3) rotates the root and bumps
        // the epoch, so pre-refounding messages live under a different derived stream key that the
        // normal read (current epoch only) never fetches. Both derive from the same channel id, which
        // is epoch-invariant, so channel resolution stays on the current epoch below.
        val epoch = args.longFlag("epoch", sc.rootEpoch)
        // Resolve the root for that epoch: explicit --root wins; else the current root if --epoch is
        // the current epoch; else a stored heldRoot for that epoch (populated by `amy concord import`).
        val rootHex =
            args.flag("root")
                ?: sc.root.takeIf { epoch == sc.rootEpoch }
                ?: sc.heldRoots.firstOrNull { it.epoch == epoch }?.root
                ?: return Output
                    .error("not_found", "no root known for epoch $epoch — pass --root <hex> or run `amy concord import` to load heldRoots")
                    .let { 1 }
        if (!HEX64.matches(rootHex)) return Output.error("bad_args", "--root must be a 64-char hex community_root").let { 2 }
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val channelId = resolve(ctx, sc, channelRef) ?: return Output.error("not_found", "no channel '$channelRef'")
            val state = foldState(ctx, sc)
            ConcordCommands.kickedGuard(ctx, dataDir, sc, state.authority)?.let { return it }
            // A Private Channel is read only on its own key's plane (CORD-03 §1); --root/--epoch pick a
            // root-derived plane and so apply to Public Channels only.
            val privatePlane =
                if (state.channels[channelId]?.definition?.private == true) {
                    ConcordActions.currentChannelPlane(ConcordCommands.entryFor(sc), state, channelId)
                        ?: return Output.error("no_channel_key", "channel '$channelRef' is private and this account holds no key for it (CORD-03 §1)")
                } else {
                    null
                }
            val channel = privatePlane?.key ?: ConcordActions.publicChannel(rootHex.hexToByteArray(), channelId.hexToByteArray(), epoch)

            @Suppress("NAME_SHADOWING")
            val epoch = privatePlane?.epoch ?: epoch
            val relays = ConcordCommands.relaysFor(ctx, sc)
            val earlier =
                if (withHistory) {
                    val definition = state.channels[channelId]
                    ConcordActions
                        .historicalChannelPlanes(ConcordCommands.entryFor(sc), channelId, definition?.definition?.private == true, definition?.history.orEmpty())
                        .filter { it.key.publicKeyHex != channel.publicKeyHex }
                        .map { it.key to it.epoch }
                } else if (privatePlane != null) {
                    // A Private Channel's earlier key eras (a rotation or a re-conversion stepped over
                    // them) are still ours to read, as the app's channel shows them.
                    ConcordActions
                        .historicalChannelPlanes(ConcordCommands.entryFor(sc), channelId, true)
                        .filter { it.key.publicKeyHex != channel.publicKeyHex }
                        .map { it.key to it.epoch }
                } else {
                    emptyList()
                }
            val planes = listOf(channel to epoch) + earlier
            // A restricted Channel's posts ride its writer addresses (CORD-03 §1), read under the read key.
            val writerPlanes = ConcordActions.writerPlanes(ConcordCommands.entryFor(sc), state).filter { it.channelIdHex == channelId }
            // The channel plane is NIP-42-gated to its own derived stream key; register it so the drain authenticates.
            ctx.registerConcordStreamKeys(relays, planes.map { it.first.secretKey })
            val addresses = (planes.map { it.first.publicKeyHex } + writerPlanes.map { it.key.publicKeyHex }).distinct()
            val wraps = ctx.drain(relays.associateWith { listOf(ConcordActions.planeFilterFor(addresses)) }, pendingOnAuthRequired = true).map { it.second }
            // The channel as every client shows it, through Quartz's chat fold: edits from the author
            // only, deleted and moderator-hidden rows gone, reactions tallied once per reactor, and a
            // banned member's rows left out (CORD-04 §4). What the fold dropped is counted, so interop
            // checks can see it arrived.
            // In a restricted Channel a post stands only where its ledger or the Roster puts it
            // (CORD-03 §1): a non-writer's post at the read address is dropped, as every reader drops it.
            val communityId = sc.communityId.hexToByteArray()
            val rumors =
                planes
                    .flatMap { (key, e) ->
                        val plane = ChannelPlane(channelId, e, key)
                        ConcordActions.standingAtReadAddress(state, communityId, plane, wraps) { live -> ConcordActions.channelRumors(live, key, channelId, e) }
                    }.plus(
                        writerPlanes.flatMap { wp ->
                            wraps
                                .filter { it.pubKey == wp.key.publicKeyHex }
                                .mapNotNull { ConcordActions.openChannelRumorAnyExpiry(it, wp.key, channelId, wp.epoch, ChannelChat.PLANE_KINDS, wp.writerEpoch) }
                                .filter { !ConcordDisappearing.isExpired(it, TimeUtils.now()) && ConcordActions.writeStands(state, communityId, channelId, wp, it) }
                        },
                    ).distinctBy { it.id }
            val fold = ConcordChatFold(channelId).also { it.addAll(rumors, state) }
            val rows = rumors.filter { ConcordChatRules.isRow(it) }
            val banned = rows.count { state.authority.isBanned(it.pubKey) }
            val removed = rows.count { !state.authority.isBanned(it.pubKey) && fold.isRemoved(it, state) }
            val msgs = fold.timeline(state).takeLast(limit)
            Output.emit(
                mapOf(
                    "channel" to channelId,
                    "epoch" to epoch,
                    "plane" to channel.publicKeyHex,
                    "count" to msgs.size,
                    "hidden_banned" to banned,
                    "removed" to removed,
                    "messages" to
                        msgs.map { row ->
                            mapOf(
                                "event_id" to row.rumor.id,
                                "author" to row.rumor.pubKey,
                                "kind" to row.rumor.kind,
                                "content" to row.content,
                                "created_at" to row.rumor.createdAt,
                                "edited" to row.edited,
                                // A forum post's title (CORD-03 §3), cut for display as readers do.
                                "title" to ConcordForum.titleOf(row.rumor),
                                "expires_at" to ConcordDisappearing.expirationOf(row.rumor),
                                "thread_root" to (row.rumor as? CommentEvent)?.rootEventIds()?.firstOrNull(),
                                // What a reply, a mention and an attachment left on the rumor.
                                "quote" to
                                    row.rumor.tags
                                        .firstOrNull { it.size > 1 && it[0] == "q" }
                                        ?.get(1),
                                "mentions" to
                                    row.rumor.tags
                                        .filter { it.size > 1 && it[0] == "p" }
                                        .map { it[1] }
                                        .ifEmpty { null },
                                "images" to
                                    row.rumor.tags
                                        .filter { it.isNotEmpty() && it[0] == "imeta" }
                                        .mapNotNull { t -> t.drop(1).firstOrNull { it.startsWith("url ") }?.removePrefix("url ") }
                                        .ifEmpty { null },
                                // The encrypted attachments (CORD-03 §3) a reader can open: `amy concord media` fetches one.
                                "attachments" to
                                    ChannelChat
                                        .encryptedImagesOf(row.rumor)
                                        .map { a -> mapOf("url" to a.url, "m" to a.mimeType, "algo" to a.algo, "ox" to a.originalHash, "dim" to a.dim) }
                                        .ifEmpty { null },
                                "reactions" to row.reactions.associate { it.key to it.count },
                                "reaction_images" to
                                    row.reactions
                                        .mapNotNull { t -> t.url?.let { t.key to it } }
                                        .toMap()
                                        .ifEmpty { null },
                            ).filterValues { it != null }
                        },
                ) +
                    mapOf(
                        // CORD-08 §4: the timer notices a reader shows, only those from a MANAGE_METADATA holder.
                        "timer_notices" to
                            rumors
                                .filter { ConcordDisappearing.isBelievedNotice(it, state.authority) }
                                .sortedBy { it.createdAt }
                                .map { mapOf("author" to it.pubKey, "timer" to ConcordDisappearing.noticeTimerSecs(it), "created_at" to it.createdAt) },
                    ) + (if (withHistory) mapOf("history_planes" to earlier.map { it.second }) else emptyMap()),
            )
            return 0
        }
    }

    /** A MIME type from [path]'s extension, for an attachment's `m`. */
    private fun guessMime(path: String): String? =
        when (path.substringAfterLast('.', "").lowercase()) {
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "txt" -> "text/plain"
            "pdf" -> "application/pdf"
            else -> null
        }

    /**
     * `amy concord media COMMUNITY CHANNEL RUMOR_ID [--out PATH] [--index N]`: fetch a message's
     * encrypted attachment (CORD-03 §3), decrypt it under the key its `imeta` carries, and check the
     * plaintext against its `ox`; `--out` writes the plaintext.
     */
    suspend fun media(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val handle = args.positional(0, "community")
        val channelRef = args.positional(1, "channel")
        val rumorId = args.positional(2, "rumor-id").lowercase()
        val out = args.flag("out")
        val index = args.intFlag("index", 0)
        args.rejectUnknown()
        val sc = ConcordStore(dataDir.concordFile).find(handle) ?: return ConcordCommands.notFound(handle)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val channelId = resolve(ctx, sc, channelRef) ?: return Output.error("not_found", "no channel '$channelRef'")
            val state = foldState(ctx, sc)
            val plane =
                ConcordActions.currentChannelPlane(ConcordCommands.entryFor(sc), state, channelId)
                    ?: return Output.error("no_channel_key", "channel '$channelRef' is private and this account holds no key for it (CORD-03 §1)")
            val relays = ConcordCommands.relaysFor(ctx, sc)
            ctx.registerConcordStreamKeys(relays, listOf(plane.key.secretKey))
            val wraps = ctx.drain(relays.associateWith { listOf(ConcordActions.planeFilterFor(listOf(plane.key.publicKeyHex))) }, pendingOnAuthRequired = true).map { it.second }
            val rumor =
                ConcordActions.channelRumors(wraps, plane.key, channelId, plane.epoch).firstOrNull { it.id == rumorId }
                    ?: return Output.error("not_found", "no message $rumorId on this channel's current plane")
            val attachment =
                ChannelChat.encryptedImagesOf(rumor).getOrNull(index)
                    ?: return Output.error("not_found", "message $rumorId carries no encrypted attachment #$index")
            val ciphertext =
                try {
                    ctx.blossom.download(attachment.url)
                } catch (e: Exception) {
                    return Output.error("download_failed", "${e.message}")
                } ?: return Output.error("download_failed", "blob ${attachment.url} not available")
            val plain = ConcordMedia.open(attachment, ciphertext) ?: return Output.error("decrypt_failed", "the attachment did not decrypt, or its plaintext does not match its ox")
            if (out != null) File(out).writeBytes(plain)
            Output.emit(mapOf("url" to attachment.url, "m" to attachment.mimeType, "ox" to attachment.originalHash, "size" to plain.size, "verified" to (attachment.originalHash != null), "out" to out))
            return 0
        }
    }

    /** Drain the control plane and fold it into the current community state. */
    suspend fun foldState(
        ctx: Context,
        sc: StoredCommunity,
    ): ConcordCommunityState {
        val controlPlane = ConcordCommands.controlPlaneKeysFor(sc)
        val relays = ConcordCommands.relaysFor(ctx, sc)
        // The dissolution tombstone lives at its own id-derived address (CORD-02 §9), drained alongside.
        val dissolved = ConcordDissolution.planeKey(sc.communityId)
        val dissolvedAddress = dissolved.publicKeyHex
        // The relays gate each plane's kind-1059 behind NIP-42 as the stream key — register them so
        // the drain's AUTH challenge is answered as the plane, not the account. On a split epoch
        // only staff hold the control secret (CORD-02 §2); a plain member relies on the relay
        // serving that plane unauthenticated. The dissolved plane's key derives from the public
        // community id, so every member can always answer for it.
        ctx.registerConcordStreamKeys(relays, listOfNotNull(controlPlane.signer?.secretKey, dissolved.secretKey))
        val wraps =
            ctx
                .drain(relays.associateWith { listOf(ConcordActions.planeFilterFor(listOf(controlPlane.address, dissolvedAddress))) }, pendingOnAuthRequired = true)
                .map { it.second }
        val (graveWraps, controlWraps) = wraps.partition { it.pubKey == dissolvedAddress }
        // The held Private Channel keys open their sealed names (CORD-03 §2), as the app's session folds them.
        return ConcordActions
            .foldCommunity(controlWraps, controlPlane, sc.communityId.hexToByteArray(), sc.owner, ConcordActions.channelConversationKeys(ConcordCommands.entryFor(sc)))
            .withDissolved(ConcordDissolution.isDissolved(graveWraps, sc.communityId, sc.owner))
    }

    /** Resolve a channel handle: the `general` shortcut, a full hex id, or a folded name/id-prefix match. */
    internal suspend fun resolve(
        ctx: Context,
        sc: StoredCommunity,
        ref: String,
    ): String? {
        if (ref == "general" && sc.generalChannelId.isNotBlank()) return sc.generalChannelId
        if (HEX64.matches(ref)) return ref
        val state = foldState(ctx, sc)
        return state.channels.values
            .firstOrNull { it.definition.name.equals(ref, ignoreCase = true) }
            ?.channelIdHex
            ?: state.channels.values
                .firstOrNull { it.channelIdHex.startsWith(ref) }
                ?.channelIdHex
    }
}
