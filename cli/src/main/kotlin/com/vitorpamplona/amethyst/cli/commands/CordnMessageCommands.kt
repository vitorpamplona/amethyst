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
import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.CordnArgException
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.model.cordn.CordnReactionOutbound
import com.vitorpamplona.amethyst.commons.service.upload.BlossomAuth
import com.vitorpamplona.amethyst.commons.service.upload.MediaMetadataReader
import com.vitorpamplona.amethyst.commons.service.upload.upload
import com.vitorpamplona.cordn.appEncryptedMedia.CordnBlobUpload
import com.vitorpamplona.cordn.appEncryptedMedia.CordnMediaEncryption
import com.vitorpamplona.cordn.appEncryptedMedia.CordnMediaTag
import com.vitorpamplona.cordn.client.CordnGroupException
import com.vitorpamplona.cordn.client.CordnGroupManager
import com.vitorpamplona.cordn.client.CordnRoomState
import com.vitorpamplona.cordn.spec00Coordinator.CoordinatorRefusedException
import com.vitorpamplona.cordn.spec02Envelopes.CordnCustomEmoji
import com.vitorpamplona.cordn.spec02Envelopes.CordnDeliveredMessage
import com.vitorpamplona.cordn.spec02Envelopes.CordnMessageReferences
import kotlinx.coroutines.delay
import java.io.File

/**
 * `amy cordn send`, `fetch`, `watch`, `messages`, `read` and `media`: what is said in a group.
 *
 * `fetch` and `watch` ask the coordinator and print what is new, once: the cursor moves past it.
 * What they print is also stored (encrypted, beside the MLS state), and `messages` reads that
 * store back as the room looks now, asking nobody.
 */
