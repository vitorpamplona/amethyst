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
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.model.pendingRelayGroupRequests
import com.vitorpamplona.amethyst.commons.model.relayGroupShareLink
import com.vitorpamplona.amethyst.commons.relayClient.channel.relayGroup.RELAY_GROUP_DIRECTORY_LIMIT
import com.vitorpamplona.amethyst.commons.relayClient.channel.relayGroup.buildRelayGroupAuxFilter
import com.vitorpamplona.amethyst.commons.relayClient.channel.relayGroup.buildRelayGroupDirectoryFilter
import com.vitorpamplona.amethyst.commons.relayClient.channel.relayGroup.buildRelayGroupHistoryFilters
import com.vitorpamplona.amethyst.commons.relayClient.channel.relayGroup.filterRelayGroupsByAuthors
import com.vitorpamplona.amethyst.commons.relayClient.channel.relayGroup.filterRelayGroupsByGeohashes
import com.vitorpamplona.amethyst.commons.relayClient.channel.relayGroup.filterRelayGroupsByHashtag
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.buzz.workspace.BuzzChannelLabels
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.tags.dTag.dTag
import com.vitorpamplona.quartz.nip29RelayGroups.GroupId
import com.vitorpamplona.quartz.nip29RelayGroups.GroupTreeNode
import com.vitorpamplona.quartz.nip29RelayGroups.SubgroupTree
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupAdminsEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMembersEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMetadataEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupParticipantsEvent
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.CreateGroupEvent
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.DeleteGroupEvent
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.GroupCreateInviteEvent
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.GroupDeleteEventEvent
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.GroupEditMetadataEvent
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.GroupPutUserEvent
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.GroupRemoveUserEvent
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.GroupUpdatePinListEvent
import com.vitorpamplona.quartz.nip29RelayGroups.request.GroupJoinRequestEvent
import com.vitorpamplona.quartz.nip29RelayGroups.request.GroupLeaveRequestEvent
import com.vitorpamplona.quartz.nip29RelayGroups.tags.GroupIdTag
import com.vitorpamplona.quartz.nip51Lists.simpleGroupList.SimpleGroupListEvent
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * Read verbs for relay groups: the user's joined list (kind 10009), a relay's
 * whole hosted directory, and a single group's metadata + roster. All reads drain
 * a one-shot subscription and parse with Quartz's NIP-29 events.
 */
