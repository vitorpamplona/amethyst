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
import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.actions.RelayGroupLivekit
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayGroupDirectory
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayGroupRead
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayGroupSigners
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayGroupState
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayReadFailure
import com.vitorpamplona.amethyst.commons.model.pendingRelayGroupRequests
import com.vitorpamplona.amethyst.commons.model.relayGroupShareLink
import com.vitorpamplona.amethyst.commons.relayClient.channel.relayGroup.RELAY_GROUP_DIRECTORY_LIMIT
import com.vitorpamplona.amethyst.commons.relayClient.channel.relayGroup.buildRelayGroupAuxFilter
import com.vitorpamplona.amethyst.commons.relayClient.channel.relayGroup.buildRelayGroupDirectoryFilter
import com.vitorpamplona.amethyst.commons.relayClient.channel.relayGroup.buildRelayGroupHistoryFilters
import com.vitorpamplona.amethyst.commons.relayClient.channel.relayGroup.buildRelayGroupOpenChatTailFilter
import com.vitorpamplona.amethyst.commons.relayClient.channel.relayGroup.filterRelayGroupsByAuthors
import com.vitorpamplona.amethyst.commons.relayClient.channel.relayGroup.filterRelayGroupsByGeohashes
import com.vitorpamplona.amethyst.commons.relayClient.channel.relayGroup.filterRelayGroupsByHashtag
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotRelayAccess
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.ProfileLoader
import com.vitorpamplona.amethyst.commons.rendering.RenderContext
import com.vitorpamplona.quartz.buzz.workspace.BuzzChannelLabels
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.FetchAllResult
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.newSubId
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.tags.dTag.dTag
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

/**
 * Read verbs for relay groups: the user's joined list (kind 10009), a relay's
 * whole hosted directory, and a single group's metadata, roster and messages. A read the relay
 * did not finish is an error with the relay's reason, never an empty result; who counts as the
 * relay is commons' [RelayGroupSigners].
 */
object RelayGroupReadCommands {
    /** The caller's kind-10009. */
    internal suspend fun readGroupList(
        ctx: Context,
        timeoutMs: Long,
    ): OwnListRead<SimpleGroupListEvent> = OwnLists.read(ctx, SimpleGroupListEvent.KIND, timeoutMs)