internal object CordnMessageCommands {
    /**
     * `cordn send --text "…"` — a chat message, or an annotation of one.
     *
     * `--reply-to` / `--react-to` / `--edit` / `--delete` / `--pin` / `--unpin` take a message id.
     * An annotation's tags also name the target's author and kind, and a reply's its thread root;
     * those are read off the stored message. `--to-author` (and `--to-kind`) are for a message this
     * home does not hold, one from before it joined, where a reply to a reply then starts its
     * thread at the message it answers.
     */
    suspend fun send(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val args = Args(tail)
        val text = args.flag("text") ?: ""
        val author = args.flag("to-author")
        val targetKind = args.intFlag("to-kind", CordnGroupManager.CHAT_KIND)
        val replyTo = args.flag("reply-to")
        val reactionTo = args.flag("react-to")
        val editTo = args.flag("edit")
        val deleteTo = args.flag("delete")
        val pinTo = args.flag("pin")
        val unpinTo = args.flag("unpin")
        val rawKind = args.flag("kind")?.let { it.toIntOrNull() ?: return Output.error("bad_args", "--kind takes a number") }
        val rawTags = args.flag("tags")
        val attach = commaList(args.flag("attach"))
        val blossom = args.flag("blossom")
        val emojiMedia = args.flag("emoji-media")
        val keepMetadata = args.bool("keep-metadata")
        val alt = args.flag("alt")
        val dim = args.flag("dim")
        val blurhash = args.flag("blurhash")
        val duration = args.flag("duration-ms")?.let { it.toLongOrNull() ?: return Output.error("bad_args", "--duration-ms takes a number") }
        args.rejectUnknown("coordinator", "relay", "gid")
        args.rejectExtraPositionals(0)

        val referenced = listOfNotNull(replyTo, reactionTo, editTo, deleteTo, pinTo, unpinTo)
        if (referenced.size > 1) {
            return Output.error("bad_args", "cordn send takes at most one of --reply-to/--react-to/--edit/--delete/--pin/--unpin")
        }
        val targetId = referenced.firstOrNull()
        if (targetId == null && text.isEmpty() && rawKind == null && attach.isEmpty()) {
            return Output.error("bad_args", "cordn send needs --text, or a reference to annotate")
        }
        if (rawKind != null && targetId != null) {
            return Output.error("bad_args", "--kind sends the envelope as given; put its references in --tags")
        }
        if (reactionTo != null && text.isBlank()) return Output.error("bad_args", "--react-to needs --text, the reaction")
        if (editTo != null && text.isBlank()) return Output.error("bad_args", "--edit needs --text, the new text")
        val annotating = listOfNotNull(editTo, deleteTo, pinTo, unpinTo).isNotEmpty()
        if (annotating && (rawTags != null || attach.isNotEmpty())) {
            return Output.error("bad_args", "--tags and --attach go on a message, a reply or a reaction, not on an edit, deletion or pin")
        }
        if (attach.isNotEmpty() && blossom == null) {
            return Output.error("bad_args", "--attach needs --blossom URL, the server to put the encrypted file on")
        }
        if (emojiMedia != null && attach.size != 1) {
            return Output.error("bad_args", "--emoji-media NAME names one --attach picture")
        }
        val hints = listOfNotNull(alt, dim, blurhash, duration)
        if (hints.isNotEmpty() && attach.size != 1) {
            return Output.error("bad_args", "--alt, --dim, --blurhash and --duration-ms describe one --attach file")
        }
        if (dim != null && !dim.matches(DIMENSIONS)) return Output.error("bad_args", "--dim takes WIDTHxHEIGHT")
        attach.firstOrNull { !File(it).isFile }?.let { return Output.error("bad_args", "no such file: $it") }
        val extraTags =
            try {
                rawTags?.let { CliJson.parseTagArray(it) } ?: emptyArray()
            } catch (e: IllegalArgumentException) {
                return Output.error("bad_args", "--tags must be a JSON array of string arrays: ${e.message}")
            }

        return CordnRun.withSession(dataDir, args) { ctx, scope ->
            val gid = CordnRun.gid(args, scope)
            val target = targetId?.let { targetOf(ctx, scope, gid, it, author, targetKind) }
            val media =
                attach.map { path ->
                    val imeta = uploadAttachment(ctx, scope, gid, File(path), blossom!!, keepMetadata, Hints(alt, dim, blurhash, duration))
                    if (emojiMedia != null) CordnCustomEmoji.mediaTag(emojiMedia, imeta) else imeta
                }
            val sent =
                try {
                    if (annotating) {
                        scope.manager.post(
                            gid = gid,
                            content = text,
                            editTo = target.takeIf { editTo != null },
                            deleteTo = target.takeIf { deleteTo != null },
                            pinTo = target.takeIf { pinTo != null || unpinTo != null },
                            pinOp = if (unpinTo != null) CordnMessageReferences.PinOp.REMOVE else CordnMessageReferences.PinOp.ADD,
                        )
                    } else {
                        // Text, a reply or a reaction; with --kind, any envelope at all, for scripts and
                        // interop tests that drive what the verbs do not.
                        val outbound =
                            if (target != null && reactionTo != null) {
                                CordnReactionOutbound.of(text, target)
                            } else {
                                CordnMessageReferences.outbound(content = text, replyTo = target)
                            }
                        scope.manager.send(gid, outbound.content, rawKind ?: outbound.kind, outbound.tags + extraTags + media)
                    }
                } catch (e: IllegalArgumentException) {
                    // The manager refuses an edit or delete of somebody else's
                    // message. That is a rule, not a failure to handle here.
                    return@withSession Output.error("refused", e.message ?: "refused")
                } catch (e: CordnGroupException) {
                    // amy is one-shot: a send the group was not ready for is reported, not
                    // queued (the app's CordnOutbox holds and resends; amy exits non-zero).
                    when (e.reason) {
                        CordnGroupException.Reason.CATCH_UP_FAILED,
                        CordnGroupException.Reason.BEHIND,
                        -> return@withSession Output.error("held", "not sent: ${e.message}", mapOf("reason" to e.reason.name.lowercase()))

                        else -> throw e
                    }
                } catch (e: CoordinatorRefusedException) {
                    return@withSession Output.error("rejected", "the coordinator refused the message: ${e.message}", mapOf("code" to e.code))
                }

            Output.emit(sentRow(scope, gid, sent))
            0
        }
    }

