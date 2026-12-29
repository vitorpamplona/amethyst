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
import com.vitorpamplona.amethyst.commons.model.marmotGroups.MarmotRoom
import com.vitorpamplona.amethyst.commons.model.marmotGroups.markMarmotRoomAsRead
import com.vitorpamplona.amethyst.commons.model.marmotGroups.marmotRooms
import com.vitorpamplona.marmot.protocolCore.GroupLifecycleState

/**
 * Read-only queries. None of these publish; they all sync-then-report.
 */
object GroupReadCommands {
    suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val onlyKnown = args.bool("known")
        val onlyRequests = args.bool("requests")
        val onlyUnread = args.bool("unread")
        args.rejectUnknown()
        if (onlyKnown && onlyRequests) return Output.error("bad_args", "--known and --requests are the two halves of the list; give one of them")
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            ctx.syncIncoming()
            // A chat is known by who its admins are, so the follow list decides it: fetched when the
            // split is what was asked for, else the local copy.
            val account = ctx.account()
            if (onlyKnown || onlyRequests) AccountSync.refreshHomeLists(ctx, account, 4_000)
            // The device group is not a chat: `amy marmot devices list` shows it as the roster.
            val ids = ctx.marmot.activeGroupIds().filterNot { ctx.marmotDevices?.isDeviceGroup(it) == true }
            val rooms = account.marmotRooms(ids).associateBy { it.nostrGroupId }
            val items =
                ids
                    .mapNotNull { rooms[it] }
                    .filter { (!onlyKnown || it.known) && (!onlyRequests || !it.known) && (!onlyUnread || it.unread > 0) }
                    .map { room ->
                        val id = room.nostrGroupId
                        val m = ctx.marmot.groupView(id)
                        mapOf(
                            "group_id" to id,
                            "name" to (m?.name ?: ""),
                            // Accounts, not leaves: someone on two devices is one member.
                            "members" to ctx.marmot.accountCount(id),
                            "leaves" to ctx.marmot.memberCount(id),
                            "epoch" to ctx.marmot.groupEpoch(id),
                            "is_admin" to ctx.marmot.isGroupAdmin(id),
                            "known" to room.known,
                            "unread" to room.unread,
                            "last_read_at" to room.lastReadAt.takeIf { it > 0 },
                            "pinned" to room.pinned,
                            "muted" to room.muted,
                            "archived" to room.archived,
                            "out_of_sync" to ctx.marmot.isOutOfSync(id),
                            "last_message" to lastMessage(ctx, id, room),
                        )
                    }
            Output.emit(mapOf("groups" to items))
            return 0
        }
    }

    private suspend fun lastMessage(
        ctx: Context,
        gid: String,
        room: MarmotRoom,
    ): Map<String, Any?>? {
        val newest = room.newest?.event ?: return null
        return mapOf(
            "event_id" to newest.id,
            "author" to newest.pubKey,
            "kind" to newest.kind,
            "content" to MarmotMessageRows.load(ctx, gid).content(newest),
            "created_at" to newest.createdAt,
        )
    }

    /** `group read <gid>|--all`: moves the read marker to the newest message, and tells the linked devices. */
    suspend fun read(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val all = args.bool("all")
        val group = args.positionalOrNull(0)
        args.rejectUnknown()
        if (all == (group != null)) return Output.error("bad_args", "group read <gid>|--all")
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val gid = group?.let { ctx.resolveGroupId(it) }
            ctx.syncIncoming()
            if (gid != null && !ctx.marmot.isMember(gid)) return Output.error("not_member", "not a member of group $gid")
            val account = ctx.account()
            val marked = account.marmotRooms(gid?.let { listOf(it) } ?: ctx.marmot.activeGroupIds()).filter { it.unread > 0 }
            marked.forEach { account.markMarmotRoomAsRead(it) }
            if (marked.isNotEmpty()) ctx.graph.platform.saveAccountSettings(account.settings)
            val devices = ctx.marmotDevices?.takeIf { it.state.value.linked }
            if (devices != null) marked.forEach { room -> MarmotDevicesCommands.newestPosition(ctx, room.nostrGroupId)?.let { devices.markRead(room.nostrGroupId, it.first, it.second, it.third) } }
            Output.emit(
                mapOf(
                    "marked" to marked.size,
                    "messages" to marked.sumOf { it.unread },
                    "groups" to marked.map { mapOf("group_id" to it.nostrGroupId, "read_at" to it.newest?.createdAt(), "messages" to it.unread) },
                    "shared_with_devices" to (devices != null),
                ),
            )
            return 0
        }
    }

    suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val given = args.firstPositionals(1, "group show <group_id>")
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val gid = ctx.resolveGroupId(given[0])
            ctx.syncIncoming()
            if (!ctx.marmot.isMember(gid)) {
                // A disband removes every leaf but the committer's, so a member who received
                // one is no longer in the tree, yet keeps the group as a read-only tombstone
                // (`group-lifecycle-v1.md`). Say that instead of "not a member".
                val lifecycle = ctx.marmot.lifecycle(gid)
                val disbanded = ctx.marmot.groupState(gid)?.isDisbanded == true || lifecycle == GroupLifecycleState.DISBANDED
                if (!disbanded) return Output.error("not_member", gid)
                Output.emit(
                    mapOf(
                        "group_id" to gid,
                        "name" to (ctx.marmot.groupView(gid)?.name ?: ""),
                        "epoch" to ctx.marmot.groupEpoch(gid),
                        "member" to false,
                        "disbanded" to true,
                        "lifecycle" to lifecycle.name,
                    ),
                )
                return 0
            }
            val meta = ctx.marmot.groupView(gid)
            val members =
                ctx.marmot.memberAccounts(gid).map {
                    // One row per account; `leaf_indices` lists its devices.
                    mapOf("pubkey" to it.pubkey, "leaf_index" to it.leafIndices.first(), "leaf_indices" to it.leafIndices)
                }
            Output.emit(
                mapOf(
                    "group_id" to gid,
                    "mls_group_id" to ctx.marmot.mlsGroupIdHex(gid),
                    // The group's MLS ciphersuite, fixed for its lifetime: "0x0001" or "0x0020".
                    "ciphersuite" to
                        ctx.marmot.groupManager
                            .getGroup(gid)
                            ?.let {
                                "0x" +
                                    it.cipherSuite.id
                                        .toString(16)
                                        .padStart(4, '0')
                            },
                    "name" to (meta?.name ?: ""),
                    "description" to (meta?.description ?: ""),
                    "epoch" to ctx.marmot.groupEpoch(gid),
                    "admins" to (meta?.adminPubkeys ?: emptyList()),
                    "requires_0x8009" to
                        ctx.marmot
                            .pqGroupStatus(gid)
                            ?.required
                            ?.v2,
                    "requires_0x8011" to
                        ctx.marmot
                            .pqGroupStatus(gid)
                            ?.required
                            ?.v3,
                    "relays" to (meta?.relays ?: emptyList()),
                    "avatar_url" to meta?.avatarUrl?.url,
                    // Hints are opaque bytes by contract; render them as text
                    // only for the conventional UTF-8 case an operator can read.
                    "avatar_dim" to
                        meta
                            ?.avatarUrl
                            ?.dim
                            ?.takeIf { it.isNotEmpty() }
                            ?.decodeToString(),
                    "avatar_thumbhash" to
                        meta
                            ?.avatarUrl
                            ?.thumbhash
                            ?.takeIf { it.isNotEmpty() }
                            ?.decodeToString(),
                    "members" to members,
                    "is_admin" to (meta?.adminPubkeys?.contains(ctx.identity.pubKeyHex) == true),
                    // Disappearing messages, in seconds; 0 means off.
                    "disappearing_secs" to ctx.marmot.retentionSeconds(gid),
                    // The terminal state has no way back, so it is worth
                    // saying out loud rather than leaving a caller to infer it
                    // from a group that quietly refuses every verb.
                    "disbanded" to (ctx.marmot.groupState(gid)?.isDisbanded == true),
                    "lifecycle" to ctx.marmot.lifecycle(gid).name,
                    // "legacy" is a MIP-era group: no media policy, URL avatar or disband.
                    "profile" to if (meta?.isCurrentProfile == false) "legacy" else "current",
                    // This device can no longer read the others' messages: see `group reset`.
                    "out_of_sync" to ctx.marmot.isOutOfSync(gid),
                    "reinitialized" to ctx.marmot.isReInitialized(gid),
                    // The encrypted avatar `group download-image` fetches.
                    "image" to meta?.image?.let { mapOf("hash" to it.hash, "media_type" to it.mediaType, "scheme" to it.scheme.name) },
                    "media_format" to ctx.marmot.encryptedMediaPolicy(gid)?.mediaFormat,
                    "media_servers" to
                        ctx.marmot
                            .encryptedMediaPolicy(gid)
                            ?.defaultBlobEndpoints
                            ?.map { it.baseUrl },
                    "pinned" to
                        ctx.marmotChatSettings.state.value
                            .isPinned(gid),
                    "muted" to
                        ctx.marmotChatSettings.state.value
                            .isMuted(gid),
                    "archived" to
                        ctx.marmotChatSettings.state.value
                            .isArchived(gid),
                ),
            )
            return 0
        }
    }

    suspend fun members(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val given = args.firstPositionals(1, "group members <group_id>")
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val gid = ctx.resolveGroupId(given[0])
            ctx.syncIncoming()
            if (!ctx.marmot.isMember(gid)) return Output.error("not_member", gid)
            val members =
                ctx.marmot.memberAccounts(gid).map {
                    // One row per account; `leaf_indices` lists its devices.
                    mapOf("pubkey" to it.pubkey, "leaf_index" to it.leafIndices.first(), "leaf_indices" to it.leafIndices)
                }
            Output.emit(mapOf("group_id" to gid, "members" to members))
            return 0
        }
    }

    suspend fun admins(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val given = args.firstPositionals(1, "group admins <group_id>")
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val gid = ctx.resolveGroupId(given[0])
            ctx.syncIncoming()
            if (!ctx.marmot.isMember(gid)) return Output.error("not_member", gid)
            val m = ctx.marmot.groupView(gid)
            Output.emit(mapOf("group_id" to gid, "admins" to (m?.adminPubkeys ?: emptyList())))
            return 0
        }
    }
}