object RelayGroupReadCommands {
    /**
     * `relaygroup browse RELAY` — every group the relay hosts (its 39000 directory), and
     * `relaygroup tree RELAY` — the same, nested as NIP-29 subgroups.
     */
    suspend fun browse(
        dataDir: DataDir,
        rest: Array<String>,
        tree: Boolean,
    ): Int {
        val args = Args(rest)
        val relay = RelayGroupSupport.relay(args.positionalOrNull(0) ?: return Output.error("bad_args", "relaygroup ${if (tree) "tree" else "browse"} RELAY [--timeout S]"))
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)

        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val listings = directory(ctx, mapOf(relay to listOf(Filter(kinds = listOf(GroupMetadataEvent.KIND), limit = RELAY_GROUP_DIRECTORY_LIMIT))), timeoutMs)
            val groups = listings.groups.sortedBy { it.metadata.name()?.lowercase() ?: it.metadata.groupId() }
            val joined = joinedIds(ctx)
            val rows = groups.associate { it.metadata.groupId() to it.summary(joined) }
            val shown =
                if (!tree) {
                    rows.values.toList()
                } else {
                    fun nest(node: GroupTreeNode): Map<String, Any?> = rows.getValue(node.metadata.groupId()) + mapOf("subgroups" to node.children.map(::nest))
                    SubgroupTree.build(groups.map { it.metadata }).map(::nest)
                }
            Output.emit(
                mapOf(
                    "relay" to relay.url,
                    "count" to groups.size,
                    "unverified_dropped" to listings.unverified,
                    "groups" to shown,
                ),
            )
            0
        }
    }

    /** `relaygroup discover`: the app's Discovery screen: groups of several relays by topic, place, or who is in them. */
    suspend fun discover(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val hashtags = args.flag("hashtag")?.let { RelayGroupSupport.topics(it).ifEmpty { return Output.error("bad_args", "--hashtag needs a tag") } }
        val geohashes =
            args.flag("geohash")?.split(',')?.map { ChatSupport.geohash(it) ?: return Output.error("bad_args", "--geohash is not a geohash: $it") }
        val following = args.bool("following")
        if (listOf(hashtags != null, geohashes != null, following).count { it } > 1) return Output.error("bad_args", "pass at most one of --hashtag, --geohash and --following")
        val override = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)

        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            if (following && ctx.anonymous) return@use Output.error("no_account", "--following needs an account (amy login)")
            val joined = joinedIds(ctx)
            // As the app: the account's own relays and the ones its groups live on.
            val relays = override.ifEmpty { RawEventSupport.queryTargets(ctx, args) + joined.map { it.relayUrl } }
            if (relays.isEmpty()) return@use RawEventSupport.noRelays()

            val follows =
                if (following) {
                    val account = ctx.account()
                    AccountSync.refreshHomeLists(ctx, account, timeoutMs)
                    account.allFollows.flow
                        .settled()
                        .authors
                } else {
                    emptySet()
                }
            if (following && follows.isEmpty()) return@use Output.error("no_follows", "you follow no one")
            val filters =
                relays.associateWith { relay ->
                    val wanted =
                        when {
                            hashtags != null -> filterRelayGroupsByHashtag(relay, hashtags.toSet())
                            geohashes != null -> filterRelayGroupsByGeohashes(relay, geohashes.toSet(), null)
                            following -> filterRelayGroupsByAuthors(relay, follows, null, emptyList())
                            else -> listOf(buildRelayGroupDirectoryFilter(relay, null))
                        }
                    wanted.map { it.filter }
                }
            val listings = directory(ctx, filters, timeoutMs)
            val groups = listings.groups.filter { !following || it.metadata.pubKey in follows || it.people.any { person -> person in follows } }
            Output.emit(
                mapOf(
                    "queried_relays" to relays.map { it.url },
                    "count" to groups.size,
                    "unverified_dropped" to listings.unverified,
                    "groups" to
                        groups.sortedByDescending { it.people.size }.map { group ->
                            group.summary(joined) + if (following) mapOf("follows" to group.people.filter { it in follows }) else emptyMap()
                        },
                ),
            )
            0
        }
    }

    /** One group of a relay's directory. */
    private class Listing(
        val relay: NormalizedRelayUrl,
        val metadata: GroupMetadataEvent,
        /** Null when the relay served no roster for it (a private or hidden one). */
        val roster: Set<HexKey>?,
    ) {
        val people: Set<HexKey> get() = roster.orEmpty()

        fun summary(joined: Set<GroupId>) = metaSummary(relay, metadata) + mapOf("member_count" to roster?.size, "joined" to (GroupId(metadata.groupId(), relay) in joined))
    }

    private class Directory(
        val groups: List<Listing>,
        val unverified: Int,
    )

    /**
     * The groups [filters] bring from each relay, with their rosters. NIP-29 requires the 39000 to be
     * signed by the relay's own key: each is checked against the relay's NIP-11 `self`, so stray
     * user-published 39000s on a general relay are dropped and only counted.
     */
    private suspend fun directory(
        ctx: Context,
        filters: Map<NormalizedRelayUrl, List<Filter>>,
        timeoutMs: Long,
    ): Directory {
        val first = ctx.drain(filters, timeoutMs)

        fun ids(relay: NormalizedRelayUrl) =
            first
                .filter { it.first == relay }
                .map { it.second }
                .filter { it is GroupMetadataEvent || it is GroupAdminsEvent || it is GroupMembersEvent }
                .mapNotNull { it.tags.dTag() }
                .distinct()

        // The second pass brings the roster of each group found, and the metadata of one found by its roster.
        val second =
            filters.keys
                .associateWith { relay ->
                    ids(relay).chunked(IDS_PER_FILTER).map { Filter(kinds = listOf(GroupMetadataEvent.KIND, GroupAdminsEvent.KIND, GroupMembersEvent.KIND), tags = mapOf("d" to it)) }
                }.filterValues { it.isNotEmpty() }
        val all = first + if (second.isEmpty()) emptyList() else ctx.drain(second, timeoutMs)

        var unverified = 0
        val groups =
            all.groupBy({ it.first }, { it.second }).flatMap { (relay, events) ->
                val info = ctx.relayInfo(relay)
                val relaySigned = RelayGroupSupport.relaySignedFilter(info)
                val metadata = events.filterIsInstance<GroupMetadataEvent>().distinctBy { it.id }
                val genuine = metadata.filter { relaySigned(it.pubKey) }
                unverified += (metadata - genuine.toSet()).distinctBy { it.groupId() }.size
                val admins = events.filterIsInstance<GroupAdminsEvent>().filter { relaySigned(it.pubKey) }.groupBy { it.groupId() }
                val members = events.filterIsInstance<GroupMembersEvent>().filter { relaySigned(it.pubKey) }.groupBy { it.groupId() }
                genuine.groupBy { it.groupId() }.map { (id, versions) ->
                    val newestAdmins = admins[id]?.maxByOrNull { it.createdAt }
                    val newestMembers = members[id]?.maxByOrNull { it.createdAt }
                    val roster =
                        if (newestAdmins == null && newestMembers == null) {
                            null
                        } else {
                            newestMembers?.members().orEmpty().toSet() + newestAdmins?.admins().orEmpty().map { it.pubKey }
                        }
                    Listing(relay, versions.maxBy { it.createdAt }, roster)
                }
            }
        return Directory(groups, unverified)
    }

    /** The groups the account's list names, as last read: marking them must not cost another round trip. */
    private suspend fun joinedIds(ctx: Context): Set<GroupId> {
        if (ctx.anonymous) return emptySet()
        (ctx.latestReplaceable(ctx.identity.pubKeyHex, SimpleGroupListEvent.KIND) as? SimpleGroupListEvent)?.let { ctx.account().cache.justConsumeMyOwnEvent(it) }
        return RelayGroupSupport.joinedIds(ctx.account())
    }

    /** `relaygroup share RELAY GID`: the group's NIP-29 identifier, an naddr of its 39000 with the relay as hint. */
    suspend fun share(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val groupId = RelayGroupSupport.groupId(args, "relaygroup share RELAY GROUP_ID [--timeout S]")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        args.rejectExtraPositionals(2)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val state = RelayGroupSupport.state(ctx, groupId, timeoutMs).requireFound()
            val naddr = state.channel.toNAddr() ?: return@use Output.error("not_found", "${groupId.relayUrl.url} shows no metadata for ${groupId.id}, so there is no link to it")
            Output.emit(
                mapOf(
                    "group_id" to groupId.id,
                    "relay" to groupId.relayUrl.url,
                    "name" to state.metadata?.name(),
                    "naddr" to naddr,
                    "link" to relayGroupShareLink(naddr),
                ),
            )
            0
        }
    }

    /** `relaygroup requests RELAY GID`: the join requests (9021) no moderator has answered yet. */
    suspend fun requests(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val groupId = RelayGroupSupport.groupId(args, "relaygroup requests RELAY GROUP_ID [--timeout S]")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        args.rejectExtraPositionals(2)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val state = RelayGroupSupport.state(ctx, groupId, timeoutMs).requireFound()
            val kinds = listOf(GroupJoinRequestEvent.KIND, GroupLeaveRequestEvent.KIND, GroupPutUserEvent.KIND, GroupRemoveUserEvent.KIND)
            val events = readGroupEvents(ctx, groupId, Filter(kinds = kinds, tags = mapOf(GroupIdTag.TAG_NAME to listOf(groupId.id)), limit = 500), timeoutMs)
            val pending =
                pendingRelayGroupRequests(
                    requests = events.filterIsInstance<GroupJoinRequestEvent>(),
                    members = state.people,
                    leaves = events.filterIsInstance<GroupLeaveRequestEvent>(),
                    decisions = events.filter { it is GroupPutUserEvent || it is GroupRemoveUserEvent },
                )
            Output.emit(
                mapOf(
                    "group_id" to groupId.id,
                    "relay" to groupId.relayUrl.url,
                    "count" to pending.size,
                    "requests" to
                        pending.map {
                            mapOf("event_id" to it.id, "pubkey" to it.pubKey, "reason" to it.content.ifBlank { null }, "code" to it.inviteCode(), "created_at" to it.createdAt)
                        },
                ),
            )
            0
        }
    }

    /** `relaygroup log RELAY GID`: the group's moderation events (9000-9010), newest first. */
    suspend fun log(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val groupId = RelayGroupSupport.groupId(args, "relaygroup log RELAY GROUP_ID [--limit N] [--timeout S]")
        val limit = args.intFlag("limit", 50)
        if (limit < 1) return Output.error("bad_args", "--limit must be positive")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        args.rejectExtraPositionals(2)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val events = readGroupEvents(ctx, groupId, Filter(kinds = MODERATION_ACTIONS.keys.toList(), tags = mapOf(GroupIdTag.TAG_NAME to listOf(groupId.id)), limit = limit), timeoutMs)
            val shown = events.sortedByDescending { it.createdAt }.take(limit)
            Output.emit(
                mapOf(
                    "group_id" to groupId.id,
                    "relay" to groupId.relayUrl.url,
                    "count" to shown.size,
                    "actions" to
                        shown.map { event ->
                            mapOf(
                                "event_id" to event.id,
                                "kind" to event.kind,
                                "action" to MODERATION_ACTIONS[event.kind],
                                "author" to event.pubKey,
                                "created_at" to event.createdAt,
                                "reason" to event.content.ifBlank { null },
                                "users" to
                                    event.tags
                                        .filter { it.size > 1 && it[0] == "p" }
                                        .map { mapOf("pubkey" to it[1], "roles" to it.drop(2).filter { role -> role.isNotEmpty() }) },
                                "events" to event.tags.filter { it.size > 1 && it[0] == "e" }.map { it[1] },
                            )
                        },
                ),
            )
            0
        }
    }

    /** `relaygroup participants RELAY GID`: who the relay says is in the group's audio room (39004). */
    suspend fun participants(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val groupId = RelayGroupSupport.groupId(args, "relaygroup participants RELAY GROUP_ID [--timeout S]")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        args.rejectExtraPositionals(2)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val state = RelayGroupSupport.state(ctx, groupId, timeoutMs).requireFound()
            val relaySigned = RelayGroupSupport.relaySignedFilter(ctx.relayInfo(groupId.relayUrl))
            val newest =
                readGroupEvents(ctx, groupId, Filter(kinds = listOf(GroupParticipantsEvent.KIND), tags = mapOf("d" to listOf(groupId.id)), limit = 1), timeoutMs)
                    .filterIsInstance<GroupParticipantsEvent>()
                    .filter { relaySigned(it.pubKey) }
                    .maxByOrNull { it.createdAt }
            val participants = newest?.participants().orEmpty()
            Output.emit(
                mapOf(
                    "group_id" to groupId.id,
                    "relay" to groupId.relayUrl.url,
                    "audio" to state.channel.hasLivekit(),
                    "count" to participants.size,
                    "participants" to participants,
                    "updated_at" to newest?.createdAt,
                ),
            )
            0
        }
    }

    /** What the group's relay answers to [filter]; `fetch_failed` when it answers nothing at all. */
    private suspend fun readGroupEvents(
        ctx: Context,
        groupId: GroupId,
        filter: Filter,
        timeoutMs: Long,
    ): List<Event> {
        val result = ctx.drainResult(mapOf(groupId.relayUrl to listOf(filter)), timeoutMs)
        if (!result.anyRelayServed && result.events.isEmpty()) {
            throw CliFailure("fetch_failed", "${groupId.relayUrl.url} did not answer (${result.doneReasons[groupId.relayUrl] ?: "no answer"})")
        }
        return result.events.map { it.second }.distinctBy { it.id }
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
        args.rejectExtraPositionals(2)

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val notes = OneShotNoteCache(NoteSupport.access(ctx), timeoutMs)
            val groupId = GroupId(gid, relay)
            val channel = notes.cache.getOrCreateRelayGroupChannel(groupId)
            ChatSupport.loadAllPages(ctx, notes, timelineFilters(groupId, limit, until), timeoutMs)
            val messages = ChatSupport.messages(channel, limit)
            val renderCtx = ChatSupport.renderContext(ctx, messages, timeoutMs)
            Output.emit(
                mapOf(
                    "group_id" to gid,
                    "relay" to relay.url,
                    "count" to messages.size,
                    "messages" to messages.map { ChatSupport.messageJson(it, renderCtx) },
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
        val groupId = RelayGroupSupport.groupId(args, "relaygroup info RELAY GROUP_ID [--timeout S]")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        args.rejectExtraPositionals(2)

        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val state = RelayGroupSupport.state(ctx, groupId, timeoutMs).requireFound()
            val me = ctx.identity.pubKeyHex
            val mine =
                if (ctx.anonymous) {
                    emptyMap()
                } else {
                    mapOf(
                        "my_membership" to
                            state.channel
                                .membershipOf(me)
                                .name
                                .lowercase(),
                        "my_roles" to
                            state.admins
                                .firstOrNull { it.pubKey == me }
                                ?.roles
                                .orEmpty(),
                        "can_post" to state.channel.canPost(me),
                        "listed" to (groupId in joinedIds(ctx)),
                    )
                }
            Output.emit(
                mapOf("group_id" to groupId.id, "relay" to groupId.relayUrl.url) +
                    metadataFields(groupId.relayUrl, state.metadata) +
                    mapOf(
                        "naddr" to state.channel.toNAddr(),
                        "member_count" to state.people.size,
                        "admins" to state.admins.map { mapOf("pubkey" to it.pubKey, "roles" to it.roles) },
                        "members" to state.members,
                        "roles" to
                            state.rolesEvent
                                ?.roles()
                                .orEmpty()
                                .map { mapOf("name" to it.name, "description" to it.description) },
                    ) + mine + buzzSummary(state.metadata, state.membersEvent),
            )
            0
        }
    }

    /** A group's 39000, field by field. */
    fun metadataFields(
        relay: NormalizedRelayUrl,
        meta: GroupMetadataEvent?,
    ): Map<String, Any?> =
        (if (meta == null) emptyMap() else mapOf("group_id" to meta.groupId(), "relay" to relay.url)) +
            mapOf(
                "name" to meta?.name(),
                "about" to meta?.about(),
                "picture" to meta?.picture(),
                "banner" to meta?.banner(),
                "private" to (meta?.isPrivate() ?: false),
                "closed" to (meta?.isClosed() ?: false),
                "hidden" to (meta?.isHidden() ?: false),
                "restricted" to (meta?.isRestricted() ?: false),
                "archived" to (meta?.isArchived() ?: false),
                "parent" to meta?.parent(),
                "children" to meta?.children().orEmpty(),
                "topics" to topicsOf(meta),
                "geohash" to meta?.geohashes()?.maxByOrNull { it.length },
                "livekit" to (meta?.hasLivekit() ?: false),
                "supported_kinds" to meta?.supportedKinds(),
            )

    /** The group's topics; on Buzz a 39000's `t` tags are its channel type and labels instead. */
    private fun topicsOf(meta: GroupMetadataEvent?): List<String> = if (meta == null || BuzzChannelLabels.looksLikeBuzzGroupStateOfAnyVersion(meta)) emptyList() else meta.hashtags().distinct()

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

    private fun metaSummary(
        relay: NormalizedRelayUrl,
        meta: GroupMetadataEvent,
    ) = metadataFields(relay, meta) - setOf("banner", "children", "livekit", "supported_kinds") +
        buzzSummary(meta, null).filterKeys { it == "channel_type" || it == "unlisted" }

    private const val IDS_PER_FILTER = 100

    private val MODERATION_ACTIONS =
        mapOf(
            GroupPutUserEvent.KIND to "put-user",
            GroupRemoveUserEvent.KIND to "remove-user",
            GroupEditMetadataEvent.KIND to "edit-metadata",
            GroupDeleteEventEvent.KIND to "delete-event",
            CreateGroupEvent.KIND to "create-group",
            DeleteGroupEvent.KIND to "delete-group",
            GroupCreateInviteEvent.KIND to "create-invite",
            GroupUpdatePinListEvent.KIND to "update-pin-list",
        )
}
