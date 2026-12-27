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
import com.vitorpamplona.amethyst.commons.model.nip53LiveActivities.LiveActivitiesChannel
import com.vitorpamplona.amethyst.commons.nests.actions.DEFAULT_NEST_SERVER
import com.vitorpamplona.amethyst.commons.nests.actions.NestTemplates
import com.vitorpamplona.amethyst.commons.nests.actions.RoomParticipantActions
import com.vitorpamplona.amethyst.commons.nests.dal.NestsFeedFilter
import com.vitorpamplona.amethyst.commons.nests.datasource.filterNestRoom
import com.vitorpamplona.amethyst.commons.relayClient.nests.makeNestsFilter
import com.vitorpamplona.quartz.experimental.nests.admin.AdminCommandEvent
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.newSubId
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip53LiveActivities.chat.LiveActivitiesChatMessageEvent
import com.vitorpamplona.quartz.nip53LiveActivities.meetingSpaces.MeetingSpaceEvent
import com.vitorpamplona.quartz.nip53LiveActivities.meetingSpaces.tags.StatusTag
import com.vitorpamplona.quartz.nip53LiveActivities.nestsServers.NestsServer
import com.vitorpamplona.quartz.nip53LiveActivities.nestsServers.NestsServersEvent
import com.vitorpamplona.quartz.nip53LiveActivities.presence.MeetingRoomPresenceEvent
import com.vitorpamplona.quartz.nip53LiveActivities.streaming.tags.ROLE
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.toLongValue
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * `amy nest …` — NIP-53 audio rooms (kind 30312) and what happens in them, built by commons'
 * [NestTemplates] and [RoomParticipantActions], the code behind the app's create / edit sheets,
 * presence publisher, reaction bar and host actions, and listed with the Nests screen's own gates
 * and order. amy publishes the events; it does not join the audio (that is `nestsClient`'s MoQ session).
 */
object NestCommands {
    val USAGE: String =
        """
        |amy nest — NIP-53 audio rooms
        |
        |  nest list [SCOPE] [--status live|planned|ended]     the Nests screen: live rooms with
        |      [--limit N] [--timeout SECS]                     someone on stage, scheduled, then ended
        |  nest show ROOM                                      one room, who is in it and hands raised
        |  nest watch ROOM [--timeout SECS]                    print what happens in it as it happens,
        |                                                      one object per line, until SECS pass
        |  nest chat send|list ROOM …                          the room's chat (see `amy chat --help`)
        |
        |  nest create --name N [--service URL --endpoint URL] open a room (kind 30312) you host
        |      [--summary S] [--image URL] [--starts UNIX]      (--starts schedules it: status planned)
        |  nest edit ROOM [--name N] [--summary S] [--image URL] [--service URL] [--endpoint URL]
        |      [--status live|private|planned|ended] [--starts UNIX]
        |  nest close ROOM                                     end the room (status ended)
        |  nest presence ROOM [--hand] [--muted|--unmuted]     your presence (kind 10312); send it
        |      [--publishing] [--onstage]                       again about every 30 seconds
        |  nest hand ROOM up|down                              raise or lower your hand
        |  nest leave ROOM                                     off the stage, hand down
        |  nest react ROOM EMOJI                               a reaction (repeats allowed)
        |  nest role ROOM USER speaker|moderator|listener      the host sets a participant's role
        |  nest remove ROOM USER                               the host drops a participant
        |  nest mute ROOM USER                                 the host or a moderator mutes a speaker
        |  nest kick ROOM USER                                 … or puts them out of the audio
        |
        |  nest servers [USER]                                 the audio servers someone saved (10112)
        |  nest servers add RELAY_URL [AUTH_URL]               save one; the first is your default
        |  nest servers remove RELAY_URL                       take one out
        |
        |ROOM is an naddr1… or 30312:<pubkey>:<d>; USER an npub or hex key.
        |SCOPE is one of --mine, --following (the default), --global, --author USER, --hashtag T or
        |--geohash G. Without --service and --endpoint a room uses your first saved server, else
        |nostrnests.com. Writes go to the room's relays plus your outbox; --relay URL[,URL] overrides.
        """.trimMargin()

    private const val BAD_ROOM = "ROOM is an naddr1… or 30312:<pubkey>:<d>"
    private const val STATUSES = "--status live|private|planned|ended"

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "nest",
            tail,
            "nest <list|show|watch|chat|create|edit|close|presence|hand|leave|react|role|remove|mute|kick|servers>",
            mapOf(
                "list" to { rest -> list(dataDir, rest) },
                "show" to { rest -> show(dataDir, rest) },
                "chat" to { rest -> ChatCommands.dispatch(dataDir, rest) },
                "create" to { rest -> create(dataDir, rest) },
                "edit" to { rest -> edit(dataDir, rest) },
                "close" to { rest -> close(dataDir, rest) },
                "presence" to { rest -> presence(dataDir, rest) },
                "hand" to { rest -> hand(dataDir, rest) },
                "leave" to { rest -> leave(dataDir, rest) },
                "react" to { rest -> react(dataDir, rest) },
                "role" to { rest -> role(dataDir, rest) },
                "remove" to { rest -> remove(dataDir, rest) },
                "mute" to { rest -> mute(dataDir, rest) },
                "watch" to { rest -> watch(dataDir, rest) },
                "kick" to { rest -> kick(dataDir, rest) },
                "servers" to { rest -> servers(dataDir, rest) },
            ),
            help = USAGE,
        )

    // ---- reading

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val scope = ListScope.parse(args)
        val status = status(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val found = scope.load(ctx, { makeNestsFilter(it, null) })
            val now = TimeUtils.now()
            val rooms =
                found.addressables(listOf(MeetingSpaceEvent.KIND)) { note ->
                    val room = note.event as? MeetingSpaceEvent
                    room != null &&
                        NestsFeedFilter.isListable(room, found.cache.getLiveActivityChannelIfExists(room.address()), now) &&
                        (status == null || room.status() == status)
                }
            val rows = NestsFeedFilter.sortRooms(rooms, found.authors.orEmpty()).take(scope.limit).mapNotNull { it.event as? MeetingSpaceEvent }
            Output.emit(
                found.fields() +
                    mapOf(
                        "count" to rows.size,
                        "rooms" to rows.map { row(it) + presenceCounts(found.cache.getLiveActivityChannelIfExists(it.address()), now) },
                    ),
            )
            0
        }
    }

    private suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        args.rejectExtraPositionals(1)
        return withRoom(dataDir, args, read = true) { call ->
            val now = TimeUtils.now()
            val filter =
                Filter(
                    kinds = listOf(MeetingRoomPresenceEvent.KIND),
                    tags = mapOf("a" to listOf(call.room.address().toValue())),
                    since = now - NestsFeedFilter.PRESENCE_FRESHNESS_WINDOW_SECONDS,
                )
            // Presence is one event per person: their newest says whether they are still in this room.
            val present =
                ActionSupport
                    .collect<MeetingRoomPresenceEvent>(call.ctx, args, filter, call.targets)
                    .groupBy { it.pubKey }
                    .map { (_, versions) -> versions.maxBy { it.createdAt } }
                    .filter { it.interactiveRoom()?.address == call.room.address() }
                    .sortedByDescending { it.createdAt }
            Output.emit(
                row(call.room) +
                    mapOf(
                        "listeners" to present.size,
                        "on_stage" to present.count { it.onstage() == true },
                        "hands_raised" to present.filter { it.handRaised() == true }.map { it.pubKey },
                        "present" to
                            present.map {
                                mapOf(
                                    "pubkey" to it.pubKey,
                                    "hand" to (it.handRaised() ?: false),
                                    "muted" to it.muted(),
                                    "publishing" to it.publishing(),
                                    "onstage" to it.onstage(),
                                    "seen_at" to it.createdAt,
                                )
                            },
                    ),
            )
            0
        }
    }

    private fun presenceCounts(
        channel: LiveActivitiesChannel?,
        now: Long,
    ): Map<String, Any?> {
        val present =
            channel
                ?.presenceNotes
                ?.values()
                ?.mapNotNull { it.event as? MeetingRoomPresenceEvent }
                ?.filter { it.createdAt >= now - NestsFeedFilter.PRESENCE_FRESHNESS_WINDOW_SECONDS }
                .orEmpty()
        return mapOf("listeners" to present.size, "on_stage" to present.count { it.onstage() == true })
    }

    /** A room as every verb here prints it. */
    private fun row(room: MeetingSpaceEvent): Map<String, Any?> =
        mapOf(
            "id" to room.id,
            "address" to room.address().toValue(),
            "naddr" to ActionSupport.naddr(room),
            "host" to room.pubKey,
            "name" to room.room(),
            "summary" to room.summary(),
            "image" to room.image(),
            "status" to room.status()?.code,
            "starts" to room.starts(),
            "service" to room.service(),
            "endpoint" to room.endpoint(),
            "recording" to room.recording(),
            "relays" to room.relays().map { it.url },
            "participants" to room.participants().map { mapOf("pubkey" to it.pubKey, "role" to it.role) },
            "created_at" to room.createdAt,
        )

    /** The room's own subscription, printed: from now on, one JSON object per event. */
    private suspend fun watch(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val timeoutMs = args.timeoutMsOrNull()
        args.rejectExtraPositionals(1)
        return withRoom(dataDir, args, read = true) { call ->
            val filters = filterNestRoom(call.room.address(), call.targets, commandsTo = null).groupBy({ it.relay }) { it.filter.copy(since = TimeUtils.now()) }
            // The same event comes from every relay of the room.
            val seen = ConcurrentHashMap.newKeySet<String>()
            val subId = newSubId()
            val listener =
                object : SubscriptionListener {
                    override suspend fun onEvent(
                        event: Event,
                        isLive: Boolean,
                        relay: NormalizedRelayUrl,
                        forFilters: List<Filter>?,
                    ) {
                        if (seen.add(event.id) && event.verify()) Output.emit(happening(event))
                    }
                }
            call.ctx.client.subscribe(subId, call.ctx.dialable(filters), listener)
            try {
                if (timeoutMs != null) withTimeoutOrNull(timeoutMs) { awaitCancellation() } else awaitCancellation()
            } finally {
                call.ctx.client.unsubscribe(subId)
            }
            0
        }
    }

    private fun happening(event: Event): Map<String, Any?> {
        val what =
            when (event) {
                is MeetingRoomPresenceEvent -> mapOf("type" to "presence", "hand" to (event.handRaised() ?: false), "muted" to event.muted(), "publishing" to event.publishing(), "onstage" to event.onstage())
                is LiveActivitiesChatMessageEvent -> mapOf("type" to "chat", "content" to event.content)
                is ReactionEvent -> mapOf("type" to "reaction", "content" to event.content)
                is ZapReceiptEvent -> mapOf("type" to "zap", "from" to event.zappedRequestAuthor(), "sats" to event.amount?.toLongValue())
                is AdminCommandEvent -> mapOf("type" to "command", "action" to event.action()?.code, "target" to event.targetPubkey())
                is MeetingSpaceEvent -> mapOf("type" to "room", "name" to event.room(), "status" to event.status()?.code)
                else -> mapOf("type" to "other")
            }
        return what + mapOf("kind" to event.kind, "pubkey" to event.pubKey, "created_at" to event.createdAt, "event_id" to event.id)
    }

    // ---- the host

    private suspend fun create(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val service = args.flag("service")
        val endpoint = args.flag("endpoint")
        require((service == null) == (endpoint == null)) { "--service and --endpoint go together: they are two halves of one server" }
        val typed =
            NestTemplates.Room(
                name = args.flag("name").orEmpty(),
                summary = args.flag("summary").orEmpty(),
                imageUrl = args.flag("image").orEmpty(),
                serviceUrl = service ?: DEFAULT_NEST_SERVER.auth,
                endpointUrl = endpoint ?: DEFAULT_NEST_SERVER.relay,
            )
        val startsAt = starts(args)
        NestTemplates.problem(typed, startsAt)?.let { return Output.error("bad_args", problemText(it)) }
        val only = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val room =
                if (service != null) {
                    typed
                } else {
                    val saved = savedServers(ctx, args, ctx.identity.pubKeyHex)?.servers()?.firstOrNull() ?: DEFAULT_NEST_SERVER
                    typed.copy(serviceUrl = saved.auth, endpointUrl = saved.relay)
                }
            // The app writes the host's outbox as the room's relays: so does amy.
            val template = NestTemplates.create(room, ctx.signer.pubKey, ctx.outboxRelays().toList(), startsAt)
            ActionSupport.sendLikeTheApp(ctx, template, only) {
                val signed = it as MeetingSpaceEvent
                mapOf("kind" to signed.kind, "address" to signed.address().toValue(), "status" to signed.status()?.code, "service" to signed.service(), "endpoint" to signed.endpoint())
            }
        }
    }

    private suspend fun edit(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val name = args.flag("name")
        val summary = args.flag("summary")
        val image = args.flag("image")
        val service = args.flag("service")
        val endpoint = args.flag("endpoint")
        val status = status(args)
        val startsAt = starts(args)
        require(listOf(name, summary, image, service, endpoint, status, startsAt).any { it != null }) { "nothing to change: pass at least one of --name, --summary, --image, --service, --endpoint, --status, --starts" }
        args.rejectExtraPositionals(1)
        return withRoom(dataDir, args, host = true) { call ->
            val current = NestTemplates.roomOf(call.room)
            val edited =
                NestTemplates.Room(
                    name = name ?: current.name,
                    summary = summary ?: current.summary,
                    imageUrl = image ?: current.imageUrl,
                    serviceUrl = service ?: current.serviceUrl,
                    endpointUrl = endpoint ?: current.endpointUrl,
                )
            NestTemplates.problem(edited, startsAt)?.let { return@withRoom Output.error("bad_args", problemText(it)) }
            call.sendToEveryone(NestTemplates.edit(call.room, edited, status ?: call.room.status() ?: StatusTag.STATUS.LIVE, startsAt))
        }
    }

    private suspend fun close(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        args.rejectExtraPositionals(1)
        return withRoom(dataDir, args, host = true) { call -> call.sendToEveryone(NestTemplates.close(call.room)) }
    }

    private suspend fun role(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        args.positional(0, "room")
        val user = args.positional(1, "user")
        val newRole =
            when (args.positional(2, "role").lowercase()) {
                "speaker" -> ROLE.SPEAKER
                "moderator" -> ROLE.MODERATOR
                "listener", "participant" -> null
                else -> return Output.error("bad_args", "role must be speaker, moderator or listener")
            }
        args.rejectExtraPositionals(3)
        return withRoom(dataDir, args, host = true) { call ->
            val target = call.ctx.requireUserHex(user)
            val template =
                (if (newRole == null) RoomParticipantActions.demoteToListener(call.room, target) else RoomParticipantActions.setRole(call.room, target, newRole))
                    ?: return@withRoom Output.error("no_change", "nothing to change: the host keeps the host role, and a listener is already one")
            call.sendToEveryone(template)
        }
    }

    private suspend fun remove(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        args.positional(0, "room")
        val user = args.positional(1, "user")
        args.rejectExtraPositionals(2)
        return withRoom(dataDir, args, host = true) { call ->
            val template =
                RoomParticipantActions.removeParticipant(call.room, call.ctx.requireUserHex(user))
                    ?: return@withRoom Output.error("no_change", "not a participant, or the host")
            call.sendToEveryone(template)
        }
    }

    private suspend fun mute(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int = command(dataDir, rest) { call, target -> call.sendTo(RoomParticipantActions.forceMute(call.room, target)) }

    private suspend fun kick(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int =
        command(dataDir, rest) { call, target ->
            // As the host's sheet: the command puts them out of the audio, and a new version of the
            // room keeps them out of its people. Only the host can publish that one.
            val room = if (call.isHost) RoomParticipantActions.removeParticipant(call.room, target) else null
            call.sendTo(RoomParticipantActions.kick(call.room, target)) {
                if (room == null) {
                    mapOf("removed" to false)
                } else {
                    mapOf(
                        "removed" to
                            call.ctx
                                .publish(call.ctx.signer.sign(room), call.targets)
                                .values
                                .any { it.accepted },
                    )
                }
            }
        }

    /** A command of the host or a moderator over someone in the room. */
    private suspend fun command(
        dataDir: DataDir,
        rest: Array<String>,
        block: suspend (RoomCall, String) -> Int,
    ): Int {
        val args = Args(rest)
        args.positional(0, "room")
        val user = args.positional(1, "user")
        args.rejectExtraPositionals(2)
        return withRoom(dataDir, args) { call ->
            val me = call.ctx.identity.pubKeyHex
            if (!call.isHost && call.room.participants().none { it.pubKey == me && (it.isHost() || it.isModerator()) }) {
                return@withRoom Output.error("not_yours", "only the room's host or a moderator can do that; clients ignore it from anyone else")
            }
            val target = call.ctx.requireUserHex(user)
            if (target == call.room.pubKey) return@withRoom Output.error("bad_args", "that is the room's host")
            block(call, target)
        }
    }

    // ---- anyone in the room

    private suspend fun presence(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val mutedFlag = args.bool("muted")
        val unmuted = args.bool("unmuted")
        require(!mutedFlag || !unmuted) { "pass --muted or --unmuted, not both" }
        val hand = args.bool("hand")
        val publishing = args.bool("publishing")
        val onstage = args.bool("onstage")
        args.rejectExtraPositionals(1)
        return withRoom(dataDir, args) { call ->
            call.sendTo(
                NestTemplates.presence(
                    call.room,
                    handRaised = hand,
                    muted = if (mutedFlag || unmuted) mutedFlag else null,
                    publishing = publishing.takeIf { it },
                    onstage = onstage.takeIf { it },
                ),
            )
        }
    }

    private suspend fun hand(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        args.positional(0, "room")
        val up =
            when (args.positional(1, "up or down").lowercase()) {
                "up" -> true
                "down" -> false
                else -> return Output.error("bad_args", "nest hand ROOM up|down")
            }
        args.rejectExtraPositionals(2)
        return withRoom(dataDir, args) { call -> call.sendTo(NestTemplates.presence(call.room, handRaised = up)) }
    }

    private suspend fun leave(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        args.rejectExtraPositionals(1)
        return withRoom(dataDir, args) { call -> call.sendTo(NestTemplates.leave(call.room)) }
    }

    private suspend fun react(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        args.positional(0, "room")
        val reaction = args.positional(1, "emoji").trim()
        require(reaction.isNotEmpty()) { "nest react ROOM EMOJI" }
        args.rejectExtraPositionals(2)
        return withRoom(dataDir, args) { call -> call.sendTo(NestTemplates.reactAllowingRepeat(EventHintBundle<Event>(call.room), reaction)) }
    }

    // ---- saved servers

    private suspend fun servers(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int =
        when (rest.firstOrNull()) {
            "add" -> changeServers(dataDir, rest.drop(1).toTypedArray(), add = true)
            "remove" -> changeServers(dataDir, rest.drop(1).toTypedArray(), add = false)
            else -> showServers(dataDir, rest)
        }

    private suspend fun showServers(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val user = args.positionalOrNull(0)
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            if (user == null && ctx.anonymous) return@use Output.error("no_account", "nest servers USER")
            val pubKey = user?.let { ctx.requireUserHex(it) } ?: ctx.identity.pubKeyHex
            val saved = savedServers(ctx, args, pubKey)?.servers().orEmpty()
            Output.emit(mapOf("pubkey" to pubKey) + serverFields(saved))
            0
        }
    }

    private suspend fun changeServers(
        dataDir: DataDir,
        rest: Array<String>,
        add: Boolean,
    ): Int {
        val args = Args(rest)
        val relay = args.positional(0, "relay url").trim().trimEnd('/')
        require(relay.startsWith("https://") || relay.startsWith("http://")) { "RELAY_URL must be an http(s) URL" }
        val auth =
            if (add) {
                val typed = args.positionalOrNull(1)?.trim()?.trimEnd('/')
                require(typed == null || typed.startsWith("https://") || typed.startsWith("http://")) { "AUTH_URL must be an http(s) URL" }
                typed ?: NestsServersEvent.deriveAuthUrl(relay) ?: throw IllegalArgumentException("can't derive the auth URL of $relay: pass AUTH_URL")
            } else {
                null
            }
        val only = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(if (add) 2 else 1)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val original = savedServers(ctx, args, ctx.identity.pubKeyHex)
            val current = original?.servers().orEmpty()

            // Another client may have saved it with a trailing slash.
            fun isIt(server: NestsServer) = server.relay.trimEnd('/') == relay
            val next =
                if (auth != null) {
                    // In its place: the first one is the default for new rooms.
                    val server = NestsServer(relay, auth)
                    if (current.any(::isIt)) current.map { if (isIt(it)) server else it }.distinct() else current + server
                } else {
                    current.filterNot(::isIt)
                }
            if (next == current) return@use Output.error("no_change", if (add) "already saved" else "not one of your servers")
            ActionSupport.sendLikeTheApp(ctx, NestTemplates.serverList(next, original), only) { mapOf("kind" to it.kind) + serverFields(next) }
        }
    }

    private fun serverFields(servers: List<NestsServer>) =
        mapOf(
            "servers" to servers.map { mapOf("relay" to it.relay, "auth" to it.auth) },
            "default" to (servers.firstOrNull() ?: DEFAULT_NEST_SERVER).relay,
        )

    private suspend fun savedServers(
        ctx: Context,
        args: Args,
        pubKey: String,
    ): NestsServersEvent? = ActionSupport.load(ctx, RawEventSupport.AddressRef(Address(NestsServersEvent.KIND, pubKey, ""), emptySet()), args) as? NestsServersEvent

    // ---- shared

    private fun status(args: Args): StatusTag.STATUS? =
        args.flag("status")?.let { raw ->
            StatusTag.STATUS.entries.firstOrNull { it.code.equals(raw.trim(), ignoreCase = true) } ?: throw IllegalArgumentException(STATUSES)
        }

    private fun starts(args: Args): Long? = args.flag("starts")?.let { it.trim().toLongOrNull() ?: throw IllegalArgumentException("--starts takes a unix time") }

    /**
     * Loads the room the first positional names, then runs [block] with it. Every flag must have
     * been read by now: an unknown one is refused before anything is loaded or sent. [host] is for
     * the verbs that publish a new version of the room, which only its author can.
     */
    private suspend fun withRoom(
        dataDir: DataDir,
        args: Args,
        host: Boolean = false,
        read: Boolean = false,
        block: suspend (RoomCall) -> Int,
    ): Int {
        val ref = ActionSupport.address(args.positional(0, "room")) ?: return Output.error("bad_args", BAD_ROOM)
        if (ref.address.kind != MeetingSpaceEvent.KIND) return Output.error("bad_args", "not an audio room (kind ${MeetingSpaceEvent.KIND})")
        val only = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        val opened = if (read) Context.openOrAnonymous(dataDir) else Context.open(dataDir)
        return opened.use { ctx ->
            ctx.prepare()
            if (host && ref.address.pubKeyHex != ctx.identity.pubKeyHex) return@use Output.error("not_yours", "only the room's host can do that")
            val room = ActionSupport.load(ctx, ref, args) as? MeetingSpaceEvent ?: return@use Output.error("not_found", "no room at ${ref.address.toValue()}")
            block(RoomCall(ctx, room, only, only.ifEmpty { room.relays().toSet() + ref.relays + ctx.outboxRelays() }))
        }
    }

    /** One command on [room]. [targets] are its own relays, the naddr's and the user's outbox, or just [only] (`--relay`). */
    private class RoomCall(
        val ctx: Context,
        val room: MeetingSpaceEvent,
        val only: Set<NormalizedRelayUrl>,
        val targets: Set<NormalizedRelayUrl>,
    ) {
        val isHost get() = !ctx.anonymous && room.pubKey == ctx.identity.pubKeyHex

        private fun fields(event: Event) = mapOf("kind" to event.kind, "room" to (room as AddressableEvent).address().toValue())

        suspend fun <T : Event> sendTo(
            template: EventTemplate<T>,
            after: suspend () -> Map<String, Any?> = { emptyMap() },
        ): Int {
            val signed = ctx.signer.sign(template)
            return RawEventSupport.publishAndEmit(ctx, signed, targets, fields(signed), after)
        }

        /** A new version of the room: to its relays and to the inboxes of the people in it, who learn of their role there. */
        suspend fun sendToEveryone(template: EventTemplate<MeetingSpaceEvent>): Int = ActionSupport.sendLikeTheApp(ctx, template, only, targets, listOf(room)) { fields(it) }
    }

    private fun problemText(problem: NestTemplates.Problem): String =
        when (problem) {
            NestTemplates.Problem.NO_NAME -> "--name is required"
            NestTemplates.Problem.SERVICE_NOT_HTTP -> "--service must be an http(s) URL"
            NestTemplates.Problem.ENDPOINT_NOT_HTTP -> "--endpoint must be an http(s) URL"
            NestTemplates.Problem.START_IN_PAST -> "--starts is in the past"
        }
}
