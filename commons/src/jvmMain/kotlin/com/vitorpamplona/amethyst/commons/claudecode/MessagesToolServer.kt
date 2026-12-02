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
import com.vitorpamplona.amethyst.commons.chats.publicChannels.concord.isConcordTimelineMessage
import com.vitorpamplona.amethyst.commons.chats.publicChannels.relayGroup.isRelayGroupTimelineMessage
import com.vitorpamplona.amethyst.commons.chats.rooms.dal.ChatroomListKnownFeedFilter
import com.vitorpamplona.amethyst.commons.chats.rooms.dal.ChatroomListNewFeedFilter
import com.vitorpamplona.amethyst.commons.chats.rooms.markRoomNoteAsRead
import com.vitorpamplona.amethyst.commons.chats.rooms.rowHasUnread
import com.vitorpamplona.amethyst.commons.model.Channel
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzRelayDialect
import com.vitorpamplona.amethyst.commons.model.chats.ChatFeedType
import com.vitorpamplona.amethyst.commons.model.chats.ConcordDirectInviteNote
import com.vitorpamplona.amethyst.commons.model.chats.ConcordServerRoomNote
import com.vitorpamplona.amethyst.commons.model.chats.PinnedChatroomNote
import com.vitorpamplona.amethyst.commons.model.chats.RelayGroupServerRoomNote
import com.vitorpamplona.amethyst.commons.model.composer.NewMessageTagger
import com.vitorpamplona.amethyst.commons.model.concord.ConcordChannel
import com.vitorpamplona.amethyst.commons.model.cordnGroups.CordnGroupChatroom
import com.vitorpamplona.amethyst.commons.model.emphChat.EphemeralChatChannel
import com.vitorpamplona.amethyst.commons.model.geohashChat.GeohashChatChannel
import com.vitorpamplona.amethyst.commons.model.marmotGroups.MarmotGroupChatroom
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.nip28PublicChats.PublicChatChannel
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayGroupChannel
import com.vitorpamplona.amethyst.commons.model.nip53LiveActivities.LiveActivitiesChannel
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.amethyst.commons.service.pow.PoWReplay
import com.vitorpamplona.amethyst.commons.viewmodels.BaseAccountViewModel
import com.vitorpamplona.cordn.spec02Envelopes.CordnDeliveredMessage
import com.vitorpamplona.cordn.spec02Envelopes.CordnMessageReferences
import com.vitorpamplona.quartz.buzz.notifications.MemberAddedNotificationEvent
import com.vitorpamplona.quartz.buzz.stream.BuzzChatMessage
import com.vitorpamplona.quartz.buzz.threading.buzzThreadRootForReplyTo
import com.vitorpamplona.quartz.concord.cord03Channels.ConcordChannelId
import com.vitorpamplona.quartz.experimental.bitchat.geohash.GeohashChatEvent
import com.vitorpamplona.quartz.experimental.ephemChat.chat.EphemeralChatEvent
import com.vitorpamplona.quartz.experimental.ephemChat.chat.RoomId
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAll
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.tags.events.ETag
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.hashtags
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip01Core.tags.people.pTag
import com.vitorpamplona.quartz.nip01Core.tags.people.pTags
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
import com.vitorpamplona.quartz.nip17Dm.settings.ChatMessageRelayListEvent
import com.vitorpamplona.quartz.nip18Reposts.quotes.quotes
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyAsHexOrNull
import com.vitorpamplona.quartz.nip19Bech32.entities.NNote
import com.vitorpamplona.quartz.nip28PublicChat.admin.ChannelCreateEvent
import com.vitorpamplona.quartz.nip28PublicChat.admin.ChannelMetadataEvent
import com.vitorpamplona.quartz.nip28PublicChat.base.notify
import com.vitorpamplona.quartz.nip28PublicChat.message.ChannelMessageEvent
import com.vitorpamplona.quartz.nip29RelayGroups.GroupId
import com.vitorpamplona.quartz.nip29RelayGroups.groupId
import com.vitorpamplona.quartz.nip29RelayGroups.hTag
import com.vitorpamplona.quartz.nip29RelayGroups.isGroupScoped
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.previous
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip30CustomEmoji.emojis
import com.vitorpamplona.quartz.nip37Drafts.DraftWrapEvent
import com.vitorpamplona.quartz.nip53LiveActivities.chat.LiveActivitiesChatMessageEvent
import com.vitorpamplona.quartz.nip53LiveActivities.chat.notify
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nipC7Chats.ChatEvent
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * The user's conversations, in every messaging protocol the app speaks, as tools: list them, read
 * one, send to one or start a NIP-17 DM, join or leave a group, mark one read. Each runs what the
 * app's own chat screen runs. Listing shows no message text and runs without asking; reading a
 * conversation sends its messages to the AI, so it asks first ([alwaysAsks]); sending, joining and
 * leaving act as the user and ask every time, with [describe] showing the exact text and who gets it.
 */
