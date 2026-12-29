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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.agents.HostTool
import com.vitorpamplona.agents.HostToolResult
import com.vitorpamplona.agents.HostToolServer
import com.vitorpamplona.amethyst.commons.chats.publicChannels.channelMessageTemplate
import com.vitorpamplona.amethyst.commons.chats.publicChannels.concord.isConcordTimelineMessage
import com.vitorpamplona.amethyst.commons.chats.publicChannels.relayGroup.isRelayGroupTimelineMessage
import com.vitorpamplona.amethyst.commons.chats.rooms.dal.ChatroomListKnownFeedFilter
import com.vitorpamplona.amethyst.commons.chats.rooms.dal.ChatroomListNewFeedFilter
import com.vitorpamplona.amethyst.commons.chats.rooms.markRoomNoteAsRead
import com.vitorpamplona.amethyst.commons.chats.rooms.rowHasUnread
import com.vitorpamplona.amethyst.commons.model.Channel
import com.vitorpamplona.amethyst.commons.model.ConcordDirectInviteSendResult
import com.vitorpamplona.amethyst.commons.model.ConcordInviteResult
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.RelayGroupCreateResult
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzRelayDialect
import com.vitorpamplona.amethyst.commons.model.chats.ChatFeedType
import com.vitorpamplona.amethyst.commons.model.chats.ConcordDirectInviteNote
import com.vitorpamplona.amethyst.commons.model.chats.ConcordServerRoomNote
import com.vitorpamplona.amethyst.commons.model.chats.PinnedChatroomNote
import com.vitorpamplona.amethyst.commons.model.chats.RelayGroupServerRoomNote
import com.vitorpamplona.amethyst.commons.model.composer.NewMessageTagger
import com.vitorpamplona.amethyst.commons.model.concord.ConcordChannel
import com.vitorpamplona.amethyst.commons.model.cordn.CordnRuntime
import com.vitorpamplona.amethyst.commons.model.cordnGroups.CordnGroupChatroom
import com.vitorpamplona.amethyst.commons.model.emphChat.EphemeralChatChannel
import com.vitorpamplona.amethyst.commons.model.geohashChat.GeohashChatChannel
import com.vitorpamplona.amethyst.commons.model.marmotGroups.MarmotGroupChatroom
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.navigation.uri.uriToRoute
import com.vitorpamplona.amethyst.commons.model.newRelayGroupId
import com.vitorpamplona.amethyst.commons.model.nip28PublicChats.PublicChatChannel
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayGroupChannel
import com.vitorpamplona.amethyst.commons.model.refuseSecretKey
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.amethyst.commons.service.pow.PoWReplay
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.amethyst.commons.viewmodels.BaseAccountViewModel
import com.vitorpamplona.cordn.client.CoordinatorConfig
import com.vitorpamplona.cordn.client.CordnCoverage
import com.vitorpamplona.cordn.client.CordnInvitation
import com.vitorpamplona.cordn.client.CordnLinkInspection
import com.vitorpamplona.cordn.spec01GroupMetadata.CordnGroupMetadata
import com.vitorpamplona.cordn.spec02Envelopes.CordnDeliveredMessage
import com.vitorpamplona.cordn.spec02Envelopes.CordnMessageReferences
import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.buzz.notifications.MemberAddedNotificationEvent
import com.vitorpamplona.quartz.buzz.workspace.BUZZ_CHANNEL_TYPE_STREAM
import com.vitorpamplona.quartz.buzz.workspace.canonicalBuzzChannelName
import com.vitorpamplona.quartz.buzz.workspace.isBuzzDm
import com.vitorpamplona.quartz.buzz.workspace.isValidBuzzChannelName
import com.vitorpamplona.quartz.concord.cord03Channels.ConcordChannelId
import com.vitorpamplona.quartz.experimental.ephemChat.chat.EphemeralChatEvent
import com.vitorpamplona.quartz.experimental.ephemChat.chat.RoomId
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.hashtags
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip01Core.tags.people.toPTag
import com.vitorpamplona.quartz.nip01Core.tags.references.references
import com.vitorpamplona.quartz.nip04Dm.messages.EncryptedDmEvent
import com.vitorpamplona.quartz.nip10Notes.content.findHashtags
import com.vitorpamplona.quartz.nip10Notes.content.findNostrUris
import com.vitorpamplona.quartz.nip10Notes.content.findURLs
import com.vitorpamplona.quartz.nip13Pow.miner.PoWMiner
import com.vitorpamplona.quartz.nip17Dm.base.BaseDMGroupEvent
import com.vitorpamplona.quartz.nip17Dm.base.ChatroomKey
import com.vitorpamplona.quartz.nip17Dm.base.ChatroomKeyable
import com.vitorpamplona.quartz.nip17Dm.messages.ChatMessageEvent
import com.vitorpamplona.quartz.nip17Dm.settings.DmRelayListEvent
import com.vitorpamplona.quartz.nip18Reposts.quotes.quotes
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyAsHexOrNull
import com.vitorpamplona.quartz.nip19Bech32.entities.NNote
import com.vitorpamplona.quartz.nip28PublicChat.admin.ChannelCreateEvent
import com.vitorpamplona.quartz.nip28PublicChat.admin.ChannelMetadataEvent
import com.vitorpamplona.quartz.nip28PublicChat.message.ChannelMessageEvent
import com.vitorpamplona.quartz.nip29RelayGroups.GroupId
import com.vitorpamplona.quartz.nip29RelayGroups.groupId
import com.vitorpamplona.quartz.nip29RelayGroups.isGroupScoped
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip30CustomEmoji.emojis
import com.vitorpamplona.quartz.nip37Drafts.DraftWrapEvent
import com.vitorpamplona.quartz.nip53LiveActivities.chat.LiveActivitiesChatMessageEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nipC7Chats.ChatEvent
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.concurrent.ConcurrentSet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.time.TimeSource
import com.vitorpamplona.quartz.concord.cord02Community.ConcordChannel as ConcordFoldedChannel

/**
 * The user's conversations, in every messaging protocol the app speaks, as tools: list them and the
 * pending invitations, read one, send to one, start one in any protocol, join or leave one, bring
 * people in or out, make an invite link, mark one read. Each runs what the app's own chat, create,
 * invite and members screens run. The lists show no message text and run without asking; reading a
 * conversation sends its messages to the AI, so it asks first ([alwaysAsks]); everything else acts
 * as the user and asks every time, with [describe] showing exactly what happens and who gets it.
 */
