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
import com.vitorpamplona.amethyst.commons.relayClient.channel.relayGroup.buildRelayGroupAuxFilter
import com.vitorpamplona.amethyst.commons.relayClient.channel.relayGroup.buildRelayGroupHistoryFilters
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.buzz.membershipAuthority.MembershipAuthority
import com.vitorpamplona.quartz.buzz.membershipAuthority.ParsedList
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip29RelayGroups.GroupId
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupAdminsEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMembersEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMetadataEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupRolesEvent
import com.vitorpamplona.quartz.nip51Lists.simpleGroupList.SimpleGroupListEvent
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * Read verbs for relay groups: the user's joined list (kind 10009), a relay's
 * whole hosted directory, and a single group's metadata + roster. All reads drain
 * a one-shot subscription and parse with Quartz's NIP-29 events.
 */
object RelayGroupReadCommands {
    /** `relaygroup list` — the caller's joined groups from their kind-10009 list (public + private). */
    suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val timeoutSecs = args.longFlag("timeout", 8L)
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val relays = ctx.outboxRelays()
            if (relays.isEmpty()) return Output.error("no_relays", "no relays configured; run `amy relay add`")

            val filter = Filter(kinds = listOf(SimpleGroupListEvent.KIND), authors = listOf(ctx.identity.pubKeyHex), limit = 1)
            val latest =
                ctx
                    .drain(relays.associateWith { listOf(filter) }, timeoutSecs * 1000)
                    .map { it.second }
                    .filterIsInstance<SimpleGroupListEvent>()
                    .maxByOrNull { it.createdAt }

            val groups =
                latest?.let { event ->
                    val pub = event.publicGroups()
                    val priv = event.privateGroups(ctx.signer) ?: emptyList()
                    (pub + priv).distinctBy { it.groupId to it.relayUrl }
                } ?: emptyList()