    /** What every verb that posts to a group prints about the message it sent. */
    internal fun sentRow(
        scope: CordnRun.CordnSessionScope,
        gid: String,
        sent: CordnDeliveredMessage,
    ): Map<String, Any?> =
        mapOf(
            "gid" to gid,
            // The envelope id is the message's identity (spec/02.md §7)
            // — the cursor a fetch reports is not, so a script that
            // needs to refer to this message later must use this.
            "id" to sent.envelope.id,
            "kind" to sent.envelope.kind,
            "created_at" to sent.envelope.createdAt,
            // The coordinator's cursor for this post, so a script can
            // see where in the stream its own message landed.
            "cursor" to sent.cursor,
            "epoch" to scope.manager.group(gid)?.epoch,
        ) + CordnMessageRows.envelopeFields(sent.envelope)

    /** The message [id] names: the stored one, or what `--to-author`/`--to-kind` say about one that is not. */
    private suspend fun targetOf(
        ctx: Context,
        scope: CordnRun.CordnSessionScope,
        gid: String,
        id: String,
        author: String?,
        kind: Int,
    ): CordnMessageReferences.Target {
        val stored = scope.manager.storedMessages(gid).firstOrNull { it.envelope.id == id }
        if (stored != null) return CordnMessageReferences.Target.of(stored.envelope)
        if (author == null) {
            throw CordnArgException("message $id is not stored here: run `amy cordn fetch`, or name its author with --to-author (and --to-kind when it is not a chat message)")
        }
        return CordnMessageReferences.Target(id = id, pubKey = ctx.requireUserHex(author), kind = kind)
    }

    /** What an attachment says about itself, for a receiver that has not opened it yet. */
    private class Hints(
        val alt: String?,
        val dim: String?,
        val blurhash: String?,
        val durationMs: Long?,
    )

    /**
     * Encrypts [file] under the group's media key (`encrypted-media.md`), puts the ciphertext on
     * [server] and returns its `imeta` tag, the path the app's attachments take
     * (`CordnMediaService`), with amy's signer for the upload's authorization. A photo's EXIF is
     * taken out first, as the app's uploader does, unless [keepMetadata]; its size and preview
     * are read off the picture when [hints] do not give them.
     */
    private suspend fun uploadAttachment(
        ctx: Context,
        scope: CordnRun.CordnSessionScope,
        gid: String,
        file: File,
        server: String,
        keepMetadata: Boolean,
        hints: Hints,
    ): Array<String> {
        val group = scope.manager.group(gid) ?: throw CordnArgException("not in group $gid")
        val clean = MediaUploads.cleanBytes(file, keepMetadata)
        val mime = clean.mimeType
        val bytes = clean.bytes
        val meta = if (mime.startsWith("image/")) MediaMetadataReader.compute(bytes, mime) else null
        val sealed = CordnMediaEncryption.sealFor(group, bytes, mime, file.name)
        val blob = CordnBlobUpload.of(sealed)
        val auth = BlossomAuth.createUploadAuth(blob.hash, blob.length, "Uploading ${blob.baseFileName}", ctx.signer, servers = listOf(server))
        val url =
            ctx.blossom.upload(bytes = blob.bytes, contentType = blob.contentType, serverBaseUrl = server, authHeader = auth).url
                ?: throw CliFailure("upload_failed", "the blob server returned no URL")
        return CordnMediaTag.build(
            media = sealed,
            url = url,
            dimensions = hints.dim ?: meta?.width?.let { w -> meta.height?.let { h -> "${w}x$h" } },
            blurhash = hints.blurhash ?: meta?.blurhash,
            alt = hints.alt,
            durationMs = hints.durationMs,
        )
    }

