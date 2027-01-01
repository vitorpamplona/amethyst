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

import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.ICacheEventStream
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.chats.isMinichatReply
import com.vitorpamplona.amethyst.commons.model.privateChatLastReadRoute
import com.vitorpamplona.amethyst.commons.model.relayGroupChannelLastReadRoute
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotifKind
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationDispatcher
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationKinds
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationSettings
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationSpec
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationTarget
import com.vitorpamplona.amethyst.commons.moderation.notifications.PermissionState
import com.vitorpamplona.amethyst.commons.moderation.notifications.sanitizeForToast
import com.vitorpamplona.amethyst.commons.notifications.dal.NotificationFeedFilter
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.app_notification_new_message
import com.vitorpamplona.amethyst.commons.resources.calendar_reminder_default_title
import com.vitorpamplona.amethyst.commons.resources.call_incoming
import com.vitorpamplona.amethyst.commons.resources.claude_code_notify_finished
import com.vitorpamplona.amethyst.commons.resources.desktop_notification_dm
import com.vitorpamplona.amethyst.commons.resources.desktop_notification_follow
import com.vitorpamplona.amethyst.commons.resources.desktop_notification_mention
import com.vitorpamplona.amethyst.commons.resources.desktop_notification_reaction
import com.vitorpamplona.amethyst.commons.resources.desktop_notification_reply
import com.vitorpamplona.amethyst.commons.resources.desktop_notification_repost
import com.vitorpamplona.amethyst.commons.resources.desktop_notification_someone
import com.vitorpamplona.amethyst.commons.resources.desktop_notification_zap
import com.vitorpamplona.amethyst.commons.resources.desktop_notification_zap_amount
import com.vitorpamplona.amethyst.commons.resources.front_page_ready_title
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_notif_sign_title
import com.vitorpamplona.amethyst.commons.resources.notification_for_account
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import com.vitorpamplona.quartz.buzz.stream.StreamMessageV2Event
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip04Dm.messages.EncryptedDmEvent
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip17Dm.base.ChatroomKeyable
import com.vitorpamplona.quartz.nip17Dm.files.ChatMessageEncryptedFileHeaderEvent
import com.vitorpamplona.quartz.nip17Dm.messages.ChatMessageEvent
import com.vitorpamplona.quartz.nip18Reposts.GenericRepostEvent
import com.vitorpamplona.quartz.nip18Reposts.RepostEvent
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip28PublicChat.message.ChannelMessageEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip61Nutzaps.nutzap.NutzapEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderMessageEvent
import com.vitorpamplona.quartz.nipBCOnchainZaps.zap.OnchainZapEvent
import com.vitorpamplona.quartz.nipC7Chats.ChatEvent
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.toLongValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val TAG = "AutoDispatch"

/** How long a notification waits for its shared text before it goes out with the generic line. */
private const val COMPOSE_TIMEOUT_MS = 5_000L

/**
 * Subscribes to the cache's new-event stream and posts system notifications
 * through [NotificationDispatcher] for events that pass the shared
 * `tagsAnEventForUser` semantic gate + a lightweight suppression pipeline
 * (master toggle, per-kind toggle, DND, window focus, cold-boot,
 * per-event 30-second dedupe) + [isAcceptable], which holds the
 * Notifications tab's top-nav filter. The desktop, iOS and the web run it, one per account.
 *
 * Runs one collector until [scope] is cancelled.
 */