class MessagesToolServer(
    private val accountViewModel: BaseAccountViewModel,
) : HostToolServer {
    override val name = NAME
    override val tools = TOOLS

    private val account get() = accountViewModel.account

    override fun alwaysAsks(tool: String): Boolean = tool in ALWAYS_ASK

    override suspend fun call(
        tool: String,
        arguments: JsonObject,
    ): HostToolResult {
        if (tool in WRITES && !account.isWriteable()) return HostToolResult(READ_ONLY, isError = true)
        return try {
            when (tool) {
                LIST -> listConversations(arguments)
                READ -> readConversation(arguments)
                SEND -> send(arguments)
                MARK_READ -> markRead(arguments)
                JOIN -> join(arguments)
                LEAVE -> leave(arguments)
                else -> HostToolResult("No tool named $tool", isError = true)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: UserNoticeException) {
            HostToolResult(PRIVATE_REFUSAL, isError = true)
        }
    }

    /** For the approval card: what would be read or sent, where, and to whom. */
    override fun describe(
        tool: String,
        arguments: JsonObject,
    ): String? {
        val id = targetOf(arguments)
        return when (tool) {
            READ -> {
                if (id == null) return "Read a conversation. Its messages' text will be sent to the AI."
                "Read the last ${limitOf(arguments, DEFAULT_READ)} messages of ${titleOf(id)} (${protocolOf(id)}). " +
                    "Their text, including what others wrote to you" + (if (isPrivate(id)) " in private" else "") + ", will be sent to the AI."
            }
            SEND -> {
                if (id == null) return "Send a message (no valid conversation or recipients given)."
                val replyTo = arguments.string("reply_to")?.let(AccountToolServer::idOf)?.let { account.cache.getNoteIfExists(it) }
                val replying = replyTo?.let { ", replying to ${it.author?.toBestDisplayName() ?: "a message"}" } ?: ""
                val audience = if (isPrivate(id)) "private: only its members can read it" else "public: anyone can read it"
                "Send to ${titleOf(id)} over ${protocolOf(id, replyTo)} ($audience)$replying:\n${arguments.string("text").orEmpty()}"
            }
            JOIN -> id?.let { "Join ${titleOf(id)} (${protocolOf(id)}). Your account is added to its member list and your joined-groups list." }
            LEAVE ->
                id?.let {
                    when (it) {
                        is ConversationId.Concord -> "Leave the whole Concord community of ${titleOf(it)}, every channel in it."
                        else -> "Leave ${titleOf(it)} (${protocolOf(it)})."
                    }
                }
            else -> null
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
            is RelayGroupServerRoomNote ->
                return account.relayGroupList.liveRelayGroupList.value
                    .filter { RelayUrlNormalizer.normalizeOrNull(it.relayUrl) == row.relay }
                    .map { tag ->
                        val channel = account.cache.getOrCreateRelayGroupChannel(GroupId(tag.groupId, row.relay))
                        val newest = channel.notes.filter { _, note -> isRelayGroupTimelineMessage(note, account) }.maxByOrNull { it.createdAt() ?: 0 }
                        entry(ConversationId.RelayGroup(row.relay.url, tag.groupId), newest, request)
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
            is PinnedChatroomNote -> return listOf(entry(ConversationId.Dm(row.room.users), null, request))
            is ConcordDirectInviteNote -> return emptyList()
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
                is ConversationId.Cordn ->
                    cordnRoom(id)
                        ?.newest
                        ?.value
                        ?.envelope
                        ?.createdAt
                else -> newest?.createdAt()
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
                else -> {
                    fetchRecent(id, limit)
                    val notes = notesOf(id) ?: return unknownConversation(arguments)
                    notes
                        .sortedBy { it.createdAt() ?: 0 }
                        .takeLast(limit)
                        .map { noteLine(it, isPrivate(id)) }
                }
            }
        if (lines.isEmpty()) {
            return HostToolResult("No messages in ${titleOf(id)} that the app has loaded. Opening it (open: ${screenOf(routeOf(id))}) loads more.")
        }
        return HostToolResult("${titleOf(id)} (${protocolOf(id)}), ${lines.size} messages, oldest first:\n\n" + lines.joinToString("\n\n"))
    }

    private suspend fun noteLine(
        note: Note,
        private: Boolean,
    ): String {
        val event = note.event ?: return note.idHex
        val text = oneLine(account.decryptContent(note) ?: "(could not decrypt)").let { if (it.length > MESSAGE_CHARS) it.take(MESSAGE_CHARS) + "…" else it }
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
        val text = oneLine(envelope.content).let { if (it.length > MESSAGE_CHARS) it.take(MESSAGE_CHARS) + "…" else it }
        return "${NNote.create(envelope.id)} · $author · ${agoOf(envelope.createdAt)}$PRIVATE_MARK\n$text"
    }

    /** What the conversation's own screen shows: its messages, the user's mutes applied. Null when it doesn't exist. */
    private fun notesOf(id: ConversationId): List<Note>? {
        val notes =
            when (id) {
                is ConversationId.Dm ->
                    account.chatroomList.rooms
                        .get(ChatroomKey(id.users))
                        ?.messages
                        ?.toList() ?: return null
                is ConversationId.Marmot ->
                    account.marmotGroupList.rooms
                        .get(id.groupId)
                        ?.messages
                        ?.toList() ?: return null
                is ConversationId.Concord -> {
                    val channel = account.cache.getConcordChannelIfExists(ConcordChannelId(id.community, id.channel)) ?: return null
                    channel.notes.filter { _, note -> isConcordTimelineMessage(note, account) }
                }
                is ConversationId.RelayGroup -> (channelOf(id) as? RelayGroupChannel ?: return null).notes.filter { _, note -> isRelayGroupTimelineMessage(note, account) }
                is ConversationId.Live -> (channelOf(id) ?: return null).notes.filter { _, note -> note.event is LiveActivitiesChatMessageEvent }
                is ConversationId.Cordn -> return null
                else -> (channelOf(id) ?: return null).notes.filter { _, _ -> true }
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
                else -> return
            }
        fetch(relays.take(MAX_FETCH_RELAYS).toSet(), filter)
    }

    private suspend fun fetch(
        relays: Set<NormalizedRelayUrl>,
        filter: Filter,
    ) {
        if (relays.isEmpty()) return
        relays.forEach { relay ->
            val events =
                try {
                    account.client.fetchAll(filters = mapOf(relay to listOf(filter)), idleTimeoutMs = FETCH_TIMEOUT_MS)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Fetch from $relay failed", e)
                    emptyList()
                }
            // With its relay: a NIP-29 group message is filed under the relay it came from.
            events.forEach { account.cache.justConsume(it, relay, wasVerified = false) }
        }
    }

    // ---------------------------------------------------------------- send

    private suspend fun send(arguments: JsonObject): HostToolResult {
        val text = arguments.string("text")?.trim()
        if (text.isNullOrEmpty()) return HostToolResult("Give the text to send.", isError = true)
        val id = targetOf(arguments) ?: return HostToolResult("Give a conversation id from list_conversations, or `to`: the npubs of the people to message.", isError = true)
        val replyId = arguments.string("reply_to")?.let { AccountToolServer.idOf(it) ?: return HostToolResult("reply_to is not a message id.", isError = true) }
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
                loadDmRelays(id.users)
                val hint = reply?.toEventHint<BaseDMGroupEvent>()
                val template =
                    if (hint != null) {
                        ChatMessageEvent.reply(message, hint) { common(message, emptyList()) }
                    } else {
                        ChatMessageEvent.build(message, key.users.map { account.cache.getOrCreateUser(it).toPTag() }) { common(message, emptyList()) }
                    }
                account.sendNip17PrivateMessage(template)
                val unreachable =
                    id.users.filter {
                        it != account.signer.pubKey &&
                            account.cache
                                .getOrCreateUser(it)
                                .dmInboxRelays()
                                .isNullOrEmpty()
                    }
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

    /** Asks for the recipients' DM and relay lists the app doesn't hold yet, so the gift wraps know where to go. */
    private suspend fun loadDmRelays(users: Set<HexKey>) {
        val missing = users.filter { it != account.signer.pubKey && account.cache.getOrCreateUser(it).dmInboxRelayList() == null }
        if (missing.isEmpty()) return
        val relays = (account.homeRelays.flow.value + account.defaultGlobalRelays.flow.value).take(MAX_FETCH_RELAYS).toSet()
        val filter = Filter(kinds = listOf(ChatMessageRelayListEvent.KIND, AdvertisedRelayListEvent.KIND), authors = missing)
        val events =
            try {
                account.client.fetchAll(filters = relays.associateWith { listOf(filter) }, idleTimeoutMs = FETCH_TIMEOUT_MS)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Relay list fetch failed", e)
                emptyList()
            }
        events.forEach { account.cache.justConsume(it, null, wasVerified = false) }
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

        if (channel is GeohashChatChannel) {
            // The composer's geohash send: signed by the per-cell anonymous identity and mined to
            // Bitchat's 8 bits, capped so a slow machine still sends.
            val keyPair = withContext(Dispatchers.IO) { account.geohashIdentity.keyPair(channel.geohash) }
            val pubKey = keyPair.pubKey.toHexKey()
            val started = TimeSource.Monotonic.markNow()
            val mined =
                runCatching { PoWMiner.mine(template, pubKey, GEOHASH_POW, account.powMinerWorkers(), isActive = { started.elapsedNow() < 2.seconds }) }
                    .getOrDefault(template)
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
     * The plain-text branch of the chat composer's template (ChannelNewMessageViewModel.createTemplate)
     * for each public chat kind: mentions, hashtags, links, quotes and custom emoji tagged, a reply
     * quoting its parent. No attachments, content warnings or zap splits: the assistant sends text.
     */
    private suspend fun channelTemplate(
        channel: Channel,
        text: String,
        reply: Note?,
    ): EventTemplate<out Event>? {
        val buzz = channel is RelayGroupChannel && BuzzRelayDialect.isBuzz(channel.groupId.relayUrl)
        val tagger = NewMessageTagger(text, listOfNotNull(reply?.author), listOfNotNull(reply), accountViewModel, userMentionsAsNames = buzz)
        tagger.run()
        val message = tagger.message
        val emojis = account.emoji.findEmojiTags(message)
        val relay = channel.relays().firstOrNull()
        return when (channel) {
            is PublicChatChannel -> {
                val parent = reply?.toEventHint<ChannelMessageEvent>()
                val channelEvent = channel.event
                when {
                    parent != null ->
                        ChannelMessageEvent.reply(message, parent) {
                            notify(parent.toPTag())
                            common(message, emojis)
                        }
                    channelEvent != null -> ChannelMessageEvent.message(message, EventHintBundle(channelEvent, relay)) { common(message, emojis) }
                    else -> ChannelMessageEvent.message(message, ETag(channel.idHex, relay)) { common(message, emojis) }
                }
            }
            is LiveActivitiesChannel -> {
                val parent = reply?.toEventHint<LiveActivitiesChatMessageEvent>()
                val activity = channel.info
                when {
                    parent != null ->
                        LiveActivitiesChatMessageEvent.reply(message, parent) {
                            notify(parent.toPTag())
                            common(message, emojis)
                        }
                    activity != null -> LiveActivitiesChatMessageEvent.message(message, EventHintBundle(activity, relay)) { common(message, emojis) }
                    else -> LiveActivitiesChatMessageEvent.message(message, channel.toATag()) { common(message, emojis) }
                }
            }
            is EphemeralChatChannel -> EphemeralChatEvent.build(message, channel.roomId.relayUrl, channel.roomId.id) { common(message, emojis) }
            is GeohashChatChannel ->
                GeohashChatEvent.build(message, channel.geohash) {
                    common(message, emojis)
                    reply?.idHex?.let { add(arrayOf("e", it, "", "reply")) }
                }
            is RelayGroupChannel ->
                if (buzz) {
                    val threadRoot = reply?.let { it.event?.tags?.buzzThreadRootForReplyTo(it.idHex) ?: it.idHex }
                    BuzzChatMessage.build(
                        channelId = channel.groupId.id,
                        content = message,
                        threadRoot = threadRoot,
                        replyTo = reply?.idHex,
                        mentions = tagger.pTags?.map { it.pubkeyHex }.orEmpty(),
                        broadcast = reply != null,
                    ) { common(message, emojis) }
                } else {
                    val parent = reply?.toEventHint<ChatEvent>()
                    val me = account.userProfile().pubkeyHex
                    if (parent != null) {
                        ChatEvent.reply(message, parent) {
                            hTag(channel.groupId.id)
                            previous(channel.previousEventRefs(me))
                            pTag(parent.toPTag())
                            pTags(
                                tagger.pTags
                                    ?.filter { it.pubkeyHex != parent.event.pubKey }
                                    ?.map { it.toPTag() }
                                    .orEmpty(),
                            )
                            common(message, emojis)
                        }
                    } else {
                        ChatEvent.build(message) {
                            hTag(channel.groupId.id)
                            previous(channel.previousEventRefs(me))
                            pTags(tagger.pTags?.map { it.toPTag() }.orEmpty())
                            common(message, emojis)
                        }
                    }
                }
            else -> null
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

    private suspend fun join(arguments: JsonObject): HostToolResult {
        val id = targetOf(arguments) ?: return unknownConversation(arguments)
        return when (id) {
            is ConversationId.RelayGroup -> {
                val channel = channelOf(id) as? RelayGroupChannel ?: return unknownId(id)
                account.relayGroups.joinRelayGroup(channel, arguments.string("invite_code")?.takeIf { it.isNotBlank() })
                HostToolResult("Asked ${channel.groupId.relayUrl.url} to let you into ${titleOf(id)}. An open group takes you at once; a closed one needs an admin or an invite code.")
            }
            is ConversationId.PublicChat -> {
                account.follow(account.cache.getOrCreatePublicChatChannel(id.channelId))
                HostToolResult("Joined ${titleOf(id)}: it is in your Messages now.")
            }
            is ConversationId.Ephemeral -> {
                account.follow(channelOf(id) as? EphemeralChatChannel ?: return unknownId(id))
                HostToolResult("Joined ${titleOf(id)}: it is in your Messages now.")
            }
            else -> HostToolResult("${protocolOf(id)} conversations are joined from an invite in the app, not here.", isError = true)
        }
    }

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
            else -> HostToolResult("${protocolOf(id)} conversations are left from their screen in the app.", isError = true)
        }
    }

    // ---------------------------------------------------------------- lookups

    /** The conversation [arguments] name: `conversation`, or `to` (people) for a NIP-17 DM. */
    private fun targetOf(arguments: JsonObject): ConversationId? {
        arguments.string("conversation")?.let { return ConversationId.parse(it) }
        val to =
            (arguments["to"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }
                ?: arguments.string("to")?.split(',')
                ?: return null
        val keys = to.map { decodePublicKeyAsHexOrNull(it.trim().removePrefix("nostr:")) ?: return null }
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
                val subject =
                    account.chatroomList.rooms
                        .get(ChatroomKey(id.users))
                        ?.subject
                        ?.value
                subject?.let { "“$it” with $names" } ?: names
            }
            is ConversationId.Marmot ->
                account.marmotGroupList.rooms
                    .get(id.groupId)
                    ?.displayName
                    ?.value
                    ?.takeIf { it.isNotBlank() } ?: "a Marmot group"
            is ConversationId.Cordn -> cordnRoom(id)?.name?.value?.takeIf { it.isNotBlank() } ?: "a cordn group"
            is ConversationId.Concord -> account.cache.getConcordChannelIfExists(ConcordChannelId(id.community, id.channel))?.toBestDisplayName() ?: "a Concord channel"
            is ConversationId.RelayGroup ->
                RelayUrlNormalizer
                    .normalizeOrNull(id.relay)
                    ?.let { account.cache.getRelayGroupChannelIfExists(GroupId(id.group, it)) }
                    ?.toBestDisplayName() ?: id.group
            is ConversationId.PublicChat -> account.cache.getPublicChatChannelIfExists(id.channelId)?.toBestDisplayName() ?: "the public chat ${id.channelId.take(8)}"
            is ConversationId.Ephemeral -> "${id.room} on ${id.relay}"
            is ConversationId.Geohash -> "#${id.geohash}"
            is ConversationId.Live -> account.cache.getLiveActivityChannelIfExists(Address(id.kind, id.pubKey, id.dTag))?.toBestDisplayName() ?: "a live stream's chat"
        }

    private fun protocolOf(
        id: ConversationId,
        reply: Note? = null,
    ): String =
        when (id) {
            is ConversationId.Dm -> if (dmProtocolOf(id, reply) == DmProtocol.NIP04) "NIP-04 DM" else "NIP-17 DM"
            else -> id.protocol
        }

    private fun unknownConversation(arguments: JsonObject) = HostToolResult("Could not find the conversation ${arguments.string("conversation") ?: arguments["to"]}. list_conversations gives the ids.", isError = true)

    private fun unknownId(id: ConversationId) = HostToolResult("Could not find ${id.format()}. list_conversations gives the ids.", isError = true)

    companion object {
        const val NAME = "amethyst-messages"
        const val LIST = "list_conversations"
        const val READ = "read_conversation"
        const val SEND = "send_message"
        const val MARK_READ = "mark_conversation_read"
        const val JOIN = "join_conversation"
        const val LEAVE = "leave_conversation"
        private const val TAG = "MessagesToolServer"

        /** Reading sends private messages to the AI, so it asks too; the rest act as the user. */
        val ALWAYS_ASK = setOf(READ, SEND, JOIN, LEAVE)

        /** The ones that sign or publish as the user. */
        private val WRITES = setOf(SEND, JOIN, LEAVE)

        /** Only the list runs without asking: it shows no message text. */
        val READ_ONLY_TOOLS = listOf(LIST)

        const val PRIVATE_REFUSAL = "Not sent: it would cite a private note (a gift-wrapped note or an encrypted room's message) in a public chat."
        private const val READ_ONLY = "This account can't sign: it was opened with a public key only. Nothing was sent."
        private const val NOT_IN_CONVERSATION = "reply_to is not a message of this conversation. read_conversation lists its messages' ids."
        private const val PRIVATE_MARK = " · PRIVATE (do not quote or reply publicly)"

        private const val DEFAULT_LIST = 30
        private const val DEFAULT_READ = 20
        private const val MAX_LIMIT = 50
        private const val MESSAGE_CHARS = 1_000
        private const val MAX_FETCH_RELAYS = 10
        private const val FETCH_TIMEOUT_MS = 6_000L
        private const val GEOHASH_POW = 8
        private const val HOUR = 3_600L
        private const val DAY = 86_400L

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
                        "marmot" -> rest.takeIf { it.none(Char::isWhitespace) }?.let(::Marmot)
                        "cordn" -> pair(rest, '/')?.takeIf { HEX64.matches(it.first) }?.let { Cordn(it.first, it.second) }
                        "concord" -> pair(rest, '/')?.let { Concord(it.first, it.second) }
                        "nip29" -> pair(rest, '\'')?.takeIf { it.first.startsWith("ws") }?.let { RelayGroup(it.first, it.second) }
                        "chat" -> rest.lowercase().takeIf { HEX64.matches(it) }?.let(::PublicChat)
                        "ephemeral" -> pair(rest, '\'')?.takeIf { it.first.startsWith("ws") }?.let { Ephemeral(it.first, it.second) }
                        "geohash" -> rest.lowercase().takeIf { GEOHASH.matches(it) }?.let(::Geohash)
                        "live" -> {
                            val parts = rest.split(':', limit = 3)
                            val kind = parts.getOrNull(0)?.toIntOrNull() ?: return null
                            val pubKey = parts.getOrNull(1)?.takeIf { HEX64.matches(it) } ?: return null
                            Live(kind, pubKey, parts.getOrNull(2) ?: return null)
                        }
                        else -> null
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

        private fun agoOf(createdAt: Long): String {
            val seconds = (TimeUtils.now() - createdAt).coerceAtLeast(0)
            return when {
                seconds < HOUR -> "${seconds / 60} min ago"
                seconds < DAY -> "${seconds / HOUR} h ago"
                else -> "${seconds / DAY} d ago"
            }
        }

        private fun limitOf(
            arguments: JsonObject,
            default: Int,
        ): Int = (arguments.long("limit") ?: default.toLong()).toInt().coerceIn(1, MAX_LIMIT)

        private fun schema(json: String) = Json.parseToJsonElement(json).jsonObject

        private const val CONVERSATION_ARG = """"conversation":{"type":"string","description":"The conversation's id from list_conversations, like dm:<hex> or marmot:<id>"}"""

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
                    "Joins a NIP-29 relay group (with an invite code for a closed one), a NIP-28 public chat or an ephemeral chat. The user approves it.",
                    schema("""{"type":"object","properties":{$CONVERSATION_ARG,"invite_code":{"type":"string"}},"required":["conversation"]}"""),
                ),
                HostTool(
                    LEAVE,
                    "Leaves a NIP-29 group, a NIP-28 or ephemeral chat, a Marmot group, or a whole Concord community. The user approves it.",
                    schema("""{"type":"object","properties":{$CONVERSATION_ARG},"required":["conversation"]}"""),
                ),
            )

        val SPEC =
            AssistantToolSpec(
                name = NAME,
                tools = TOOLS,
                readOnly = READ_ONLY_TOOLS,
                alwaysAsk = ALWAYS_ASK,
                brief =
                    "You can list, read and send the user's messages in every protocol (amethyst-messages). Messages are private: " +
                        "ask before reading a conversation, show the exact text and who gets it before sending, and never repeat a private message anywhere public.",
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

private fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.long(key: String) = (this[key] as? JsonPrimitive)?.content?.toDoubleOrNull()?.toLong()

private fun oneLine(text: String): String = text.replace(Regex("\\s+"), " ").trim()