    /**
     * `cordn fetch` — drain everything the cursor has not seen, and print it.
     *
     * Every outcome is reported, including the ones that are not messages. An
     * `undecryptable` payload especially: the cursor moves past it, because the
     * alternative is a stream that never advances, and a client that printed
     * nothing would be hiding a gap in a conversation rather than reporting one.
     */
    suspend fun fetch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        CordnRun.read(dataDir, Args(tail)) { scope ->
            val delivered = Delivered()
            val drained = scope.manager.catchUp { delivered.add(it) }

            mapOf("coordinator" to scope.config.pubKey, "drained" to drained) + delivered.toMap() +
                // A fetch is the response most likely to outgrow one relay
                // event, so this is where CEP-22 shows up if it shows up at
                // all. Zero is the normal answer and not a warning.
                mapOf("oversized_transfers" to scope.session.oversizedTransfers)
        }

    /**
     * `cordn watch` - holds a live subscription and prints what arrives.
     *
     * The sibling of `fetch`, and deliberately not a superset of it: this
     * calls `msg_sub_many` and nothing else, so what it prints arrived over
     * an open CEP-41 stream rather than a poll. That distinction is the
     * point - it is the only way to exercise the one coordinator tool a
     * request/response client never reaches.
     *
     * `--timeout` (seconds, as everywhere in amy) is a budget, not a failure:
     * the call returns when the coordinator closes the stream or the budget
     * runs out, whichever comes first, and either way what was delivered has
     * been ingested and saved.
     */
    suspend fun watch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val args = Args(tail)
        val timeoutMs = args.timeoutMs(DEFAULT_WATCH_SECS)
        args.rejectUnknown("coordinator", "relay")
        args.rejectExtraPositionals(0)

        if (timeoutMs < 1) return Output.error("bad_args", "--timeout must be positive")

