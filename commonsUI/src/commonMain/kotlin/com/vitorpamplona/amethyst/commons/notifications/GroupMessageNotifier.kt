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
package com.vitorpamplona.amethyst.commons.notifications

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.cordn.CordnArrival
import com.vitorpamplona.amethyst.commons.model.cordn.CordnRuntime
import com.vitorpamplona.amethyst.commons.model.cordnGroups.CordnGroupChatroom
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotGroupNotifier
import com.vitorpamplona.amethyst.commons.model.marmotGroupLastReadRoute
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.relayGroupChannelLastReadRoute
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotifKind
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationDismissal
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationDispatcher
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationSettings
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationSpec
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationTarget
import com.vitorpamplona.amethyst.commons.moderation.notifications.PermissionState
import com.vitorpamplona.amethyst.commons.moderation.notifications.SendResult
import com.vitorpamplona.amethyst.commons.moderation.notifications.sanitizeForToast
import com.vitorpamplona.amethyst.commons.notifications.composers.GroupMessageComposer
import com.vitorpamplona.amethyst.commons.relayClient.user.UserFinderFilterAssembler
import com.vitorpamplona.amethyst.commons.relayClient.user.UserFinderQueryState
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cordn_group_untitled
import com.vitorpamplona.amethyst.commons.resources.notification_for_account
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.buzz.audience.earnsAttention
import com.vitorpamplona.quartz.buzz.stream.StreamMessageV2Event
import com.vitorpamplona.quartz.buzz.workspace.buzzParticipants
import com.vitorpamplona.quartz.buzz.workspace.isBuzzDm
import com.vitorpamplona.quartz.marmot.mip02Welcome.WelcomeEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nipC7Chats.ChatEvent
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The system's notifications of private groups, for the apps that notify while they run (the
 * desktop and the web): Marmot messages and invites, cordn messages and Buzz direct messages, by
 * Android's rules. [NewEventNotifier] can't see these, since none of them tags the user: a Marmot
 * chat's come from the account's decrypting side ([MarmotGroupNotifier]), a cordn chat's from its
 * runtime.
 *
 * One conversation is one notification where the system replaces them by [NotificationSpec.threadId].
 */
