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
import com.vitorpamplona.amethyst.commons.actions.ChannelPlane
import com.vitorpamplona.amethyst.commons.actions.ConcordActions
import com.vitorpamplona.quartz.concord.cord03Channels.ConcordChatFold
import com.vitorpamplona.quartz.concord.cord03Channels.ConcordDisappearing
import com.vitorpamplona.quartz.concord.cord04Roles.AuthorityCitations
import com.vitorpamplona.quartz.concord.envelope.ConcordWrapOwner
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nipC7Chats.ChatEvent
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * `amy concord edit|delete|react|unreact|reply|hide|typing` — what a member does in a channel beside
 * posting, the same rumors the app writes ([ConcordActions] builds them, Quartz's
 * [com.vitorpamplona.quartz.concord.cord03Channels.ChannelChat] shapes them):
 *
 *  - `edit`: a kind-3302 edit of one of our own messages (only the author's edits apply);
 *  - `delete`: a kind-5 delete of our own messages or reactions;
 *  - `react` / `unreact`: a kind-7 reaction (`+` unless an emoji is given), and its delete;
 *  - `reply`: an inline quote or a thread reply;
 *  - `hide`: a moderator's kind-5 hide of other members' messages, citing the Grant that gives us
 *    MANAGE_MESSAGES (CORD-03 §3); refused unless every reader's fold would honor it.
 *
 * Targets are rumor ids (as `amy concord read` prints them) on any plane this account reads: the
 * current one or an earlier epoch's, as the app's channel shows one timeline across them. What is
 * new goes on the current plane; a delete or a hide goes on the plane that carried its target.
 */
object ConcordChatCommands {
    private val HEX64 = Regex("^[0-9a-fA-F]{64}$")

    private suspend fun publish(
        ctx: Context,
        channel: ConcordOpenChannel,
        wrap: Event,
        fields: Map<String, Any?>,
    ): Int {
        val ack = ctx.publish(wrap, channel.relays)
        RawEventSupport.publishGuard(ack, wrap.id)?.let { return it }
        Output.emit(mapOf("event_id" to wrap.id, "rumor_id" to rumorIdOf(channel, channel.plane, wrap), "channel" to channel.channelId) + fields + RawEventSupport.ackFields(ack))
        return 0
    }

    /** The rumor's id is what readers, deletes and hides name; the wrap's is only the relay's. */
    private fun rumorIdOf(
        channel: ConcordOpenChannel,
        plane: ChannelPlane,
        wrap: Event,
    ): String? = ConcordActions.openChannelRumorAnyExpiry(wrap, plane.key, channel.channelId, plane.epoch)?.id

    private fun ids(raw: String): List<String> {
        val ids =
            raw
                .split(',')
                .map { it.trim().lowercase() }
                .filter { it.isNotEmpty() }
                .distinct()
        require(ids.isNotEmpty() && ids.all { HEX64.matches(it) }) { "expected comma-separated 64-hex rumor ids, got '$raw'" }
        return ids
    }

    private fun id(raw: String): String {
        require(HEX64.matches(raw)) { "expected a message's 64-hex rumor id, got '$raw'" }
        return raw.lowercase()
    }

    private fun missing(id: String): Int = Output.error("not_found", "no rumor $id on any plane of this channel this account reads")

    /** `amy concord edit COMMUNITY CHANNEL RUMOR_ID TEXT`: replaces the text of one of our own messages or thread replies. */
    suspend fun edit(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val handle = args.positional(0, "community")
        val channelRef = args.positional(1, "channel")
        val targetId = id(args.positional(2, "rumor-id"))
        val text = args.positional(3, "text")
        args.rejectUnknown()
        args.rejectExtraPositionals(4)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val (channel, code) = ConcordOpenChannel.open(ctx, dataDir, handle, channelRef)
            channel ?: return code
            val target = channel.rumor(targetId) ?: return missing(targetId)
            if (target.kind != ChatEvent.KIND && target.kind != CommentEvent.KIND) {
                return Output.error("not_editable", "only a channel message (kind 9) or a thread reply (kind 1111) can be edited; $targetId is a kind ${target.kind}")
            }
            // Every reader applies only the author's own edits, so anyone else's would vanish unseen.
            if (!target.pubKey.equals(ctx.signer.pubKey, ignoreCase = true)) return Output.error("not_yours", "message $targetId was written by ${target.pubKey}; only its author's edits apply")
            val emojis = ConcordComposer.emojiTags(ctx, text)
            val wrap = ConcordActions.buildChannelEdit(ctx.signer, channel.plane.key, channel.channelId, channel.plane.epoch, target, text, TimeUtils.now(), emojis)
            return publish(ctx, channel, wrap, mapOf("edited" to target.id))
        }
    }

    /** `amy concord delete COMMUNITY CHANNEL RUMOR_ID[,RUMOR_ID…]`: retracts our own messages or reactions. */
    suspend fun delete(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val handle = args.positional(0, "community")
        val channelRef = args.positional(1, "channel")
        val wanted = ids(args.positional(2, "rumor-id[,rumor-id…]"))
        args.rejectUnknown()
        args.rejectExtraPositionals(3)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val (channel, code) = ConcordOpenChannel.open(ctx, dataDir, handle, channelRef, allowDissolved = true)
            channel ?: return code
            val targets = wanted.map { id -> channel.rumor(id) ?: return missing(id) }
            // A reader honors a member's delete only for what they wrote; a moderator hides with `hide`.
            targets.firstOrNull { !it.pubKey.equals(ctx.signer.pubKey, ignoreCase = true) }?.let {
                return Output.error("not_yours", "rumor ${it.id} was written by ${it.pubKey}; delete only retracts your own (a moderator uses `amy concord hide`)")
            }
            return retract(ctx, dataDir, channel, targets, mapOf("deleted" to targets.map { it.id }))
        }
    }

    /**
     * Retracts [targets], our own rumors, each on the plane that carried it, as the app's
     * `deleteConcordRumors` does: its giftwraps scrubbed off the relays, the in-plane kind 5, and
     * then, when one of them was pinned, the Pin List without it (CORD-04 §7).
     */
    private suspend fun retract(
        ctx: Context,
        dataDir: DataDir,
        channel: ConcordOpenChannel,
        targets: List<Event>,
        fields: Map<String, Any?>,
    ): Int {
        val relays = channel.relays
        val sent = mutableListOf<Pair<Event, String?>>()
        var wrapsFound = 0
        var byOwner = true
        var byPlane = true
        var expiration: Long? = null
        var ack: Map<String, Any?> = emptyMap()
        for ((plane, onPlane) in targets.groupBy { channel.planeOf(it) }) {
            // One's own message leaves the relays too, by the derived wrap owner (CORD-01
            // "Deletions"); only once its wraps are gone every way may the in-plane delete expire.
            // Its edits carry its text, so their wraps go too, wherever they were written.
            val edits = channel.editsOf(onPlane.mapTo(HashSet()) { it.id }, ctx.signer.pubKey)
            val scrub =
                ConcordActions.scrubOwnWraps(
                    authorSecret = ConcordActions.wrapOwnerSecretOf(ctx.signer),
                    planes = (listOf(plane) + edits.map { channel.planeOf(it) }).distinctBy { it.key.publicKeyHex }.map { it.key },
                    rumorIds = onPlane.map { it.id } + edits.map { it.id },
                    now = TimeUtils.now(),
                    query = { filter -> ctx.drain(relays.associateWith { listOf(filter) }, pendingOnAuthRequired = true).map { it.second } },
                    publish = { event -> ctx.publish(event, relays).values.any { it.accepted } },
                )
            wrapsFound += scrub.wrapsFound
            byOwner = byOwner && scrub.byOwner
            byPlane = byPlane && scrub.byPlane
            val messageExpiry = onPlane.mapNotNull { ConcordDisappearing.expirationOf(it) }.minOrNull()
            val until = ConcordWrapOwner.scrubbedDeleteExpiry(scrub.byOwner, scrub.byPlane, messageExpiry, TimeUtils.now())
            val wrap = ConcordActions.buildChannelDelete(ctx.signer, plane.key, channel.channelId, plane.epoch, onPlane, TimeUtils.now(), until)
            val published = ctx.publish(wrap, relays)
            RawEventSupport.publishGuard(published, wrap.id, mapOf("published" to sent.map { it.first.id }))?.let { return it }
            if (sent.isEmpty()) {
                expiration = until
                ack = RawEventSupport.ackFields(published)
            }
            sent += wrap to rumorIdOf(channel, plane, wrap)
        }
        val unpinned = ConcordPinCommands.omitDeleted(ctx, dataDir, channel, targets.mapTo(HashSet()) { it.id })
        Output.emit(
            mapOf("event_id" to sent.first().first.id, "rumor_id" to sent.first().second, "channel" to channel.channelId) + fields +
                mapOf(
                    "wraps_scrubbed" to wrapsFound,
                    "scrubbed_by_owner" to byOwner,
                    "scrubbed_by_plane" to byPlane,
                    "delete_expiration" to expiration,
                    // One delete per plane that carried a target: more than one only across an epoch.
                    "event_ids" to sent.map { it.first.id },
                    "unpinned" to unpinned,
                ) + ack,
        )
        return 0
    }

    /** `amy concord react COMMUNITY CHANNEL RUMOR_ID [REACTION]`: a reaction, `+` by default. */
    suspend fun react(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val handle = args.positional(0, "community")
        val channelRef = args.positional(1, "channel")
        val targetId = id(args.positional(2, "rumor-id"))
        val reaction = args.positionalOrNull(3) ?: "+"
        args.rejectUnknown()
        args.rejectExtraPositionals(4)
        require(reaction.isNotBlank()) { "a reaction can't be blank" }
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val (channel, code) = ConcordOpenChannel.open(ctx, dataDir, handle, channelRef)
            channel ?: return code
            val target = channel.rumor(targetId) ?: return missing(targetId)
            if (target.kind == ReactionEvent.KIND) return Output.error("bad_args", "$targetId is itself a reaction")
            // `:name:url` carries its own picture; a bare `:name:` takes it from the account's packs.
            val emojis = if (reaction.startsWith(":") && EmojiUrlTag.decode(reaction) != null) emptyArray() else ConcordComposer.emojiTags(ctx, reaction)
            val wrap = ConcordActions.buildChannelReaction(ctx.signer, channel.plane.key, channel.channelId, channel.plane.epoch, target, reaction, TimeUtils.now(), emojis, channel.timerSecs)
            return publish(ctx, channel, wrap, mapOf("reacted_to" to target.id, "reaction" to reaction))
        }
    }

    /** `amy concord unreact COMMUNITY CHANNEL RUMOR_ID [REACTION]`: takes back our reactions to a message, or only that one. */
    suspend fun unreact(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val handle = args.positional(0, "community")
        val channelRef = args.positional(1, "channel")
        val targetId = id(args.positional(2, "rumor-id"))
        val reaction = args.positionalOrNull(3)
        args.rejectUnknown()
        args.rejectExtraPositionals(4)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val (channel, code) = ConcordOpenChannel.open(ctx, dataDir, handle, channelRef, allowDissolved = true)
            channel ?: return code
            channel.rumor(targetId) ?: return missing(targetId)
            val me = ctx.signer.pubKey
            // The tallies every reader shows: a reaction already taken back is not in them.
            val row = ConcordChatFold(channel.channelId).also { it.addAll(channel.rumors, channel.state) }.timeline(channel.state).firstOrNull { it.rumor.id == targetId }
            val mine =
                row
                    ?.reactions
                    .orEmpty()
                    .mapNotNull { tally ->
                        tally.reactors.entries
                            .firstOrNull { it.key.equals(me, ignoreCase = true) }
                            ?.let { channel.rumor(it.value) }
                    }.filter { reaction == null || it.content == reaction }
            if (mine.isEmpty()) return Output.error("not_found", "this account has no ${if (reaction != null) "'$reaction' " else ""}reaction on $targetId")
            return retract(ctx, dataDir, channel, mine, mapOf("unreacted" to targetId, "reactions" to mine.map { it.content }, "deleted" to mine.map { it.id }))
        }
    }

    /**
     * `amy concord reply COMMUNITY CHANNEL RUMOR_ID TEXT [--thread]`: a reply, as the app's composer
     * writes it: an inline quote (a kind-9 message with `q`) by default, or a NIP-22 thread reply
     * (kind 1111) with `--thread`, which may carry encrypted attachments (`--file`).
     */
    suspend fun reply(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val handle = args.positional(0, "community")
        val channelRef = args.positional(1, "channel")
        val targetId = id(args.positional(2, "rumor-id"))
        val filePaths = args.flag("file")
        val server = args.flag("server")
        val mime = args.flag("mime")
        val keepMetadata = args.bool("keep-metadata")
        val thread = args.bool("thread")
        val text = if (filePaths != null) args.positionalOrNull(3) ?: "" else args.positional(3, "text")
        args.rejectUnknown()
        args.rejectRepeated()
        args.rejectExtraPositionals(4)
        // The app offers attachments on a thread reply only: a quote is a plain message with a `q`.
        require(filePaths == null || thread) { "--file on a reply needs --thread (a quote carries no attachment)" }
        require(filePaths != null || (server == null && mime == null)) { "--server and --mime go with --file" }
        val files = filePaths?.let { ConcordComposer.files(it) }.orEmpty()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val (channel, code) = ConcordOpenChannel.open(ctx, dataDir, handle, channelRef)
            channel ?: return code
            val target = channel.rumor(targetId) ?: return missing(targetId)
            if (target.kind == ReactionEvent.KIND) return Output.error("bad_args", "$targetId is a reaction")
            if (ConcordActions.writersOnly(channel.state, channel.channelId, ctx.signer.pubKey)) {
                return Output.error("not_writer", "channel '$channelRef' is Locked: only its writers may post (CORD-03 §1)")
            }
            // The reply builders already credit the parent's author.
            val body = ConcordComposer.body(ctx, text, setOf(target.pubKey))
            val uploads = if (files.isEmpty()) emptyList() else ConcordComposer.upload(ctx, files, server, mime, keepMetadata)
            val plane = channel.plane
            val now = TimeUtils.now()
            val wrap =
                when {
                    uploads.isNotEmpty() -> ConcordActions.buildChannelImageReply(ctx.signer, plane.key, channel.channelId, plane.epoch, target, body.text, uploads.map { it.imeta() }, now, body.tags, channel.timerSecs)
                    thread -> ConcordActions.buildChannelReply(ctx.signer, plane.key, channel.channelId, plane.epoch, target, body.text, now, body.tags, channel.timerSecs)
                    else -> ConcordActions.buildChannelInlineReply(ctx.signer, plane.key, channel.channelId, plane.epoch, target, body.text, now, body.tags, channel.timerSecs)
                }
            return publish(ctx, channel, wrap, mapOf("replied_to" to target.id, "thread" to thread) + (if (uploads.isEmpty()) emptyMap() else mapOf("attachments" to uploads.map { it.json() })))
        }
    }

    /**
     * `amy concord hide COMMUNITY CHANNEL RUMOR_ID[,RUMOR_ID…]`: a moderator's hide of other members'
     * messages (CORD-03 §3), refused for any target the fold would not honor it over.
     */
    suspend fun hide(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val handle = args.positional(0, "community")
        val channelRef = args.positional(1, "channel")
        val wanted = ids(args.positional(2, "rumor-id[,rumor-id…]"))
        // Interop negatives only: publish the hide even though readers would refuse it, so a test
        // can check that the OTHER client refuses it too (cli/tests/concord/armada-interop.sh).
        val unchecked = args.bool("unchecked")
        args.rejectUnknown()
        args.rejectExtraPositionals(3)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val (channel, code) = ConcordOpenChannel.open(ctx, dataDir, handle, channelRef)
            channel ?: return code
            val me = ctx.signer.pubKey
            val citation = AuthorityCitations.forActor(channel.state.authority, me)
            val targets = wanted.map { id -> channel.rumor(id) ?: return missing(id) }
            targets.firstOrNull { !unchecked && !channel.state.honorsModerationHide(me, it.pubKey, channel.channelId, citation) }?.let {
                return Output.error(
                    "not_allowed",
                    "readers would not honor a hide of ${it.id} by ${it.pubKey}: a hide needs MANAGE_MESSAGES in the channel and a rank strictly above the author's (CORD-03 §3); your own messages go with `amy concord delete`",
                )
            }
            val sent = mutableListOf<Pair<Event, String?>>()
            var ack: Map<String, Any?> = emptyMap()
            for ((plane, onPlane) in targets.groupBy { channel.planeOf(it) }) {
                val wrap = ConcordActions.buildChannelModerationHide(ctx.signer, plane.key, channel.channelId, plane.epoch, onPlane, citation, TimeUtils.now())
                val published = ctx.publish(wrap, channel.relays)
                RawEventSupport.publishGuard(published, wrap.id, mapOf("published" to sent.map { it.first.id }))?.let { return it }
                if (sent.isEmpty()) ack = RawEventSupport.ackFields(published)
                sent += wrap to rumorIdOf(channel, plane, wrap)
            }
            Output.emit(
                mapOf(
                    "event_id" to sent.first().first.id,
                    "rumor_id" to sent.first().second,
                    "channel" to channel.channelId,
                    "hidden" to targets.map { it.id },
                    "cited" to (citation != null),
                    "event_ids" to sent.map { it.first.id },
                ) + ack,
            )
            return 0
        }
    }

    /** `amy concord typing COMMUNITY CHANNEL`: one typing heartbeat (kind 23311 in an ephemeral wrap no relay stores). */
    suspend fun typing(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val handle = args.positional(0, "community")
        val channelRef = args.positional(1, "channel")
        args.rejectUnknown()
        args.rejectExtraPositionals(2)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val (channel, code) = ConcordOpenChannel.open(ctx, dataDir, handle, channelRef)
            channel ?: return code
            val wrap = ConcordActions.buildChannelTyping(ctx.signer, channel.plane.key, channel.channelId, channel.plane.epoch, TimeUtils.now())
            val ack = ctx.publish(wrap, channel.relays)
            RawEventSupport.publishGuard(ack, wrap.id)?.let { return it }
            Output.emit(mapOf("event_id" to wrap.id, "channel" to channel.channelId, "typing" to true) + RawEventSupport.ackFields(ack))
            return 0
        }
    }
}