        // In slices, each its own run: the account's cordn state is held while one lasts, and other
        // amy commands get in between two. The next slice opens the stream at the saved cursors, so
        // what arrived in the gap is replayed.
        val deadline = System.currentTimeMillis() + timeoutMs
        val delivered = Delivered()
        while (true) {
            val slice = minOf(watchSliceMs, deadline - System.currentTimeMillis()).coerceAtLeast(1)
            var last = false
            val code =
                CordnRun.withSession(dataDir, args) { _, scope ->
                    val opened = System.currentTimeMillis()
                    scope.manager.subscribe(slice) { delivered.add(it) }
                    val now = System.currentTimeMillis()
                    // Back before its time: the coordinator closed the stream, or there is no group.
                    last = now - opened < slice - STREAM_CLOSED_EARLY_MS || now >= deadline - STREAM_CLOSED_EARLY_MS
                    if (last) {
                        Output.emit(
                            mapOf("coordinator" to scope.config.pubKey, "watched_ms" to timeoutMs) + delivered.toMap() +
                                // Everything above came over the subscription, so this is
                                // a fact about the run rather than a label.
                                mapOf("via" to "msg_sub_many"),
                        )
                    }
                    0
                }
            if (last || code != 0) return code
            delay(WATCH_GAP_MS)
        }
    }

    /** Deliveries, each filed under the list its kind belongs in. */
    private class Delivered {
        private val messages = mutableListOf<Map<String, Any?>>()
        private val epochs = mutableListOf<Map<String, Any?>>()
        private val echoes = mutableListOf<Map<String, Any?>>()
        private val undecryptable = mutableListOf<Map<String, Any?>>()

        fun toMap() =
            mapOf(
                "messages" to messages,
                "epoch_changes" to epochs,
                "echoes" to echoes,
                "undecryptable" to undecryptable,
            )

        fun add(delivery: CordnGroupManager.Delivery) {
            when (delivery) {
                is CordnGroupManager.Delivery.Message -> {
                    val received = delivery.received
                    messages +=
                        mapOf(
                            "gid" to delivery.gid,
                            "cursor" to delivery.cursor,
                            "id" to received.envelope.id,
                            // What MLS authenticated, not what the envelope
                            // claims: the envelope is unsigned (spec/02.md), so
                            // its pubKey field is a claim and this is the fact.
                            "sender" to received.sender,
                            "epoch" to received.epoch,
                            "kind" to received.envelope.kind,
                            "created_at" to received.envelope.createdAt,
                            "content" to received.envelope.content,
                        ) + CordnMessageRows.envelopeFields(received.envelope)
                }

                is CordnGroupManager.Delivery.EpochAdvanced -> {
                    // Who committed: the member a "renamed" or "added" row is worded after.
                    epochs += mapOf("gid" to delivery.gid, "cursor" to delivery.cursor, "epoch" to delivery.epoch, "committer" to delivery.committer)
                }

                is CordnGroupManager.Delivery.Echo -> {
                    echoes += mapOf("gid" to delivery.gid, "cursor" to delivery.cursor)
                }

                // Our own Commit's echo, after another member's Commit won its epoch.
                is CordnGroupManager.Delivery.CommitLost -> {
                    echoes += mapOf("gid" to delivery.gid, "cursor" to delivery.cursor, "commit_lost" to true)
                }

                is CordnGroupManager.Delivery.Undecryptable -> {
                    undecryptable += mapOf("gid" to delivery.gid, "cursor" to delivery.cursor, "reason" to delivery.reason)
                }
            }
        }
    }

    /**
     * `cordn messages [--gid GID] [--limit N] [--since CURSOR] [--raw]` — a room's history.
     *
     * As a chat screen shows it: edits applied, reactions and votes on the message they answer.
     * `--raw` is every stored envelope as it was sent instead, those included.
     */
    suspend fun messages(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val args = Args(tail)
        val limit = args.intFlag("limit", DEFAULT_LIMIT)
        val since = args.longFlag("since", 0L)
        val raw = args.bool("raw")
        val unread = args.bool("unread")
        args.rejectUnknown("coordinator", "relay", "gid")
        args.rejectExtraPositionals(0)
        if (limit < 1) return Output.error("bad_args", "--limit must be at least 1")
        if (raw && unread) return Output.error("bad_args", "--unread goes with the folded view, not --raw")

        return CordnRun.withSession(dataDir, args) { _, scope ->
            val gid = CordnRun.gid(args, scope)
            val room = CordnMessageRows.load(scope, gid)
            val all = if (raw) room.everything().map(room::rawRow) else room.messages.map(room::row).filter { !unread || it["read"] == false }
            val matching = all.filter { (it["cursor"] as Long) > since }

            Output.emit(
                mapOf(
                    "coordinator" to scope.config.pubKey,
                    "gid" to gid,
                    // Oldest first, the newest --limit of them.
                    "messages" to matching.takeLast(limit),
                    "total" to matching.size,
                    "unread" to room.room.unreadCount.value,
                    "last_read_cursor" to room.room.lastReadCursor.value,
                ),
            )
            0
        }
    }

    /** `cordn read [--gid GID | --all] [--cursor N]` — marks a room read, as opening it does in the app. */
    suspend fun read(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val args = Args(tail)
        val all = args.bool("all")
        val cursor = args.flag("cursor")?.let { it.toLongOrNull() ?: return Output.error("bad_args", "--cursor takes a number") }
        val gid = args.flag("gid")
        args.rejectUnknown("coordinator", "relay")
        args.rejectExtraPositionals(0)
        if (all && (gid != null || cursor != null)) return Output.error("bad_args", "--all marks every room; it takes no --gid or --cursor")

        return CordnRun.withSession(dataDir, args) { _, scope ->
            val gids =
                if (all) {
                    scope.manager.gids.value
                        .sorted()
                } else {
                    listOf(CordnRun.gid(args, scope))
                }
            val rows =
                gids.map { id ->
                    val room = CordnMessageRows.load(scope, id).room
                    val before = room.lastReadCursor.value
                    val state = scope.manager.roomState(id)
                    // --cursor can move the mark back, to have something read again.
                    if (cursor != null) room.restoreState(state.draft, cursor) else room.markRead()
                    val now = room.lastReadCursor.value
                    if (now != before) scope.manager.saveRoomState(id, CordnRoomState(state.draft, now))
                    mapOf("gid" to id, "last_read_cursor" to now, "changed" to (now != before), "unread" to room.unreadCount.value)
                }
            Output.emit(mapOf("coordinator" to scope.config.pubKey, "groups" to rows))
            0
        }
    }

    suspend fun media(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "cordn media",
            tail,
            "cordn media <get>",
            help = CordnCommands.USAGE,
            routes = mapOf("get" to { rest -> mediaGet(dataDir, rest) }),
        )

    /** `cordn media get --id MSG --out PATH [--index N]` — downloads an attachment and opens it. */
    private suspend fun mediaGet(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val args = Args(tail)
        val id = args.requireFlag("id")
        val out = args.requireFlag("out")
        val index = args.intFlag("index", 0)
        args.rejectUnknown("coordinator", "relay", "gid")
        args.rejectExtraPositionals(0)

        return CordnRun.withSession(dataDir, args) { ctx, scope ->
            val gid = CordnRun.gid(args, scope)
            val message = stored(scope, gid, id)
            val attachments = CordnMessageRows.attachments(message.envelope)
            val attachment =
                attachments.getOrNull(index)
                    ?: return@withSession Output.error("no_media", "message $id has no attachment at index $index (it has ${attachments.size})")
            val key =
                scope.manager.mediaKeyFor(gid, message)
                    ?: return@withSession Output.error("decrypt_failed", "the media key of the epoch that carried $id is not held here")

            val ciphertext =
                try {
                    ctx.blossom.download(attachment.url)
                } catch (e: Exception) {
                    return@withSession Output.error("download_failed", "${e.message}")
                } ?: return@withSession Output.error("download_failed", "${attachment.url} is not available")
            val plaintext =
                try {
                    CordnMediaEncryption.decrypt(
                        ciphertext = ciphertext,
                        fileKey = key,
                        nonce = attachment.nonceBytes,
                        plaintextHash = attachment.hashBytes,
                        mimeType = attachment.mimeType,
                        filename = attachment.filename,
                    )
                } catch (e: Exception) {
                    // One key and one authenticated descriptor: a changed blob and a wrong key look the same.
                    return@withSession Output.error("decrypt_failed", "the file does not open with this message's key: ${e.message}")
                }

            val file = File(out)
            file.writeBytes(plaintext)
            Output.emit(
                mapOf(
                    "gid" to gid,
                    "id" to id,
                    "index" to index,
                    "out" to file.absolutePath,
                    "size" to plaintext.size,
                    "m" to attachment.mimeType,
                    "filename" to attachment.filename,
                    "sha256" to attachment.plaintextHash,
                ),
            )
            0
        }
    }

    /** The stored message [id] of [gid], or a `not_found` failure. */
    internal suspend fun stored(
        scope: CordnRun.CordnSessionScope,
        gid: String,
        id: String,
    ): CordnDeliveredMessage =
        scope.manager.storedMessages(gid).firstOrNull { it.envelope.id == id }
            ?: throw CliFailure("not_found", "no message $id stored for group $gid (amy cordn fetch brings in what is new)")

    /** A flag's comma-separated values; the flag map keeps only the last of a repeated flag. */
    internal fun commaList(raw: String?): List<String> =
        raw
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()

    private val DIMENSIONS = Regex("[1-9][0-9]*x[1-9][0-9]*")

    private const val DEFAULT_LIMIT = 50

    /** Long enough for a round trip, short enough to be a foreground command. */
    private const val DEFAULT_WATCH_SECS = 15L

    /** How long `cordn watch` keeps other amy commands waiting at most, and the gap it leaves them. */
    internal var watchSliceMs = 20_000L
    private const val WATCH_GAP_MS = 500L
    private const val STREAM_CLOSED_EARLY_MS = 250L
}