class GroupMessageNotifier(
    private val settings: NotificationSettings,
    private val dispatcher: suspend () -> NotificationDispatcher,
    /** Whether the privacy lock keeps private messages off the screen. */
    private val privateMessagesLocked: () -> Boolean = { false },
    /** Looks up the name of a sender not seen before; without it the notification shows their key. */
    private val userFinder: () -> UserFinderFilterAssembler? = { null },
) : MarmotGroupNotifier {
    /** Something to post, once the ones before it are out. */
    private class Draft(
        val conversation: String,
        val route: Route,
        val createdAt: Long,
        /** Whose name it shows, if anyone's. */
        val sender: User?,
        /** False once it should not go out anymore: the chat was muted, the message removed. */
        val stillWanted: () -> Boolean = { true },
        val text: suspend (showText: Boolean) -> GroupMessageComposer.Text,
    )

    private class Watch(
        val account: Account,
        val holdBack: StateFlow<Boolean>,
        val accountLabel: () -> String?,
    ) {
        // One at a time, in order, so an older message never replaces a newer one of its chat.
        val drafts = Channel<Draft>(MAX_WAITING, BufferOverflow.DROP_OLDEST)

        /** Who was already looked up, so a member without a profile holds things up once. */
        val lookedUp = HashSet<HexKey>()
    }

    private val watches = MutableStateFlow<List<Watch>>(emptyList())

    /** Notifies [account] of its groups until cancelled. The parameters are [AccountNotifier.watch]'s. */
    suspend fun run(
        account: Account,
        cache: LocalCache,
        holdBack: StateFlow<Boolean>,
        accountLabel: () -> String?,
        sessionStartSec: Long,
    ) {
        val watch = Watch(account, holdBack, accountLabel)
        watches.update { it + watch }
        try {
            coroutineScope {
                account.cordnRuntime?.let { runtime ->
                    val shown = MutableStateFlow<Set<String>>(emptySet())
                    launch { watchCordn(watch, runtime, shown) }
                    launch { clearReadCordnRooms(account, runtime, shown) }
                }
                launch {
                    cache.getEventStream().newEventBundles.collect { bundle ->
                        bundle.forEach { offerBuzzDm(watch, cache, it, sessionStartSec) }
                    }
                }
                for (draft in watch.drafts) post(watch, draft)
            }
        } finally {
            watches.update { it - watch }
        }
    }

    // ---- Marmot ----

    override suspend fun notifyGroupMessage(
        innerEvent: Event,
        nostrGroupId: String,
        account: Account,
    ) {
        if (!isNews(innerEvent.createdAt) || innerEvent.pubKey == account.signer.pubKey) return
        val sender = LocalCache.getOrCreateUser(innerEvent.pubKey)
        if (!GroupMessageComposer.isShown(account, innerEvent, sender)) return
        val room = account.marmotGroupList.getOrCreateGroup(nostrGroupId)
        offer(
            account,
            Draft(
                conversation = marmotGroupLastReadRoute(nostrGroupId),
                route = Route.MarmotGroupChat(nostrGroupId),
                createdAt = innerEvent.createdAt,
                sender = sender,
                stillWanted = {
                    !account.marmotChatSettings.state.value
                        .isMuted(nostrGroupId) && !account.marmotGroupList.isAdminRemoved(nostrGroupId, innerEvent.id) &&
                        GroupMessageComposer.isShown(account, innerEvent, sender)
                },
            ) { showText -> GroupMessageComposer.message(room.displayName.value, sender.toBestDisplayName(), innerEvent.content, showText) },
        )
    }

    override suspend fun notifyWelcome(
        event: WelcomeEvent,
        account: Account,
    ) {
        if (!isNews(event.createdAt) || event.pubKey == account.signer.pubKey || account.isHidden(event.pubKey)) return
        val nostrGroupId = event.nostrGroupId() ?: return
        joined(account, nostrGroupId, event.createdAt, LocalCache.getOrCreateUser(event.pubKey))
    }

    // No inviter to show and no send time to age it by: the join itself is what is new.
    override suspend fun notifyJoinedGroup(
        nostrGroupId: String,
        notificationId: String,
        account: Account,
    ) = joined(account, nostrGroupId, TimeUtils.now(), inviter = null)

    private fun joined(
        account: Account,
        nostrGroupId: String,
        createdAt: Long,
        inviter: User?,
    ) {
        val room = account.marmotGroupList.getOrCreateGroup(nostrGroupId)
        offer(
            account,
            Draft(marmotGroupLastReadRoute(nostrGroupId), Route.MarmotGroupChat(nostrGroupId), createdAt, inviter) {
                GroupMessageComposer.joined(room.displayName.value, inviter?.toBestDisplayName())
            },
        )
    }

    override suspend fun clearGroupNotifications(
        nostrGroupId: String,
        account: Account,
    ) {
        if (!settings.enabled.value) return
        dispatcher().dismiss(NotificationDismissal.OfConversation(account.signer.pubKey, marmotGroupLastReadRoute(nostrGroupId)))
    }

    // ---- cordn ----

    private suspend fun watchCordn(
        watch: Watch,
        runtime: CordnRuntime,
        shown: MutableStateFlow<Set<String>>,
    ) {
        val seen = ArrayDeque<HexKey>()
        runtime.arrivals.collect { arrival ->
            val envelope = arrival.message.envelope
            if (envelope.kind !in CordnGroupChatroom.CONVERSATIONAL_KINDS || !isNews(arrival.message.receivedAtSeconds)) return@collect
            // A re-sync delivers a message again.
            if (envelope.id in seen) return@collect
            seen.addLast(envelope.id)
            if (seen.size > MAX_SEEN) seen.removeFirst()
            offerCordn(watch, runtime, arrival, shown)
        }
    }

    private fun offerCordn(
        watch: Watch,
        runtime: CordnRuntime,
        arrival: CordnArrival,
        shown: MutableStateFlow<Set<String>>,
    ) {
        val envelope = arrival.message.envelope
        if (envelope.pubKey == watch.account.signer.pubKey || watch.account.isHidden(envelope.pubKey)) return
        val room = runtime.groups.get(arrival.coordinatorPubKey, arrival.gid) ?: return
        val conversation = CordnGroupChatroom.rowIdHex(arrival.coordinatorPubKey, arrival.gid)
        val sender = LocalCache.getOrCreateUser(envelope.pubKey)
        if (!watch.account.isAcceptable(sender)) return
        shown.update { it + conversation }
        offer(
            watch.account,
            Draft(
                conversation = conversation,
                route = Route.CordnGroupChat(arrival.coordinatorPubKey, arrival.gid),
                createdAt = envelope.createdAt,
                sender = sender,
                stillWanted = { arrival.message.cursor > room.lastReadCursor.value && !room.annotations.value.isDeleted(envelope.id) },
            ) { showText ->
                val name = room.name.value?.takeIf { it.isNotBlank() } ?: loadStringRes(Res.string.cordn_group_untitled, arrival.gid.take(8))
                GroupMessageComposer.message(name, sender.toBestDisplayName(), envelope.content, showText)
            },
        )
    }

    /** A cordn room keeps its read position to itself, so reading one takes its notification down here. */
    private suspend fun clearReadCordnRooms(
        account: Account,
        runtime: CordnRuntime,
        shown: MutableStateFlow<Set<String>>,
    ) {
        runtime.groups.all.collectLatest { rooms ->
            coroutineScope {
                rooms.forEach { room ->
                    val conversation = CordnGroupChatroom.rowIdHex(room.coordinatorPubKey, room.gid)
                    launch {
                        room.unreadCount.collect { unread ->
                            if (unread > 0 || conversation !in shown.value) return@collect
                            shown.update { it - conversation }
                            dispatcher().dismiss(NotificationDismissal.OfConversation(account.signer.pubKey, conversation))
                        }
                    }
                }
            }
        }
    }

    // ---- Buzz ----

    /**
     * A message of a Buzz direct-message channel I am a participant of. It carries no `p` tag, so
     * being in the channel is what makes it mine.
     */
    private fun offerBuzzDm(
        watch: Watch,
        cache: LocalCache,
        note: Note,
        sessionStartSec: Long,
    ) {
        val event = note.event ?: return
        if (event !is StreamMessageV2Event && event !is ChatEvent) return
        val account = watch.account
        val me = account.signer.pubKey
        if (event.createdAt < sessionStartSec || !isNews(event.createdAt) || event.pubKey == me) return
        if (!settings.enabled.value || !account.settings.showMessagesInNotifications.value) return

        val channel = cache.getRelayGroupChannelForContent(note) ?: return
        val metadata = channel.event ?: return
        if (!metadata.isBuzzDm() || me !in metadata.buzzParticipants()) return
        // Android's gates: Buzz's messages for agents only, a private rumor, and what the Notifications tab would not list.
        if (!event.earnsAttention() || !PrivateRumorGate.isSigned(event) || !AccountNotifier.notifiesAbout(account)(note)) return

        val sender = cache.getOrCreateUser(event.pubKey)
        offer(
            account,
            Draft(
                conversation = relayGroupChannelLastReadRoute(channel.groupId),
                route = Route.RelayGroup(channel.groupId.id, channel.groupId.relayUrl.url),
                createdAt = event.createdAt,
                sender = sender,
            ) { showText -> GroupMessageComposer.message(channel.toBestDisplayName(), sender.toBestDisplayName(), event.content, showText) },
        )
    }

    // ---- Posting ----

    private fun isNews(createdAt: Long) = createdAt >= TimeUtils.fifteenMinutesAgo()

    private fun mayPost(watch: Watch): Boolean =
        settings.enabled.value &&
            settings.kinds.value.enabledFor(NotifKind.GROUP_MESSAGE) &&
            !settings.dnd.value.isActive(TimeUtils.now()) &&
            !watch.holdBack.value

    private fun offer(
        account: Account,
        draft: Draft,
    ) {
        val watch = watches.value.firstOrNull { it.account === account } ?: return
        if (mayPost(watch)) watch.drafts.trySend(draft)
    }

    private suspend fun post(
        watch: Watch,
        draft: Draft,
    ) {
        try {
            draft.sender?.let { findName(watch, it) }
            val text = draft.text(settings.previewInToast.value && !privateMessagesLocked())
            val title = sanitizeForToast(text.title, maxLen = 120)
            val account = watch.account.signer.pubKey
            val spec =
                NotificationSpec(
                    title = watch.accountLabel()?.let { loadStringRes(Res.string.notification_for_account, it, title) } ?: title,
                    body = sanitizeForToast(text.body, maxLen = 160),
                    kind = NotifKind.GROUP_MESSAGE,
                    // Hashed: Windows takes 64 characters, and the group's id is nobody else's business.
                    threadId = sha256("$account ${draft.conversation}".encodeToByteArray()).toHexKey(),
                    target = NotificationTarget.Screen(draft.route),
                    account = account,
                    createdAt = draft.createdAt,
                    conversation = draft.conversation,
                )
            val notifier = dispatcher()
            val permission = notifier.permission.value
            if (permission != PermissionState.Granted && permission != PermissionState.NotApplicable) return
            // Looking up a name takes a moment, in which the user may have come back, read it or muted the chat.
            if (!mayPost(watch) || !draft.stillWanted()) return
            val result = notifier.send(spec)
            if (result is SendResult.Failed) Log.w(TAG, "Could not post a group's notification", result.error)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not post a group's notification", e)
        }
    }

    private suspend fun findName(
        watch: Watch,
        user: User,
    ) {
        if (user.metadataOrNull()?.bestName() != null || !watch.lookedUp.add(user.pubkeyHex)) return
        val finder = userFinder() ?: return
        val query = UserFinderQueryState(user, watch.account)
        finder.subscribe(query)
        try {
            withTimeoutOrNull(NAME_TIMEOUT_MS) { user.metadata().flow.first { user.metadataOrNull()?.bestName() != null } }
        } finally {
            finder.unsubscribe(query)
        }
    }

    private companion object {
        const val TAG = "GroupMessageNotifier"
        const val MAX_WAITING = 32
        const val MAX_SEEN = 200
        const val NAME_TIMEOUT_MS = 4_000L
    }
}