            Output.emit(
                mapOf(
                    "count" to groups.size,
                    "groups" to
                        groups.map {
                            mapOf("group_id" to it.groupId, "relay" to it.relayUrl, "name" to it.name)
                        },
                ),
            )
            return 0
        }
    }

    /** `relaygroup browse RELAY [--timeout S]` — every group the relay hosts (its 39000 directory). */
    suspend fun browse(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val relayUrl = args.positionalOrNull(0) ?: return Output.error("bad_args", "relaygroup browse RELAY")
        val relay = normalizeGroupRelay(relayUrl) ?: return Output.error("bad_args", "invalid relay url: $relayUrl")
        val timeoutSecs = args.longFlag("timeout", 8L)
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            // NIP-29 requires the 39000 to be signed by the relay's own key; verify against the
            // relay's NIP-11 `self` so stray user-published 39000s on a general relay are dropped.
            val relaySigned = relaySignedFilter(ctx.relayInfo(relay))
            val filter = Filter(kinds = listOf(GroupMetadataEvent.KIND), limit = 500)
            val allMetas =
                ctx
                    .drain(mapOf(relay to listOf(filter)), timeoutSecs * 1000)
                    .map { it.second }
                    .filterIsInstance<GroupMetadataEvent>()
                    .distinctBy { it.groupId() }
            val metas =
                allMetas
                    .filter { relaySigned(it.pubKey) }
                    .sortedBy { it.name()?.lowercase() ?: it.groupId() }

            Output.emit(
                mapOf(
                    "relay" to relay.url,
                    "count" to metas.size,
                    "unverified_dropped" to (allMetas.size - metas.size),
                    "groups" to metas.map(::metaSummary),
                ),
            )
            return 0
        }
    }

    /**
     * The app's open-chat filters for one group on its host: a backward page of the newest [limit]
     * timeline events (chat, polls and Buzz's kinds) before [until], and the `#h` reactions and
     * deletions beside them ([buildRelayGroupAuxFilter]), so a deleted message leaves the list.
     */
    fun timelineFilters(
        groupId: GroupId,
        limit: Int,
        until: Long? = null,
    ): List<RelayBasedFilter> =
        buildRelayGroupHistoryFilters(groupId, listOf(groupId.relayUrl), { until ?: (TimeUtils.now() + 1) }, limit) +
            buildRelayGroupAuxFilter(groupId, 0)

    /**
     * `relaygroup messages RELAY GROUP_ID [--limit N] [--until TS] [--timeout S]`: the group's
     * newest messages, oldest first, read with the app's filters into the app's
     * [com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayGroupChannel].
     */
    suspend fun messages(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "relaygroup messages RELAY GROUP_ID [--limit N] [--until TS] [--timeout S]"
        val relayUrl = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
        val gid = args.positionalOrNull(1) ?: return Output.error("bad_args", usage)
        val relay = normalizeGroupRelay(relayUrl) ?: return Output.error("bad_args", "invalid relay url: $relayUrl")
        val limit = args.intFlag("limit", 50)
        val until = args.flag("until")?.let { it.toLongOrNull() ?: return Output.error("bad_args", "--until must be a unix time") }
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val notes = OneShotNoteCache(NoteSupport.access(ctx), timeoutMs)
            val groupId = GroupId(gid, relay)
            val channel = notes.cache.getOrCreateRelayGroupChannel(groupId)
            ChatSupport.loadAllPages(ctx, notes, timelineFilters(groupId, limit, until), timeoutMs)
            val messages = ChatSupport.messages(channel, limit)
            Output.emit(
                mapOf(
                    "group_id" to gid,
                    "relay" to relay.url,
                    "count" to messages.size,
                    "messages" to messages.map { ChatSupport.messageJson(it) },
                ),
            )
            return 0
        }
    }

    /** `relaygroup info RELAY GROUP_ID [--timeout S]` — one group's metadata, admin/member roster and the roles it supports (39003). */
    suspend fun info(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val relayUrl = args.positionalOrNull(0) ?: return Output.error("bad_args", "relaygroup info RELAY GROUP_ID")
        val groupId = args.positionalOrNull(1) ?: return Output.error("bad_args", "relaygroup info RELAY GROUP_ID")
        val relay = normalizeGroupRelay(relayUrl) ?: return Output.error("bad_args", "invalid relay url: $relayUrl")
        val timeoutSecs = args.longFlag("timeout", 8L)
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val filter =
                Filter(
                    kinds = listOf(GroupMetadataEvent.KIND, GroupAdminsEvent.KIND, GroupMembersEvent.KIND, GroupRolesEvent.KIND),
                    tags = mapOf("d" to listOf(groupId)),
                    limit = 10,
                )
            val info = ctx.relayInfo(relay)
            val relaySigned = relaySignedFilter(info)
            val drained = ctx.drain(mapOf(relay to listOf(filter)), timeoutSecs * 1000).map { it.second }
            // Only trust relay-signed metadata/roster (39xxx author == the relay's `self`).
            val events = drained.filter { relaySigned(it.pubKey) }

            val meta = events.filterIsInstance<GroupMetadataEvent>().maxByOrNull { it.createdAt }
            val admins = events.filterIsInstance<GroupAdminsEvent>().maxByOrNull { it.createdAt }?.admins() ?: emptyList()
            // NIP-MA: on a relay that advertises it, the key the relay-signed 39000 names signs the
            // member list instead, and only a well-formed list of that key's is the roster.
            val authority = meta?.membershipAuthority()?.takeIf { info?.supportsExtension(MembershipAuthority.NIP11_EXTENSION) == true }
            val community = meta?.buzzCommunity()
            val channelType = meta?.buzzChannelType()
            val membersEvent =
                if (authority != null) {
                    drained
                        .filterIsInstance<GroupMembersEvent>()
                        .filter { community != null && MembershipAuthority.parseList(it, authority, groupId, community, channelType) is ParsedList.Ok }
                        .maxByOrNull { it.createdAt }
                } else {
                    events.filterIsInstance<GroupMembersEvent>().maxByOrNull { it.createdAt }
                }
            val members = membersEvent?.members() ?: emptyList()
            val roles = events.filterIsInstance<GroupRolesEvent>().maxByOrNull { it.createdAt }?.roles() ?: emptyList()
            val memberCount = (members + admins.map { it.pubKey }).distinct().size

            if (meta == null && admins.isEmpty() && members.isEmpty()) {
                return Output.error("not_found", "no group $groupId found on ${relay.url}")
            }

            Output.emit(
                mapOf(
                    "group_id" to groupId,
                    "relay" to relay.url,
                    "name" to meta?.name(),
                    "about" to meta?.about(),
                    "picture" to meta?.picture(),
                    "private" to (meta?.isPrivate() ?: false),
                    "closed" to (meta?.isClosed() ?: false),
                    "member_count" to memberCount,
                    "admins" to admins.map { mapOf("pubkey" to it.pubKey, "roles" to it.roles) },
                    "members" to members,
                    "roles" to roles.map { mapOf("name" to it.name, "description" to it.description) },
                ) + buzzSummary(meta, membersEvent),
            )
            return 0
        }
    }

    /**
     * A predicate for whether a 39xxx author is the host relay's approved key. NIP-29: metadata is
     * "signed by the relay keypair directly … as stated by the NIP-11 `self` pubkey". When the relay
     * publishes `self` we enforce it strictly; when it omits `self` we fall back to the weaker
     * "advertises NIP-29" signal; a relay with neither yields no genuine groups.
     */
    private fun relaySignedFilter(info: Nip11RelayInformation?): (HexKey) -> Boolean {
        val self = info?.self
        return when {
            self != null -> { author -> author == self }
            info?.supported_nips?.any { it == "29" } == true -> { _ -> true }
            else -> { _ -> false }
        }
    }

    /**
     * The Buzz channel settings of a 39000 and the Buzz roles of its 39002, when the relay is Buzz
     * (its metadata names a channel type): the type (`stream`, `forum`, `dm`, `group`, …), `join_role`,
     * admin-only adds, the labels, and who is a guest or a write-only writer. Empty elsewhere.
     */
    private fun buzzSummary(
        meta: GroupMetadataEvent?,
        members: GroupMembersEvent?,
    ): Map<String, Any?> {
        val type = meta?.buzzChannelType() ?: return emptyMap()
        return mapOf(
            "channel_type" to type,
            "join_role" to meta.buzzJoinRole(),
            "admin_adds" to meta.buzzAdminAdds(),
            "unlisted" to meta.buzzUnlisted(),
            "labels" to meta.buzzChannelLabels(),
            "handle" to meta.buzzGroupHandle(),
            "mentionable" to meta.isBuzzMentionableGroup(),
            // NIP-MA: who signs the member list, as the relay-signed 39000 names it (discovery only).
            "membership_authority" to meta.membershipAuthority(),
            "guests" to (members?.buzzGuests()?.sorted() ?: emptyList()),
            "writers" to (members?.buzzWriters()?.sorted() ?: emptyList()),
        )
    }

    private fun metaSummary(meta: GroupMetadataEvent) =
        mapOf(
            "group_id" to meta.groupId(),
            "name" to meta.name(),
            "about" to meta.about(),
            "private" to meta.isPrivate(),
            "closed" to meta.isClosed(),
        ) + buzzSummary(meta, null).filterKeys { it == "channel_type" || it == "unlisted" }
}