class MessagesToolServer(
    private val accountViewModel: BaseAccountViewModel,
) : HostToolServer,
    ApprovalCards {
    override val name = NAME
    override val tools = TOOLS

    private val account get() = accountViewModel.account

    /** The last DM download, so reads made one after another ask the relays once. */
    private val dmDownloads = DmDownloads()

    override fun alwaysAsks(tool: String): Boolean = tool in ALWAYS_ASK

    override suspend fun call(
        tool: String,
        arguments: JsonObject,
    ): HostToolResult {
        if (tool in WRITES && !account.isWriteable()) return readOnlyRefusal("Nothing was done.")
        return try {
            when (tool) {
                LIST -> listConversations(arguments)
                READ -> readConversation(arguments)
                READ_RECENT -> readRecentDms(arguments)
                SEARCH -> searchDms(arguments)
                SEND -> send(arguments)
                MARK_READ -> markRead(arguments)
                JOIN -> join(arguments)
                LEAVE -> leave(arguments)
                START -> start(arguments)
                LIST_INVITES -> listInvitations()
                ADD_MEMBERS -> changeMembers(arguments, adding = true)
                REMOVE_MEMBERS -> changeMembers(arguments, adding = false)
                INVITE_LINK -> inviteLink(arguments)
                else -> HostToolResult("No tool named $tool", isError = true)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: UserNoticeException) {
            noticeRefusal(e, PRIVATE_REFUSAL, "Nothing was done.")
        } catch (e: SignerExceptions) {
            HostToolResult("The signer did not sign (${e.message ?: "refused or timed out"}), so nothing was done.", isError = true)
        }
    }

    /** For the approval card: what would be read or sent, where, and to whom. */
    override fun card(
        tool: String,
        arguments: JsonObject,
    ): ApprovalCard? {
        val id = targetOf(arguments)
        return when (tool) {
            READ -> {
                if (id == null) return cardOf(phrase(CardKey.MESSAGES_READ_ANY))
                val key = if (isPrivate(id)) CardCountKey.MESSAGES_READ_PRIVATE else CardCountKey.MESSAGES_READ
                cardOf(counted(key, limitOf(arguments, DEFAULT_READ), titleCard(id), protocolCard(id)))
            }

            READ_RECENT -> {
                val hours = recentHoursOf(arguments)
                val peer = pubkeyOf(arguments.string("peer"))
                val until = untilOf(arguments)?.let { phrase(CardKey.MESSAGES_UNTIL, verbatim(Instant.fromEpochSeconds(it).toString())) }
                if (peer == null) {
                    cardOf(counted(CardCountKey.MESSAGES_READ_RECENT, hours), until)
                } else {
                    cardOf(counted(CardCountKey.MESSAGES_READ_RECENT_WITH, hours, personCard(account.cache.getOrCreateUser(peer))), until)
                }
            }

            SEARCH -> {
                val query = quoted(arguments.string("query")?.trim().orEmpty())
                val peer = pubkeyOf(arguments.string("peer"))
                if (peer == null) {
                    cardOf(phrase(CardKey.MESSAGES_SEARCH, query))
                } else {
                    cardOf(phrase(CardKey.MESSAGES_SEARCH_WITH, query, personCard(account.cache.getOrCreateUser(peer))))
                }
            }

            SEND -> {
                if (id == null) return cardOf(phrase(CardKey.MESSAGES_SEND_NOWHERE))
                val replyTo = account.cachedNote(arguments.string("reply_to"))
                val audience = phrase(if (isPrivate(id)) CardKey.AUDIENCE_PRIVATE else CardKey.AUDIENCE_PUBLIC)
                val head =
                    if (replyTo != null) {
                        phrase(CardKey.MESSAGES_SEND_REPLY, titleCard(id), protocolCard(id, replyTo), audience, replyTo.author?.let { personCard(it) } ?: phrase(CardKey.A_MESSAGE))
                    } else {
                        phrase(CardKey.MESSAGES_SEND, titleCard(id), protocolCard(id), audience)
                    }
                cardOf(head, verbatim(arguments.string("text").orEmpty()), reachCard(id))
            }

            JOIN -> {
                cardOf(joinCard(arguments, id))
            }

            LEAVE -> {
                id?.let {
                    when (it) {
                        is ConversationId.Concord -> cardOf(phrase(CardKey.LEAVE_CONCORD, titleCard(it)))
                        else -> cardOf(phrase(CardKey.LEAVE, titleCard(it), protocolCard(it)))
                    }
                }
            }

            START -> {
                startCard(arguments)
            }

            ADD_MEMBERS, REMOVE_MEMBERS -> {
                cardOf(membersCard(tool == ADD_MEMBERS, arguments))
            }

            INVITE_LINK -> {
                cardOf(
                    when (val target = arguments.string("conversation")?.let { ConversationId.parse(it) }) {
                        is ConversationId.Concord -> phrase(CardKey.INVITE_CONCORD, titleCard(target))
                        is ConversationId.RelayGroup -> phrase(CardKey.INVITE_RELAY_GROUP, titleCard(target), verbatim(target.relay))
                        is ConversationId.Cordn -> phrase(CardKey.INVITE_CORDN, titleCard(target))
                        null -> phrase(CardKey.INVITE_NOWHERE)
                        else -> phrase(CardKey.INVITE, titleCard(target))
                    },
                )
            }

            else -> {
                null
            }
        }
    }

    private fun joinCard(
        arguments: JsonObject,
        id: ConversationId?,
    ): CardText {
        arguments.string("link")?.let { return phrase(CardKey.JOIN_LINK, verbatim(it.trim())) }
        arguments.string("invitation")?.let { return phrase(CardKey.JOIN_INVITATION, verbatim(it.trim())) }
        if (id == null) return phrase(CardKey.JOIN_NOWHERE)
        return when (id) {
            is ConversationId.Geohash -> phrase(CardKey.JOIN_GEOHASH, titleCard(id))
            is ConversationId.Cordn -> phrase(CardKey.JOIN_CORDN, titleCard(id))
            is ConversationId.Concord -> phrase(CardKey.JOIN_CONCORD, titleCard(id))
            is ConversationId.Marmot -> phrase(CardKey.JOIN_MARMOT, titleCard(id))
            else -> phrase(CardKey.JOIN, titleCard(id), protocolCard(id))
        }
    }

    private fun startCard(arguments: JsonObject): ApprovalCard {
        val protocol = arguments.string("protocol")?.let(::startProtocolOf) ?: return cardOf(phrase(CardKey.START_NO_PROTOCOL))
        val nameText = arguments.string("name")?.trim()?.takeIf { it.isNotEmpty() }
        val name = nameText?.let(::quoted) ?: phrase(CardKey.UNNAMED)
        val people =
            membersOf(arguments)
                ?.filter { it != account.signer.pubKey }
                ?.takeIf { it.isNotEmpty() }
                ?.let { list -> peopleCard(list.map { account.cache.getOrCreateUser(it) }) }
        val relayList = relaysOf(arguments)
        val relays = itemsOf(relayList)
        val relaysOrOutbox = if (relayList.isEmpty()) phrase(CardKey.YOUR_OUTBOX_RELAYS) else relays
        val community = arguments.string("community")?.let { communityIdOf(it) }
        // start_conversation refuses these: the card says so rather than promising them.
        if ((protocol == StartProtocol.NIP29 || protocol == StartProtocol.EPHEMERAL) && relayList.size > 1) {
            val kind = phrase(if (protocol == StartProtocol.NIP29) CardKey.PROTOCOL_NIP29 else CardKey.PROTOCOL_EPHEMERAL)
            return cardOf(counted(CardCountKey.START_ONE_RELAY_ONLY, relayList.size, kind, relays))
        }
        return when (protocol) {
            StartProtocol.DM -> {
                cardOf(phrase(CardKey.START_DM, people ?: phrase(CardKey.NOBODY_NO_MEMBERS)))
            }

            StartProtocol.MARMOT -> {
                cardOf(
                    phrase(CardKey.START_MARMOT, name),
                    people?.let { phrase(CardKey.START_MARMOT_INVITE, it) },
                    phrase(CardKey.START_MARMOT_RELAYS),
                )
            }

            StartProtocol.CORDN -> {
                cardOf(
                    phrase(CardKey.START_CORDN, name, arguments.string("coordinator")?.let { phrase(CardKey.THE_COORDINATOR, verbatim(it)) } ?: phrase(CardKey.THE_BEST_COORDINATOR)),
                    people?.let { phrase(CardKey.INVITE_PEOPLE, it) },
                    phrase(CardKey.START_CORDN_COORDINATOR_LEARNS),
                )
            }

            StartProtocol.CONCORD -> {
                if (community != null) {
                    cardOf(phrase(if (arguments.bool("private") == true) CardKey.START_CONCORD_PRIVATE_CHANNEL else CardKey.START_CONCORD_CHANNEL, name, concordCommunityCard(community)))
                } else {
                    cardOf(phrase(CardKey.START_CONCORD, name, relaysOrOutbox), people?.let { phrase(CardKey.START_CONCORD_INVITE, it) })
                }
            }

            StartProtocol.NIP29 -> {
                cardOf(
                    phrase(CardKey.START_NIP29, name, relays),
                    phrase(if (arguments.bool("private") == true) CardKey.NIP29_PRIVATE else CardKey.NIP29_PUBLIC),
                    phrase(if (arguments.bool("closed") == true) CardKey.NIP29_CLOSED else CardKey.NIP29_OPEN),
                    people?.let { phrase(CardKey.ADD_PEOPLE, it) },
                )
            }

            StartProtocol.CHAT -> {
                cardOf(phrase(CardKey.START_CHAT, name, relaysOrOutbox))
            }

            StartProtocol.EPHEMERAL -> {
                cardOf(phrase(CardKey.START_EPHEMERAL, name, relays))
            }

            StartProtocol.GEOHASH -> {
                cardOf(
                    phrase(
                        CardKey.START_GEOHASH,
                        verbatim(
                            arguments
                                .string("geohash")
                                ?.trim()
                                ?.lowercase()
                                .orEmpty(),
                        ),
                    ),
                )
            }
        }
    }

    private fun membersCard(
        adding: Boolean,
        arguments: JsonObject,
    ): CardText {
        val id = arguments.string("conversation")?.let { ConversationId.parse(it) } ?: return phrase(CardKey.MEMBERS_NOWHERE)
        val who =
            membersOf(arguments)
                ?.takeIf { it.isNotEmpty() }
                ?.let { list -> peopleCard(list.map { account.cache.getOrCreateUser(it) }) } ?: phrase(CardKey.NOBODY_NO_VALID_MEMBERS)
        val title = titleCard(id)
        return when (id) {
            is ConversationId.Dm -> phrase(if (adding) CardKey.MEMBERS_DM_ADD else CardKey.MEMBERS_DM_REMOVE, title, who)
            is ConversationId.Concord -> phrase(if (adding) CardKey.MEMBERS_CONCORD_INVITE else CardKey.MEMBERS_CONCORD_KICK, who, title)
            else -> phrase(if (adding) CardKey.MEMBERS_ADD else CardKey.MEMBERS_REMOVE, who, title, protocolCard(id))
        }
    }

    // ---------------------------------------------------------------- list

    private suspend fun listConversations(arguments: JsonObject): HostToolResult {
        val limit = limitOf(arguments, DEFAULT_LIST)
        val filter = arguments.string("protocol")?.let(::protocolFilterOf)
        if (arguments.string("protocol") != null && filter == null) {
            return HostToolResult("Unknown protocol ${arguments.string("protocol")}. Use one of: ${PREFIXES.joinToString()}.", isError = true)
        }
        val entries =
            withContext(Dispatchers.Default) {
                val known = ChatroomListKnownFeedFilter(account).feed().flatMap { entriesOf(it, request = false) }
                val requests = ChatroomListNewFeedFilter(account).feed().flatMap { entriesOf(it, request = true) }
                (known + requests)
                    .distinctBy { it.id.format() }
                    .filter { filter == null || it.id.prefix == filter }
                    .sortedByDescending { it.lastAt ?: 0 }
                    .take(limit)
            }
        if (entries.isEmpty()) return HostToolResult("No conversations" + (filter?.let { " of $it" } ?: "") + " that the app has loaded.")
        return HostToolResult(entries.joinToString("\n") { it.line() })
    }

    private class Entry(
        val id: ConversationId,
        val protocol: String,
        val title: String,
        val unread: Boolean?,
        val lastAt: Long?,
        val request: Boolean,
        val screen: String,
    ) {
        fun line(): String =
            buildString {
                append(id.format())
                append(" · ").append(protocol)
                append(" · ").append(title)
                if (request) append(" · message request")
                if (unread == true) append(" · unread")
                lastAt?.let { append(" · last activity ").append(agoOf(it)) }
                append(" · open: ").append(screen)
            }
    }

    /** The conversations one Messages row stands for, as the row composable reads them (ChatroomEntry). */
    private fun entriesOf(
        row: Note,
        request: Boolean,
    ): List<Entry> {
        when (row) {
            is RelayGroupServerRoomNote -> {
                return account.relayGroupList.liveRelayGroupList.value
                    .filter { RelayUrlNormalizer.normalizeOrNull(it.relayUrl) == row.relay }
                    .map { tag ->
                        val channel = account.cache.getOrCreateRelayGroupChannel(GroupId(tag.groupId, row.relay))
                        val newest = channel.notes.filter { _, note -> isRelayGroupTimelineMessage(note, account) }.maxByOrNull { it.createdAt() ?: 0 }
                        entry(ConversationId.RelayGroup(row.relay.url, tag.groupId), newest, request)
                    }
            }

            is ConcordServerRoomNote -> {
                val channels =
                    account.concordSessions
                        .sessionFor(row.communityId)
                        ?.state
                        ?.value
                        ?.channels
                        ?.keys
                        .orEmpty()
                return channels.map { channelId ->
                    val channel = account.cache.getOrCreateConcordChannel(ConcordChannelId(row.communityId, channelId))
                    val newest = channel.notes.filter { _, note -> isConcordTimelineMessage(note, account) }.maxByOrNull { it.createdAt() ?: 0 }
                    entry(ConversationId.Concord(row.communityId, channelId), newest, request)
                }
            }

            is PinnedChatroomNote -> {
                return listOf(entry(ConversationId.Dm(row.room.users), null, request))
            }

            is ConcordDirectInviteNote -> {
                return emptyList()
            }
        }
        val id = idOfRow(row) ?: return emptyList()
        return listOf(entry(id, row.takeIf { it.event != null }, request, row))
    }

    /** The conversation a row's note belongs to, in ChatroomEntry's order: gatherers first, then the event. */
    private fun idOfRow(row: Note): ConversationId? {
        row.inGatherers?.forEach { gatherer ->
            when (gatherer) {
                is MarmotGroupChatroom -> return ConversationId.Marmot(gatherer.nostrGroupId)
                is CordnGroupChatroom -> return ConversationId.Cordn(gatherer.coordinatorPubKey, gatherer.gid)
                else -> Unit
            }
        }
        row.inGatherers?.forEach { gatherer ->
            when (gatherer) {
                is RelayGroupChannel -> return ConversationId.RelayGroup(gatherer.groupId.relayUrl.url, gatherer.groupId.id)
                is ConcordChannel -> return ConversationId.Concord(gatherer.channelId.communityId, gatherer.channelId.channelId)
                is GeohashChatChannel -> return ConversationId.Geohash(gatherer.geohash)
                else -> Unit
            }
        }
        val event = row.event ?: return null
        if (event is MemberAddedNotificationEvent) return null
        if (event.isGroupScoped()) {
            val group = event.groupId()
            val relay = row.relays.firstOrNull()
            if (group != null && relay != null) return ConversationId.RelayGroup(relay.url, group)
        }
        val inner = if (event is DraftWrapEvent) account.draftsDecryptionCache.preCachedDraft(event) ?: return null else event
        return when (inner) {
            is ChannelMessageEvent -> inner.channelId()?.let { ConversationId.PublicChat(it) }
            is ChannelMetadataEvent -> inner.channelId()?.let { ConversationId.PublicChat(it) }
            is ChannelCreateEvent -> ConversationId.PublicChat(inner.id)
            is ChatroomKeyable -> ConversationId.Dm(inner.chatroomKey(account.signer.pubKey).users)
            is EphemeralChatEvent -> inner.roomId()?.let { ConversationId.Ephemeral(it.relayUrl.url, it.id) }
            else -> null
        }
    }

    private fun entry(
        id: ConversationId,
        newest: Note?,
        request: Boolean,
        row: Note? = newest,
    ): Entry {
        val unread =
            when (id) {
                is ConversationId.Cordn -> cordnRoom(id)?.unreadCount?.value?.let { it > 0 }
                else -> row?.let { rowHasUnread(it, account)?.initial }
            }
        val lastAt =
            when (id) {
                is ConversationId.Cordn -> {
                    cordnRoom(id)
                        ?.newest
                        ?.value
                        ?.envelope
                        ?.createdAt
                }

                else -> {
                    newest?.createdAt()
                }
            }
        return Entry(id, protocolOf(id), titleOf(id), unread, lastAt, request, screenOf(routeOf(id)))
    }

    // ---------------------------------------------------------------- read

    private suspend fun readConversation(arguments: JsonObject): HostToolResult {
        val id = targetOf(arguments) ?: return unknownConversation(arguments)
        val limit = limitOf(arguments, DEFAULT_READ)
        val lines =
            when (id) {
                is ConversationId.Cordn -> {
                    val room = cordnRoom(id) ?: return unknownConversation(arguments)
                    room.messages.value
                        .filter { it.envelope.kind in CordnGroupChatroom.CONVERSATIONAL_KINDS }
                        .sortedBy { it.envelope.createdAt }
                        .takeLast(limit)
                        .map { cordnLine(it) }
                }

                is ConversationId.Dm -> {
                    // A DM's messages arrive by the app's own subscriptions; this brings in the last
                    // days of it too, so a conversation read right after launch isn't empty.
                    val me = account.signer.pubKey
                    // The conversation's screen hides what muted people write: so does this.
                    val downloaded =
                        dmDownloads
                            .of(account, TimeUtils.now() - CONVERSATION_DAYS * DAY, id.users.firstOrNull { it != me } ?: me)
                            .filter { (it.event as? ChatroomKeyable)?.chatroomKey(me)?.users == id.users && it.author?.let { author -> account.isHidden(author) } != true }
                    val loaded = notesOf(id)
                    if (loaded == null && downloaded.isEmpty()) return unknownConversation(arguments)
                    (loaded.orEmpty() + downloaded)
                        .distinctBy { it.idHex }
                        .sortedBy { it.createdAt() ?: 0 }
                        .takeLast(limit)
                        .also { account.loadNamesOf(it) }
                        .map { noteLine(it, true) }
                }

                else -> {
                    fetchRecent(id, limit)
                    val notes = notesOf(id) ?: return unknownConversation(arguments)
                    notes
                        .sortedBy { it.createdAt() ?: 0 }
                        .takeLast(limit)
                        .also { account.loadNamesOf(it) }
                        .map { noteLine(it, isPrivate(id)) }
                }
            }
        if (lines.isEmpty()) {
            return HostToolResult("No messages in ${titleOf(id)} that the app has loaded. Opening it (open: ${screenOf(routeOf(id))}) loads more.")
        }
        return HostToolResult("${titleOf(id)} (${protocolOf(id)}), ${plural(lines.size, "message")}, oldest first:\n\n" + lines.joinToString("\n\n"))
    }

    /**
     * The private messages (NIP-17 and NIP-04 DMs) of the last hours across every conversation, or
     * only those with `peer`, newest first, decrypted as the app shows them. Unless `fetch` is
     * false it first downloads that window from the user's relays ([Account.downloadDms]), so it doesn't
     * depend on what the app's own subscriptions had brought in.
     */
    private suspend fun readRecentDms(arguments: JsonObject): HostToolResult {
        val hours = recentHoursOf(arguments)
        val limit = limitOf(arguments, DEFAULT_READ)
        val peerText = arguments.string("peer")?.takeIf { it.isNotBlank() }
        val peer = peerText?.let { pubkeyOf(it) ?: return HostToolResult("Give the person as an npub, nprofile or hex key.", isError = true) }
        val until = untilOf(arguments)
        val since = (until ?: TimeUtils.now()) - hours * HOUR
        val downloaded = if (arguments.bool("fetch") != false) dmDownloads.of(account, since, peer, until) else emptyList()
        val recent =
            withContext(Dispatchers.Default) {
                val found = LinkedHashMap<HexKey, Note>()
                account.chatroomList.rooms.forEach { key, room ->
                    if (peer == null || peer in key.users) {
                        room.messages.forEach { note ->
                            val at = note.createdAt() ?: 0
                            if (at >= since && (until == null || at <= until)) found[note.idHex] = note
                        }
                    }
                }
                downloaded.forEach { if (it.idHex !in found) found[it.idHex] = it }
                found.values
                    .filter { note -> note.author?.let { account.isHidden(it) } != true }
                    .sortedByDescending { it.createdAt() ?: 0 }
                    .take(limit)
            }
        val who = peer?.let { " with " + account.cache.getOrCreateUser(it).toBestDisplayName() } ?: ""
        val window = if (until == null) "in the last $hours hours" else "in the $hours hours before ${Instant.fromEpochSeconds(until)}"
        if (recent.isEmpty()) return HostToolResult("No private messages$who $window that the app has loaded or found.")
        val older = "\n\nFor older ones, call again with until=${recent.minOf { it.createdAt() ?: since }}."
        account.loadNamesOf(recent)
        return HostToolResult("${plural(recent.size, "private message")}$who $window, newest first:\n\n" + recent.map { noteLine(it, private = true) }.joinToString("\n\n") + older)
    }

    /** The end of a read's window, `until` in unix seconds; null for now. */
    private fun untilOf(arguments: JsonObject): Long? = arguments.long("until")?.takeIf { it > 0 && it < TimeUtils.now() }

    /**
     * The user's private messages (NIP-17 and NIP-04 DMs) whose text has every word of `query`,
     * newest first: the last `days` are downloaded first ([Account.downloadDms]), then every
     * message the app holds is searched on this device. Nothing about the search goes to a relay.
     */
    private suspend fun searchDms(arguments: JsonObject): HostToolResult {
        val words = searchWordsOf(arguments.string("query"))
        if (words.isEmpty()) return HostToolResult("Give `query`: the words to look for.", isError = true)
        val peer = arguments.string("peer")?.takeIf { it.isNotBlank() }?.let { pubkeyOf(it) ?: return HostToolResult("Give the person as an npub, nprofile or hex key.", isError = true) }
        val days = searchDaysOf(arguments)
        val limit = limitOf(arguments, DEFAULT_READ)
        val (found, searched) = TimeUtils.now().let { now -> account.searchDms(words, peer, now - days * DAY, limit, dmDownloads.of(account, now - days * DAY, peer)) }
        val who = peer?.let { " with " + account.cache.getOrCreateUser(it).toBestDisplayName() } ?: ""
        val asked = "\"" + words.joinToString(" ") + "\""
        if (found.isEmpty()) return HostToolResult("No private messages$who have $asked (searched ${plural(searched, "message")}, the last $days days downloaded first).")
        account.loadNamesOf(found)
        return HostToolResult("${plural(found.size, "private message")}$who with $asked, newest first:\n\n" + found.map { noteLine(it, private = true) }.joinToString("\n\n"))
    }

    private fun searchDaysOf(arguments: JsonObject): Long = (arguments.long("days")?.takeIf { it > 0 } ?: DEFAULT_SEARCH_DAYS).coerceAtMost(MAX_SEARCH_DAYS)

    private fun recentHoursOf(arguments: JsonObject): Long = (arguments.long("hours")?.takeIf { it > 0 } ?: DEFAULT_RECENT_HOURS).coerceAtMost(MAX_RECENT_HOURS)

    private suspend fun noteLine(
        note: Note,
        private: Boolean,
    ): String {
        val event = note.event ?: return note.idHex
        val text = shorten(account.decryptContent(note) ?: "(could not decrypt)", MESSAGE_CHARS)
        val author = if (event.pubKey == account.signer.pubKey) "you" else note.author?.toBestDisplayName() ?: event.pubKey.take(8)
        val replyTo =
            event.tags
                .firstOrNull { it.size > 1 && (it[0] == "e" || it[0] == "q") && it[1].length == 64 }
                ?.get(1)
                ?.let { " · replying to ${NNote.create(it)}" } ?: ""
        val mark = if (private) PRIVATE_MARK else ""
        return "${NNote.create(note.idHex)} · $author · ${agoOf(event.createdAt)}$replyTo$mark\n$text"
    }

    private fun cordnLine(message: CordnDeliveredMessage): String {
        val envelope = message.envelope
        val author = if (envelope.pubKey == account.signer.pubKey) "you" else account.cache.getOrCreateUser(envelope.pubKey).toBestDisplayName()
        val text = shorten(envelope.content, MESSAGE_CHARS)
        return "${NNote.create(envelope.id)} · $author · ${agoOf(envelope.createdAt)}$PRIVATE_MARK\n$text"
    }

    /** What the conversation's own screen shows: its messages, the user's mutes applied. Null when it doesn't exist. */
    private fun notesOf(id: ConversationId): List<Note>? {
        val notes =
            when (id) {
                is ConversationId.Dm -> {
                    account.chatroomList.rooms
                        .get(ChatroomKey(id.users))
                        ?.messages
                        ?.toList() ?: return null
                }

                is ConversationId.Marmot -> {
                    account.marmotGroupList.rooms
                        .get(id.groupId)
                        ?.messages
                        ?.toList() ?: return null
                }

                is ConversationId.Concord -> {
                    val channel = account.cache.getConcordChannelIfExists(ConcordChannelId(id.community, id.channel)) ?: return null
                    channel.notes.filter { _, note -> isConcordTimelineMessage(note, account) }
                }

                is ConversationId.RelayGroup -> {
                    (channelOf(id) as? RelayGroupChannel ?: return null).notes.filter { _, note -> isRelayGroupTimelineMessage(note, account) }
                }

                is ConversationId.Live -> {
                    (channelOf(id) ?: return null).notes.filter { _, note -> note.event is LiveActivitiesChatMessageEvent }
                }

                is ConversationId.Cordn -> {
                    return null
                }

                else -> {
                    (channelOf(id) ?: return null).notes.filter { _, _ -> true }
                }
            }
        return notes.filter { it.event != null && it.event !is DraftWrapEvent && account.isAcceptable(it) }
    }

    /** The public chats' latest messages from their relays, so a chat whose screen hasn't been open still reads. */
    private suspend fun fetchRecent(
        id: ConversationId,
        limit: Int,
    ) {
        val (relays, filter) =
            when (id) {
                is ConversationId.PublicChat -> {
                    val channel = account.cache.getOrCreatePublicChatChannel(id.channelId)
                    val relays = channel.relays().ifEmpty { account.defaultGlobalRelays.flow.value }
                    relays to Filter(kinds = listOf(ChannelMessageEvent.KIND), tags = mapOf("e" to listOf(id.channelId)), limit = limit)
                }

                is ConversationId.RelayGroup -> {
                    val relay = RelayUrlNormalizer.normalizeOrNull(id.relay) ?: return
                    setOf(relay) to Filter(kinds = listOf(ChatEvent.KIND), tags = mapOf("h" to listOf(id.group)), limit = limit)
                }

                is ConversationId.Ephemeral -> {
                    val relay = RelayUrlNormalizer.normalizeOrNull(id.relay) ?: return
                    setOf(relay) to Filter(kinds = listOf(EphemeralChatEvent.KIND), tags = mapOf("d" to listOf(id.room)), limit = limit)
                }

                is ConversationId.Live -> {
                    val channel = account.cache.getOrCreateLiveChannel(Address(id.kind, id.pubKey, id.dTag))
                    val relays = channel.relays().ifEmpty { account.defaultGlobalRelays.flow.value }
                    relays to Filter(kinds = listOf(LiveActivitiesChatMessageEvent.KIND), tags = mapOf("a" to listOf("${id.kind}:${id.pubKey}:${id.dTag}")), limit = limit)
                }

                // Private conversations arrive by the app's own subscriptions; geohash chats are ephemeral.
                else -> {
                    return
                }
            }
        // With its relay: a NIP-29 group message is filed under the relay it came from.
        account.fetchIntoCache(relays.take(MAX_CHAT_RELAYS), filter, CHAT_FETCH_TIMEOUT_MS)
    }

    // ---------------------------------------------------------------- send

    private suspend fun send(arguments: JsonObject): HostToolResult {
        val text = arguments.string("text")?.trim()
        if (text.isNullOrEmpty()) return HostToolResult("Give the text to send.", isError = true)
        val id = targetOf(arguments) ?: return HostToolResult("Give a conversation id from list_conversations, or `to`: the npubs of the people to message.", isError = true)
        val replyId = arguments.string("reply_to")?.let { noteRefOf(it)?.key ?: return HostToolResult("reply_to is not a message id.", isError = true) }
        return when (id) {
            is ConversationId.Dm -> sendDm(id, text, replyId)
            is ConversationId.Marmot -> sendMarmot(id, text, replyId)
            is ConversationId.Concord -> sendConcord(id, text, replyId)
            is ConversationId.Cordn -> sendCordn(id, text, replyId)
            else -> sendToChannel(id, text, replyId)
        }
    }

    /** The message [replyId] names, only if it is in [id]: a reply never reaches into another conversation. */
    private fun replyNote(
        id: ConversationId,
        replyId: HexKey?,
    ): Note? {
        if (replyId == null) return null
        return notesOf(id)?.firstOrNull { it.idHex == replyId }
    }

    private suspend fun sendDm(
        id: ConversationId.Dm,
        text: String,
        replyId: HexKey?,
    ): HostToolResult {
        val key = ChatroomKey(id.users)
        val reply = replyNote(id, replyId)
        if (replyId != null && reply == null) return HostToolResult(NOT_IN_CONVERSATION, isError = true)
        // Rewrites typed @npub… references into nostr: URIs. Only the text: in a NIP-17 room the p-tags
        // define the room, so a mentioned user must not become a recipient (ChatNewMessageViewModel).
        val tagger = NewMessageTagger(text, null, null, accountViewModel)
        tagger.run()
        val message = tagger.message
        return when (dmProtocolOf(id, reply)) {
            DmProtocol.NIP04 -> {
                // Encrypted here, before the signer could see a private key in it.
                account.signer.refuseSecretKey(message)
                val other = id.users.first()
                val template =
                    EncryptedDmEvent.build(
                        toUser = PTag(other),
                        message = message,
                        replyingTo = reply?.toEventHint<EncryptedDmEvent>(),
                        signer = account.signer,
                    )
                account.sendNip04PrivateMessage(template)
                HostToolResult("Sent to ${titleOf(id)} over NIP-04 (the conversation's old encryption, which hides the text but not who talks to whom).")
            }

            DmProtocol.NIP17 -> {
                if (!account.chatFeedToggles.isEnabled(ChatFeedType.NIP17)) {
                    return HostToolResult("Not sent: NIP-17 messages are turned off in the app's Messages settings. The user can turn them on there.", isError = true)
                }
                // No screen may be showing them: hold them, or the relay lists just loaded can be gone by the send.
                account.cache.holding(account.cache.load(id.users)) {
                    loadDmRelays(id.users)
                    val hint = reply?.toEventHint<BaseDMGroupEvent>()
                    val template =
                        if (hint != null) {
                            ChatMessageEvent.reply(message, hint) { common(message, emptyList()) }
                        } else {
                            ChatMessageEvent.build(message, key.users.map { account.cache.getOrCreateUser(it).toPTag() }) { common(message, emptyList()) }
                        }
                    account.sendNip17PrivateMessage(template)
                    val unreachable = unreachableIn(id.users)
                    val warning =
                        if (unreachable.isEmpty()) {
                            ""
                        } else {
                            " But no relay is known for " + unreachable.joinToString { account.cache.getOrCreateUser(it).toBestDisplayName() } +
                                ", so it may not reach them; the chat shows whether it was delivered."
                        }
                    val mined = if (account.powDifficultyFor(GiftWrapEvent.KIND) != null) " It goes out once its proof of work is mined." else ""
                    HostToolResult("Sent to ${titleOf(id)} over NIP-17 (private).$mined$warning")
                }
            }
        }
    }

    /** Before a message's card shows: its recipients' DM relays, so the card can say who may not get it ([reachCard]). */
    override suspend fun prepare(
        tool: String,
        arguments: JsonObject,
    ) {
        if (tool != SEND) return
        val id = targetOf(arguments) as? ConversationId.Dm ?: return
        loadDmRelays(id.users)
    }

    /** The recipients of a private message the app knows no DM relays for, who may not get it; null when there are none. */
    private fun reachCard(id: ConversationId): CardText? {
        if (id !is ConversationId.Dm) return null
        val unreachable = unreachableIn(id.users).map { account.cache.getOrCreateUser(it) }
        return if (unreachable.isEmpty()) null else phrase(CardKey.MESSAGES_MAY_NOT_ARRIVE, peopleCard(unreachable))
    }

    /** The people in [users], other than the user, the app knows no DM relays for. */
    private fun unreachableIn(users: Set<HexKey>): List<HexKey> =
        users.filter {
            it != account.signer.pubKey &&
                account.cache
                    .getOrCreateUser(it)
                    .dmInboxRelays()
                    .isNullOrEmpty()
        }

    /** Asks for the recipients' DM and relay lists the app doesn't hold yet, so the gift wraps know where to go. */
    private suspend fun loadDmRelays(users: Set<HexKey>) {
        val missing = users.filter { it != account.signer.pubKey && account.cache.getOrCreateUser(it).dmInboxRelayList() == null }
        if (missing.isEmpty()) return
        val relays = (account.homeRelays.flow.value + account.defaultGlobalRelays.flow.value).take(MAX_CHAT_RELAYS)
        account.fetchIntoCache(relays, Filter(kinds = listOf(DmRelayListEvent.KIND, AdvertisedRelayListEvent.KIND), authors = missing), CHAT_FETCH_TIMEOUT_MS)
    }

    private fun dmProtocolOf(
        id: ConversationId.Dm,
        reply: Note?,
    ): DmProtocol {
        val messages =
            account.chatroomList.rooms
                .get(ChatroomKey(id.users))
                ?.messages
                .orEmpty()
        return pickDmProtocol(
            otherMembers = id.users.size,
            replyIsNip04 = reply?.event is EncryptedDmEvent,
            hasNip04 = messages.any { it.event is EncryptedDmEvent },
            hasNip17 = messages.any { it.event is BaseDMGroupEvent },
        )
    }

    private suspend fun sendMarmot(
        id: ConversationId.Marmot,
        text: String,
        replyId: HexKey?,
    ): HostToolResult {
        if (account.marmotGroupList.rooms.get(id.groupId) == null) return HostToolResult("You are not in the Marmot group ${id.groupId}.", isError = true)
        if (account.marmotManager == null) return HostToolResult("Marmot isn't running on this account, so nothing was sent.", isError = true)
        val reply = replyNote(id, replyId)
        if (replyId != null && reply == null) return HostToolResult(NOT_IN_CONVERSATION, isError = true)
        // The group screen's own send: shown in the chat now, encrypted and published on the account scope.
        accountViewModel.sendMarmotGroupMessage(id.groupId, text, reply?.idHex, reply?.author?.pubkeyHex)
        return HostToolResult("Handed to ${titleOf(id)} (Marmot, end-to-end encrypted). It is encrypted and published in the background; if it fails, the message shows the failure and a retry in the chat.")
    }

    private suspend fun sendConcord(
        id: ConversationId.Concord,
        text: String,
        replyId: HexKey?,
    ): HostToolResult {
        val reply = replyNote(id, replyId)
        if (replyId != null && reply == null) return HostToolResult(NOT_IN_CONVERSATION, isError = true)
        val sent = account.concord.sendConcordChannelMessage(id.community, id.channel, text, reply)
        return if (sent) {
            HostToolResult("Sent to ${titleOf(id)} (Concord, encrypted for the community).")
        } else {
            HostToolResult("Not sent: you are not in that Concord community, it hasn't loaded yet, or the channel is private and you don't hold its key.", isError = true)
        }
    }

    private suspend fun sendCordn(
        id: ConversationId.Cordn,
        text: String,
        replyId: HexKey?,
    ): HostToolResult {
        val room = cordnRoom(id) ?: return HostToolResult("You are not in the cordn group ${id.gid}.", isError = true)
        val manager =
            account.cordnRuntime
                ?.sessionOrNull(id.coordinator)
                ?.manager ?: return HostToolResult("Not sent: there is no open session with this group's coordinator. Open the group in the app and try again.", isError = true)
        val reply = replyId?.let { hex -> room.all().firstOrNull { it.envelope.id == hex } ?: return HostToolResult(NOT_IN_CONVERSATION, isError = true) }
        return try {
            // What the group screen's send button does (CordnGroupChatScreen's trySend).
            account.signer.refuseSecretKey(text)
            room.add(manager.post(gid = id.gid, content = text, replyTo = reply?.let { CordnMessageReferences.Target.of(it.envelope) }))
            HostToolResult("Sent to ${titleOf(id)} (cordn, end-to-end encrypted).")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "cordn send failed in ${id.gid}", e)
            HostToolResult("Not sent: ${e.message ?: "the coordinator refused it"}", isError = true)
        }
    }

    private suspend fun sendToChannel(
        id: ConversationId,
        text: String,
        replyId: HexKey?,
    ): HostToolResult {
        val channel = channelOf(id) ?: return unknownId(id)
        val reply = replyNote(id, replyId)
        if (replyId != null && reply == null) return HostToolResult(NOT_IN_CONVERSATION, isError = true)
        val template = channelTemplate(channel, text, reply) ?: return HostToolResult("Amethyst can't post to ${titleOf(id)}.", isError = true)
        val relays = channel.relays()
        if (relays.isEmpty()) return HostToolResult("Not sent: the app knows no relay for ${titleOf(id)}.", isError = true)
        // Every message here is public: none may cite a private note.
        account.broadcaster.refuseIfCitesPrivateNote(template.tags, template.content)
        joinBuzzChannelBeforePosting(channel)

        if (channel is GeohashChatChannel) {
            // The composer's geohash send: signed by the per-cell anonymous identity and mined to
            // Bitchat's 8 bits, capped so a slow machine still sends.
            val keyPair = withContext(Dispatchers.IO) { account.geohashIdentity.keyPair(channel.geohash) }
            val pubKey = keyPair.pubKey.toHexKey()
            val started = TimeSource.Monotonic.markNow()
            val mined =
                orNullUnlessCancelled { PoWMiner.mine(template, pubKey, GEOHASH_POW, account.powMinerWorkers(), isActive = { started.elapsedNow() < 2.seconds }) }
                    ?: template
            account.signWithAndSendPrivately(mined, NostrSignerInternal(keyPair), relays)
            return HostToolResult("Sent to ${titleOf(id)} under this cell's anonymous identity (public: anyone near can read it).")
        }

        val queued = account.powDifficultyFor(template.kind) != null
        account.sendMined(template, PoWReplay.ToRelays(relays.toList())) { ready ->
            account.signAndSendPrivatelyOrBroadcast(ready) { relays.toList() }
        }
        return HostToolResult(
            if (queued) {
                "Queued for ${titleOf(id)}: it goes out once its proof of work is mined (public)."
            } else {
                "Sent to ${titleOf(id)} (public)."
            },
        )
    }

    /**
     * The chat composer's inline message ([channelMessageTemplate], shared with
     * ChannelNewMessageViewModel) for this public chat: mentions, hashtags, links, quotes and custom
     * emoji tagged, a reply answering its parent. No attachments, content warnings or zap splits:
     * the assistant sends text.
     */
    private suspend fun channelTemplate(
        channel: Channel,
        text: String,
        reply: Note?,
    ): EventTemplate<out Event>? {
        val tagger = NewMessageTagger(text, listOfNotNull(reply?.author), listOfNotNull(reply), accountViewModel)
        tagger.run()
        return channelMessageTemplate(
            channel = channel,
            message = tagger.message,
            mentions = tagger.pTags.orEmpty(),
            reply = reply,
            emojis = account.emoji.findEmojiTags(tagger.message),
            me = account.userProfile().pubkeyHex,
        )
    }

    /** Buzz channels this server already tried to join before posting (see [joinBuzzChannelBeforePosting]). */
    private val buzzJoinAttempted = ConcurrentSet<GroupId>()

    /**
     * The composer's Buzz rule: posting to an open Buzz channel joins it first, because channel
     * membership is what Buzz lists and offers to mention. Once per channel, never for a DM or an
     * announce channel (joining one makes you a read-only guest), and a failed join never blocks the message.
     */
    private suspend fun joinBuzzChannelBeforePosting(channel: Channel) {
        if (channel !is RelayGroupChannel || !BuzzRelayDialect.isBuzz(channel.groupId.relayUrl)) return
        if (channel.event?.isBuzzDm() == true || channel.isBuzzAnnounceChannel()) return
        if (channel.membershipOf(account.userProfile().pubkeyHex).isMember()) return
        if (!buzzJoinAttempted.add(channel.groupId)) return
        try {
            account.relayGroups.joinRelayGroup(channel)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to join ${channel.groupId.id} before posting", e)
        }
    }

    // ---------------------------------------------------------------- mark read, join, leave

    private fun markRead(arguments: JsonObject): HostToolResult {
        val id = targetOf(arguments) ?: return unknownConversation(arguments)
        if (id is ConversationId.Cordn) {
            val room = cordnRoom(id) ?: return unknownConversation(arguments)
            room.markRead()
            return HostToolResult("Marked ${titleOf(id)} as read.")
        }
        val newest = notesOf(id)?.maxByOrNull { it.createdAt() ?: 0 } ?: return HostToolResult("Nothing loaded in ${titleOf(id)} to mark as read.")
        markRoomNoteAsRead(account, newest)
        return HostToolResult("Marked ${titleOf(id)} as read.")
    }

    // ---------------------------------------------------------------- join

    private suspend fun join(arguments: JsonObject): HostToolResult {
        val code = arguments.string("invite_code")?.trim()?.takeIf { it.isNotEmpty() }
        arguments
            .string("link")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { return joinLink(it, code) }
        arguments.string("invitation")?.trim()?.takeIf { it.isNotEmpty() }?.let { text ->
            return when (val invitation = InvitationId.parse(text)) {
                is InvitationId.Cordn -> acceptCordnInvitation(invitation)
                is InvitationId.Concord -> concordJoined(account.concord.acceptConcordDirectInvite(invitation.wrapId))
                is InvitationId.Conversation -> joinConversation(invitation.id, null)
                null -> HostToolResult("$text is not an invitation id. list_invitations gives them.", isError = true)
            }
        }
        val id = targetOf(arguments) ?: return unknownConversation(arguments)
        return joinConversation(id, code)
    }

    private suspend fun joinConversation(
        id: ConversationId,
        inviteCode: String?,
    ): HostToolResult =
        when (id) {
            is ConversationId.RelayGroup -> {
                val channel = channelOf(id) as? RelayGroupChannel ?: return unknownId(id)
                val added =
                    account.channelInvites.flow.value
                        .any { it.channelId == channel.groupId.id && it.relay == channel.groupId.relayUrl }
                if (added) {
                    // The relay already put the user in its roster: accepting is showing the channel
                    // (BaseAccountViewModel.acceptChannelInvite), no join request.
                    account.settings.undismissChannelInvite(channel.groupId.id)
                    account.follow(channel)
                    HostToolResult("Joined ${titleOf(id)}: you had been added to it, and it is in your Messages now. Open: ${screenOf(routeOf(id))}")
                } else {
                    account.relayGroups.joinRelayGroup(channel, inviteCode)
                    HostToolResult(
                        "Asked ${channel.groupId.relayUrl.url} to let you into ${titleOf(id)}. An open group takes you at once; a closed one needs an admin or an invite code. " +
                            "Open: ${screenOf(routeOf(id))}",
                    )
                }
            }

            is ConversationId.PublicChat -> {
                account.follow(account.cache.getOrCreatePublicChatChannel(id.channelId))
                HostToolResult("Joined ${titleOf(id)}: it is in your Messages now.")
            }

            is ConversationId.Ephemeral -> {
                account.follow(channelOf(id) as? EphemeralChatChannel ?: return unknownId(id))
                HostToolResult("Joined ${titleOf(id)}: it is in your Messages now.")
            }

            is ConversationId.Geohash -> {
                account.followGeohash(id.geohash)
                HostToolResult("Joined the location chat ${titleOf(id)}: it is in your location channels now. Open: ${screenOf(routeOf(id))}")
            }

            is ConversationId.Live -> {
                HostToolResult("A live stream's chat needs no joining: send_message posts there directly.")
            }

            is ConversationId.Dm -> {
                HostToolResult("A DM needs no joining: send_message to it starts it.")
            }

            is ConversationId.Marmot -> {
                if (!inMarmotGroup(id.groupId)) {
                    HostToolResult(
                        "You are not in that Marmot group and no invitation to it has arrived. Only a member can add you, with your Marmot KeyPackage, which Amethyst publishes for you.",
                        isError = true,
                    )
                } else {
                    // A Welcome is applied when it arrives; what is left is moving the group out of
                    // the message requests, which the user's first message there also does.
                    account.marmotGroupList.markAsKnown(id.groupId)
                    HostToolResult(
                        "You are in ${titleOf(id)}: Amethyst joined it when the invitation arrived, and it now shows with your conversations (until you post there, only on this run of the app). " +
                            "Open: ${screenOf(routeOf(id))}",
                    )
                }
            }

            is ConversationId.Cordn -> {
                joinCordn(id)
            }

            is ConversationId.Concord -> {
                joinConcord(id)
            }
        }

    private suspend fun joinCordn(id: ConversationId.Cordn): HostToolResult {
        val runtime = account.cordnRuntime ?: return HostToolResult(NO_CORDN, isError = true)
        if (cordnRoom(id) != null) return HostToolResult("You are already in ${titleOf(id)}.")
        val pending = runtime.invitations().pending.firstOrNull { it.coordinator.pubKey == id.coordinator && it.welcome.gid == id.gid }
        if (pending != null) return acceptCordn(runtime, pending)
        val config =
            runtime.coordinators.value.firstOrNull { it.pubKey == id.coordinator }
                ?: return HostToolResult("No invitation to that group is waiting, and you don't use its coordinator. Join through the group's cordn1… link instead.", isError = true)
        return askToJoinCordn(runtime, config, id.gid)
    }

    private suspend fun acceptCordnInvitation(invitation: InvitationId.Cordn): HostToolResult {
        val runtime = account.cordnRuntime ?: return HostToolResult(NO_CORDN, isError = true)
        val pending =
            runtime.invitations().pending.firstOrNull { it.coordinator.pubKey == invitation.coordinator && it.welcome.keyPackageRef == invitation.keyPackageRef }
                ?: return HostToolResult("That cordn invitation is no longer waiting (accepted, declined or withdrawn). list_invitations shows what is.", isError = true)
        return acceptCordn(runtime, pending)
    }

    private suspend fun acceptCordn(
        runtime: CordnRuntime,
        invitation: CordnInvitation,
    ): HostToolResult =
        attempt("Accepting the cordn invitation") {
            val gid = runtime.accept(invitation)
            val id = ConversationId.Cordn(invitation.coordinator.pubKey, gid)
            HostToolResult("Joined ${titleOf(id)} (cordn). id: ${id.format()} · open: ${screenOf(routeOf(id))}")
        }

    private suspend fun askToJoinCordn(
        runtime: CordnRuntime,
        coordinator: CoordinatorConfig,
        gid: String,
    ): HostToolResult =
        attempt("Asking to join the cordn group") {
            runtime.requestToJoin(coordinator, gid)
            HostToolResult(
                "Asked to join the cordn group $gid. This published a KeyPackage under your key on its coordinator, which now knows you want in; a member has to accept before you are in.",
            )
        }

    private suspend fun joinCordnLink(link: String): HostToolResult {
        val runtime = account.cordnRuntime ?: return HostToolResult(NO_CORDN, isError = true)
        return when (val inspection = CordnLinkInspection.of(link)) {
            is CordnLinkInspection.Invalid -> {
                HostToolResult("Not a valid cordn link: ${inspection.reason}", isError = true)
            }

            is CordnLinkInspection.Valid -> {
                val coordinator = inspection.coordinator ?: return HostToolResult("That cordn link names no coordinator, so there is nobody to ask to join.", isError = true)
                val id = ConversationId.Cordn(coordinator.pubKey, inspection.ref.gid)
                if (cordnRoom(id) != null) return HostToolResult("You are already in ${titleOf(id)}.")
                val pending = runtime.invitations().pending.firstOrNull { it.coordinator.pubKey == coordinator.pubKey && it.welcome.gid == inspection.ref.gid }
                if (pending != null) acceptCordn(runtime, pending) else askToJoinCordn(runtime, coordinator, inspection.ref.gid)
            }
        }
    }

    private suspend fun joinConcord(id: ConversationId.Concord): HostToolResult {
        if (concordEntry(id.community) != null) return HostToolResult("You are already in the Concord community of ${titleOf(id)}.")
        val invite =
            account.concord.directInviteInbox.pending.value.values
                .firstOrNull { it.invite.communityId.equals(id.community, ignoreCase = true) }
                ?: return HostToolResult("No direct invite to that community is waiting. Join it through an invite link (join_conversation with `link`).", isError = true)
        return concordJoined(account.concord.acceptConcordDirectInvite(invite.wrapId))
    }

    private fun concordJoined(result: ConcordInviteResult): HostToolResult {
        if (result !is ConcordInviteResult.Joined) return HostToolResult(concordJoinText(result), isError = true)
        return HostToolResult(
            "Joined the Concord community ${concordCommunityName(result.communityId)}. Its channels show in list_conversations once it loads. " +
                "Open: ${screenOf(Route.ConcordServer(result.communityId))}",
        )
    }

    private suspend fun joinLink(
        link: String,
        inviteCode: String?,
    ): HostToolResult {
        val route = withContext(Dispatchers.Default) { uriToRoute(link, account) }
        return when (val target = route?.let(::linkTargetOf)) {
            is LinkTarget.Conversation -> {
                joinConversation(target.id, target.inviteCode ?: inviteCode)
            }

            is LinkTarget.ConcordInvite -> {
                concordJoined(account.concord.joinConcordViaInvite(target.link))
            }

            is LinkTarget.CordnLink -> {
                joinCordnLink(target.link)
            }

            is LinkTarget.BuzzInvite -> {
                HostToolResult(
                    "A Buzz workspace invite is accepted on the workspace's own page, where the user agrees to its terms and signs the claim; the assistant can't do that. " +
                        "Open: ${screenOf(Route.BuzzInvite(target.link))}",
                    isError = true,
                )
            }

            null -> {
                HostToolResult(
                    "That is not a link Amethyst can join from. It takes a NIP-29 group link (wss://relay'group or its naddr), a Concord or Buzz invite, a cordn1… link, or a chat's nostr: link.",
                    isError = true,
                )
            }
        }
    }

    // ---------------------------------------------------------------- leave

    private suspend fun leave(arguments: JsonObject): HostToolResult {
        val id = targetOf(arguments) ?: return unknownConversation(arguments)
        return when (id) {
            is ConversationId.RelayGroup -> {
                account.relayGroups.leaveRelayGroup(channelOf(id) as? RelayGroupChannel ?: return unknownId(id))
                HostToolResult("Left ${titleOf(id)}.")
            }

            is ConversationId.PublicChat -> {
                account.unfollow(account.cache.getOrCreatePublicChatChannel(id.channelId))
                HostToolResult("Left ${titleOf(id)}.")
            }

            is ConversationId.Ephemeral -> {
                account.unfollow(channelOf(id) as? EphemeralChatChannel ?: return unknownId(id))
                HostToolResult("Left ${titleOf(id)}.")
            }

            is ConversationId.Geohash -> {
                if (id.geohash !in account.geohashList.flow.value) return HostToolResult("${titleOf(id)} is not in your location channels.", isError = true)
                account.unfollowGeohash(id.geohash)
                HostToolResult("Left the location chat ${titleOf(id)}.")
            }

            is ConversationId.Marmot -> {
                if (account.marmotGroupList.rooms.get(id.groupId) == null) return unknownId(id)
                accountViewModel.leaveMarmotGroup(id.groupId)
                HostToolResult("Left ${titleOf(id)}. The other members see that you left.")
            }

            is ConversationId.Concord -> {
                val title = titleOf(id)
                if (account.concord.leaveConcordCommunity(id.community)) {
                    HostToolResult("Left the Concord community of $title.")
                } else {
                    HostToolResult("Could not leave the Concord community of $title.", isError = true)
                }
            }

            is ConversationId.Cordn -> {
                HostToolResult(
                    "cordn has no way to leave a group yet: neither Amethyst nor the cordn library offers one. A member can remove you (remove_members on their side).",
                    isError = true,
                )
            }

            else -> {
                HostToolResult("${protocolOf(id)} conversations are left from their screen in the app.", isError = true)
            }
        }
    }

    // ---------------------------------------------------------------- start

    private suspend fun start(arguments: JsonObject): HostToolResult {
        val protocolText = arguments.string("protocol") ?: return HostToolResult("Give `protocol`: one of ${StartProtocol.entries.joinToString { it.word }}.", isError = true)
        val protocol = startProtocolOf(protocolText) ?: return HostToolResult("Can't start a $protocolText conversation. Use one of: ${StartProtocol.entries.joinToString { it.word }}.", isError = true)
        val name = arguments.string("name")?.trim()?.takeIf { it.isNotEmpty() }
        val about = arguments.string("about")?.trim()?.takeIf { it.isNotEmpty() }
        val members = (membersOf(arguments) ?: return HostToolResult(BAD_MEMBERS, isError = true)).filter { it != account.signer.pubKey }.distinct()
        val relays = relaysOf(arguments).map { RelayUrlNormalizer.normalizeOrNull(it) ?: return HostToolResult("$it is not a relay URL (wss://…).", isError = true) }
        val geohash = arguments.string("geohash")?.trim()?.lowercase()
        val community =
            arguments.string("community")?.let {
                communityIdOf(it) ?: return HostToolResult("`community` must be a Concord community id or a concord: conversation id.", isError = true)
            }
        startProblem(protocol, name, members.size, relays.size, geohash, community != null)?.let { return HostToolResult(it, isError = true) }

        return when (protocol) {
            StartProtocol.DM -> {
                startDm(members)
            }

            StartProtocol.MARMOT -> {
                startMarmot(name, about, members)
            }

            StartProtocol.CORDN -> {
                startCordn(name.orEmpty(), about, members, arguments.string("coordinator")?.trim(), relays)
            }

            StartProtocol.CONCORD -> {
                if (community != null) {
                    startConcordChannel(community, name.orEmpty(), arguments.bool("private") == true)
                } else {
                    startConcordCommunity(name.orEmpty(), about, members, relays)
                }
            }

            StartProtocol.NIP29 -> {
                startRelayGroup(relays.first(), name.orEmpty(), about, arguments.bool("private") == true, arguments.bool("closed") == true, members)
            }

            StartProtocol.CHAT -> {
                startPublicChat(name.orEmpty(), about, relays)
            }

            StartProtocol.EPHEMERAL -> {
                val channel = account.cache.getOrCreateEphemeralChannel(RoomId(name.orEmpty(), relays.first()))
                account.follow(channel)
                started(ConversationId.Ephemeral(channel.roomId.relayUrl.url, channel.roomId.id), "Opened the ephemeral chat room and added it to your chats.")
            }

            StartProtocol.GEOHASH -> {
                val cell = geohash.orEmpty()
                account.followGeohash(cell)
                started(ConversationId.Geohash(cell), "Joined the location chat; it is in your location channels.")
            }
        }
    }

    private fun started(
        id: ConversationId,
        what: String,
    ) = HostToolResult("$what ${titleOf(id)} (${protocolOf(id)}). id: ${id.format()} · open: ${screenOf(routeOf(id))}")

    private fun startDm(members: List<HexKey>): HostToolResult {
        val id = dmOf(members, account.signer.pubKey) ?: return HostToolResult("Give `members`: the people to message.", isError = true)
        val off = if (account.chatFeedToggles.isEnabled(ChatFeedType.NIP17)) "" else " NIP-17 messages are turned off in the app's Messages settings: turn them on before sending."
        return HostToolResult(
            "Ready: ${titleOf(id)} (NIP-17, private). Nothing is sent until you send_message to it.$off id: ${id.format()} · open: ${screenOf(routeOf(id))}",
        )
    }

    private suspend fun startMarmot(
        name: String?,
        about: String?,
        members: List<HexKey>,
    ): HostToolResult {
        if (account.marmotManager == null) return HostToolResult("Marmot isn't running on this account, so no group was created.", isError = true)
        val groupId = RandomInstance.bytes(32).toHexKey()
        // Everyone must be invitable before the group exists: a group created without them is not
        // what was asked for, and the invitation is a Welcome addressed to a KeyPackage they published.
        val missing =
            coroutineScope {
                members
                    .map { member ->
                        async {
                            member to (
                                account.marmot
                                    .lookupInviteKeyPackages(groupId, member)
                                    ?.keyPackages
                                    ?.isNotEmpty() == true
                            )
                        }
                    }.awaitAll()
            }.filterNot { it.second }
                .map { it.first }
        if (missing.isNotEmpty()) {
            return HostToolResult(
                "Not created: ${namesOf(missing)} published no Marmot KeyPackage that could be found, so nobody can invite them to a Marmot group. " +
                    "They need a Marmot app (Amethyst, White Noise) to publish one; or start the group without them, or pick another protocol.",
                isError = true,
            )
        }
        accountViewModel.createMarmotGroup(groupId, name.orEmpty(), about.orEmpty())
        if (account.marmotManager?.activeGroupIds()?.contains(groupId) != true) return HostToolResult("The Marmot group could not be created, so nothing was sent.", isError = true)
        val outcome = perMember(members) { member -> accountViewModel.addMarmotGroupMember(groupId, member).takeUnless { it.startsWith("Success") }?.removePrefix("Error: ") }
        return started(ConversationId.Marmot(groupId), "Created the Marmot group" + outcome.summary(" and invited", "Could not invite"))
    }

    private suspend fun startCordn(
        name: String,
        about: String?,
        members: List<HexKey>,
        coordinatorInput: String?,
        relays: List<NormalizedRelayUrl>,
    ): HostToolResult {
        val runtime = account.cordnRuntime ?: return HostToolResult(NO_CORDN, isError = true)
        val known = runtime.coordinators.value
        val roster = members.toSet()
        val coverage = HashMap<HexKey, CordnCoverage>()

        suspend fun coverageOf(pubKey: HexKey): CordnCoverage? = if (roster.isEmpty()) null else coverage.getOrPut(pubKey) { runtime.coverage(pubKey, roster) }

        // The create screen's choice: the coordinator the user names, else the one already in use
        // that can reach the most of the people (an invitation needs a KeyPackage published there).
        val config =
            if (coordinatorInput != null) {
                val hex = decodePublicKeyAsHexOrNull(coordinatorInput) ?: return HostToolResult("`coordinator` must be the coordinator's npub or hex key.", isError = true)
                known.firstOrNull { it.pubKey == hex }
                    ?: CoordinatorConfig.fromInput(hex, relays.joinToString("\n") { it.url })
                    ?: return HostToolResult("You don't use that coordinator yet: give its `relay` too.", isError = true)
            } else {
                if (known.isEmpty()) {
                    return HostToolResult(
                        "You use no cordn coordinator yet. Pick one in the app (open: ${screenOf(Route.CordnCoordinators)}), or give `coordinator` (its npub) and `relay`.",
                        isError = true,
                    )
                }
                val reaches = known.map { config -> coverageOf(config.pubKey)?.let { CoordinatorReach(config.pubKey, it.answered, it.reachable.size) } ?: CoordinatorReach(config.pubKey, false, 0) }
                val best = bestCoordinator(reaches)
                known.firstOrNull { it.pubKey == best } ?: known.first()
            }
        val reachable = coverageOf(config.pubKey)?.takeIf { it.answered }?.reachable
        // Only the people this coordinator can reach are asked; unknown means everyone is tried.
        val invitees = members.filter { reachable == null || it in reachable }
        val leftOut = members - invitees.toSet()
        val creation =
            try {
                runtime.createGroupAndInvite(
                    config = config,
                    metadata = CordnGroupMetadata(name = name, description = about.orEmpty(), adminPubkeys = CordnGroupMetadata.adminsForNewGroup(account.signer.pubKey, emptySet(), false)),
                    invitees = invitees,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "cordn create failed", e)
                return HostToolResult("The cordn group was not created: ${e.message ?: "the coordinator refused it"}", isError = true)
            }
        val outcome = MemberOutcome(creation.outcomes.filter { it.sent }.map { it.pubKey }, creation.failed.map { it.pubKey to (it.failure?.message ?: "not delivered") })
        val left = if (leftOut.isEmpty()) "" else " Left out ${namesOf(leftOut)}: the coordinator holds no KeyPackage for them; share the group's link (make_invite_link) so they can ask."
        return started(ConversationId.Cordn(config.pubKey, creation.gid), "Created the cordn group" + outcome.summary(" and invited", "Could not invite") + left)
    }

    private suspend fun startConcordCommunity(
        name: String,
        about: String?,
        members: List<HexKey>,
        relays: List<NormalizedRelayUrl>,
    ): HostToolResult {
        val communityId =
            account.concord.createConcordCommunity(name = name, description = about, relays = relays.map { it.url })
                ?: return HostToolResult("The Concord community was not created: no relay accepted its genesis, or the name or description is too long.", isError = true)
        val general = awaitConcordChannel(communityId) { true }
        val outcome = perMember(members) { member -> concordDirectInviteText(account.concord.sendConcordDirectInvite(communityId, member)) }
        val invited = outcome.summary(" and sent a direct invite to", "Could not invite")
        if (general == null) {
            return HostToolResult(
                "Created the Concord community “$name”$invited Its #general channel shows once the community loads. Open: ${screenOf(Route.ConcordServer(communityId))}",
            )
        }
        return started(ConversationId.Concord(communityId, general), "Created the Concord community “$name”$invited Its first channel is")
    }

    private suspend fun startConcordChannel(
        community: String,
        name: String,
        private: Boolean,
    ): HostToolResult {
        val entry = concordEntry(community) ?: return HostToolResult("You are not in that Concord community.", isError = true)
        val before = concordChannels(entry.id).keys
        if (!account.concord.createConcordChannel(entry.id, name, private)) {
            return HostToolResult(
                "The channel was not created: it takes the Manage Channels permission in that community (and the community must have loaded), and a name of at most 64 bytes.",
                isError = true,
            )
        }
        val channelId =
            awaitConcordChannel(entry.id) { it.channelIdHex !in before && it.definition.name == name.trim() }
                ?: return HostToolResult("Created the channel #$name in ${concordCommunityName(entry.id)}. It shows once the community refreshes. Open: ${screenOf(Route.ConcordServer(entry.id))}")
        return started(ConversationId.Concord(entry.id, channelId), "Created the channel")
    }

    private suspend fun startRelayGroup(
        relay: NormalizedRelayUrl,
        name: String,
        about: String?,
        private: Boolean,
        closed: Boolean,
        members: List<HexKey>,
    ): HostToolResult {
        // The create form's rules (RelayGroupMetadataViewModel): Buzz keeps names without leading
        // `#`, makes a chat (stream) channel, and refuses a listed name another channel holds.
        val isBuzz = BuzzRelayDialect.isBuzz(relay)
        if (isBuzz && !isValidBuzzChannelName(name)) return HostToolResult("A Buzz channel needs a name with more than `#` in it.", isError = true)
        val groupName = if (isBuzz) canonicalBuzzChannelName(name) else name
        val channelType = if (isBuzz) BUZZ_CHANNEL_TYPE_STREAM else null
        account.relayGroups.buzzListedNameTaken(relay, groupName, private, channelType)?.let {
            return HostToolResult("Not created: ${relay.url} already has a channel named “$it”. Pick another name.", isError = true)
        }
        val result =
            account.relayGroups.createRelayGroup(
                relay = relay,
                groupId = newRelayGroupId(isBuzz),
                name = groupName,
                about = about,
                isPrivate = private,
                isClosed = closed,
                channelType = channelType,
            )
        return when (result) {
            is RelayGroupCreateResult.Refused -> {
                HostToolResult("${relay.url} refused to create the group: ${result.message}", isError = true)
            }

            is RelayGroupCreateResult.Created -> {
                val channel = account.cache.getOrCreateRelayGroupChannel(result.groupId)
                val outcome = perMember(members) { member -> account.relayGroups.addRelayGroupUser(channel, member).let { null } }
                val notes =
                    buildString {
                        if (!result.confirmed) append(" The relay has not confirmed it yet; the app keeps sending it.")
                        if (!result.followed) append(" It could not be added to your groups list.")
                    }
                started(ConversationId.RelayGroup(result.groupId.relayUrl.url, result.groupId.id), "Created the group" + outcome.summary(" and added", "Could not add") + notes)
            }
        }
    }

    private suspend fun startPublicChat(
        name: String,
        about: String?,
        relays: List<NormalizedRelayUrl>,
    ): HostToolResult {
        val chatRelays =
            relays.ifEmpty {
                account.outboxRelays.flow.value
                    .toList()
            }
        if (chatRelays.isEmpty()) return HostToolResult("Give `relay`: the relays that will carry the chat (you have no outbox relays to default to).", isError = true)
        // What the channel form publishes (ChannelMetadataViewModel.createOrUpdate), then follows.
        val template = ChannelCreateEvent.build(name, about.orEmpty(), "", chatRelays)
        val created = account.signAndSendPrivatelyOrBroadcast(template, relayList = { it.channelInfo().relays })
        account.follow(account.cache.getOrCreatePublicChatChannel(created.id))
        return started(ConversationId.PublicChat(created.id), "Created the public chat")
    }

    // ---------------------------------------------------------------- invitations

    private suspend fun listInvitations(): HostToolResult {
        val lines = mutableListOf<String>()
        val notes = mutableListOf<String>()

        // Marmot: a Welcome is applied on arrival; the group waits under message requests.
        val split =
            withTimeoutOrNull(INVITES_TIMEOUT_MS) {
                account.marmotGroupList
                    .knownSplit(
                        follows = account.kind3FollowList.flow.map { it.authors },
                        extraGroupIds = { account.marmotManager?.activeGroupIds().orEmpty() },
                    ).first()
            }
        split?.requests?.forEach { (groupId, room) ->
            val id = ConversationId.Marmot(groupId)
            lines += "${id.format()} · Marmot group ${titleOf(id)} · ${plural(room.memberCount.value, "member")} · already joined, waiting under message requests · join_conversation invitation=${id.format()}"
        }

        account.cordnRuntime?.let { runtime ->
            try {
                val invitations = runtime.invitations()
                invitations.pending.forEach { invitation ->
                    val id = InvitationId.Cordn(invitation.coordinator.pubKey, invitation.welcome.keyPackageRef)
                    val groupName =
                        invitation.welcome.metadata
                            ?.name
                            ?.takeIf { it.isNotBlank() } ?: invitation.welcome.gid
                    lines += "${id.format()} · cordn group “$groupName” · ${plural(invitation.welcome.members.size, "member")} · join_conversation invitation=${id.format()}"
                }
                if (invitations.unreachable.isNotEmpty()) notes += "Could not ask ${plural(invitations.unreachable.size, "cordn coordinator")}, so their invitations aren't listed."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "cordn invitations failed", e)
                notes += "Could not ask the cordn coordinators: ${e.message ?: "no answer"}."
            }
        }

        account.concord.directInviteInbox.pending.value.values
            .sortedByDescending { it.sentAt }
            .forEach { invite ->
                val id = InvitationId.Concord(invite.wrapId)
                val community = invite.invite.name.takeIf { it.isNotBlank() } ?: invite.invite.communityId.take(8)
                val expired = if (invite.isExpired()) " · expired" else ""
                lines += "${id.format()} · Concord community “$community” · from ${account.cache.getOrCreateUser(invite.sender).toBestDisplayName()}$expired · join_conversation invitation=${id.format()}"
            }

        account.channelInvites.flow.value.forEach { invite ->
            val id = ConversationId.RelayGroup(invite.relay.url, invite.channelId)
            val by = invite.actor?.let { " · added by ${account.cache.getOrCreateUser(it).toBestDisplayName()}" } ?: ""
            lines += "${id.format()} · Buzz channel ${titleOf(id)}$by · join_conversation invitation=${id.format()}"
        }

        if (lines.isEmpty()) return HostToolResult((listOf("No pending invitations.") + notes).joinToString(" "))
        return HostToolResult((lines + notes).joinToString("\n"))
    }

    // ---------------------------------------------------------------- members

    private suspend fun changeMembers(
        arguments: JsonObject,
        adding: Boolean,
    ): HostToolResult {
        val id = arguments.string("conversation")?.let { ConversationId.parse(it) } ?: return unknownConversation(arguments)
        val members = (membersOf(arguments) ?: return HostToolResult(BAD_MEMBERS, isError = true)).filter { it != account.signer.pubKey }.distinct()
        if (members.isEmpty()) return HostToolResult("Give `members`: the npubs to ${if (adding) "add" else "remove"}.", isError = true)
        val title = titleOf(id)
        val (done, failed) = if (adding) "Added" to "Could not add" else "Removed" to "Could not remove"
        return when (id) {
            is ConversationId.Dm -> {
                val users = membersAfter(id.users, members, adding) ?: return HostToolResult("That would leave nobody else in the conversation.", isError = true)
                val next = ConversationId.Dm(users)
                HostToolResult(
                    "A NIP-17 group is defined by who each message goes to, so this is a new conversation: ${titleOf(next)}. The old one stays as it is and nothing was sent; " +
                        "send_message to the new id to start it. id: ${next.format()} · open: ${screenOf(routeOf(next))}",
                )
            }

            is ConversationId.Marmot -> {
                if (!inMarmotGroup(id.groupId)) return unknownId(id)
                val outcome =
                    perMember(members) { member ->
                        if (adding) {
                            accountViewModel.addMarmotGroupMember(id.groupId, member).takeUnless { it.startsWith("Success") }?.removePrefix("Error: ")
                        } else {
                            accountViewModel.removeMarmotGroupMember(id.groupId, member).let { null }
                        }
                    }
                HostToolResult(outcome.report(done, failed, title))
            }

            is ConversationId.Cordn -> {
                val runtime = account.cordnRuntime ?: return HostToolResult(NO_CORDN, isError = true)
                if (cordnRoom(id) == null) return unknownId(id)
                val outcome =
                    perMember(members) { member ->
                        if (adding) runtime.invite(id.coordinator, id.gid, member) else runtime.removeMember(id.coordinator, id.gid, member)
                        null
                    }
                HostToolResult(outcome.report(done, failed, title))
            }

            is ConversationId.Concord -> {
                val outcome =
                    perMember(members) { member ->
                        if (adding) {
                            concordDirectInviteText(account.concord.sendConcordDirectInvite(id.community, member))
                        } else {
                            if (account.concord.kickConcordMember(id.community, member)) null else "it takes the Kick permission and a higher role than theirs"
                        }
                    }
                HostToolResult(outcome.report(if (adding) "Sent a direct invite to" else "Kicked", if (adding) "Could not invite" else "Could not kick", "the community of $title"))
            }

            is ConversationId.RelayGroup -> {
                val channel = channelOf(id) as? RelayGroupChannel ?: return unknownId(id)
                val outcome =
                    perMember(members) { member ->
                        if (adding) account.relayGroups.addRelayGroupUser(channel, member) else account.relayGroups.removeRelayGroupUser(channel, member)
                        null
                    }
                HostToolResult(outcome.report(if (adding) "Asked the relay to add" else "Asked the relay to remove", failed, title) + " The relay only accepts it from the group's admins or moderators.")
            }

            else -> {
                HostToolResult("A ${protocolOf(id)} is public and has no member list: anyone can join it.", isError = true)
            }
        }
    }

    /** Who [action] worked for, and why it didn't for the rest. [action] returns null on success, else the reason. */
    private suspend fun perMember(
        members: List<HexKey>,
        action: suspend (HexKey) -> String?,
    ): MemberOutcome {
        val done = mutableListOf<HexKey>()
        val failed = mutableListOf<Pair<HexKey, String>>()
        members.forEach { member ->
            val problem =
                try {
                    action(member)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: SignerExceptions) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "member change failed for $member", e)
                    e.message ?: e::class.simpleName ?: "failed"
                }
            if (problem == null) done += member else failed += member to problem
        }
        return MemberOutcome(done, failed)
    }

    private inner class MemberOutcome(
        val done: List<HexKey>,
        val failed: List<Pair<HexKey, String>>,
    ) {
        /** " and invited A, B. Could not invite C: reason." after a creation sentence, or "." when nobody was asked. */
        fun summary(
            doneVerb: String,
            failedVerb: String,
        ): String =
            buildString {
                if (done.isNotEmpty()) append(doneVerb).append(' ').append(namesOf(done))
                append('.')
                if (failed.isNotEmpty()) append(' ').append(failures(failedVerb))
            }

        fun report(
            doneVerb: String,
            failedVerb: String,
            where: String,
        ): String =
            buildString {
                if (done.isNotEmpty()) {
                    append(doneVerb)
                        .append(' ')
                        .append(namesOf(done))
                        .append(" (")
                        .append(where)
                        .append(").")
                }
                if (failed.isNotEmpty()) {
                    if (isNotEmpty()) append(' ')
                    append(failures(failedVerb))
                }
            }

        private fun failures(verb: String) = failed.joinToString(" ") { (member, why) -> "$verb ${namesOf(listOf(member))}: $why." }
    }

    private fun namesOf(people: Collection<HexKey>) = people.joinToString { account.cache.getOrCreateUser(it).toBestDisplayName() }

    // ---------------------------------------------------------------- invite links

    private suspend fun inviteLink(arguments: JsonObject): HostToolResult {
        val id = arguments.string("conversation")?.let { ConversationId.parse(it) } ?: return unknownConversation(arguments)
        return when (id) {
            is ConversationId.Concord -> {
                // The invite-links screen's mint (CORD-05): records the link signer, then publishes the bundle.
                val url =
                    account.concord.mintConcordInvite(id.community)
                        ?: return HostToolResult(
                            "No link made: it takes the Create Invite permission in that community (which must have loaded), and the link has to be recorded on your relays.",
                            isError = true,
                        )
                HostToolResult(
                    "Invite link to the Concord community of ${titleOf(id)}: $url\nAnyone holding it can join the whole community. " +
                        "It can be revoked on the invite links screen (open: ${screenOf(Route.ConcordInviteLinks(id.community))}).",
                )
            }

            is ConversationId.RelayGroup -> {
                val channel = channelOf(id) as? RelayGroupChannel ?: return unknownId(id)
                val naddr = channel.toNAddr()
                val plain = "${channel.groupId.relayUrl.url.removeSuffix("/")}'${channel.groupId.id}"
                if (channel.isClosed()) {
                    // The invite dialog's mint: a kind-9009 code on the group's relay, carried in the link.
                    val code = RandomInstance.bytes(6).toHexKey()
                    account.relayGroups.createRelayGroupInvite(channel, code)
                    val link = naddr?.let { "nostr:$it?invite=$code" } ?: "$plain?code=$code"
                    HostToolResult("Invite link to ${titleOf(id)} (closed): $link\nIts code $code was sent to the relay, which honors it only from an admin or moderator.")
                } else {
                    val link = naddr?.let { "nostr:$it" } ?: plain
                    HostToolResult("${titleOf(id)} is open, so it needs no code: anyone can join from $link")
                }
            }

            is ConversationId.Cordn -> {
                val manager =
                    account.cordnRuntime
                        ?.sessionOrNull(id.coordinator)
                        ?.manager ?: return HostToolResult("There is no open session with this group's coordinator. Open the group in the app and try again.", isError = true)
                val ref =
                    try {
                        manager.shareRef(id.gid).encode()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        return HostToolResult("No link: ${e.message ?: "the group is not loaded"}.", isError = true)
                    }
                HostToolResult("Share link of ${titleOf(id)}: $ref\nHolding it makes nobody a member: they can ask to join, and a member accepts. Nothing was published.")
            }

            is ConversationId.Marmot -> {
                HostToolResult("Marmot groups have no invite links: add people by npub with add_members.", isError = true)
            }

            is ConversationId.Dm -> {
                HostToolResult("A DM has no invite link: add_members starts a new conversation with more people.", isError = true)
            }

            else -> {
                HostToolResult("${titleOf(id)} (${protocolOf(id)}) is public: anyone can join it, so it needs no invite. Share its id: ${id.format()}")
            }
        }
    }

    /** Runs [block], reporting a failure as a result instead of throwing. */
    private inline fun attempt(
        what: String,
        block: () -> HostToolResult,
    ): HostToolResult =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SignerExceptions) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "$what failed", e)
            HostToolResult("$what failed: ${e.message ?: e::class.simpleName}", isError = true)
        }

    private fun inMarmotGroup(groupId: HexKey) = account.marmotManager?.activeGroupIds()?.contains(groupId) == true || account.marmotGroupList.rooms.get(groupId) != null

    private fun concordEntry(community: String) =
        account.concordChannelList.liveCommunities.value
            .firstOrNull { it.id.equals(community, ignoreCase = true) }

    private fun concordChannels(community: String) =
        account.concordSessions
            .sessionFor(community)
            ?.state
            ?.value
            ?.channels
            .orEmpty()

    private fun concordCommunityName(community: String) = concordEntry(community)?.name?.takeIf { it.isNotBlank() }?.let { "“$it”" } ?: "a community you are not in"

    private fun concordCommunityCard(community: String): CardText = concordEntry(community)?.name?.takeIf { it.isNotBlank() }?.let(::quoted) ?: phrase(CardKey.A_COMMUNITY_NOT_IN)

    /** The id of the first channel of [community] that [match]es, once the community's state has folded it. */
    private suspend fun awaitConcordChannel(
        community: String,
        match: (ConcordFoldedChannel) -> Boolean,
    ): String? =
        withTimeoutOrNull(CONCORD_WAIT_MS) {
            var found: String? = null
            while (found == null) {
                found = concordChannels(community).values.firstOrNull(match)?.channelIdHex
                if (found == null) delay(CONCORD_POLL_MS)
            }
            found
        }

    // ---------------------------------------------------------------- lookups

    /** The conversation [arguments] name: `conversation`, or `to` (people) for a NIP-17 DM. */
    private fun targetOf(arguments: JsonObject): ConversationId? {
        arguments.string("conversation")?.let { return ConversationId.parse(it) }
        val to =
            (arguments["to"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }
                ?: arguments.string("to")?.split(',')
                ?: return null
        val keys = to.map { pubkeyOf(it) ?: return null }
        return dmOf(keys, account.signer.pubKey)
    }

    private fun cordnRoom(id: ConversationId.Cordn): CordnGroupChatroom? = account.cordnRuntime?.groups?.get(id.coordinator, id.gid)

    /** The public chat channel [id] names, created in the cache if it isn't there yet. */
    private fun channelOf(id: ConversationId): Channel? =
        when (id) {
            is ConversationId.PublicChat -> account.cache.getOrCreatePublicChatChannel(id.channelId)
            is ConversationId.RelayGroup -> RelayUrlNormalizer.normalizeOrNull(id.relay)?.let { account.cache.getOrCreateRelayGroupChannel(GroupId(id.group, it)) }
            is ConversationId.Ephemeral -> RelayUrlNormalizer.normalizeOrNull(id.relay)?.let { account.cache.getOrCreateEphemeralChannel(RoomId(id.room, it)) }
            is ConversationId.Geohash -> account.cache.getOrCreateGeohashChannel(id.geohash)
            is ConversationId.Live -> account.cache.getOrCreateLiveChannel(Address(id.kind, id.pubKey, id.dTag))
            else -> null
        }

    private fun titleOf(id: ConversationId): String =
        when (id) {
            is ConversationId.Dm -> {
                val names = id.users.joinToString { if (it == account.signer.pubKey) "yourself" else account.cache.getOrCreateUser(it).toBestDisplayName() }
                dmSubject(id)?.let { "“$it” with $names" } ?: names
            }

            is ConversationId.Marmot -> {
                nameOf(id) ?: "a Marmot group"
            }

            is ConversationId.Cordn -> {
                nameOf(id) ?: "a cordn group"
            }

            is ConversationId.Concord -> {
                nameOf(id) ?: "a Concord channel"
            }

            is ConversationId.RelayGroup -> {
                nameOf(id) ?: id.group
            }

            is ConversationId.PublicChat -> {
                nameOf(id) ?: "the public chat ${id.channelId.take(8)}"
            }

            is ConversationId.Ephemeral -> {
                "${id.room} on ${id.relay}"
            }

            is ConversationId.Geohash -> {
                "#${id.geohash}"
            }

            is ConversationId.Live -> {
                nameOf(id) ?: "a live stream's chat"
            }
        }

    /** [titleOf] for an approval card. */
    private fun titleCard(id: ConversationId): CardText =
        when (id) {
            is ConversationId.Dm -> {
                val names = CardText.Items(id.users.map { if (it == account.signer.pubKey) phrase(CardKey.YOURSELF) else personCard(account.cache.getOrCreateUser(it)) })
                dmSubject(id)?.let { phrase(CardKey.DM_WITH_SUBJECT, verbatim(it), names) } ?: names
            }

            is ConversationId.Marmot -> {
                nameOr(nameOf(id), CardKey.A_MARMOT_GROUP)
            }

            is ConversationId.Cordn -> {
                nameOr(nameOf(id), CardKey.A_CORDN_GROUP)
            }

            is ConversationId.Concord -> {
                nameOr(nameOf(id), CardKey.A_CONCORD_CHANNEL)
            }

            is ConversationId.RelayGroup -> {
                verbatim(nameOf(id) ?: id.group)
            }

            is ConversationId.PublicChat -> {
                nameOf(id)?.let(::verbatim) ?: phrase(CardKey.PUBLIC_CHAT_ID, verbatim(id.channelId.take(8)))
            }

            is ConversationId.Ephemeral -> {
                phrase(CardKey.ROOM_ON_RELAY, verbatim(id.room), verbatim(id.relay))
            }

            is ConversationId.Geohash -> {
                verbatim("#${id.geohash}")
            }

            is ConversationId.Live -> {
                nameOr(nameOf(id), CardKey.A_LIVE_CHAT)
            }
        }

    private fun dmSubject(id: ConversationId.Dm): String? =
        account.chatroomList.rooms
            .get(ChatroomKey(id.users))
            ?.subject
            ?.value

    /** The name the app knows [id] by, or null when it knows none (a DM, a place, a room by its relay). */
    private fun nameOf(id: ConversationId): String? =
        when (id) {
            is ConversationId.Marmot -> {
                account.marmotGroupList.rooms
                    .get(id.groupId)
                    ?.displayName
                    ?.value
                    ?.takeIf { it.isNotBlank() }
            }

            is ConversationId.Cordn -> {
                cordnRoom(id)?.name?.value?.takeIf { it.isNotBlank() }
            }

            is ConversationId.Concord -> {
                account.cache.getConcordChannelIfExists(ConcordChannelId(id.community, id.channel))?.toBestDisplayName()
            }

            is ConversationId.RelayGroup -> {
                RelayUrlNormalizer
                    .normalizeOrNull(id.relay)
                    ?.let { account.cache.getRelayGroupChannelIfExists(GroupId(id.group, it)) }
                    ?.toBestDisplayName()
            }

            is ConversationId.PublicChat -> {
                account.cache.getPublicChatChannelIfExists(id.channelId)?.toBestDisplayName()
            }

            is ConversationId.Live -> {
                account.cache.getLiveActivityChannelIfExists(Address(id.kind, id.pubKey, id.dTag))?.toBestDisplayName()
            }

            is ConversationId.Dm, is ConversationId.Ephemeral, is ConversationId.Geohash -> {
                null
            }
        }

    private fun protocolOf(
        id: ConversationId,
        reply: Note? = null,
    ): String =
        when (id) {
            is ConversationId.Dm -> if (dmProtocolOf(id, reply) == DmProtocol.NIP04) "NIP-04 DM" else "NIP-17 DM"
            else -> id.protocol
        }

    /** [protocolOf] for an approval card. */
    private fun protocolCard(
        id: ConversationId,
        reply: Note? = null,
    ): CardText =
        phrase(
            when (id) {
                is ConversationId.Dm -> if (dmProtocolOf(id, reply) == DmProtocol.NIP04) CardKey.PROTOCOL_NIP04_DM else CardKey.PROTOCOL_NIP17_DM
                is ConversationId.Marmot -> CardKey.PROTOCOL_MARMOT
                is ConversationId.Cordn -> CardKey.PROTOCOL_CORDN
                is ConversationId.Concord -> CardKey.PROTOCOL_CONCORD
                is ConversationId.RelayGroup -> CardKey.PROTOCOL_NIP29
                is ConversationId.PublicChat -> CardKey.PROTOCOL_NIP28
                is ConversationId.Ephemeral -> CardKey.PROTOCOL_EPHEMERAL
                is ConversationId.Geohash -> CardKey.PROTOCOL_GEOHASH
                is ConversationId.Live -> CardKey.PROTOCOL_LIVE
            },
        )

    private fun unknownConversation(arguments: JsonObject) = HostToolResult("Could not find the conversation ${arguments.string("conversation") ?: arguments["to"]}. list_conversations gives the ids.", isError = true)

    private fun unknownId(id: ConversationId) = HostToolResult("Could not find ${id.format()}. list_conversations gives the ids.", isError = true)

    companion object {
        const val NAME = "amethyst-messages"
        const val LIST = "list_conversations"
        const val READ = "read_conversation"
        const val READ_RECENT = "read_recent_messages"
        const val SEARCH = "search_messages"
        const val SEND = "send_message"
        const val MARK_READ = "mark_conversation_read"
        const val JOIN = "join_conversation"
        const val LEAVE = "leave_conversation"
        const val START = "start_conversation"
        const val LIST_INVITES = "list_invitations"
        const val ADD_MEMBERS = "add_members"
        const val REMOVE_MEMBERS = "remove_members"
        const val INVITE_LINK = "make_invite_link"
        private const val TAG = "MessagesToolServer"

        /** The ones that sign or publish as the user. */
        private val WRITES = setOf(SEND, JOIN, LEAVE, START, ADD_MEMBERS, REMOVE_MEMBERS, INVITE_LINK)

        /** Reading sends private messages to the AI, so it asks too; the rest act as the user. */
        val ALWAYS_ASK = setOf(READ, READ_RECENT, SEARCH) + WRITES

        /** The lists run without asking: they show no message text. */
        val READ_ONLY_TOOLS = listOf(LIST, LIST_INVITES)

        const val PRIVATE_REFUSAL = "Not sent: it would cite a private note (a gift-wrapped note or an encrypted room's message) in a public chat."
        private const val NO_CORDN = "cordn isn't running on this account, so nothing was done."
        private const val BAD_MEMBERS = "`members` must be npubs or hex public keys."
        private const val CONCORD_WAIT_MS = 8_000L
        private const val CONCORD_POLL_MS = 250L
        private const val INVITES_TIMEOUT_MS = 5_000L
        private const val NOT_IN_CONVERSATION = "reply_to is not a message of this conversation. read_conversation lists its messages' ids."

        private const val DEFAULT_LIST = 30
        private const val DEFAULT_READ = 20
        private const val DEFAULT_RECENT_HOURS = 24L
        private const val MAX_RECENT_HOURS = 24L * 7
        private const val HOUR = 3_600L
        private const val DAY = 24 * HOUR

        /** How far back a DM conversation read downloads, and a message search by default and at most. */
        private const val CONVERSATION_DAYS = 30L
        private const val DEFAULT_SEARCH_DAYS = 30L
        private const val MAX_SEARCH_DAYS = 90L
        private const val MAX_LIMIT = 50
        private const val MESSAGE_CHARS = 1_000
        private const val MAX_CHAT_RELAYS = 10
        private const val CHAT_FETCH_TIMEOUT_MS = 6_000L
        private const val GEOHASH_POW = 8

        /** The id prefixes, which are also list_conversations' protocol filter. */
        val PREFIXES = listOf("dm", "marmot", "cordn", "concord", "nip29", "chat", "ephemeral", "geohash", "live")

        private val HEX64 = Regex("^[0-9a-f]{64}$")
        private val GEOHASH = Regex("^[0-9b-hjkmnp-z]{1,12}$")

        /**
         * One conversation, in any protocol, as a compact id the tools take:
         * `dm:<hex,hex>` (the other members), `marmot:<nostrGroupId>`, `cordn:<coordinator>/<gid>`,
         * `concord:<community>/<channel>`, `nip29:<relay>'<group>`, `chat:<channelId>` (NIP-28),
         * `ephemeral:<relay>'<room>`, `geohash:<cell>`, `live:<kind>:<pubkey>:<d>`.
         */
        sealed class ConversationId(
            val prefix: String,
            val protocol: String,
        ) {
            abstract fun body(): String

            fun format() = "$prefix:${body()}"

            override fun toString() = format()

            class Dm(
                val users: Set<HexKey>,
            ) : ConversationId("dm", "NIP-17 DM") {
                override fun body() = users.sorted().joinToString(",")
            }

            class Marmot(
                val groupId: String,
            ) : ConversationId("marmot", "Marmot group (MLS)") {
                override fun body() = groupId
            }

            class Cordn(
                val coordinator: HexKey,
                val gid: String,
            ) : ConversationId("cordn", "cordn group (MLS)") {
                override fun body() = "$coordinator/$gid"
            }

            class Concord(
                val community: String,
                val channel: String,
            ) : ConversationId("concord", "Concord channel") {
                override fun body() = "$community/$channel"
            }

            class RelayGroup(
                val relay: String,
                val group: String,
            ) : ConversationId("nip29", "NIP-29 relay group") {
                override fun body() = "$relay'$group"
            }

            class PublicChat(
                val channelId: HexKey,
            ) : ConversationId("chat", "NIP-28 public chat") {
                override fun body() = channelId
            }

            class Ephemeral(
                val relay: String,
                val room: String,
            ) : ConversationId("ephemeral", "ephemeral relay chat") {
                override fun body() = "$relay'$room"
            }

            class Geohash(
                val geohash: String,
            ) : ConversationId("geohash", "geohash location chat") {
                override fun body() = geohash
            }

            class Live(
                val kind: Int,
                val pubKey: HexKey,
                val dTag: String,
            ) : ConversationId("live", "live stream chat") {
                override fun body() = "$kind:$pubKey:$dTag"
            }

            override fun equals(other: Any?) = other is ConversationId && other.format() == format()

            override fun hashCode() = format().hashCode()

            companion object {
                /** [text] as list_conversations wrote it, or null when it isn't one. */
                fun parse(text: String): ConversationId? {
                    val trimmed = text.trim()
                    val prefix = trimmed.substringBefore(':', "").lowercase()
                    val rest = trimmed.substringAfter(':', "")
                    if (prefix.isEmpty() || rest.isEmpty()) return null
                    return when (prefix) {
                        "dm" -> {
                            val users = rest.split(',').map { decodePublicKeyAsHexOrNull(it.trim()) ?: return null }.toSet()
                            if (users.isEmpty()) null else Dm(users)
                        }

                        "marmot" -> {
                            rest.takeIf { it.none(Char::isWhitespace) }?.let(::Marmot)
                        }

                        "cordn" -> {
                            pair(rest, '/')?.takeIf { HEX64.matches(it.first) }?.let { Cordn(it.first, it.second) }
                        }

                        "concord" -> {
                            pair(rest, '/')?.let { Concord(it.first, it.second) }
                        }

                        "nip29" -> {
                            pair(rest, '\'')?.takeIf { it.first.startsWith("ws") }?.let { RelayGroup(it.first, it.second) }
                        }

                        "chat" -> {
                            rest.lowercase().takeIf { HEX64.matches(it) }?.let(::PublicChat)
                        }

                        "ephemeral" -> {
                            pair(rest, '\'')?.takeIf { it.first.startsWith("ws") }?.let { Ephemeral(it.first, it.second) }
                        }

                        "geohash" -> {
                            rest.lowercase().takeIf { GEOHASH.matches(it) }?.let(::Geohash)
                        }

                        "live" -> {
                            val parts = rest.split(':', limit = 3)
                            val kind = parts.getOrNull(0)?.toIntOrNull() ?: return null
                            val pubKey = parts.getOrNull(1)?.takeIf { HEX64.matches(it) } ?: return null
                            Live(kind, pubKey, parts.getOrNull(2) ?: return null)
                        }

                        else -> {
                            null
                        }
                    }
                }

                private fun pair(
                    text: String,
                    separator: Char,
                ): Pair<String, String>? {
                    val at = text.indexOf(separator)
                    if (at <= 0 || at == text.length - 1) return null
                    return text.substring(0, at) to text.substring(at + 1)
                }
            }
        }

        /** Whether only the conversation's members can read it (end-to-end encrypted protocols). */
        fun isPrivate(id: ConversationId) = id is ConversationId.Dm || id is ConversationId.Marmot || id is ConversationId.Cordn || id is ConversationId.Concord

        /** The DM with [people], leaving the user out of their own room unless it is a note to self. */
        fun dmOf(
            people: List<HexKey>,
            me: HexKey,
        ): ConversationId.Dm? {
            if (people.isEmpty()) return null
            val others = people.toSet() - me
            return ConversationId.Dm(others.ifEmpty { setOf(me) })
        }

        enum class DmProtocol { NIP04, NIP17 }

        /**
         * The app sends every new message over NIP-17. NIP-04 only answers inside a one-to-one
         * conversation that is NIP-04 already: a reply to a NIP-04 message, or a room with no NIP-17 in it.
         */
        fun pickDmProtocol(
            otherMembers: Int,
            replyIsNip04: Boolean,
            hasNip04: Boolean,
            hasNip17: Boolean,
        ): DmProtocol =
            when {
                otherMembers != 1 -> DmProtocol.NIP17
                replyIsNip04 -> DmProtocol.NIP04
                hasNip04 && !hasNip17 -> DmProtocol.NIP04
                else -> DmProtocol.NIP17
            }

        /** A protocol filter as the model may write it: an id prefix, or a NIP's name. */
        fun protocolFilterOf(text: String): String? =
            when (val word = text.trim().lowercase().removeSuffix(":")) {
                in PREFIXES -> word
                "nip17", "nip-17", "nip04", "nip-04", "dms", "direct" -> "dm"
                "nip28", "nip-28", "channel", "public" -> "chat"
                "nip-29", "relaygroup", "group" -> "nip29"
                "mls" -> "marmot"
                else -> null
            }

        /** What start_conversation can make, by the word the tool takes. */
        enum class StartProtocol(
            val word: String,
            val label: String,
        ) {
            DM("dm", "NIP-17 DM"),
            MARMOT("marmot", "Marmot group"),
            CORDN("cordn", "cordn group"),
            CONCORD("concord", "Concord community"),
            NIP29("nip29", "NIP-29 group"),
            CHAT("chat", "NIP-28 public chat"),
            EPHEMERAL("ephemeral", "ephemeral relay chat"),
            GEOHASH("geohash", "geohash location chat"),
        }

        /** The protocol to start, from an id prefix or a NIP's name. A live stream's chat comes with its stream. */
        fun startProtocolOf(text: String): StartProtocol? {
            val word = protocolFilterOf(text) ?: return null
            return StartProtocol.entries.firstOrNull { it.word == word }
        }

        /** Why start_conversation can't run with these arguments, or null when it can. */
        fun startProblem(
            protocol: StartProtocol,
            name: String?,
            members: Int,
            relays: Int,
            geohash: String?,
            inCommunity: Boolean,
        ): String? {
            val isPublic = protocol == StartProtocol.CHAT || protocol == StartProtocol.EPHEMERAL || protocol == StartProtocol.GEOHASH
            return when {
                isPublic && members > 0 -> "A ${protocol.label} is public and has no member list: start it without `members`, then share its id."
                protocol == StartProtocol.DM && members == 0 -> "Give `members`: the people to message."
                protocol == StartProtocol.GEOHASH && (geohash == null || !GEOHASH.matches(geohash)) -> "Give `geohash`: a geohash cell like u4pruy (1 to 12 characters)."
                protocol == StartProtocol.CONCORD && name == null -> "Give a `name` for the ${if (inCommunity) "channel" else "community"}."
                protocol == StartProtocol.CONCORD && inCommunity && members > 0 -> "A new channel takes no `members`: everyone in the community sees it. Invite people to the community with add_members."
                protocol != StartProtocol.DM && protocol != StartProtocol.MARMOT && protocol != StartProtocol.GEOHASH && name == null -> "Give a `name` for the ${protocol.label}."
                (protocol == StartProtocol.NIP29 || protocol == StartProtocol.EPHEMERAL) && relays == 0 -> "Give the `relay` (wss://…) that will host the ${protocol.label}."
                (protocol == StartProtocol.NIP29 || protocol == StartProtocol.EPHEMERAL) && relays > 1 -> "A ${protocol.label} lives on one relay: give just one `relay`."
                else -> null
            }
        }

        /**
         * A pending invitation, as list_invitations writes it and join_conversation takes it:
         * `cordn-invite:<coordinator>/<keyPackageRef>`, `concord-invite:<wrapId>`, or the id of a
         * conversation the user was already put in (a Marmot group, a Buzz channel).
         */
        sealed class InvitationId {
            abstract fun format(): String

            class Cordn(
                val coordinator: HexKey,
                val keyPackageRef: String,
            ) : InvitationId() {
                override fun format() = "$CORDN_INVITE:$coordinator/$keyPackageRef"
            }

            class Concord(
                val wrapId: HexKey,
            ) : InvitationId() {
                override fun format() = "$CONCORD_INVITE:$wrapId"
            }

            class Conversation(
                val id: ConversationId,
            ) : InvitationId() {
                override fun format() = id.format()
            }

            companion object {
                fun parse(text: String): InvitationId? {
                    val trimmed = text.trim()
                    val prefix = trimmed.substringBefore(':', "").lowercase()
                    val rest = trimmed.substringAfter(':', "")
                    return when (prefix) {
                        CORDN_INVITE -> {
                            val coordinator = rest.substringBefore('/', "").lowercase()
                            val ref = rest.substringAfter('/', "")
                            if (HEX64.matches(coordinator) && ref.isNotEmpty()) Cordn(coordinator, ref) else null
                        }

                        CONCORD_INVITE -> {
                            rest.lowercase().takeIf { HEX64.matches(it) }?.let(::Concord)
                        }

                        else -> {
                            ConversationId.parse(trimmed)?.let(::Conversation)
                        }
                    }
                }
            }
        }

        private const val CORDN_INVITE = "cordn-invite"
        private const val CONCORD_INVITE = "concord-invite"

        /** What a link opens that join_conversation can act on. */
        sealed class LinkTarget {
            class Conversation(
                val id: ConversationId,
                val inviteCode: String? = null,
            ) : LinkTarget()

            class ConcordInvite(
                val link: String,
            ) : LinkTarget()

            class BuzzInvite(
                val link: String,
            ) : LinkTarget()

            class CordnLink(
                val link: String,
            ) : LinkTarget()
        }

        /** The joinable thing a link's [route] (from the app's own link parser) opens, or null. */
        fun linkTargetOf(route: Route): LinkTarget? =
            when (route) {
                is Route.ConcordInvite -> LinkTarget.ConcordInvite(route.link)
                is Route.BuzzInvite -> LinkTarget.BuzzInvite(route.link)
                is Route.CordnLink -> route.link?.let { LinkTarget.CordnLink(it) }
                is Route.RelayGroup -> LinkTarget.Conversation(ConversationId.RelayGroup(route.relayUrl, route.id), route.inviteCode)
                else -> conversationOf(route)?.let { LinkTarget.Conversation(it) }
            }

        /** The conversation a chat screen's [route] shows: the reverse of [routeOf], DMs aside. */
        fun conversationOf(route: Route): ConversationId? =
            when (route) {
                is Route.MarmotGroupChat -> ConversationId.Marmot(route.nostrGroupId)
                is Route.CordnGroupChat -> ConversationId.Cordn(route.coordinatorPubKey, route.gid)
                is Route.Concord -> ConversationId.Concord(route.communityId, route.channelId)
                is Route.RelayGroup -> ConversationId.RelayGroup(route.relayUrl, route.id)
                is Route.PublicChatChannel -> ConversationId.PublicChat(route.id)
                is Route.EphemeralChat -> ConversationId.Ephemeral(route.relayUrl, route.id)
                is Route.GeohashChat -> ConversationId.Geohash(route.geohash)
                is Route.LiveActivityChannel -> ConversationId.Live(route.kind, route.pubKeyHex, route.dTag)
                else -> null
            }

        /** The `members` argument as hex keys (npubs, nprofiles or hex), empty when absent, null when one isn't a key. */
        fun membersOf(arguments: JsonObject): List<HexKey>? {
            val raw =
                (arguments["members"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }
                    ?: arguments.string("members")?.split(',')
                    ?: return emptyList()
            return raw.map { it.trim() }.filter { it.isNotEmpty() }.map { pubkeyOf(it) ?: return null }
        }

        /** The `relay` argument (one URL, a list, or comma-separated), as given. */
        fun relaysOf(arguments: JsonObject): List<String> {
            val raw =
                (arguments["relay"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }
                    ?: arguments.string("relay")?.split(',', ' ', '\n')
                    ?: return emptyList()
            return raw.map { it.trim() }.filter { it.isNotEmpty() }
        }

        /** A Concord community id from a bare id or a `concord:<community>/<channel>` conversation id. */
        fun communityIdOf(text: String): String? {
            val trimmed = text.trim()
            if (trimmed.startsWith("concord:", ignoreCase = true)) return trimmed.substringAfter(':').substringBefore('/').takeIf { it.isNotEmpty() }
            return trimmed.takeIf { it.isNotEmpty() && it.none { c -> c.isWhitespace() || c == ':' || c == '/' } }
        }

        /** A NIP-17 group's other members after adding or removing [change]; null when nobody would be left. */
        fun membersAfter(
            users: Set<HexKey>,
            change: Collection<HexKey>,
            adding: Boolean,
        ): Set<HexKey>? = (if (adding) users + change else users - change.toSet()).takeIf { it.isNotEmpty() }

        /** How well a cordn coordinator covers a roster: whether it answered, and how many it can reach. */
        class CoordinatorReach(
            val pubKey: HexKey,
            val answered: Boolean,
            val reachable: Int,
        )

        /** The create screen's pick: the coordinator that answered and reaches the most, else the first. */
        fun bestCoordinator(reaches: List<CoordinatorReach>): HexKey? = (reaches.filter { it.answered }.maxByOrNull { it.reachable } ?: reaches.firstOrNull())?.pubKey

        /** Why joining a Concord community did not work, in words for the model. */
        fun concordJoinText(result: ConcordInviteResult): String =
            when (result) {
                is ConcordInviteResult.Joined -> "Joined."
                ConcordInviteResult.InvalidLink -> "Not joined: that is not a valid Concord invite (or it is no longer waiting)."
                ConcordInviteResult.NotReachable -> "Not joined: the community's relays could not be reached, or its member list hasn't loaded yet. Try again later."
                ConcordInviteResult.Revoked -> "Not joined: that invite link was revoked."
                ConcordInviteResult.Expired -> "Not joined: that invite has expired. Ask for a new one."
                ConcordInviteResult.Banned -> "Not joined: you are banned from that community."
                ConcordInviteResult.Incompatible -> "Not joined: that community uses a Concord version Amethyst can't join."
                ConcordInviteResult.NotSaved -> "Not joined: the community could not be saved to your community list."
                ConcordInviteResult.InProgress -> "Already joining that community; wait a moment."
            }

        /** Null when a Concord direct invite went out, else why not. */
        fun concordDirectInviteText(result: ConcordDirectInviteSendResult): String? =
            when (result) {
                ConcordDirectInviteSendResult.SENT -> null
                ConcordDirectInviteSendResult.NOT_WRITEABLE -> "this account can't sign"
                ConcordDirectInviteSendResult.INVALID_RECIPIENT -> "not a valid recipient"
                ConcordDirectInviteSendResult.NOT_MEMBER -> "you are not in that community"
                ConcordDirectInviteSendResult.ROSTER_NOT_LOADED -> "the community hasn't loaded yet; try again in a moment"
                ConcordDirectInviteSendResult.RECIPIENT_BANNED -> "they are banned from the community"
                ConcordDirectInviteSendResult.NOT_DELIVERED -> "no relay of theirs accepted it"
            }

        /** The screen that opens [id], as open_screen takes it. */
        fun routeOf(id: ConversationId): Route =
            when (id) {
                is ConversationId.Dm -> Route.Room(ChatroomKey(id.users))
                is ConversationId.Marmot -> Route.MarmotGroupChat(id.groupId)
                is ConversationId.Cordn -> Route.CordnGroupChat(id.coordinator, id.gid)
                is ConversationId.Concord -> Route.Concord(id.community, id.channel)
                is ConversationId.RelayGroup -> Route.RelayGroup(id.group, id.relay)
                is ConversationId.PublicChat -> Route.PublicChatChannel(id.channelId)
                is ConversationId.Ephemeral -> Route.EphemeralChat(id.room, id.relay)
                is ConversationId.Geohash -> Route.GeohashChat(id.geohash)
                is ConversationId.Live -> Route.LiveActivityChannel(id.kind, id.pubKey, id.dTag)
            }

        private val ROUTE_PACKAGE = Route::class.qualifiedName + "."
        private val routeJson = Json { encodeDefaults = false }

        /** `Name {args}`, the way NavigationToolServer's open_screen takes a screen. */
        fun screenOf(route: Route): String {
            val json = routeJson.encodeToJsonElement(Route.serializer(), route).jsonObject
            val name = json["type"]?.jsonPrimitive?.content?.removePrefix(ROUTE_PACKAGE) ?: route::class.simpleName
            return "$name ${JsonObject(json - "type")}"
        }

        private fun limitOf(
            arguments: JsonObject,
            default: Int,
        ): Int = limitOf(arguments, default, MAX_LIMIT)

        private fun schema(json: String) = Json.parseToJsonElement(json).jsonObject

        private const val CONVERSATION_ARG = """"conversation":{"type":"string","description":"The conversation's id from list_conversations, like dm:<hex> or marmot:<id>"}"""

        private const val MEMBERS_SCHEMA =
            """{"type":"object","properties":{$CONVERSATION_ARG,"members":{"type":"array","items":{"type":"string"},"description":"npubs or hex keys"}},"required":["conversation","members"]}"""

        val TOOLS =
            listOf(
                HostTool(
                    LIST,
                    "Lists the user's conversations in every protocol (NIP-17/NIP-04 DMs, Marmot, cordn, Concord, NIP-29 groups, NIP-28 chats, ephemeral, geohash), newest first: " +
                        "id, protocol, title, unread, last activity and the screen that opens it. No message text.",
                    schema(
                        """{"type":"object","properties":{"protocol":{"type":"string","enum":["dm","marmot","cordn","concord","nip29","chat","ephemeral","geohash","live"]},"limit":{"type":"integer","minimum":1,"maximum":50,"description":"At most this many (30 by default)"}}}""",
                    ),
                ),
                HostTool(
                    READ,
                    "Reads the last messages of one conversation, oldest first, decrypted as the app shows them, with each message's id for reply_to. " +
                        "The user approves each read, because the messages' text goes to the AI.",
                    schema("""{"type":"object","properties":{$CONVERSATION_ARG,"limit":{"type":"integer","minimum":1,"maximum":50,"description":"At most this many (20 by default)"}},"required":["conversation"]}"""),
                ),
                HostTool(
                    READ_RECENT,
                    "Reads the user's private messages (NIP-17 and NIP-04 DMs) of the last `hours` (24 by default, 168 at most) across every conversation, or only those with `peer`, newest first, decrypted as the app shows them. " +
                        "For older ones, give `until` (unix seconds; each answer says the value that continues it). " +
                        "It first downloads that window from the user's DM and home relays, so it finds messages the app hadn't loaded yet (`fetch`: false reads only what the app has). " +
                        "The messages also show in the chat as the app draws them, so don't repeat them all: summarize or point at the ones that matter. " +
                        "The user approves each read, because the messages' text goes to the AI.",
                    schema(
                        """{"type":"object","properties":{"peer":{"type":"string","description":"Only messages with this person: npub, nprofile or hex key"},"hours":{"type":"integer","minimum":1,"maximum":168},"until":{"type":"integer","description":"End the window here (unix seconds) instead of now, to page back to older messages"},"limit":{"type":"integer","minimum":1,"maximum":50,"description":"At most this many (20 by default)"},"fetch":{"type":"boolean","description":"Download the window from the relays first (default true)"}}}""",
                    ),
                ),
                HostTool(
                    SEARCH,
                    "Searches the user's private messages (NIP-17 and NIP-04 DMs) for every word of `query`, in every conversation or only those with `peer`, newest first. " +
                        "The last `days` (30 by default, 90 at most) are downloaded first; the search itself runs on this device, so no relay sees what is looked for. " +
                        "The matches show in the chat as the app draws them. The user approves each search, because the matching messages' text goes to the AI.",
                    schema(
                        """{"type":"object","properties":{"query":{"type":"string","description":"The words to find, all of them, in any order and case"},"peer":{"type":"string","description":"Only messages with this person: npub, nprofile or hex key"},"days":{"type":"integer","minimum":1,"maximum":90},"limit":{"type":"integer","minimum":1,"maximum":50,"description":"At most this many (20 by default)"}},"required":["query"]}""",
                    ),
                ),
                HostTool(
                    SEND,
                    "Sends a text message as the user, into an existing conversation, or to people (`to`) as a NIP-17 DM (a group DM when several). " +
                        "Show the user the exact text first; they approve each message.",
                    schema(
                        """{"type":"object","properties":{$CONVERSATION_ARG,"to":{"type":"array","items":{"type":"string"},"description":"Instead of a conversation: npubs or hex keys to message privately"},"text":{"type":"string"},"reply_to":{"type":"string","description":"The id of the message in this conversation to reply to"}},"required":["text"]}""",
                    ),
                ),
                HostTool(
                    MARK_READ,
                    "Marks a conversation as read up to its newest message, clearing its unread dot.",
                    schema("""{"type":"object","properties":{$CONVERSATION_ARG},"required":["conversation"]}"""),
                ),
                HostTool(
                    JOIN,
                    "Joins a conversation: by id (NIP-29 group, NIP-28, ephemeral or geohash chat, or a cordn/Concord group with a pending invitation), by `invitation` from list_invitations, " +
                        "or by `link` (NIP-29 group link, Concord invite, cordn1… link). The user approves it.",
                    schema(
                        """{"type":"object","properties":{$CONVERSATION_ARG,"invitation":{"type":"string","description":"An id from list_invitations"},"link":{"type":"string","description":"An invite or group link"},"invite_code":{"type":"string","description":"A NIP-29 closed group's code"}}}""",
                    ),
                ),
                HostTool(
                    LEAVE,
                    "Leaves a NIP-29 group, a NIP-28, ephemeral or geohash chat, a Marmot group, or a whole Concord community. The user approves it.",
                    schema("""{"type":"object","properties":{$CONVERSATION_ARG},"required":["conversation"]}"""),
                ),
                HostTool(
                    START,
                    "Starts a new conversation in any protocol and returns its id for send_message: a NIP-17 DM, a Marmot or cordn encrypted group, a Concord community (or a channel in one, with `community`), " +
                        "a NIP-29 group on a relay, a NIP-28 public chat, an ephemeral relay room or a geohash cell chat. The user approves it.",
                    schema(
                        """{"type":"object","properties":{""" +
                            """"protocol":{"type":"string","enum":["dm","marmot","cordn","concord","nip29","chat","ephemeral","geohash"]},""" +
                            """"name":{"type":"string","description":"The group, channel, chat or room name"},"about":{"type":"string","description":"A description"},""" +
                            """"members":{"type":"array","items":{"type":"string"},"description":"npubs to invite (dm, marmot, cordn, concord, nip29)"},""" +
                            """"relay":{"type":"string","description":"wss:// relay: required for nip29 and ephemeral; optional for chat, concord and a new cordn coordinator"},""" +
                            """"geohash":{"type":"string","description":"The cell, for geohash"},""" +
                            """"community":{"type":"string","description":"concord: an existing community's id, to add a channel to it"},""" +
                            """"coordinator":{"type":"string","description":"cordn: the coordinator's npub (default: the one you use that reaches the most members)"},""" +
                            """"private":{"type":"boolean","description":"nip29: members-only reading; concord channel: private"},"closed":{"type":"boolean","description":"nip29: joining needs an invite"}""" +
                            """},"required":["protocol"]}""",
                    ),
                ),
                HostTool(
                    LIST_INVITES,
                    "Lists pending invitations in every protocol (Marmot groups you were added to, cordn invitations, Concord direct invites, Buzz channels you were added to), " +
                        "each with the id join_conversation takes as `invitation`.",
                    schema("""{"type":"object","properties":{}}"""),
                ),
                HostTool(
                    ADD_MEMBERS,
                    "Brings people into a conversation: Marmot and cordn invites, Concord direct invites, NIP-29 add (admins). For a NIP-17 DM it returns a new conversation with them. The user approves it.",
                    schema(MEMBERS_SCHEMA),
                ),
                HostTool(
                    REMOVE_MEMBERS,
                    "Removes people from a Marmot or cordn group, kicks them from a Concord community, or removes them from a NIP-29 group (admins). For a NIP-17 DM it returns a new conversation without them. The user approves it.",
                    schema(MEMBERS_SCHEMA),
                ),
                HostTool(
                    INVITE_LINK,
                    "Makes an invite link: a Concord community invite (published), a NIP-29 group link (a closed group's code is published to its relay), or a cordn group's share link. The user approves it.",
                    schema("""{"type":"object","properties":{$CONVERSATION_ARG},"required":["conversation"]}"""),
                ),
            )

        val SPEC =
            AssistantToolSpec(
                name = NAME,
                tools = TOOLS,
                readOnly = READ_ONLY_TOOLS,
                alwaysAsk = ALWAYS_ASK,
                privateReads = setOf(READ, READ_RECENT, SEARCH),
                brief =
                    "You can list, read, start, join and send the user's conversations in every protocol, and invite people to them (amethyst-messages). " +
                        "To message someone new, start_conversation in the protocol that fits (a NIP-17 DM unless asked otherwise), then send_message to the id it returns. " +
                        "Messages are private: ask before reading a conversation, show the exact text and who gets it before sending, and never repeat a private message anywhere public.",
            )
    }
}

/** The tags every chat message gets from its text, as the composers add them. */
private fun <T : Event> TagArrayBuilder<T>.common(
    message: String,
    emojis: List<EmojiUrlTag>,
) {
    hashtags(findHashtags(message))
    references(findURLs(message))
    quotes(findNostrUris(message))
    emojis(emojis)
}