    /**
     * `relaygroup browse RELAY`: every group the relay hosts (its 39000 directory), and
     * `relaygroup tree RELAY`: the same, nested as NIP-29 subgroups.
     */
    suspend fun browse(
        dataDir: DataDir,
        rest: Array<String>,
        tree: Boolean,
    ): Int {
        val args = Args(rest)
        val relay = RelayGroupSupport.relay(args.positionalOrNull(0) ?: throw BadArgs("relaygroup ${if (tree) "tree" else "browse"} RELAY [--timeout S]"))
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()

        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val info = ctx.relayInfo(relay)
            // The unscoped filter counts strays; the scoped ones keep them from crowding out the relay's own.
            val base = Filter(kinds = listOf(GroupMetadataEvent.KIND), limit = RELAY_GROUP_DIRECTORY_LIMIT)
            val filters = (RelayGroupSigners(info).filters(base) + base).distinctBy { it.authors }
            val directory = directory(ctx, mapOf(relay to filters), timeoutMs, mapOf(relay to info))
            RelayReadFailure.of(directory.result, relay)?.let { return@use it.report(relay, "the group directory") }
            if (info == null && directory.dropped > 0) {
                return@use Output.error(
                    "fetch_failed",
                    "${relay.url} sent ${directory.dropped} groups but not its NIP-11 document, so they can't be told from groups its users made up; `relaygroup info ${relay.url} GID` reads one of them",
                    mapOf("reason" to "no_relay_info", "unverified_dropped" to directory.dropped),
                )
            }
            val joined = joinedIds(ctx)
            val rows = directory.groups.associate { it.metadata.groupId() to it.summary(joined) }
            val shown =
                if (!tree) {
                    rows.values.toList()
                } else {
                    fun nest(node: GroupTreeNode): Map<String, Any?> = rows.getValue(node.metadata.groupId()) + mapOf("subgroups" to node.children.map(::nest))
                    SubgroupTree.build(directory.groups.map { it.metadata }).map(::nest)
                }
            Output.emit(
                mapOf(
                    "relay" to relay.url,
                    "count" to directory.groups.size,
                    "verified" to directory.verified,
                    "unverified_dropped" to directory.dropped,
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
        val hashtags = args.listFlagOrNull("hashtag")?.let { RelayGroupSupport.topics(it).ifEmpty { throw BadArgs("--hashtag needs a tag") } }
        val geohashes =
            args.listFlagOrNull("geohash")?.map { ChatSupport.geohash(it) ?: throw BadArgs("--geohash is not a geohash: $it") }?.ifEmpty { throw BadArgs("--geohash needs a geohash") }
        val following = args.bool("following")
        if (listOf(hashtags != null, geohashes != null, following).count { it } > 1) throw BadArgs("pass at most one of --hashtag, --geohash and --following")
        val override = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()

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
            emitWithRelayErrors(
                mapOf(
                    "queried_relays" to relays.map { it.url },
                    "count" to groups.size,
                    "unverified_dropped" to listings.dropped,
                    "groups" to
                        groups.sortedByDescending { it.people.size }.map { group ->
                            group.summary(joined) + if (following) mapOf("follows" to group.people.filter { it in follows }) else emptyMap()
                        },
                ),
                relays,
                relayErrorsOf(listings.result),
            )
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
        /** How many 39000s were left out because the relay's own key didn't sign them. */
        val dropped: Int,
        val verified: Boolean,
        /** How the relays answered the first question. */
        val result: FetchAllResult,
    )

    /**
     * The groups [filters] bring from each relay, with their rosters. NIP-29 requires the 39000 to be
     * signed by the relay's own key: [RelayGroupDirectory] checks each against the relay's NIP-11
     * document ([infos], read here when null), so user-published ones on a general relay are only counted.
     */
    private suspend fun directory(
        ctx: Context,
        filters: Map<NormalizedRelayUrl, List<Filter>>,
        timeoutMs: Long,
        infos: Map<NormalizedRelayUrl, Nip11RelayInformation?>? = null,
    ): Directory {
        val result = ctx.drainResult(filters, timeoutMs)
        val first = result.events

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

        var dropped = 0
        var verified = true
        val groups =
            all.groupBy({ it.first }, { it.second }).flatMap { (relay, events) ->
                val info = if (infos != null) infos[relay] else ctx.relayInfo(relay)
                val signers = RelayGroupSigners(info)
                val own = RelayGroupDirectory.of(events, info)
                dropped += own.dropped
                verified = verified && own.verified
                val admins = events.filterIsInstance<GroupAdminsEvent>().groupBy { it.groupId() }
                val members = events.filterIsInstance<GroupMembersEvent>().groupBy { it.groupId() }
                own.groups.map { metadata ->
                    val newestAdmins = signers.best(admins[metadata.groupId()].orEmpty())
                    val newestMembers = signers.best(members[metadata.groupId()].orEmpty())
                    val roster =
                        if (newestAdmins == null && newestMembers == null) {
                            null
                        } else {
                            newestMembers?.members().orEmpty().toSet() + newestAdmins?.admins().orEmpty().map { it.pubKey }
                        }
                    Listing(relay, metadata, roster)
                }
            }
        // An empty answer proves a directory empty only when the relay said who it is.
        val told = all.isNotEmpty() || (infos != null && infos.values.all { it != null })
        return Directory(groups, dropped, verified && told, result)
    }

    /** The groups the account's list names, as last read: marking them must not cost another round trip. */
    private suspend fun joinedIds(ctx: Context): Set<GroupId> {
        if (ctx.anonymous) return emptySet()
        (ctx.latestReplaceable(ctx.identity.pubKeyHex, SimpleGroupListEvent.KIND) as? SimpleGroupListEvent)?.let { ctx.account().cache.justConsumeMyOwnEvent(it) }
        return RelayGroupSupport.joinedIds(ctx.account())
    }

    /** `relaygroup share ADDRESS`: the group's NIP-29 identifier, an naddr of its 39000 with the relay as hint. */
    suspend fun share(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val group = GroupArg.read(args, "relaygroup share ${GroupArg.USAGE} [--timeout S]")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val target = RelayGroupSupport.target(ctx, group)
            val groupId = target.groupId
            val state = RelayGroupSupport.state(ctx, target, timeoutMs).requireFound()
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

    /** `relaygroup requests ADDRESS`: the join requests (9021) no moderator has answered yet. */
    suspend fun requests(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val group = GroupArg.read(args, "relaygroup requests ${GroupArg.USAGE} [--timeout S]")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val target = RelayGroupSupport.target(ctx, group)
            val groupId = target.groupId
            val state = RelayGroupSupport.state(ctx, target, timeoutMs).requireFound()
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

    /** `relaygroup log ADDRESS`: the group's moderation events (9000-9010), newest first. */
    suspend fun log(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val group = GroupArg.read(args, "relaygroup log ${GroupArg.USAGE} [--limit N] [--timeout S]")
        val limit = args.intFlag("limit", 50, min = 1)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val target = RelayGroupSupport.target(ctx, group)
            val groupId = target.groupId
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

    /** `relaygroup participants ADDRESS`: who the relay says is in the group's audio room (39004). */
    suspend fun participants(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val group = GroupArg.read(args, "relaygroup participants ${GroupArg.USAGE} [--timeout S]")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val target = RelayGroupSupport.target(ctx, group)
            val groupId = target.groupId
            val state = RelayGroupSupport.state(ctx, target, timeoutMs).requireFound()
            val newest =
                readGroupEvents(ctx, groupId, Filter(kinds = listOf(GroupParticipantsEvent.KIND), tags = mapOf("d" to listOf(groupId.id)), limit = 1), timeoutMs)
                    .filterIsInstance<GroupParticipantsEvent>()
                    .let { RelayGroupSigners(target.relayInfo(), target.addressKey).best(it) }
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

    /** What the group's relay answers to [filter]; an error when it doesn't answer in full. */
    private suspend fun readGroupEvents(
        ctx: Context,
        groupId: GroupId,
        filter: Filter,
        timeoutMs: Long,
    ): List<Event> {
        val result = ctx.drainResult(mapOf(groupId.relayUrl to listOf(filter)), timeoutMs)
        RelayReadFailure.of(result, groupId.relayUrl)?.let { why ->
            val code = if (why.reason == RelayReadFailure.Reason.TIMEOUT) "timeout" else "fetch_failed"
            throw CliFailure(code, "${groupId.relayUrl.url} did not answer in full (${why.reason.code}${if (why.message.isBlank()) "" else ": ${why.message}"})", mapOf("reason" to why.reason.code))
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
     * `relaygroup messages ADDRESS [--limit N] [--until TS] [--follow] [--timeout S]`: the group's
     * newest messages, oldest first, read with the app's filters into the app's
     * [com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayGroupChannel]. With `--follow`
     * they are printed one per line, and new ones as they arrive.
     */
    suspend fun messages(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "relaygroup messages ${GroupArg.USAGE} [--limit N] [--until TS] [--follow] [--no-profiles] [--timeout S]"
        val group = GroupArg.read(args, usage)
        val limit = args.intFlag("limit", 50, min = 0)
        val until = args.untilFlag()
        val follow = args.bool("follow")
        val names = !args.bool("no-profiles")
        // With --follow a timeout ends the stream; how long the relay may be silent stays the default.
        val streamMs = if (follow) args.timeoutMsOrNull() else null
        val timeoutMs = if (follow) DEFAULT_TIMEOUT_MS else args.timeoutMs(8)
        if (follow && until != null) throw BadArgs("--follow streams what comes next: it takes no --until")
        args.rejectUnknown()

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            return group.on(ctx) { target ->
                val notes = OneShotNoteCache(NoteSupport.access(ctx), timeoutMs)
                if (follow) {
                    followMessages(ctx, notes, target, limit, names, timeoutMs, streamMs)
                } else {
                    val channel = notes.cache.getOrCreateRelayGroupChannel(target.groupId)
                    val failure = ChatSupport.loadAllPages(ctx, notes, timelineFilters(target.groupId, limit, until), timeoutMs)[target.relay]
                    val messages = ChatSupport.messages(channel, limit)
                    if (failure != null && messages.isEmpty()) return@on failure.report(target.relay, "the messages of ${target.id}")
                    val profiles = profiles(ctx, messages.mapNotNull { it.event?.pubKey }, names, timeoutMs)
                    Output.emit(
                        target.fields() +
                            mapOf(
                                "count" to messages.size,
                                "messages" to messages.map { messageJson(it, profiles) },
                            ) + if (failure == null) emptyMap() else mapOf("incomplete" to true),
                    )
                    if (failure != null) {
                        val why = "${target.relay.url} stopped partway (${failure.reason.code}: ${failure.message}); what arrived was printed"
                        return@on Output.error("incomplete", why, mapOf("reason" to failure.reason.code))
                    }
                    0
                }
            }
        }
    }

    private fun messageJson(
        note: Note,
        profiles: RenderContext,
    ): Map<String, Any?> = ChatSupport.messageJson(note, profiles) + mapOf("author_name" to note.event?.let { profiles.profileOf(it.pubKey)?.bestName() })

    /** One thing the live subscription said. */
    private sealed interface Heard {
        class Message(
            val event: Event,
        ) : Heard

        /** The relay ended the subscription. */
        class Closed(
            val message: String,
        ) : Heard

        /** It serves the subscription (again): a refusal before this one was only its request to authenticate. */
        data object Serving : Heard
    }

    /**
     * Subscribes first and reads the backlog after, so nothing sent in between is missed, then prints
     * both as one stream, each message once. Names are looked up here, off the socket's thread.
     */
    private suspend fun followMessages(
        ctx: Context,
        notes: OneShotNoteCache,
        target: GroupTarget,
        limit: Int,
        names: Boolean,
        timeoutMs: Long,
        streamMs: Long?,
    ): Int {
        val heard = Channel<Heard>(Channel.UNLIMITED)
        val listener =
            object : SubscriptionListener {
                override suspend fun onEvent(
                    event: Event,
                    isLive: Boolean,
                    relay: NormalizedRelayUrl,
                    forFilters: List<Filter>?,
                ) {
                    if (event.verify()) heard.trySend(Heard.Message(event))
                }

                override fun onEose(
                    relay: NormalizedRelayUrl,
                    forFilters: List<Filter>?,
                ) {
                    heard.trySend(Heard.Serving)
                }

                override fun onClosed(
                    message: String,
                    relay: NormalizedRelayUrl,
                    forFilters: List<Filter>?,
                ) {
                    heard.trySend(Heard.Closed(message))
                }
            }
        val tail = buildRelayGroupOpenChatTailFilter(target.groupId, TimeUtils.now())
        val live = ctx.dialable(mapOf(tail.relay to listOf(tail.filter)))
        val subId = newSubId()
        if (live.isNotEmpty()) ctx.client.subscribe(subId, live, listener)
        try {
            val channel = notes.cache.getOrCreateRelayGroupChannel(target.groupId)
            ChatSupport
                .loadAllPages(ctx, notes, timelineFilters(target.groupId, limit), timeoutMs)[target.relay]
                ?.let { return it.report(target.relay, "the messages of ${target.id}") }
            val backlog = ChatSupport.messages(channel, limit)
            val printed = HashSet<HexKey>()
            val profiles = HashMap<HexKey, String?>()
            // One for the whole stream: a relay that never answers delays one line, not every new author's.
            val access = NoteSupport.access(ctx, skipSilent = true)

            suspend fun print(messages: List<Note>) {
                val fresh = messages.filter { printed.add(it.idHex) }
                val unknown = fresh.mapNotNull { it.event?.pubKey }.distinct().filterNot { it in profiles }
                val found = if (names && unknown.isNotEmpty()) profiles(ctx, unknown, true, NAME_TIMEOUT_MS, access) else RenderContext.EMPTY
                if (names) unknown.forEach { profiles[it] = found.profileOf(it)?.bestName() }
                fresh.forEach { Output.emit(ChatSupport.messageJson(it, found) + mapOf("author_name" to it.event?.let { event -> profiles[event.pubKey] })) }
            }

            return Output.whileOpen {
                print(backlog)
                val refused =
                    if (streamMs == null) {
                        follow(heard, notes, target, ::print)
                    } else {
                        withTimeoutOrNull(streamMs) { follow(heard, notes, target, ::print) }
                    }
                if (refused == null) 0 else Output.error("fetch_failed", "${target.relay.url} ended the subscription ($refused)", mapOf("reason" to "closed"))
            } ?: 0
        } finally {
            ctx.client.unsubscribe(subId)
        }
    }

    /**
     * Prints what is [heard] until the relay ends the subscription for good, and returns its reason.
     * What arrived while the last names were looked up is printed together, with one lookup.
     */
    private suspend fun follow(
        heard: Channel<Heard>,
        notes: OneShotNoteCache,
        target: GroupTarget,
        print: suspend (List<Note>) -> Unit,
    ): String {
        var closed: String? = null
        val waiting = ArrayList<Note>()
        while (true) {
            // An `auth-required:` close is followed by the REQ again once the relay took our AUTH.
            val refusal = closed
            val next =
                heard.tryReceive().getOrNull() ?: run {
                    if (waiting.isNotEmpty()) {
                        print(waiting.toList())
                        waiting.clear()
                    }
                    if (refusal == null) heard.receive() else withTimeoutOrNull(AUTH_GRACE_MS) { heard.receive() } ?: return refusal
                }
            when (next) {
                is Heard.Serving -> {
                    closed = null
                }

                is Heard.Closed -> {
                    if (next.message.startsWith("auth-required")) {
                        closed = next.message
                    } else {
                        print(waiting)
                        return next.message
                    }
                }

                is Heard.Message -> {
                    closed = null
                    notes.add(next.event, listOf(target.relay))
                    val note = notes.cache.getNoteIfExists(next.event.id)
                    // Only what the channel shows: not reactions, and not a deletion or what one removed.
                    if (note?.event != null &&
                        notes.cache
                            .getOrCreateRelayGroupChannel(target.groupId)
                            .notes
                            .containsKey(note.idHex)
                    ) {
                        waiting.add(note)
                        if (waiting.size >= MAX_WAITING) {
                            print(waiting.toList())
                            waiting.clear()
                        }
                    }
                }
            }
        }
    }

    /** `relaygroup info ADDRESS [--no-profiles] [--timeout S]`: one group's metadata, admin/member roster and the roles it supports (39003). */
    suspend fun info(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int =
        withGroup(dataDir, rest, "info") { ctx, target, state, names, timeoutMs ->
            val known = RelayGroupSupport.stateOf(ctx, target, RelayGroupRead.Found(state), OneShotNoteCache(NoteSupport.access(ctx), timeoutMs))
            val me = ctx.identity.pubKeyHex
            val mine =
                if (ctx.anonymous) {
                    emptyMap()
                } else {
                    mapOf(
                        "my_membership" to
                            known.channel
                                .membershipOf(me)
                                .name
                                .lowercase(),
                        "my_roles" to
                            known.admins
                                .firstOrNull { it.pubKey == me }
                                ?.roles
                                .orEmpty(),
                        "can_post" to known.channel.canPost(me),
                        "listed" to (target.groupId in joinedIds(ctx)),
                    )
                }
            Output.emit(
                target.fields() + mapOf("verified" to state.verified) + metadataFields(target.relay, state.metadata) + mapOf("naddr" to known.channel.toNAddr()) +
                    roster(ctx, state, names, timeoutMs, ROSTER) + mine + buzzSummary(state.metadata, state.members),
            )
            0
        }

    /** `relaygroup members|admins|roles ADDRESS`: one part of [info]'s roster. */
    suspend fun part(
        dataDir: DataDir,
        rest: Array<String>,
        part: String,
    ): Int =
        withGroup(dataDir, rest, part) { ctx, target, state, names, timeoutMs ->
            val keys = if (part == "members") setOf("member_count", "members", "member_profiles") else setOf(part)
            Output.emit(target.fields() + mapOf("verified" to state.verified) + roster(ctx, state, names, timeoutMs, keys))
            0
        }

    /**
     * `relaygroup talk ADDRESS`: the group's LiveKit room, for whoever the relay lets in. The token
     * is only ever the result, never part of an error.
     */
    suspend fun talk(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val group = GroupArg.read(args, "relaygroup talk ${GroupArg.USAGE} [--timeout S]")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            return group.on(ctx) { target ->
                val state =
                    when (val read = readGroup(ctx, target, timeoutMs, metadataOnly = true)) {
                        is RelayGroupRead.Found -> read.state
                        is RelayGroupRead.Missing -> return@on Output.error("not_found", "no group ${target.id} found on ${target.relay.url}")
                        is RelayGroupRead.Unverified -> return@on unverified(target, read)
                        is RelayGroupRead.Failed -> return@on read.failure.report(target.relay, "the group ${target.id}")
                    }
                if (state.metadata?.hasLivekit() != true) return@on Output.error("no_livekit", "the group ${target.id} has no audio/video room (its admins turn one on with `relaygroup edit --livekit`)")
                val access =
                    try {
                        RelayGroupLivekit(ctx.okhttp).access(target.relay, target.id, ctx.signer)
                    } catch (e: RelayGroupLivekit.Refused) {
                        return@on Output.error("livekit_refused", e.message.orEmpty())
                    } catch (e: IOException) {
                        return@on Output.error("fetch_failed", "could not reach ${target.relay.url}: ${e.message}")
                    }
                Output.emit(target.fields() + mapOf("server_url" to access.serverUrl, "token" to access.token, "join_url" to access.joinUrl))
                0
            }
        }
    }

    /** Reads the group the arguments name and runs [show] on it, or reports why there is nothing to show. */
    private suspend fun withGroup(
        dataDir: DataDir,
        rest: Array<String>,
        verb: String,
        show: suspend (ctx: Context, target: GroupTarget, state: RelayGroupState, names: Boolean, timeoutMs: Long) -> Int,
    ): Int {
        val args = Args(rest)
        val group = GroupArg.read(args, "relaygroup $verb ${GroupArg.USAGE} [--no-profiles] [--timeout S]")
        val names = !args.bool("no-profiles")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            return group.on(ctx) { target ->
                when (val read = readGroup(ctx, target, timeoutMs)) {
                    is RelayGroupRead.Found -> show(ctx, target, read.state, names, timeoutMs)
                    is RelayGroupRead.Missing -> Output.error("not_found", "no group ${target.id} found on ${target.relay.url}")
                    is RelayGroupRead.Unverified -> unverified(target, read)
                    is RelayGroupRead.Failed -> read.failure.report(target.relay, "the group ${target.id}")
                }
            }
        }
    }

    internal suspend fun readGroup(
        ctx: Context,
        target: GroupTarget,
        timeoutMs: Long,
        metadataOnly: Boolean = false,
    ): RelayGroupRead {
        val info = target.relayInfo()

        suspend fun ask(filters: List<Filter>) = RelayGroupRead.of(ctx.drainResult(mapOf(target.relay to filters), timeoutMs), target.relay, target.id, info, target.addressKey)
        val filters = RelayGroupRead.filters(target.id, info, target.addressKey, metadataOnly)
        val read = ask(filters)
        // The relay's key signed nothing: ask once more without it, to tell "no such group" from "someone else's".
        return if (read is RelayGroupRead.Missing && filters.any { it.authors != null }) ask(filters.map { it.copy(authors = null) }.distinctBy { it.kinds }) else read
    }

    internal fun unverified(
        target: GroupTarget,
        read: RelayGroupRead.Unverified,
        consequence: String = "",
    ): Int =
        Output.error(
            "unverified",
            "${target.relay.url} has events for ${target.id}, but its own key signed none of them" + if (consequence.isEmpty()) "" else "; $consequence",
            mapOf("signers" to read.signers.toList()),
        )

    private suspend fun roster(
        ctx: Context,
        state: RelayGroupState,
        names: Boolean,
        timeoutMs: Long,
        keys: Set<String>,
    ): Map<String, Any?> {
        val admins = state.admins?.admins().orEmpty()
        val members = state.members?.members().orEmpty()
        val shown = (if ("admins" in keys) admins.map { it.pubKey } else emptyList()) + if ("members" in keys) members else emptyList()
        val profiles = profiles(ctx, shown, names, timeoutMs)

        fun name(key: HexKey) = profiles.profileOf(key)?.bestName()
        return mapOf(
            "member_count" to (members + admins.map { it.pubKey }).distinct().size,
            "admins" to admins.map { mapOf("pubkey" to it.pubKey, "name" to name(it.pubKey), "roles" to it.roles) },
            "members" to members,
            "member_profiles" to if (names) members.map { mapOf("pubkey" to it, "name" to name(it)) } else null,
            "roles" to
                state.roles
                    ?.roles()
                    .orEmpty()
                    .map { mapOf("name" to it.name, "description" to it.description) },
        ).filterKeys { it in keys }
    }

    /** Names for [people], best effort: the read they decorate already succeeded. At most [ProfileLoader.MAX_PROFILE_FETCH] are fetched. */
    internal suspend fun profiles(
        ctx: Context,
        people: List<HexKey>,
        names: Boolean,
        timeoutMs: Long,
        access: OneShotRelayAccess = NoteSupport.access(ctx, skipSilent = true),
    ): RenderContext {
        if (!names || people.isEmpty()) return RenderContext.EMPTY
        return try {
            ProfileLoader.renderContext(access, people, fetchMissing = true, timeoutMs = minOf(timeoutMs, NAME_TIMEOUT_MS))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Output.warn("could not load names: ${e.message}")
            RenderContext.EMPTY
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
                // null: the group doesn't say, so any kind; []: none.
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
    private const val DEFAULT_TIMEOUT_MS = 8_000L
    private const val MAX_WAITING = 50
    private const val NAME_TIMEOUT_MS = 5_000L
    private const val AUTH_GRACE_MS = 10_000L
    private val ROSTER = setOf("member_count", "admins", "members", "member_profiles", "roles")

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
