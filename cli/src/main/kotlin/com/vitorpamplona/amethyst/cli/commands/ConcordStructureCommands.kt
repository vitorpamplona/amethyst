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
import com.vitorpamplona.amethyst.commons.actions.ConcordModeration
import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityState
import com.vitorpamplona.quartz.concord.cord04Roles.ChannelEntity
import com.vitorpamplona.quartz.concord.cord04Roles.ConcordLimits
import com.vitorpamplona.quartz.concord.cord04Roles.ConcordPermissions
import com.vitorpamplona.quartz.concord.cord04Roles.MetadataEntity
import com.vitorpamplona.quartz.concord.cord04Roles.RankKey
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.utils.TimeUtils
import java.io.File

/**
 * `amy concord metadata|channel rename|channel delete|channel move|category …` — the Community's
 * structure edits (CORD-02 §6 metadata, CORD-03 §2 Channels, §4 Categories). Every edition is laid
 * over the folded head through [ConcordModeration], so a field amy doesn't model (another client's
 * `custom`, a forum `view`, a newer protocol field) survives the edit.
 */
object ConcordStructureCommands {
    private val HEX64 = Regex("[0-9a-fA-F]{64}")

    /**
     * `concord metadata COMMUNITY [--name N] [--description D] [--relay URL,…] [--icon PATH|none]
     * [--banner PATH|none] [--server URL]`: edits what is given and keeps the rest (MANAGE_METADATA).
     */
    suspend fun metadata(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val handle = args.positional(0, "community")
        val name = args.flag("name")?.trim()
        val description = args.flag("description")
        val relays = RawEventSupport.relayFlag(args).map { it.url }
        val iconArg = args.flag("icon")
        val bannerArg = args.flag("banner")
        val server = args.flag("server")
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        require(name != null || description != null || relays.isNotEmpty() || iconArg != null || bannerArg != null) { "pass at least one of --name, --description, --relay, --icon and --banner" }
        val iconFile = pictureFile(iconArg)
        val bannerFile = pictureFile(bannerArg)
        require(server == null || iconFile != null || bannerFile != null) { "--server goes with --icon PATH or --banner PATH" }
        if (name != null && (name.isEmpty() || !ConcordLimits.nameFits(name))) return Output.error("bad_args", "community name must be 1..${ConcordLimits.NAME_MAX_BYTES} bytes").let { 2 }
        if (!ConcordLimits.descriptionFits(description)) return Output.error("bad_args", "description exceeds ${ConcordLimits.DESCRIPTION_MAX_BYTES} bytes").let { 2 }
        val sc = ConcordStore(dataDir.concordFile).find(handle) ?: return ConcordCommands.notFound(handle)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val (cp, editions) = ConcordModCommands.load(ctx, sc, dataDir)
            ConcordModCommands.writeGuard(cp)?.let { return it }
            val communityId = sc.communityId.hexToByteArray()
            val state = ConcordModCommands.fold(sc, editions)
            if (!state.authority.isOwner(ctx.signer.pubKey) && !state.authority.hasPermission(ctx.signer.pubKey, ConcordPermissions.MANAGE_METADATA)) {
                return Output.error("forbidden", "this needs the Manage-community permission (CORD-02 §6); readers would drop the edition")
            }
            // Never lay a rename over metadata we were not served: it would chain a fresh head that
            // wipes the timer, relays and icon for every reader.
            val standing = state.metadata ?: return Output.error("not_found", "the community's metadata has not folded; nothing to edit over")
            val icon = iconFile?.let { ConcordComposer.upload(ctx, listOf(it), server).first().pointer() }
            val banner = bannerFile?.let { ConcordComposer.upload(ctx, listOf(it), server).first().pointer() }
            val next: MetadataEntity =
                standing.copy(
                    name = name ?: standing.name,
                    description = if (description != null) description.ifEmpty { null } else standing.description,
                    relays = relays.ifEmpty { standing.relays },
                    icon = if (iconArg != null) icon else standing.icon,
                    banner = if (bannerArg != null) banner else standing.banner,
                )
            // CORD-02 §6 caps are fold gates: every reader would drop an edition past them.
            if (!ConcordLimits.metadataFits(next)) return Output.error("bad_args", "the community's metadata would exceed the CORD-02 §6 limits")
            val wrap = ConcordModeration.editMetadata(ctx.signer, cp, communityId, next, editions, TimeUtils.now(), owner = sc.owner)
            publish(ctx, sc, wrap)?.let { return it }
            Output.emit(
                mapOf(
                    "community_id" to sc.communityId,
                    "name" to next.name,
                    "description" to next.description,
                    "relays" to next.relays,
                    "icon" to next.icon?.url,
                    "banner" to next.banner?.url,
                    "event_id" to wrap.id,
                ),
            )
            return 0
        }
    }

    /** The picture [arg] names, or null for none given or `none` (which clears it); a missing file is `bad_args`. */
    private fun pictureFile(arg: String?): File? = arg?.takeIf { it != "none" }?.let { path -> File(path).also { require(it.isFile) { "no file at $path" } } }

    /** `concord channel rename COMMUNITY CHANNEL NAME`. */
    suspend fun renameChannel(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int = editChannel(dataDir, rest, delete = false)

    /** `concord channel delete COMMUNITY CHANNEL` (terminal, CORD-03 §2). */
    suspend fun deleteChannel(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int = editChannel(dataDir, rest, delete = true)

    private suspend fun editChannel(
        dataDir: DataDir,
        rest: Array<String>,
        delete: Boolean,
    ): Int {
        val args = Args(rest)
        val handle = args.positional(0, "community")
        val channelRef = args.positional(1, "channel")
        val newName = if (delete) null else args.positional(2, "name").trim()
        args.rejectUnknown()
        if (newName != null && !ChannelEntity(name = newName).hasValidName()) return Output.error("bad_args", "a channel name must be 1..${ChannelEntity.NAME_MAX_BYTES} UTF-8 bytes").let { 2 }
        val sc = ConcordStore(dataDir.concordFile).find(handle) ?: return ConcordCommands.notFound(handle)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val channelId = ConcordChannelCommands.resolve(ctx, sc, channelRef) ?: return Output.error("not_found", "no channel '$channelRef'")
            val (cp, editions) = ConcordModCommands.load(ctx, sc, dataDir)
            ConcordModCommands.writeGuard(cp)?.let { return it }
            val communityId = sc.communityId.hexToByteArray()
            val state = ConcordCommunityState.fold(editions, communityId, sc.owner)
            guardChannels(state, ctx.signer.pubKey)?.let { return it }
            // Carry the standing definition forward: only the name (or the tombstone) changes.
            val standing = state.channels[channelId]?.definition ?: return Output.error("not_found", "channel '$channelRef' has not folded")
            if (channelId in state.sealedChannels) return Output.error("unsupported", "a sealed Private Channel (CORD-03 §2) is renamed by re-sealing, which amy does not write yet")
            val channel = standing.copy(name = newName ?: standing.name, deleted = delete)
            val wrap = ConcordModeration.defineChannel(ctx.signer, cp, communityId, channelId.hexToByteArray(), channel, editions, TimeUtils.now(), owner = sc.owner)
            publish(ctx, sc, wrap)?.let { return it }
            Output.emit(mapOf("channel_id" to channelId, "name" to channel.name, "deleted" to delete, "event_id" to wrap.id))
            return 0
        }
    }

    /** `concord channel move COMMUNITY CHANNEL CATEGORY|none`: file a Channel under a Category (CORD-03 §4). */
    suspend fun moveChannel(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val handle = args.positional(0, "community")
        val channelRef = args.positional(1, "channel")
        val categoryRef = args.positional(2, "category")
        args.rejectUnknown()
        val sc = ConcordStore(dataDir.concordFile).find(handle) ?: return ConcordCommands.notFound(handle)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val channelId = ConcordChannelCommands.resolve(ctx, sc, channelRef) ?: return Output.error("not_found", "no channel '$channelRef'")
            val (cp, editions) = ConcordModCommands.load(ctx, sc, dataDir)
            ConcordModCommands.writeGuard(cp)?.let { return it }
            val communityId = sc.communityId.hexToByteArray()
            val state = ConcordCommunityState.fold(editions, communityId, sc.owner)
            guardChannels(state, ctx.signer.pubKey)?.let { return it }
            val categoryId =
                if (categoryRef == "none") {
                    null
                } else {
                    resolveCategory(state, categoryRef) ?: return Output.error("not_found", "no category '$categoryRef'")
                }
            if (channelId in state.sealedChannels) return Output.error("unsupported", "a sealed Private Channel files under a Category inside its seal, which amy does not write yet")
            val wrap = ConcordModeration.fileChannel(ctx.signer, cp, communityId, channelId.hexToByteArray(), categoryId, editions, TimeUtils.now(), owner = sc.owner)
            publish(ctx, sc, wrap)?.let { return it }
            Output.emit(mapOf("channel_id" to channelId, "category" to categoryId, "event_id" to wrap.id))
            return 0
        }
    }

    /** `concord category create|rename|delete …` (CORD-03 §4). */
    suspend fun category(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "concord category",
            tail,
            "concord category <create|rename|delete>",
            routes =
                mapOf(
                    "create" to { rest -> defineCategory(dataDir, rest, mode = "create") },
                    "rename" to { rest -> defineCategory(dataDir, rest, mode = "rename") },
                    "delete" to { rest -> defineCategory(dataDir, rest, mode = "delete") },
                ),
        )

    private suspend fun defineCategory(
        dataDir: DataDir,
        rest: Array<String>,
        mode: String,
    ): Int {
        val args = Args(rest)
        val handle = args.positional(0, "community")
        val ref = if (mode == "create") null else args.positional(1, "category")
        val name =
            when (mode) {
                "create" -> args.positional(1, "name").trim()
                "rename" -> args.positional(2, "name").trim()
                else -> ""
            }
        val position = args.flag("position")
        args.rejectUnknown()
        if (mode != "delete" && !ChannelEntity(name = name).hasValidName()) return Output.error("bad_args", "a category name must be 1..${ChannelEntity.NAME_MAX_BYTES} UTF-8 bytes").let { 2 }
        if (position != null && !RankKey.isRankKey(position)) return Output.error("bad_args", "--position must be a rank key (CORD-04 §3), e.g. M").let { 2 }
        val sc = ConcordStore(dataDir.concordFile).find(handle) ?: return ConcordCommands.notFound(handle)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val (cp, editions) = ConcordModCommands.load(ctx, sc, dataDir)
            ConcordModCommands.writeGuard(cp)?.let { return it }
            val communityId = sc.communityId.hexToByteArray()
            val state = ConcordCommunityState.fold(editions, communityId, sc.owner)
            guardChannels(state, ctx.signer.pubKey)?.let { return it }
            val categoryId =
                if (ref == null) {
                    RandomInstance.bytes(32).toHexKey()
                } else {
                    resolveCategory(state, ref) ?: return Output.error("not_found", "no category '$ref'")
                }
            val keep = state.categories[categoryId]?.position
            val wrap =
                ConcordModeration.defineCategory(
                    ctx.signer,
                    cp,
                    communityId,
                    categoryId.hexToByteArray(),
                    name,
                    position ?: keep,
                    editions,
                    TimeUtils.now(),
                    owner = sc.owner,
                    deleted = mode == "delete",
                )
            publish(ctx, sc, wrap)?.let { return it }
            Output.emit(mapOf("category_id" to categoryId, "name" to name.ifEmpty { null }, "position" to (position ?: keep), "deleted" to (mode == "delete"), "event_id" to wrap.id))
            return 0
        }
    }

    /** A Category by full id, id prefix or name (case-insensitive). */
    private fun resolveCategory(
        state: ConcordCommunityState,
        ref: String,
    ): String? {
        if (HEX64.matches(ref)) return ref.lowercase().takeIf { it in state.categories }
        return state.categories.values
            .firstOrNull { it.name.equals(ref, ignoreCase = true) }
            ?.categoryIdHex
            ?: state.categories.keys.firstOrNull { it.startsWith(ref.lowercase()) }
    }

    private fun guardChannels(
        state: ConcordCommunityState,
        me: String,
    ): Int? {
        if (state.authority.isOwner(me) || state.authority.hasPermission(me, ConcordPermissions.MANAGE_CHANNELS)) return null
        return Output.error("forbidden", "this needs the Manage-channels permission (CORD-03 §2); readers would drop the edition")
    }

    private suspend fun publish(
        ctx: Context,
        sc: StoredCommunity,
        wrap: Event,
    ): Int? {
        val ack = ctx.publish(wrap, ConcordCommands.relaysFor(ctx, sc))
        return RawEventSupport.publishGuard(ack, wrap.id)
    }
}
