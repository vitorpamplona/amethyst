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
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.emphChat.EphemeralChatChannel
import com.vitorpamplona.amethyst.commons.model.nip28PublicChats.PublicChatChannel
import com.vitorpamplona.amethyst.commons.publicChats.actions.PublicChatTemplates
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.ChannelDiscoveryLoader
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.experimental.ephemChat.chat.RoomId
import com.vitorpamplona.quartz.experimental.ephemChat.list.EphemeralChatListEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip28PublicChat.admin.ChannelCreateEvent
import com.vitorpamplona.quartz.nip28PublicChat.admin.ChannelMetadataEvent
import com.vitorpamplona.quartz.nip28PublicChat.base.ChannelDataNorm
import com.vitorpamplona.quartz.nip28PublicChat.list.PublicChatListEvent
import com.vitorpamplona.quartz.nip28PublicChat.list.tags.ChannelTag
import kotlinx.coroutines.flow.update

/**
 * The channels themselves: creating and editing a NIP-28 channel with the templates the app's form
 * uses ([PublicChatTemplates]), joining and leaving through the account's own lists, muting, and
 * the Public Chats discovery screen ([ChannelDiscoveryLoader]).
 */
internal object ChatChannelCommands {
    private val CHANNELS = JoinedListSupport.JoinedList(PublicChatListEvent.KIND) { it.publicChatList }
    private val ROOMS = JoinedListSupport.JoinedList(EphemeralChatListEvent.KIND) { it.ephemeralChatList }

    private suspend fun joinedChannels(account: Account): Set<ChannelTag> =
        account.publicChatList
            .getPublicChatList()
            ?.let { account.publicChatListDecryptionCache.channelSet(it) }
            .orEmpty()

    private suspend fun joinedRooms(account: Account): Set<RoomId> =
        account.ephemeralChatList
            .getEphemeralChatList()
            ?.let { account.ephemeralChatListDecryptionCache.roomSet(it) }
            .orEmpty()

    /** `--channel-relays URL,URL`: null when not given, empty when given blank; an invalid URL is refused. */
    private fun channelRelays(args: Args): List<NormalizedRelayUrl>? = relayListFlag(args, "channel-relays")

    /** [flag]'s comma-separated relay URLs; one that isn't a relay URL is a `bad_args` failure. */
    fun relayListFlag(
        args: Args,
        flag: String,
    ): List<NormalizedRelayUrl>? =
        args
            .flag(flag)
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.map { RelayUrlNormalizer.normalizeOrNull(it) ?: throw IllegalArgumentException("--$flag: invalid relay url: $it") }
            ?.distinct()

    suspend fun create(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "chat create --name N [--about A] [--picture URL] [--channel-relays URL,URL] [--no-join] [--relay URL[,URL…]]"
        val name = args.flag("name")?.trim()?.ifBlank { null } ?: return Output.error("bad_args", usage)
        val about = args.flag("about")?.trim()?.ifBlank { null }
        val picture = args.flag("picture")?.trim()?.ifBlank { null }
        val channelRelays = channelRelays(args)
        val noJoin = args.bool("no-join")
        val extra = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            // The app's form starts from the account's home relays.
            val relays = channelRelays?.ifEmpty { null } ?: ctx.outboxRelays().toList()
            if (relays.isEmpty() && extra.isEmpty()) return RawEventSupport.noRelays()
            val signed = ctx.signer.sign(PublicChatTemplates.create(ChannelDataNorm(name, about, picture, relays)))
            val ack = ctx.publish(signed, relays.toSet() + extra)
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }

            val account = ctx.account()
            account.cache.justConsumeMyOwnEvent(signed)
            val channel = account.cache.getOrCreatePublicChatChannel(signed.id)
            relays.forEach { channel.addRelay(it) }
            val joined = if (noJoin) mapOf("joined" to false) else JoinedListSupport.tryApply(ctx, CHANNELS, join = true, { a -> joinedChannels(a).any { it.eventId == signed.id } }) { it.publicChatList.follow(channel) }
            Output.emit(
                mapOf(
                    "event_id" to signed.id,
                    "kind" to signed.kind,
                    "id" to signed.id,
                    "nevent" to channel.toNEvent(),
                    "name" to name,
                    "about" to about,
                    "picture" to picture,
                    "relays" to relays.map { it.url },
                ) + joined + RawEventSupport.ackFields(ack),
            )
            return 0
        }
    }

    suspend fun edit(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "chat edit CHANNEL [--name N] [--about A] [--picture URL] [--channel-relays URL,URL] [--relay URL[,URL…]] [--timeout S]"
        val ref = channelRef(args, usage) ?: return 2
        val name = args.flag("name")?.trim()
        val about = args.flag("about")?.trim()
        val picture = args.flag("picture")?.trim()
        val channelRelays = channelRelays(args)
        if (name == null && about == null && picture == null && channelRelays == null) return Output.error("bad_args", "nothing to change: $usage")
        if (name != null && name.isEmpty()) return Output.error("bad_args", "a channel needs a name")
        val extra = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val notes = OneShotNoteCache(NoteSupport.access(ctx), timeoutMs)
            val channel = open(ctx, ref, extra, timeoutMs, notes) ?: return notFound(ref)
            if (!PublicChatTemplates.canEdit(channel, ctx.identity.pubKeyHex)) return Output.error("not_creator", "only the channel's creator (${channel.event?.pubKey}) can change it")
            // A kind 41 replaces every field, so the newest version must be known before writing one:
            // this fails when no relay answers.
            val newest = ActionSupport.newestOwn(ctx, Filter(kinds = listOf(ChannelMetadataEvent.KIND), tags = mapOf("e" to listOf(ref.id))), channel.relays() + extra, timeoutMs)
            newest?.let { notes.addAll(listOf(null to it)) }
            val info = PublicChatTemplates.merged(channel.info, name, about, picture, channelRelays)
            val signed = ctx.signer.sign(PublicChatTemplates.edit(channel, info))
            // Its old relays too: whoever still reads the channel there learns of the change.
            return RawEventSupport.publishAndEmit(
                ctx,
                signed,
                info.relays.orEmpty().toSet() + channel.relays() + extra,
                mapOf(
                    "kind" to signed.kind,
                    "id" to channel.idHex,
                    "name" to info.name,
                    "about" to info.about,
                    "picture" to info.picture,
                    "relays" to info.relays.orEmpty().map { it.url },
                ),
            )
        }
    }

    suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val refInput = args.positionalOrNull(0) ?: return Output.error("bad_args", "chat show CHANNEL [--relay URL[,URL…]] [--timeout S]")
        val ref = ChatChannels.parse(refInput) ?: return Output.error("bad_args", "not a channel: $refInput (${ChatChannels.EXPECTED})")
        val extra = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val notes = OneShotNoteCache(NoteSupport.access(ctx), timeoutMs)
            val channel = ChatChannels.open(ctx, notes, ref, extra, timeoutMs)
            if (channel is PublicChatChannel && channel.event == null) return notFound(ref as ChatChannels.Ref.PublicChat)
            val account = if (ctx.anonymous) null else ctx.account()
            val mine =
                when {
                    account == null -> {
                        emptyMap()
                    }

                    channel is PublicChatChannel -> {
                        mapOf("joined" to joinedChannels(account).any { it.eventId == channel.idHex }, "muted" to (channel.idHex in account.settings.mutedPublicChats.value))
                    }

                    channel is EphemeralChatChannel -> {
                        mapOf("joined" to (channel.roomId in joinedRooms(account)))
                    }

                    else -> {
                        emptyMap()
                    }
                }
            val dates =
                if (channel is PublicChatChannel) {
                    mapOf("nevent" to channel.toNEvent(), "created_at" to channel.event?.createdAt, "updated_at" to channel.updatedMetadataAt.takeIf { it > 0 })
                } else {
                    emptyMap()
                }
            Output.emit(ChatChannels.json(channel) + dates + mine)
            return 0
        }
    }

    /** `chat join|leave CHANNEL`. */
    suspend fun membership(
        dataDir: DataDir,
        rest: Array<String>,
        join: Boolean,
    ): Int {
        val args = Args(rest)
        val verb = if (join) "join" else "leave"
        val refInput = args.positionalOrNull(0) ?: return Output.error("bad_args", "chat $verb CHANNEL [--relay URL[,URL…]] [--timeout S]")
        val ref = ChatChannels.parse(refInput) ?: return Output.error("bad_args", "not a channel: $refInput (${ChatChannels.EXPECTED})")
        val extra = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val account = ctx.account()
            return when (ref) {
                is ChatChannels.Ref.Ephemeral -> {
                    val channel = account.cache.getOrCreateEphemeralChannel(ref.room)
                    val outcome =
                        JoinedListSupport.apply(ctx, ROOMS, join, extra, { ref.room in joinedRooms(it) }) {
                            if (join) it.ephemeralChatList.follow(channel) else it.ephemeralChatList.unfollow(channel)
                        }
                    JoinedListSupport.emit(outcome, mapOf("channel" to ref.room.toDisplayKey(), "id" to ChatChannels.roomKey(ref.room)))
                }

                is ChatChannels.Ref.PublicChat -> {
                    // Joining writes where the channel lives, so it must be found; leaving needs only its id.
                    val loaded = open(ctx, ref, extra, timeoutMs)
                    if (join && loaded == null) return notFound(ref)
                    val channel = account.cache.getOrCreatePublicChatChannel(ref.id)
                    (loaded?.relays() ?: ref.relays).forEach { channel.addRelay(it) }
                    val outcome =
                        JoinedListSupport.apply(ctx, CHANNELS, join, extra, { a -> joinedChannels(a).any { it.eventId == ref.id } }) {
                            if (join) it.publicChatList.follow(channel) else it.publicChatList.unfollow(channel)
                        }
                    JoinedListSupport.emit(outcome, mapOf("channel" to (loaded ?: channel).toBestDisplayName(), "id" to ref.id))
                }

                is ChatChannels.Ref.Live -> {
                    Output.error("bad_args", "a live activity's chat can't be joined; only NIP-28 channels and ephemeral rooms")
                }
            }
        }
    }

    /** `chat joined`: the lists as the relays hold them now, or the stored copies when none answers. */
    suspend fun joined(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val timeoutMs = args.timeoutMs(8)
        val extra = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val fresh = JoinedListSupport.refreshForReading(ctx, listOf(CHANNELS, ROOMS), extra, timeoutMs)
            val account = ctx.account()
            val channels = joinedChannels(account)
            val rooms = joinedRooms(account)
            val notes = OneShotNoteCache(NoteSupport.access(ctx), timeoutMs)
            val ids = channels.map { it.eventId }.distinct()
            if (ids.isNotEmpty()) {
                val filters = listOf(Filter(ids = ids, kinds = listOf(ChannelCreateEvent.KIND)), Filter(kinds = listOf(ChannelMetadataEvent.KIND), tags = mapOf("e" to ids)))
                val relays = channels.mapNotNull { it.relay }.toSet() + ctx.outboxRelays() + ctx.bootstrapRelays()
                notes.addAll(filters.flatMap { ctx.store.query<Event>(it) }.map { null to it } + ctx.drain(relays.associateWith { filters }, timeoutMs))
            }
            val muted = account.settings.mutedPublicChats.value
            Output.emit(
                mapOf(
                    "count" to channels.size + rooms.size,
                    "up_to_date" to fresh,
                    "channels" to
                        channels.map { tag ->
                            val channel = notes.cache.getOrCreatePublicChatChannel(tag.eventId)
                            tag.relay?.let { channel.addRelay(it) }
                            ChatChannels.json(channel) + mapOf("nevent" to channel.toNEvent(), "muted" to (tag.eventId in muted))
                        },
                    "rooms" to rooms.sorted().map { ChatChannels.json(notes.cache.getOrCreateEphemeralChannel(it)) },
                ),
            )
            return 0
        }
    }

    /** `chat mute|unmute CHANNEL`: the synced list of channels that raise no notifications, as `settings set` edits the blob. */
    suspend fun mute(
        dataDir: DataDir,
        rest: Array<String>,
        mute: Boolean,
    ): Int {
        val args = Args(rest)
        val ref = channelRef(args, "chat ${if (mute) "mute" else "unmute"} CHANNEL [--timeout S]") ?: return 2
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val account = ctx.account()
            if (!account.signer.isWriteable()) return Output.error("read_only", "this account cannot sign; synced settings need a key or a bunker")
            val outbox = ctx.outboxRelays()
            val (fetched, newest) = AccountSync.readSyncedSettings(ctx, account, timeoutMs)
            if (!fetched.anyRelayServed) return Output.error("no_relays", "none of your outbox relays answered; nothing was changed")
            if (newest != null && !AccountSync.awaitApplied(account, newest, timeoutMs)) return Output.error("not_applied", "could not read your synced settings (${newest.id}); nothing was changed")

            val fields = mapOf("id" to ref.id, "muted" to mute)
            if ((ref.id in account.settings.mutedPublicChats.value) == mute) {
                Output.emit(fields + mapOf("changed" to false))
                return 0
            }
            account.settings.mutedPublicChats.update { if (mute) it + ref.id else it - ref.id }
            val signed = account.appSpecific.saveNewAppSpecificData()
            val ack = ctx.publish(signed, outbox)
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            ctx.graph.platform.saveAccountSettings(account.settings)
            Output.emit(fields + mapOf("changed" to true, "event_id" to signed.id) + RawEventSupport.ackFields(ack))
            return 0
        }
    }

    suspend fun hideMessage(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int =
        moderate(dataDir, rest, "chat hide-message CHANNEL ID[,ID…] [--reason TEXT]", "hidden") { _, channel, inputs, reason ->
            val ids = inputs.map { ChatSupport.eventId(it) ?: throw IllegalArgumentException("not an event id: $it") }
            ids to PublicChatTemplates.hideMessages(channel, ids, reason)
        }

    suspend fun muteUser(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int =
        moderate(dataDir, rest, "chat mute-user CHANNEL USER[,USER…] [--reason TEXT]", "muted_users") { ctx, channel, inputs, reason ->
            val users = inputs.map { ctx.requireUserHex(it) }
            users to PublicChatTemplates.muteUsers(channel, users, reason)
        }

    /** A reader's own NIP-28 moderation (kinds 43 and 44), sent to the channel's relays. */
    private suspend fun moderate(
        dataDir: DataDir,
        rest: Array<String>,
        usage: String,
        field: String,
        build: suspend (Context, EventHintBundle<ChannelCreateEvent>, List<String>, String) -> Pair<List<HexKey>, EventTemplate<out Event>>,
    ): Int {
        val args = Args(rest)
        val ref = channelRef(args, usage) ?: return 2
        val inputs =
            args
                .positionalOrNull(1)
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.ifEmpty { null } ?: return Output.error("bad_args", usage)
        val reason = args.flag("reason").orEmpty()
        val extra = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        args.rejectExtraPositionals(2)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val channel = open(ctx, ref, extra, timeoutMs) ?: return notFound(ref)
            val hint = channel.toEventHint() ?: return notFound(ref)
            val (hidden, template) = build(ctx, hint, inputs, reason)
            // A channel read from the store may name no relay; an empty set would send it nowhere and say it went.
            val targets = (channel.relays() + extra).ifEmpty { ctx.outboxRelays() }
            if (targets.isEmpty()) return RawEventSupport.noRelays()
            val signed: Event = ctx.signer.sign(template)
            return RawEventSupport.publishAndEmit(ctx, signed, targets, mapOf("kind" to signed.kind, "id" to ref.id, field to hidden, "reason" to reason))
        }
    }

    /** `chat browse`: the Public Chats discovery screen, over the query relays. */
    suspend fun browse(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val request = BrowseRequest.parse(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val relays = RawEventSupport.queryTargets(ctx, args)
            if (relays.isEmpty()) return RawEventSupport.noRelays()
            val scope = request.scope(ctx) ?: return Output.error("no_account", "--following needs an account (amy login)")
            val loader = ChannelDiscoveryLoader(NoteSupport.access(ctx), request.timeoutMs)
            val channels = loader.publicChats(relays, scope, ChatSupport.hiddenUsers(ctx, request.timeoutMs), request.limit)
            val joined = if (ctx.anonymous) emptySet() else joinedChannels(ctx.account()).mapTo(HashSet()) { it.eventId }
            Output.emit(
                mapOf(
                    "queried_relays" to relays.map { it.url },
                    "count" to channels.size,
                    "channels" to
                        channels.map {
                            ChatChannels.json(it) +
                                mapOf(
                                    "nevent" to it.toNEvent(),
                                    "created_at" to it.event?.createdAt,
                                    "last_message_at" to it.lastNote?.createdAt(),
                                    "joined" to (it.idHex in joined),
                                )
                        },
                ),
            )
            return 0
        }
    }

    /** The flags `chat browse` and `community browse` share: whose channels, and how many. */
    class BrowseRequest private constructor(
        private val following: Boolean,
        private val hashtag: String?,
        val limit: Int,
        val timeoutMs: Long,
    ) {
        /** Null when `--following` has no account to follow for. */
        suspend fun scope(ctx: Context): ChannelDiscoveryLoader.Scope? =
            when {
                hashtag != null -> {
                    ChannelDiscoveryLoader.Scope.Hashtag(hashtag)
                }

                !following -> {
                    ChannelDiscoveryLoader.Scope.Everyone
                }

                ctx.anonymous -> {
                    null
                }

                else -> {
                    val account = ctx.account()
                    AccountSync.refreshHomeLists(ctx, account, timeoutMs)
                    ChannelDiscoveryLoader.Scope.Authors(
                        account.allFollows.flow
                            .settled()
                            .authors,
                    )
                }
            }

        companion object {
            fun parse(args: Args): BrowseRequest {
                val following = args.bool("following")
                val hashtag = args.flag("hashtag")?.trim()?.removePrefix("#")
                require(hashtag == null || hashtag.isNotEmpty()) { "--hashtag needs a tag" }
                require(!following || hashtag == null) { "pass at most one of --following and --hashtag" }
                val limit = args.intFlag("limit", 50)
                require(limit > 0) { "--limit must be positive" }
                RawEventSupport.relayFlag(args)
                return BrowseRequest(following, hashtag, limit, args.timeoutMs(8))
            }
        }
    }

    // ------------------------------------------------------------------

    /** Positional 0 as a NIP-28 channel, or null after reporting `bad_args`. */
    private fun channelRef(
        args: Args,
        usage: String,
    ): ChatChannels.Ref.PublicChat? {
        val input = args.positionalOrNull(0)
        val ref = input?.let(ChatChannels::parse)
        if (ref is ChatChannels.Ref.PublicChat) return ref
        Output.error("bad_args", if (input == null) usage else "not a NIP-28 channel: $input (its kind-40 nevent1…/note1…/hex id)")
        return null
    }

    /** The channel with its kind 40 loaded, or null when no relay has it. */
    private suspend fun open(
        ctx: Context,
        ref: ChatChannels.Ref.PublicChat,
        extra: Set<NormalizedRelayUrl>,
        timeoutMs: Long,
        notes: OneShotNoteCache = OneShotNoteCache(NoteSupport.access(ctx), timeoutMs),
    ): PublicChatChannel? = (ChatChannels.open(ctx, notes, ref, extra, timeoutMs) as? PublicChatChannel)?.takeIf { it.event != null }

    private fun notFound(ref: ChatChannels.Ref.PublicChat) = Output.error("not_found", "no NIP-28 channel (kind ${ChannelCreateEvent.KIND}) with id ${ref.id}; --relay adds where to look")
}