class SystemNotificationAutoDispatcher(
    private val dispatcher: NotificationDispatcher,
    private val settings: NotificationSettings,
    private val myPubKeyHex: String,
    /** New events, from whichever cache the window runs on. */
    private val eventStream: ICacheEventStream,
    /** The author of a cached event, to tell a reply to the user's note from one to someone else's. */
    private val authorOf: (eventId: String) -> String?,
    /** The name to show for a pubkey, when its profile is cached. */
    private val displayNameOf: (pubKey: String) -> String?,
    /**
     * The title and body Android would show for [Event], from the shared composers, or null for
     * a kind they don't cover. Used only when the user allows content previews.
     */
    private val compose: suspend (Event) -> NotificationMessage? = { null },
    /**
     * False for a note the user shouldn't hear about: its author is muted, blocked or reported,
     * or the Notifications tab's top-nav filter (Curated, All Follows, a list...) would hide it.
     */
    private val isAcceptable: (Note) -> Boolean = { true },
    /** True to hold toasts back: the account is on screen in a focused window, which already shows them. */
    private val isWindowFocused: StateFlow<Boolean>,
    private val sessionStartSec: Long,
    private val scope: CoroutineScope,
    /** The account's name when more than one account is notified (see NotificationAccountLabel), else null. */
    private val accountLabel: () -> String? = { null },
    /** An event this old, in seconds, is no longer news. More where the platform holds events up before this sees them. */
    private val newsForSec: Long = 30,
    /** What a click opens. */
    private val targetOf: (Note) -> NotificationTarget = { NotificationTarget.Note(it.idHex) },
    /**
     * True for a note that must be announced only as "new encrypted message", whatever its kind and
     * the preview setting: no text and no name.
     */
    private val isPrivate: (Note) -> Boolean = { false },
) {
    private val recentFires = HashMap<String, Long>()

    fun start(): Job =
        scope.launch {
            Log.d(TAG) { "Auto-dispatcher started (pubKey=${myPubKeyHex.take(8)}, sessionStart=$sessionStartSec)" }
            eventStream.newEventBundles.collect { bundle ->
                for (note in bundle) {
                    tryDispatch(note)
                }
            }
        }

    // Runs for every event that reaches the cache, so nothing is built unless debug logging is on.
    private inline fun logSkip(
        eventId: String,
        kindLabel: String,
        reason: () -> String,
    ) {
        Log.d(TAG) { "SKIP kind=$kindLabel id=${eventId.take(8)} reason=${reason()}" }
    }

    private fun tryDispatch(note: Note) {
        val event = note.event ?: return
        val eid = event.id
        // Fast-path rejections — cheapest first.
        val isRelayGroupChat = NotificationFeedFilter.isRelayGroupChatKind(event)
        // By type: a signed kind 17 is a reaction to a web page, not an order's receipt.
        if (event.kind !in NotificationKinds.SUBSCRIPTION_KINDS && !isRelayGroupChat && event !is OrderMessageEvent) {
            // Skip logging: most events aren't notification kinds and would spam.
            return
        }

        // Asked first for a group message: most of a busy group's chat is for nobody in particular.
        if (isRelayGroupChat && !NotificationFeedFilter.isRelayGroupMessageForMe(note, myPubKeyHex)) return

        val kind = if (isRelayGroupChat) relayGroupKindFor(note) else notifKindFor(event)
        if (kind == null) {
            logSkip(eid, "kind=${event.kind}") { "unmapped-kind" }
            return
        }

        if (!settings.enabled.value) {
            logSkip(eid, kind.name) { "master-off" }
            return
        }
        if (!settings.kinds.value.enabledFor(kind)) {
            logSkip(eid, kind.name) { "kind-toggle-off" }
            return
        }

        val now = TimeUtils.now()
        if (settings.dnd.value.isActive(now)) {
            logSkip(eid, kind.name) { "dnd-active" }
            return
        }
        if (isWindowFocused.value) {
            logSkip(eid, kind.name) { "window-focused" }
            return
        }

        if (event.createdAt < sessionStartSec) {
            logSkip(eid, kind.name) { "pre-session (created=${event.createdAt} < start=$sessionStartSec)" }
            return
        }
        if ((now - event.createdAt) > newsForSec) {
            logSkip(eid, kind.name) { "stale (${now - event.createdAt}s old)" }
            return
        }

        val perm = dispatcher.permission.value
        if (perm != PermissionState.Granted && perm != PermissionState.NotApplicable) {
            logSkip(eid, kind.name) { "permission=$perm" }
            return
        }

        val accepts =
            isRelayGroupChat ||
                NotificationKinds.tagsAnEventForUser(
                    event = event,
                    myPubKeyHex = myPubKeyHex,
                    isTargetAuthoredByMe = { targetId -> authorOf(targetId) == myPubKeyHex },
                )
        if (!accepts) {
            logSkip(eid, kind.name) { "not-tagged-for-user (author=${event.pubKey.take(8)})" }
            return
        }
        if (!isAcceptable(note)) {
            logSkip(eid, kind.name) { "not-acceptable (author=${event.pubKey.take(8)})" }
            return
        }

        // A private group's decrypted kind 9 is an unsigned rumor; one naming a relay group must not
        // pass for that group's message. Last, because it hashes and verifies.
        if (isRelayGroupChat && !event.verify()) {
            logSkip(eid, kind.name) { "unsigned" }
            return
        }

        val dedupeKey = kind.name + "|" + event.id
        val last = recentFires[dedupeKey]
        if (last != null && (now - last) < 30) {
            logSkip(eid, kind.name) { "deduped (${now - last}s ago)" }
            return
        }
        recentFires[dedupeKey] = now
        recentFires.entries.removeAll { now - it.value > 300 }

        scope.launch {
            try {
                val spec = buildSpec(note, event, kind)
                // Composing takes a moment, in which the user may have come back and read it.
                if (isWindowFocused.value) return@launch
                val result = dispatcher.send(spec)
                Log.d(TAG) { "FIRED kind=$kind id=${eid.take(8)} result=$result" }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w(TAG, "FAILED kind=$kind id=${eid.take(8)}", t)
            }
        }
    }

    /**
     * The shared title and body, or null to fall back to the generic line. A composer may decrypt
     * through a remote signer, so it gets [COMPOSE_TIMEOUT_MS] and any failure is just a fallback.
     */
    private suspend fun composeOrNull(event: Event): NotificationMessage? =
        try {
            withTimeoutOrNull(COMPOSE_TIMEOUT_MS) { compose(event) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not compose a notification for ${event.id.take(8)}", e)
            null
        }

    private fun relayGroupKindFor(note: Note): NotifKind =
        when (NotificationFeedFilter.relayGroupMessageTopic(note, myPubKeyHex)) {
            NotificationTopic.DIRECT_MESSAGE -> NotifKind.DM
            NotificationTopic.REPLY -> NotifKind.REPLY
            else -> NotifKind.MENTION
        }

    private fun notifKindFor(event: Event): NotifKind? =
        when (event) {
            is OrderMessageEvent -> NotifKind.DM

            is ReactionEvent -> NotifKind.REACTION

            is RepostEvent, is GenericRepostEvent -> NotifKind.REPOST

            is ZapReceiptEvent, is NutzapEvent, is OnchainZapEvent -> NotifKind.ZAP

            is TextNoteEvent -> if (event.isNewThread()) NotifKind.MENTION else NotifKind.REPLY

            is CommentEvent -> NotifKind.REPLY

            is ChannelMessageEvent -> NotifKind.MENTION

            is EncryptedDmEvent,
            is ChatMessageEvent,
            is GiftWrapEvent,
            is ChatMessageEncryptedFileHeaderEvent,
            -> NotifKind.DM

            else -> null
        }

    private suspend fun buildSpec(
        note: Note,
        event: Event,
        eventKind: NotifKind,
    ): NotificationSpec {
        // A private note reads like a DM: the generic line, never its text.
        val kind = if (isPrivate(note)) NotifKind.DM else eventKind
        val effectivePubKey =
            when (event) {
                is ZapReceiptEvent -> event.zapRequest?.pubKey ?: event.pubKey
                else -> event.pubKey
            }
        val displayName = displayNameOf(effectivePubKey) ?: loadStringRes(Res.string.desktop_notification_someone)

        // With previews on, show what Android shows; DMs and replies keep the generic line
        // (the DM pipeline isn't decrypted here and the reply composer is Android's). Relay-group
        // messages of every kind are plain text with a shared composer.
        val isRelayGroupChat = NotificationFeedFilter.isRelayGroupChatKind(event)
        val composed =
            if (settings.previewInToast.value && (isRelayGroupChat || (kind != NotifKind.DM && kind != NotifKind.REPLY))) {
                composeOrNull(event)
            } else {
                null
            }

        val title =
            composed?.let { sanitizeForToast(it.title, maxLen = 120) } ?: when (kind) {
                NotifKind.ZAP -> {
                    val sats = (event as? ZapReceiptEvent)?.amount?.let { (it.toLongValue() / 1000).toString() }
                    if (sats != null) {
                        loadStringRes(Res.string.desktop_notification_zap_amount, displayName, sats)
                    } else {
                        loadStringRes(Res.string.desktop_notification_zap, displayName)
                    }
                }

                NotifKind.DM -> {
                    // A Buzz DM is not encrypted.
                    loadStringRes(if (isRelayGroupChat) Res.string.app_notification_new_message else Res.string.desktop_notification_dm)
                }

                NotifKind.REPLY -> {
                    loadStringRes(Res.string.desktop_notification_reply, displayName)
                }

                NotifKind.MENTION -> {
                    loadStringRes(Res.string.desktop_notification_mention, displayName)
                }

                NotifKind.REPOST -> {
                    loadStringRes(Res.string.desktop_notification_repost, displayName)
                }

                NotifKind.REACTION -> {
                    loadStringRes(Res.string.desktop_notification_reaction, displayName)
                }

                NotifKind.FOLLOW -> {
                    loadStringRes(Res.string.desktop_notification_follow, displayName)
                }

                // Posted by the calendar reminders, never classified from an event here.
                NotifKind.CALENDAR -> {
                    loadStringRes(Res.string.calendar_reminder_default_title)
                }

                // Posted by the desktop's DesktopNotifications.watchClaudeCode, never classified from an event.
                NotifKind.AGENT -> {
                    loadStringRes(Res.string.claude_code_notify_finished, "Claude")
                }

                // Posted by the front page printer, never classified from an event here.
                NotifKind.FRONT_PAGE -> {
                    loadStringRes(Res.string.front_page_ready_title)
                }

                // Posted by GroupMessageNotifier, never classified from an event here.
                NotifKind.GROUP_MESSAGE -> {
                    loadStringRes(Res.string.app_notification_new_message)
                }

                // Posted by the web app, never classified from an event.
                NotifKind.SIGNER -> {
                    loadStringRes(Res.string.nip46_signer_notif_sign_title)
                }

                // Posted by the web app's call layer, never classified from an event here.
                NotifKind.CALL -> {
                    loadStringRes(Res.string.call_incoming)
                }
            }

        // Never leak DM ciphertext into the body — decryption pipeline
        // isn't wired yet.
        val body =
            when {
                !settings.previewInToast.value -> ""

                composed != null -> sanitizeForToast(composed.body, maxLen = 120)

                // The composer is what honors the privacy lock, so without it a group message shows no text.
                kind == NotifKind.DM || isRelayGroupChat -> ""

                else -> sanitizeForToast(event.content, maxLen = 120)
            }

        return NotificationSpec(
            title = accountLabel()?.let { loadStringRes(Res.string.notification_for_account, it, title) } ?: title,
            body = body,
            kind = kind,
            threadId = event.id,
            target = targetOf(note),
            account = myPubKeyHex,
            createdAt = event.createdAt,
            conversation = conversationOf(note, event),
        )
    }

    /** The last-read route of the chat [event] was said in, as the chat screens mark it. */
    private fun conversationOf(
        note: Note,
        event: Event,
    ): String? =
        when (event) {
            is ChatEvent, is StreamMessageV2Event -> relayGroupConversationOf(note)
            is ChannelMessageEvent -> event.channelId()?.let { "Channel/$it" }
            is ChatroomKeyable -> privateChatLastReadRoute(event.chatroomKey(myPubKeyHex))
            else -> null
        }

    /** The group's own route, except for a thread reply: the chat hides those, so reading it doesn't read them. */
    private fun relayGroupConversationOf(note: Note): String? = if (isMinichatReply(note.event)) null else LocalCache.getRelayGroupChannelForContent(note)?.let { relayGroupChannelLastReadRoute(it.groupId) }
}
